package eu.europa.ec.authenticationlogic.controller.appattestation

import app.cash.turbine.test
import eu.europa.ec.businesslogic.controller.log.LogController
import org.sprind.wallet.analyticslogic.controller.Telemetry
import org.sprind.wallet.networklogic.walletbackend.api.WalletApiClient
import org.sprind.wallet.networklogic.walletbackend.api.SigningWalletApiClient
import org.sprind.wallet.networklogic.walletbackend.model.response.WalletErrorResponse
import org.sprind.wallet.networklogic.walletbackend.model.response.WalletChallengeResponse
import org.sprind.wallet.networklogic.walletbackend.model.response.WalletRegisterResponse
import org.sprind.wallet.networklogic.walletbackend.model.WalletApiResult
import org.sprind.wallet.networklogic.walletbackend.model.request.WalletRegisterRequest
import com.nimbusds.jose.EncryptionMethod
import com.nimbusds.jose.JOSEObjectType
import com.nimbusds.jose.JWEAlgorithm
import com.nimbusds.jose.JWEHeader
import com.nimbusds.jose.JWEObject
import com.nimbusds.jose.Payload
import com.nimbusds.jose.crypto.ECDHEncrypter
import java.security.KeyFactory
import java.security.interfaces.ECPublicKey
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import eu.europa.ec.testfeature.mockedExceptionWithNoMessage
import junit.framework.TestCase.assertEquals
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.mockito.Mock
import org.mockito.MockitoAnnotations
import org.mockito.kotlin.any
import org.mockito.kotlin.argumentCaptor
import junit.framework.TestCase.assertFalse
import junit.framework.TestCase.assertTrue
import org.mockito.kotlin.eq
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import org.sprind.wallet.networklogic.common.HttpRateLimitedException
import org.sprind.wallet.networklogic.common.NetworkFailure
import org.sprind.wallet.networklogic.common.model.ApiResult
import org.sprind.wallet.networklogic.trace.TracedIOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.security.PrivateKey
import kotlin.time.Instant

private const val CLIENT_TRACE_ID = "4bf92f3577b34da6a3ce929d0e0e4736"


class WalletRegistrationControllerTest {
    @Mock
    private lateinit var apiClient: WalletApiClient

    @Mock
    private lateinit var logController: LogController

    @Mock
    private lateinit var signingWalletApiClient: SigningWalletApiClient

    @Mock
    private lateinit var telemetry: Telemetry

    @Mock
    private lateinit var mdvmAuthPrvk: PrivateKey

    private lateinit var closeable: AutoCloseable

    private val subject: WalletRegistrationControllerImpl by lazy {
        WalletRegistrationControllerImpl(apiClient, logController, telemetry)
    }

    @Before
    fun before() {
        closeable = MockitoAnnotations.openMocks(this)
        whenever(telemetry.currentTraceId()).thenReturn(CLIENT_TRACE_ID)
    }

    @After
    fun after() {
        closeable.close()
    }

    @Test
    fun `getChallenge - emits Success with challenge on API success`() = runTest {
        val response = ApiResult.Success(WalletChallengeResponse(challenge = "test_challenge"))
        whenever(apiClient.getChallenge()).thenReturn(response)

        // Act & Assert
        subject.getChallenge().test {
            assertEquals(RegistrationChallengePartialState.Success("test_challenge"), awaitItem())
            awaitComplete()
        }
    }

    @Test
    fun `getChallenge - emits Failure on API failure`() = runTest {
        //When
        val response = ApiResult.Failure(WalletErrorResponse(errorCode = "errorCode", traceId = "traceId"))
        whenever(apiClient.getChallenge()).thenReturn(response)
        // Then
        subject.getChallenge().test {
            assertEquals(RegistrationChallengePartialState.Failure("errorCode", "traceId"), awaitItem())
            awaitComplete()
        }
    }

    @Test
    fun `getChallenge - emits Failure on API Call Exception`() = runTest {
        //When
        whenever(apiClient.getChallenge()).thenThrow(mockedExceptionWithNoMessage)

        // Then
        subject.getChallenge().test {
            assertEquals(RegistrationChallengePartialState.Failure("UNKNOWN", null), awaitItem())
            awaitComplete()
            verify(logController).e(any(), eq(mockedExceptionWithNoMessage))
        }
    }

    @Test
    fun `getChallenge - reports the client trace id when the backend cannot be reached`() =
        runTest {
            val unreachable = TracedIOException(
                traceId = CLIENT_TRACE_ID,
                cause = UnknownHostException("no dns"),
            )
            // thenAnswer, because Mockito rejects a checked exception that the suspend function
            // does not declare.
            whenever(apiClient.getChallenge()).thenAnswer { throw unreachable }

            subject.getChallenge().test {
                assertEquals(
                    RegistrationChallengePartialState.Failure("NO_INTERNET", CLIENT_TRACE_ID),
                    awaitItem()
                )
                awaitComplete()
            }
        }

    @Test
    fun `getWalletInstanceId - reports the client trace id when the backend cannot be reached`() =
        runTest {
            val unreachable = TracedIOException(
                traceId = CLIENT_TRACE_ID,
                cause = UnknownHostException("no dns"),
            )
            whenever(apiClient.signingApi(any())).thenAnswer { throw unreachable }

            subject.getWalletInstanceId(
                authChallenge = "test_challenge",
                mdvmToken = "test_token",
                mdvmAuthPrvk = mdvmAuthPrvk,
            ).test {
                assertEquals(
                    WalletInstancePartialState.Failure("NO_INTERNET", CLIENT_TRACE_ID),
                    awaitItem()
                )
                awaitComplete()
            }
        }

    @Test
    fun `getChallenge - reports a timed-out request as a timeout`() = runTest {
        val timedOut = TracedIOException(
            traceId = CLIENT_TRACE_ID,
            cause = SocketTimeoutException("timeout"),
        )
        whenever(apiClient.getChallenge()).thenAnswer { throw timedOut }

        subject.getChallenge().test {
            assertEquals(
                RegistrationChallengePartialState.Failure(
                    errorCode = "NO_INTERNET",
                    traceId = CLIENT_TRACE_ID,
                    networkFailure = NetworkFailure.Timeout,
                ),
                awaitItem()
            )
            awaitComplete()
        }
    }

    @Test
    fun `getWalletInstanceId - reports a rate-limited request with when to retry`() = runTest {
        val retryAt = Instant.parse("2026-10-24T10:05:00Z")
        val rateLimited = TracedIOException(
            traceId = CLIENT_TRACE_ID,
            cause = HttpRateLimitedException(retryAt = retryAt, fromGateway = true),
        )
        whenever(apiClient.signingApi(any())).thenAnswer { throw rateLimited }

        subject.getWalletInstanceId(
            authChallenge = "test_challenge",
            mdvmToken = "test_token",
            mdvmAuthPrvk = mdvmAuthPrvk,
        ).test {
            assertEquals(
                WalletInstancePartialState.Failure(
                    errorCode = "RATE_LIMITED",
                    traceId = CLIENT_TRACE_ID,
                    networkFailure = NetworkFailure.RateLimited(retryAt),
                ),
                awaitItem()
            )
            awaitComplete()
        }
    }

    @Test
    fun `getWalletInstanceId - emits Success with the decrypted revocation code`() = runTest {
        val walletInstanceId = "test_wallet_instance_id"
        stubRegister { request ->
            ApiResult.Success(
                WalletRegisterResponse(
                    walletInstanceId = walletInstanceId,
                    encryptedWalletInstanceRevocationCode = encryptRevocationCode(
                        to = request.walletInstanceEncryptionPublicKey.toEcPublicKey(),
                        PLAIN_REVOCATION_CODE
                    ),
                )
            )
        }

        subject.getWalletInstanceId(AUTH_CHALLENGE, MDVM_TOKEN, mdvmAuthPrvk).test {
            assertEquals(
                WalletInstancePartialState.Success(
                    walletInstanceId = walletInstanceId,
                    walletInstanceRevocationCode = PLAIN_REVOCATION_CODE,
                ), awaitItem()
            )
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `getWalletInstanceId - emits Failure on API Failure`() = runTest {
        // When
        val authChallenge = "test_challenge"
        val mdvmToken = "test_mdvm_token"

        val response = WalletErrorResponse(errorCode = "errorCode", traceId = "traceId")
        val result = ApiResult.Failure(response)

        whenever(apiClient.signingApi(mdvmAuthPrvk)).thenReturn(signingWalletApiClient)
        whenever(signingWalletApiClient.register(any(), eq(authChallenge), eq(mdvmToken))).thenReturn(result)

        // Then
        subject.getWalletInstanceId(authChallenge, mdvmToken, mdvmAuthPrvk).test {
            assertEquals(WalletInstancePartialState.Failure("errorCode", "traceId"), awaitItem())
            cancelAndIgnoreRemainingEvents()

        }
    }

    @Test
    fun `getWalletInstanceId - emits Failure on API Call Exception`() = runTest {
        // When
        val authChallenge = "test_challenge"
        val mdvmToken = "test_mdvm_token"

        whenever(apiClient.signingApi(mdvmAuthPrvk)).thenReturn(signingWalletApiClient)
        whenever(signingWalletApiClient.register(any(), eq(authChallenge), eq(mdvmToken))).thenThrow(mockedExceptionWithNoMessage)

        // Then
        subject.getWalletInstanceId(authChallenge, mdvmToken, mdvmAuthPrvk).test {
            assertEquals(WalletInstancePartialState.Failure("UNKNOWN", null), awaitItem())
            cancelAndIgnoreRemainingEvents()

            verify(logController).e(any(), eq(mockedExceptionWithNoMessage))
        }
    }

    @Test
    fun `getWalletInstanceId - sends an ephemeral P-256 public key as standard Base64 DER`() = runTest {
        var sentRequest: WalletRegisterRequest? = null
        stubRegister { request ->
            sentRequest = request
            ApiResult.Failure(WalletErrorResponse(errorCode = "errorCode", traceId = "traceId"))
        }

        subject.getWalletInstanceId(AUTH_CHALLENGE, MDVM_TOKEN, mdvmAuthPrvk).test {
            awaitItem()
            cancelAndIgnoreRemainingEvents()
        }

        val publicKey = sentRequest!!.walletInstanceEncryptionPublicKey.toEcPublicKey()
        // NIST P-256 field size, from FIPS 186-4 D.1.2.3.
        assertEquals(256, publicKey.params.curve.field.fieldSize)
        assertEquals(
            "ffffffff00000000ffffffffffffffffbce6faada7179e84f3b9cac2fc632551",
            publicKey.params.order.toString(16),
        )
    }

    @Test
    fun `getWalletInstanceId - emits a decryption Failure when the revocation code arrives unencrypted`() = runTest {
        // What an old backend, or an intermediary stripping the encryption, would send.
        stubRegister {
            ApiResult.Success(
                WalletRegisterResponse(
                    walletInstanceId = "test_wallet_instance_id",
                    encryptedWalletInstanceRevocationCode = PLAIN_REVOCATION_CODE,
                )
            )
        }

        subject.getWalletInstanceId(AUTH_CHALLENGE, MDVM_TOKEN, mdvmAuthPrvk).test {
            assertEquals(
                WalletInstancePartialState.Failure(
                    errorCode = "WALLET_REGISTRATION_REVOCATION_CODE_DECRYPTION_ERROR",
                    traceId = CLIENT_TRACE_ID,
                ),
                awaitItem(),
            )
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `getWalletInstanceId - logs a decryption failure without the revocation code`() = runTest {
        stubRegister {
            ApiResult.Success(
                WalletRegisterResponse(
                    walletInstanceId = "test_wallet_instance_id",
                    encryptedWalletInstanceRevocationCode = PLAIN_REVOCATION_CODE,
                )
            )
        }

        subject.getWalletInstanceId(AUTH_CHALLENGE, MDVM_TOKEN, mdvmAuthPrvk).test {
            awaitItem()
            cancelAndIgnoreRemainingEvents()
        }

        val message = argumentCaptor<() -> String>()
        verify(logController).e(any(), message.capture())
        val logged = message.firstValue()
        assertTrue(logged.isNotBlank())
        assertFalse(logged.contains(PLAIN_REVOCATION_CODE))
    }

    /** Makes the faked register call answer based on the request it receives. */
    private suspend fun stubRegister(
        answer: (WalletRegisterRequest) -> WalletApiResult<WalletRegisterResponse>,
    ) {
        whenever(apiClient.signingApi(mdvmAuthPrvk)).thenReturn(signingWalletApiClient)
        whenever(signingWalletApiClient.register(any(), eq(AUTH_CHALLENGE), eq(MDVM_TOKEN)))
            .thenAnswer { answer(it.getArgument(0)) }
    }

    /** Decodes standard Base64 (not base64url) of a DER SubjectPublicKeyInfo, as the WPB does. */
    private fun String.toEcPublicKey(): ECPublicKey =
        KeyFactory.getInstance("EC")
            .generatePublic(X509EncodedKeySpec(Base64.getDecoder().decode(this))) as ECPublicKey

    /** Encrypts as the WPB does (backend PR #1219, `RevocationCodeEncrypter`). */
    private fun encryptRevocationCode(to: ECPublicKey, code: String): String = JWEObject(
        JWEHeader.Builder(JWEAlgorithm.ECDH_ES, EncryptionMethod.A256GCM)
            .type(JOSEObjectType("wpb-wi-revocation-code+jwe"))
            .build(),
        Payload(code),
    ).apply { encrypt(ECDHEncrypter(to)) }.serialize()

    private companion object {
        const val AUTH_CHALLENGE = "test_challenge"
        const val MDVM_TOKEN = "test_mdvm_token"
        // Valid Bech32 (BIP-173) of the 16 bytes 0x00..0x0f with HRP "rev", as the WPB generates it.
        const val PLAIN_REVOCATION_CODE = "rev1qqqsyqcyq5rqwzqfpg9scrgwpue7kguv"
    }
}
