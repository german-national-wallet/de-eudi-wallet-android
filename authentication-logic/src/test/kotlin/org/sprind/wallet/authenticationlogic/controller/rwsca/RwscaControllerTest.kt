/*
 * Copyright (c) 2026 European Commission
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package org.sprind.wallet.authenticationlogic.controller.rwsca

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.nimbusds.jose.EncryptionMethod
import com.nimbusds.jose.JOSEObjectType
import com.nimbusds.jose.JWEAlgorithm
import com.nimbusds.jose.JWEHeader
import com.nimbusds.jose.JWEObject
import com.nimbusds.jose.Payload
import com.nimbusds.jose.crypto.ECDHDecrypter
import com.nimbusds.jose.crypto.ECDHEncrypter
import com.nimbusds.jose.jwk.Curve
import com.nimbusds.jose.jwk.ECKey
import eu.europa.ec.businesslogic.controller.log.LogController
import junit.framework.TestCase.assertEquals
import junit.framework.TestCase.assertFalse
import junit.framework.TestCase.assertNull
import junit.framework.TestCase.assertTrue
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlin.time.Instant
import okio.ByteString.Companion.toByteString
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.mockito.Mock
import org.mockito.MockitoAnnotations
import org.sprind.wallet.analyticslogic.controller.Telemetry
import org.mockito.kotlin.any
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.eq
import org.mockito.kotlin.never
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import org.sprind.wallet.authenticationlogic.controller.mdvm.MdvmKeyManager
import org.sprind.wallet.authenticationlogic.controller.rwsca.RwscaController.StartPinSessionMode.InitialPinSession
import org.sprind.wallet.authenticationlogic.controller.rwsca.RwscaController.StartPinSessionMode.SubsequentPinSession
import org.sprind.wallet.authenticationlogic.model.MdvmRegistration
import org.sprind.wallet.authenticationlogic.model.RwscaCreatedKeys
import org.sprind.wallet.authenticationlogic.model.RwscaError
import org.sprind.wallet.authenticationlogic.model.RwscaPinSession
import org.sprind.wallet.authenticationlogic.model.RwscaRegistration
import org.sprind.wallet.authenticationlogic.model.RwscaSignature
import org.sprind.wallet.authenticationlogic.model.RwscaWrappedKey
import org.sprind.wallet.authenticationlogic.model.toRwscaError
import org.sprind.wallet.authenticationlogic.testing.generateEcKeyPairForTests
import org.sprind.wallet.authenticationlogic.testing.makeFakeCertificate
import org.sprind.wallet.networklogic.common.HttpRateLimitedException
import org.sprind.wallet.networklogic.common.NetworkFailure
import org.sprind.wallet.networklogic.common.RequestSigningException
import org.sprind.wallet.networklogic.common.model.ApiResult
import org.sprind.wallet.networklogic.mdvm.model.error.MdvmErrorType
import org.sprind.wallet.networklogic.rwsca.api.DoubleSigningRwscaApiClient
import org.sprind.wallet.networklogic.rwsca.api.RwscaApiClient
import org.sprind.wallet.networklogic.rwsca.api.SigningRwscaApiClient
import org.sprind.wallet.networklogic.rwsca.model.error.RwscaErrorResponse
import org.sprind.wallet.networklogic.rwsca.model.error.RwscaErrorType
import org.sprind.wallet.networklogic.rwsca.model.request.RwscaInitializePinAndStartPinSessionRequest
import org.sprind.wallet.networklogic.rwsca.model.request.RwscaSignDataRequest
import org.sprind.wallet.networklogic.rwsca.model.request.RwscaStartPinSessionRequest
import org.sprind.wallet.networklogic.rwsca.model.response.RwscaChallengeResponse
import org.sprind.wallet.networklogic.rwsca.model.response.RwscaCreateKeysResponse
import org.sprind.wallet.networklogic.rwsca.model.response.RwscaInitializePinAndStartPinSessionResponse
import org.sprind.wallet.networklogic.rwsca.model.response.RwscaRegisterResponse
import org.sprind.wallet.networklogic.rwsca.model.response.RwscaSignDataResponse
import org.sprind.wallet.networklogic.rwsca.model.response.RwscaStartPinSessionResponse
import org.sprind.wallet.networklogic.rwsca.model.response.RwscaWiMetaDataResponse
import org.sprind.wallet.networklogic.rwsca.model.response.RwscaWiKeySpec
import org.sprind.wallet.networklogic.trace.TracedIOException
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyStoreException
import java.security.interfaces.ECPrivateKey
import java.security.interfaces.ECPublicKey
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import kotlin.test.assertFailsWith

class RwscaControllerTest {

    @Mock private lateinit var rwscaApiClient: RwscaApiClient
    @Mock private lateinit var mdvmKeyManager: MdvmKeyManager
    @Mock private lateinit var signingApiClient: SigningRwscaApiClient
    @Mock private lateinit var doubleSigningApiClient: DoubleSigningRwscaApiClient
    @Mock private lateinit var telemetry: Telemetry
    @Mock private lateinit var logController: LogController

    private lateinit var closeable: AutoCloseable

    private val mdvmKeyPair: KeyPair = generateEcKeyPairForTests()
    private val pinKeyPair: KeyPair = generateEcKeyPairForTests()
    private val pinEncryptionKeyPair: KeyPair = generateEcKeyPairForTests()
    private val pinEncryptionJwk: JsonObject = JsonParser.parseString(
        ECKey.Builder(Curve.P_256, pinEncryptionKeyPair.public as ECPublicKey).keyID("1").build().toJSONString()
    ).asJsonObject
    // The RWSCA's next key after a rotation (WD-5406), under another kid.
    private val rotatedEncryptionKeyPair: KeyPair = generateEcKeyPairForTests()
    private val rotatedEncryptionJwk: JsonObject = JsonParser.parseString(
        ECKey.Builder(Curve.P_256, rotatedEncryptionKeyPair.public as ECPublicKey).keyID("2").build().toJSONString()
    ).asJsonObject
    private val unknownKidResponse = ApiResult.Failure(RwscaErrorResponse(code = "UNKNOWN_ENCRYPTION_KID"))
    private val fakeCertificate = makeFakeCertificate(mdvmKeyPair.public)

    private val rwscaAuthChallenge = "fake rwsca_auth_challenge for test"
    private val rwscaAccountId = "fake rwsca_account_id for test"
    private val pinSessionToken = "fake rwsca_pin_session_token for test"
    private val mdvmToken = "fake mdvm_token for test"
    private val mdvmWiId = "fake mdvm_wi_id for test"
    private val wiMdvmAuthKeysAlias = "wi_mdvm_auth_keys"
    private val fakePpCNonce = "fake pp_c_nonce for test"
    private val fakeEncodedPublicKey = "fake encoded public key"
    private val fakeWrappedPrivateKey = "fake wrapped private key"
    private val fakeWalletTrustEvidence = "fake wallet trust evidence"
    private val fakeKeyBindingDataHash = "fake wi_key_binding_data_hash for test"
    private val fakeKeyBindingSignature = "fake rwscd_key_binding_signature for test"
    private val fakePinSession = RwscaPinSession(rwsca_pin_session_token_jwt = pinSessionToken)
    private val rwscaErrorResponse = RwscaErrorResponse(code = "fake error for test")
    private val failureApiResponse = ApiResult.Failure(rwscaErrorResponse)
    private val failureMappedResponse = ApiResult.Failure(rwscaErrorResponse.toRwscaError())

    private val fakeMdvmRegistration = MdvmRegistration(
        mdvm_wi_id = mdvmWiId,
        mdvm_token = mdvmToken,
        wi_mdvm_auth_keys_alias = wiMdvmAuthKeysAlias,
    )
    private val fakeRwscaRegistration = RwscaRegistration(rwsca_account_id = rwscaAccountId)

    // A new one per PIN entry, like RwscaInteractor's: deriving the keys reads the UserPin, which
    // throws when read a second time.
    private val fakeWithPinKeys: RwscaController.WithPinKeys get() = object : RwscaController.WithPinKeys {
        private var executed = false

        override suspend fun <T> execute(block: suspend (KeyPair) -> T): T {
            check(!executed) { "Already cleared" }
            executed = true
            return block(pinKeyPair)
        }
    }

    private val subject: RwscaControllerImpl by lazy {
        RwscaControllerImpl(rwscaApiClient, mdvmKeyManager, telemetry, logController)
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
    fun `register returns Failure when challenge request fails`() = runTest {
        whenever(rwscaApiClient.challenge()).thenReturn(failureApiResponse)

        val result = subject.register(fakeMdvmRegistration)

        assertEquals(failureMappedResponse, result)
    }

    @Test
    fun `register returns the rate limit as a Failure when the challenge is rate limited`() = runTest {
        val retryAt = Instant.parse("2026-11-27T10:05:00Z")
        whenever(rwscaApiClient.challenge()).thenAnswer {
            throw HttpRateLimitedException(retryAt = retryAt, fromGateway = true)
        }

        val result = subject.register(fakeMdvmRegistration)

        val error = (result as ApiResult.Failure).error
        assertEquals(NetworkFailure.RateLimited(retryAt), error.networkFailure)
    }

    @Test
    fun `register returns Failure with MDVM_KEY_NOT_FOUND when key is missing from KeyStore`() = runTest {
        whenever(rwscaApiClient.challenge()).thenReturn(
            ApiResult.Success(RwscaChallengeResponse(rwscaAuthChallenge))
        )
        whenever(mdvmKeyManager.getExistingAuthKeys(wiMdvmAuthKeysAlias)).thenReturn(null)

        val result = subject.register(fakeMdvmRegistration) as ApiResult.Failure

        assertEquals(MdvmErrorType.MDVM_KEY_NOT_FOUND.code, result.error.code)
    }

    @Test
    fun `register returns a Failure when the KeyStore fails`() = runTest {
        whenever(rwscaApiClient.challenge()).thenReturn(
            ApiResult.Success(RwscaChallengeResponse(rwscaAuthChallenge))
        )
        whenever(mdvmKeyManager.getExistingAuthKeys(wiMdvmAuthKeysAlias)).thenAnswer {
            throw KeyStoreException("keystore unavailable")
        }

        val result = subject.register(fakeMdvmRegistration)

        assertTrue(result is ApiResult.Failure)
    }

    @Test
    fun `register propagates cancellation instead of returning a Failure`() = runTest {
        var result: Any? = null
        lateinit var job: Job
        whenever(rwscaApiClient.challenge()).thenAnswer {
            // What OkHttp throws for a call cancelled with its coroutine.
            job.cancel()
            throw IOException("Canceled")
        }

        job = launch { result = subject.register(fakeMdvmRegistration) }
        job.join()

        assertTrue(job.isCancelled)
        assertNull(result)
    }

    @Test
    fun `register returns Failure when register API call fails`() = runTest {
        setupHappyPathForRegister(registerResponse = failureApiResponse)

        val result = subject.register(fakeMdvmRegistration)

        assertEquals(failureMappedResponse, result)
    }

    @Test
    fun `register returns Success with rwsca_account_id from server`() = runTest {
        setupHappyPathForRegister()

        val result = subject.register(fakeMdvmRegistration)

        assertEquals(ApiResult.Success(fakeRwscaRegistration), result)
    }

    @Test
    fun `register passes rwsca_auth_challenge and mdvm_token to register endpoint`() = runTest {
        setupHappyPathForRegister()

        subject.register(fakeMdvmRegistration)

        val authChallengeCaptor = argumentCaptor<String>()
        val mdvmTokenCaptor = argumentCaptor<String>()
        verify(signingApiClient).register(
            authChallenge = authChallengeCaptor.capture(),
            mdvmToken = mdvmTokenCaptor.capture(),
        )
        // assertEquals(list, list) shows all failures; 2x assertEquals would stop at the first.
        assertEquals(
            listOf(rwscaAuthChallenge, mdvmToken),
            listOf(authChallengeCaptor.firstValue, mdvmTokenCaptor.firstValue),
        )
    }

    @Test
    fun `register uses mdvmKeyPair private key for HTTP message signing`() = runTest {
        setupHappyPathForRegister()

        subject.register(fakeMdvmRegistration)

        verify(rwscaApiClient).signingApi(mdvmKeyPair.private)
    }

    @Test
    fun `createKeys returns Success with rwscd_wi_pubk mapped to encodedPublicKey and rwsca_wi_wrapped_prvk mapped to wrappedPrivateKey`() = runTest {
        setupHappyPathForCreateKeys()

        val result = subject.createKeys(fakeMdvmRegistration, fakeRwscaRegistration, numberOfKeys = 1, ppCNonce = fakePpCNonce)

        assertEquals(
            ApiResult.Success(
                RwscaCreatedKeys(
                    wrappedKeys = listOf(
                        RwscaWrappedKey(
                            encodedPublicKey = fakeEncodedPublicKey,
                            wrappedPrivateKey = fakeWrappedPrivateKey,
                        )
                    ),
                    walletTrustEvidence = fakeWalletTrustEvidence,
                )
            ),
            result,
        )
    }

    @Test
    fun `startPinSession with InitialPinSession returns Failure when challenge request fails`() = runTest {
        setupWiMetaData()
        whenever(rwscaApiClient.challenge()).thenReturn(failureApiResponse)

        val result = subject.startPinSession(
            fakeMdvmRegistration, fakeRwscaRegistration, fakeWithPinKeys, InitialPinSession
        )

        assertEquals(failureMappedResponse, result)
    }

    //region WD-4685: a transport failure is a client-side error, not an exception

    @Test
    fun `startPinSession returns NO_INTERNET with the client trace id when the challenge cannot be sent`() = runTest {
        setupWiMetaData()
        whenever(rwscaApiClient.challenge()).thenAnswer {
            throw TracedIOException(traceId = "client trace id", cause = UnknownHostException("rwsca"))
        }

        val result = subject.startPinSession(
            fakeMdvmRegistration, fakeRwscaRegistration, fakeWithPinKeys, SubsequentPinSession
        )

        val error = (result as ApiResult.Failure).error as RwscaError.FromRwsca
        assertEquals(RwscaErrorType.NO_INTERNET, error.type)
        assertTrue(error.isNoInternet)
        assertNull(error.serverResponse)
        assertEquals("client trace id", error.traceId)
    }

    @Test
    fun `startPinSession returns NO_INTERNET when the PIN session request fails in transit`() = runTest {
        setupHappyPathForSubsequentPinSession()
        whenever(doubleSigningApiClient.startPinSession(any(), any(), any(), any())).thenAnswer {
            throw SocketTimeoutException("timeout")
        }

        val result = subject.startPinSession(
            fakeMdvmRegistration, fakeRwscaRegistration, fakeWithPinKeys, SubsequentPinSession
        )

        assertTrue(((result as ApiResult.Failure).error).isNoInternet)
    }

    @Test
    fun `startPinSession returns UNKNOWN, not NO_INTERNET, when the request cannot be signed`() = runTest {
        setupWiMetaData()
        whenever(rwscaApiClient.challenge()).thenAnswer {
            throw RequestSigningException(IllegalStateException("keystore"))
        }

        val result = subject.startPinSession(
            fakeMdvmRegistration, fakeRwscaRegistration, fakeWithPinKeys, SubsequentPinSession
        )

        val error = (result as ApiResult.Failure).error as RwscaError.FromRwsca
        assertEquals(RwscaErrorType.UNKNOWN, error.type)
        assertFalse(error.isNoInternet)
    }

    @Test
    fun `signData throws when the request fails in transit`() = runTest {
        setupHappyPathForSignData()
        whenever(signingApiClient.signData(any(), any(), any(), any())).thenAnswer {
            throw SocketTimeoutException("timeout")
        }

        assertFailsWith<SocketTimeoutException> { signData() }
    }

    @Test
    fun `signData throws when the metadata refetch for the retry fails in transit`() = runTest {
        setupHappyPathForSignData(unknownKidResponse)
        whenever(rwscaApiClient.wiMetaData()).thenReturn(
            ApiResult.Success(RwscaWiMetaDataResponse(rwsca_wi_enc_pubk = pinEncryptionJwk)),
        ).thenAnswer { throw SocketTimeoutException("timeout") }

        assertFailsWith<SocketTimeoutException> { signData() }
    }

    @Test
    fun `signData throws when the request cannot be signed`() = runTest {
        setupHappyPathForSignData()
        whenever(rwscaApiClient.challenge()).thenAnswer {
            throw RequestSigningException(IllegalStateException("keystore"))
        }

        assertFailsWith<RequestSigningException> { signData() }
    }

    //endregion

    @Test
    fun `startPinSession with InitialPinSession returns Failure with MDVM_KEY_NOT_FOUND when key is missing from KeyStore`() = runTest {
        setupWiMetaData()
        whenever(rwscaApiClient.challenge()).thenReturn(
            ApiResult.Success(RwscaChallengeResponse(rwscaAuthChallenge))
        )
        whenever(mdvmKeyManager.getExistingAuthKeys(wiMdvmAuthKeysAlias)).thenReturn(null)

        val result = subject.startPinSession(
            fakeMdvmRegistration, fakeRwscaRegistration, fakeWithPinKeys, InitialPinSession
        ) as ApiResult.Failure

        assertEquals(MdvmErrorType.MDVM_KEY_NOT_FOUND.code, result.error.code)
    }

    @Test
    fun `startPinSession with InitialPinSession returns Failure when API call fails`() = runTest {
        setupHappyPathForInitialPinSession(answer = { failureApiResponse })

        val result = subject.startPinSession(
            fakeMdvmRegistration, fakeRwscaRegistration, fakeWithPinKeys, InitialPinSession
        )

        assertEquals(failureMappedResponse, result)
    }

    @Test
    fun `startPinSession with InitialPinSession returns Success with the decrypted RwscaPinSession`() = runTest {
        setupHappyPathForInitialPinSession()
        val expected = ApiResult.Success(RwscaPinSession(rwsca_pin_session_token_jwt = pinSessionToken))

        val result = subject.startPinSession(
            fakeMdvmRegistration, fakeRwscaRegistration, fakeWithPinKeys, InitialPinSession
        )

        assertEquals(expected, result)
    }

    @Test
    fun `startPinSession with InitialPinSession sends an ephemeral P-256 public key as standard Base64 DER`() = runTest {
        setupHappyPathForInitialPinSession()

        subject.startPinSession(fakeMdvmRegistration, fakeRwscaRegistration, fakeWithPinKeys, InitialPinSession)

        val captor = argumentCaptor<RwscaInitializePinAndStartPinSessionRequest>()
        verify(doubleSigningApiClient).initializePinAndStartPinSession(
            request = captor.capture(),
            authChallenge = any(),
            mdvmToken = any(),
            rwscaAccountId = any(),
        )
        val publicKey = captor.firstValue.wi_rwsca_enc_pubk.toEcPublicKey()
        // NIST P-256 field size, from FIPS 186-4 D.1.2.3.
        assertEquals(256, publicKey.params.curve.field.fieldSize)
        assertEquals(
            "ffffffff00000000ffffffffffffffffbce6faada7179e84f3b9cac2fc632551",
            publicKey.params.order.toString(16),
        )
    }

    @Test
    fun `startPinSession with InitialPinSession fails when the PIN session token arrives unencrypted`() = runTest {
        // What a backend without WD-5404, or an intermediary stripping the encryption, would send.
        setupHappyPathForInitialPinSession(answer = {
            ApiResult.Success(RwscaInitializePinAndStartPinSessionResponse(pinSessionToken))
        })

        val result = subject.startPinSession(
            fakeMdvmRegistration, fakeRwscaRegistration, fakeWithPinKeys, InitialPinSession
        )

        val error = (result as ApiResult.Failure).error as RwscaError.FromRwsca
        assertEquals(
            listOf(RwscaErrorType.PIN_SESSION_TOKEN_DECRYPTION_FAILED, null, CLIENT_TRACE_ID),
            listOf(error.type, error.serverResponse, error.traceId),
        )
    }

    @Test
    fun `startPinSession logs why the PIN session token did not decrypt, without the token`() = runTest {
        // The RWSCA answers with the token as it is, not encrypted to wi_rwsca_enc_pubk. It is not
        // a five-part compact JWE, so parsing it as one fails with a ParseException.
        setupHappyPathForInitialPinSession(answer = {
            ApiResult.Success(RwscaInitializePinAndStartPinSessionResponse(pinSessionToken))
        })

        subject.startPinSession(fakeMdvmRegistration, fakeRwscaRegistration, fakeWithPinKeys, InitialPinSession)

        val message = argumentCaptor<() -> String>()
        verify(logController).w(any(), message.capture())
        assertTrue(message.firstValue().contains("ParseException"))
        assertFalse(message.firstValue().contains(pinSessionToken))
    }

    @Test
    fun `startPinSession with InitialPinSession fails when the PIN session token JWE has another typ`() = runTest {
        // The encrypted PIN proof's typ, so that one JWE is never accepted in place of another.
        setupHappyPathForInitialPinSession(answer = {
            ApiResult.Success(
                RwscaInitializePinAndStartPinSessionResponse(
                    encryptPinSessionToken(to = it.wi_rwsca_enc_pubk.toEcPublicKey(), type = "rwsca-pin-pubk+jwe")
                )
            )
        })

        val result = subject.startPinSession(
            fakeMdvmRegistration, fakeRwscaRegistration, fakeWithPinKeys, InitialPinSession
        )

        assertEquals(
            RwscaErrorType.PIN_SESSION_TOKEN_DECRYPTION_FAILED.code,
            (result as ApiResult.Failure).error.code,
        )
    }

    @Test
    fun `startPinSession with InitialPinSession sends pin public key encrypted to rwsca_wi_enc_pubk`() = runTest {
        setupHappyPathForInitialPinSession()

        subject.startPinSession(fakeMdvmRegistration, fakeRwscaRegistration, fakeWithPinKeys, InitialPinSession)

        val captor = argumentCaptor<RwscaInitializePinAndStartPinSessionRequest>()
        verify(doubleSigningApiClient).initializePinAndStartPinSession(
            request = captor.capture(),
            authChallenge = any(),
            mdvmToken = any(),
            rwscaAccountId = any(),
        )
        val jwe = JWEObject.parse(captor.firstValue.wi_rwsca_pin_pubk)
        jwe.decrypt(ECDHDecrypter(pinEncryptionKeyPair.private as ECPrivateKey))
        assertEquals(
            listOf("rwsca-pin-pubk+jwe", "1", pinKeyPair.public.encoded.toByteString()),
            listOf(jwe.header.type.type, jwe.header.keyID, jwe.payload.toBytes().toByteString()),
        )
    }

    @Test
    fun `startPinSession with InitialPinSession passes rwsca_auth_challenge mdvm_token and rwsca_account_id to endpoint`() = runTest {
        setupHappyPathForInitialPinSession()

        subject.startPinSession(fakeMdvmRegistration, fakeRwscaRegistration, fakeWithPinKeys, InitialPinSession)

        val authChallengeCaptor = argumentCaptor<String>()
        val mdvmTokenCaptor = argumentCaptor<String>()
        val rwscaAccountIdCaptor = argumentCaptor<String>()
        verify(doubleSigningApiClient).initializePinAndStartPinSession(
            request = any(),
            authChallenge = authChallengeCaptor.capture(),
            mdvmToken = mdvmTokenCaptor.capture(),
            rwscaAccountId = rwscaAccountIdCaptor.capture(),
        )
        // assertEquals(list, list) shows all failures; 3x assertEquals would stop at the first.
        assertEquals(
            listOf(rwscaAuthChallenge, mdvmToken, rwscaAccountId),
            listOf(authChallengeCaptor.firstValue, mdvmTokenCaptor.firstValue, rwscaAccountIdCaptor.firstValue),
        )
    }

    @Test
    fun `startPinSession with InitialPinSession uses mdvmKeyPair and pinKeyPair for double signing`() = runTest {
        setupHappyPathForInitialPinSession()

        subject.startPinSession(fakeMdvmRegistration, fakeRwscaRegistration, fakeWithPinKeys, InitialPinSession)

        verify(rwscaApiClient).doubleSigningApi(
            mdvmAuthPrvk = eq(mdvmKeyPair.private),
            rwscaPinPrvk = eq(pinKeyPair.private),
            encryptPinSignature = any(),
        )
    }

    @Test
    fun `startPinSession with InitialPinSession calls initializePinAndStartPinSession but not startPinSession endpoint`() = runTest {
        setupHappyPathForInitialPinSession()

        subject.startPinSession(fakeMdvmRegistration, fakeRwscaRegistration, fakeWithPinKeys, InitialPinSession)

        verify(doubleSigningApiClient).initializePinAndStartPinSession(any(), any(), any(), any())
        verify(doubleSigningApiClient, never()).startPinSession(any(), any(), any(), any())
    }

    @Test
    fun `startPinSession with SubsequentPinSession calls startPinSession but not initializePinAndStartPinSession endpoint`() = runTest {
        setupHappyPathForSubsequentPinSession()

        subject.startPinSession(fakeMdvmRegistration, fakeRwscaRegistration, fakeWithPinKeys, SubsequentPinSession)

        verify(doubleSigningApiClient).startPinSession(any(), any(), any(), any())
        verify(doubleSigningApiClient, never()).initializePinAndStartPinSession(any(), any(), any(), any())
    }

    @Test
    fun `startPinSession with SubsequentPinSession returns Failure when API call fails`() = runTest {
        setupHappyPathForSubsequentPinSession(answer = { failureApiResponse })

        val result = subject.startPinSession(
            fakeMdvmRegistration, fakeRwscaRegistration, fakeWithPinKeys, SubsequentPinSession
        )

        assertEquals(failureMappedResponse, result)
    }

    @Test
    fun `startPinSession with SubsequentPinSession returns Success with the decrypted RwscaPinSession`() = runTest {
        setupHappyPathForSubsequentPinSession()
        val expected = ApiResult.Success(RwscaPinSession(rwsca_pin_session_token_jwt = pinSessionToken))

        val result = subject.startPinSession(
            fakeMdvmRegistration, fakeRwscaRegistration, fakeWithPinKeys, SubsequentPinSession
        )

        assertEquals(expected, result)
    }

    @Test
    fun `startPinSession with SubsequentPinSession sends an ephemeral P-256 public key as standard Base64 DER`() = runTest {
        setupHappyPathForSubsequentPinSession()

        subject.startPinSession(fakeMdvmRegistration, fakeRwscaRegistration, fakeWithPinKeys, SubsequentPinSession)

        val captor = argumentCaptor<RwscaStartPinSessionRequest>()
        verify(doubleSigningApiClient).startPinSession(
            request = captor.capture(),
            authChallenge = any(),
            mdvmToken = any(),
            rwscaAccountId = any(),
        )
        val publicKey = captor.firstValue.wi_rwsca_enc_pubk.toEcPublicKey()
        // NIST P-256 field size, from FIPS 186-4 D.1.2.3.
        assertEquals(256, publicKey.params.curve.field.fieldSize)
        assertEquals(
            "ffffffff00000000ffffffffffffffffbce6faada7179e84f3b9cac2fc632551",
            publicKey.params.order.toString(16),
        )
    }

    @Test
    fun `startPinSession with SubsequentPinSession sends a fresh ephemeral public key with each request`() = runTest {
        setupHappyPathForSubsequentPinSession()

        subject.startPinSession(fakeMdvmRegistration, fakeRwscaRegistration, fakeWithPinKeys, SubsequentPinSession)
        subject.startPinSession(fakeMdvmRegistration, fakeRwscaRegistration, fakeWithPinKeys, SubsequentPinSession)

        val captor = argumentCaptor<RwscaStartPinSessionRequest>()
        verify(doubleSigningApiClient, times(2)).startPinSession(
            request = captor.capture(),
            authChallenge = any(),
            mdvmToken = any(),
            rwscaAccountId = any(),
        )
        val (first, second) = captor.allValues.map { it.wi_rwsca_enc_pubk }
        assertFalse(first == second)
    }

    @Test
    fun `startPinSession with InitialPinSession sends a fresh ephemeral public key with each request`() = runTest {
        setupHappyPathForInitialPinSession()

        subject.startPinSession(fakeMdvmRegistration, fakeRwscaRegistration, fakeWithPinKeys, InitialPinSession)
        subject.startPinSession(fakeMdvmRegistration, fakeRwscaRegistration, fakeWithPinKeys, InitialPinSession)

        val captor = argumentCaptor<RwscaInitializePinAndStartPinSessionRequest>()
        verify(doubleSigningApiClient, times(2)).initializePinAndStartPinSession(
            request = captor.capture(),
            authChallenge = any(),
            mdvmToken = any(),
            rwscaAccountId = any(),
        )
        val (first, second) = captor.allValues.map { it.wi_rwsca_enc_pubk }
        assertFalse(first == second)
    }

    @Test
    fun `startPinSession with SubsequentPinSession passes rwsca_auth_challenge mdvm_token and rwsca_account_id to endpoint`() = runTest {
        setupHappyPathForSubsequentPinSession()

        subject.startPinSession(fakeMdvmRegistration, fakeRwscaRegistration, fakeWithPinKeys, SubsequentPinSession)

        val authChallengeCaptor = argumentCaptor<String>()
        val mdvmTokenCaptor = argumentCaptor<String>()
        val rwscaAccountIdCaptor = argumentCaptor<String>()
        verify(doubleSigningApiClient).startPinSession(
            request = any(),
            authChallenge = authChallengeCaptor.capture(),
            mdvmToken = mdvmTokenCaptor.capture(),
            rwscaAccountId = rwscaAccountIdCaptor.capture(),
        )
        // assertEquals(list, list) shows all failures; 3x assertEquals would stop at the first.
        assertEquals(
            listOf(rwscaAuthChallenge, mdvmToken, rwscaAccountId),
            listOf(authChallengeCaptor.firstValue, mdvmTokenCaptor.firstValue, rwscaAccountIdCaptor.firstValue),
        )
    }

    @Test
    fun `startPinSession with SubsequentPinSession uses mdvmKeyPair and pinKeyPair for double signing`() = runTest {
        setupHappyPathForSubsequentPinSession()

        subject.startPinSession(fakeMdvmRegistration, fakeRwscaRegistration, fakeWithPinKeys, SubsequentPinSession)

        verify(rwscaApiClient).doubleSigningApi(
            mdvmAuthPrvk = eq(mdvmKeyPair.private),
            rwscaPinPrvk = eq(pinKeyPair.private),
            encryptPinSignature = any(),
        )
    }

    @Test
    fun `startPinSession fetches rwsca_wi_enc_pubk only once`() = runTest {
        setupHappyPathForSubsequentPinSession()

        subject.startPinSession(fakeMdvmRegistration, fakeRwscaRegistration, fakeWithPinKeys, SubsequentPinSession)
        subject.startPinSession(fakeMdvmRegistration, fakeRwscaRegistration, fakeWithPinKeys, SubsequentPinSession)

        verify(rwscaApiClient, times(1)).wiMetaData()
    }

    @Test
    fun `signData returns Success with the key binding signature`() = runTest {
        setupHappyPathForSignData()

        val result = signData()

        assertEquals(ApiResult.Success(RwscaSignature(fakeKeyBindingSignature)), result)
    }

    @Test
    fun `signData sends the wrapped key, the data hash and the challenge`() = runTest {
        setupHappyPathForSignData()

        signData()

        val request = sentSignDataRequest()
        val authChallengeCaptor = argumentCaptor<String>()
        verify(signingApiClient).signData(
            request = any(),
            authChallenge = authChallengeCaptor.capture(),
            mdvmToken = eq(mdvmToken),
            rwscaAccountId = eq(rwscaAccountId),
        )
        assertEquals(
            listOf(fakeWrappedPrivateKey, fakeKeyBindingDataHash, rwscaAuthChallenge),
            listOf(request.rwsca_wi_wrapped_prvk, request.wi_key_binding_data_hash, authChallengeCaptor.firstValue),
        )
    }

    @Test
    fun `signData sends the PIN session token encrypted to rwsca_wi_enc_pubk`() = runTest {
        setupHappyPathForSignData()

        signData()

        val jwe = JWEObject.parse(sentSignDataRequest().rwsca_pin_session_token)
        jwe.decrypt(ECDHDecrypter(pinEncryptionKeyPair.private as ECPrivateKey))
        // What the RWSCA accepts (PinSignatureDecrypter.requireExpectedHeader).
        assertEquals(
            listOf(
                "rwsca-pin-session-token-request+jwe",
                JWEAlgorithm.ECDH_ES,
                EncryptionMethod.A256GCM,
                "1",
                pinSessionToken,
            ),
            listOf(
                jwe.header.type.type,
                jwe.header.algorithm,
                jwe.header.encryptionMethod,
                jwe.header.keyID,
                jwe.payload.toString(),
            ),
        )
    }

    @Test
    fun `signData encrypts the PIN session token with a new ephemeral key each time`() = runTest {
        setupHappyPathForSignData()

        signData()
        signData()

        val (first, second) = (0..1).map {
            JWEObject.parse(sentSignDataRequest(index = it, times = 2).rwsca_pin_session_token).header.ephemeralPublicKey
        }
        assertFalse(first == second)
    }

    @Test
    fun `signData uses the rwsca_wi_enc_pubk cached by startPinSession`() = runTest {
        setupHappyPathForSubsequentPinSession()
        setupHappyPathForSignData()

        subject.startPinSession(fakeMdvmRegistration, fakeRwscaRegistration, fakeWithPinKeys, SubsequentPinSession)
        signData()

        verify(rwscaApiClient, times(1)).wiMetaData()
    }

    //region Unknown kid: fetch the metadata again and retry once (architecture concept §5.2.2 and §5.2.3)

    @Test
    fun `startPinSession retries once with the refetched rwsca_wi_enc_pubk when the kid is unknown`() = runTest {
        var attempts = 0
        setupHappyPathForInitialPinSession(answer = {
            if (attempts++ == 0) unknownKidResponse
            else ApiResult.Success(
                RwscaInitializePinAndStartPinSessionResponse(encryptPinSessionToken(to = it.wi_rwsca_enc_pubk.toEcPublicKey()))
            )
        })
        setupRotatedWiMetaData()

        val result = subject.startPinSession(
            fakeMdvmRegistration, fakeRwscaRegistration, fakeWithPinKeys, InitialPinSession
        )

        assertEquals(ApiResult.Success(fakePinSession), result)
        val captor = argumentCaptor<RwscaInitializePinAndStartPinSessionRequest>()
        verify(doubleSigningApiClient, times(2)).initializePinAndStartPinSession(captor.capture(), any(), any(), any())
        // The retry encrypts to the rotated key.
        assertEquals("2", JWEObject.parse(captor.secondValue.wi_rwsca_pin_pubk).header.keyID)
        // A fresh one-time challenge for the second attempt.
        verify(rwscaApiClient, times(2)).challenge()
        verify(rwscaApiClient, times(2)).wiMetaData()
    }

    @Test
    fun `startPinSession returns UNKNOWN_ENCRYPTION_KID and stops when the retry also has an unknown kid`() = runTest {
        setupHappyPathForSubsequentPinSession(answer = { unknownKidResponse })
        setupRotatedWiMetaData()

        val result = subject.startPinSession(
            fakeMdvmRegistration, fakeRwscaRegistration, fakeWithPinKeys, SubsequentPinSession
        )

        assertEquals(RwscaErrorType.UNKNOWN_ENCRYPTION_KID.code, (result as ApiResult.Failure).error.code)
        verify(doubleSigningApiClient, times(2)).startPinSession(any(), any(), any(), any())
    }

    @Test
    fun `startPinSession does not retry on a wrong PIN`() = runTest {
        // A retry would use up another PIN try.
        setupHappyPathForSubsequentPinSession(answer = {
            ApiResult.Failure(RwscaErrorResponse(code = "PIN_VERIFICATION_FAILED"))
        })

        val result = subject.startPinSession(
            fakeMdvmRegistration, fakeRwscaRegistration, fakeWithPinKeys, SubsequentPinSession
        )

        assertEquals(RwscaErrorType.PIN_VERIFICATION_FAILED.code, (result as ApiResult.Failure).error.code)
        verify(doubleSigningApiClient, times(1)).startPinSession(any(), any(), any(), any())
    }

    @Test
    fun `signData retries once with the refetched rwsca_wi_enc_pubk when the kid is unknown`() = runTest {
        setupHappyPathForSignData(unknownKidResponse, ApiResult.Success(RwscaSignDataResponse(fakeKeyBindingSignature)))
        setupRotatedWiMetaData()

        val result = signData()

        assertEquals(ApiResult.Success(RwscaSignature(fakeKeyBindingSignature)), result)
        val retried = JWEObject.parse(sentSignDataRequest(index = 1, times = 2).rwsca_pin_session_token)
        retried.decrypt(ECDHDecrypter(rotatedEncryptionKeyPair.private as ECPrivateKey))
        assertEquals(listOf("2", pinSessionToken), listOf(retried.header.keyID, retried.payload.toString()))
        // A fresh one-time challenge for the second attempt.
        verify(rwscaApiClient, times(2)).challenge()
        verify(rwscaApiClient, times(2)).wiMetaData()
    }

    @Test
    fun `signData returns UNKNOWN_ENCRYPTION_KID and stops when the retry also has an unknown kid`() = runTest {
        setupHappyPathForSignData(unknownKidResponse, unknownKidResponse)
        setupRotatedWiMetaData()

        val result = signData()

        assertEquals(RwscaErrorType.UNKNOWN_ENCRYPTION_KID.code, (result as ApiResult.Failure).error.code)
        verify(signingApiClient, times(2)).signData(any(), any(), any(), any())
    }

    @Test
    fun `signData does not retry on other failures`() = runTest {
        setupHappyPathForSignData(
            ApiResult.Failure(RwscaErrorResponse(code = "PIN_SESSION_TOKEN_VERIFICATION_FAILURE"))
        )

        val result = signData()

        assertEquals(
            RwscaErrorType.PIN_SESSION_TOKEN_VERIFICATION_FAILURE.code,
            (result as ApiResult.Failure).error.code,
        )
        verify(signingApiClient, times(1)).signData(any(), any(), any(), any())
        verify(rwscaApiClient, times(1)).wiMetaData()
    }

    //endregion

    @Test
    fun `deleteAccount returns Failure when challenge request fails`() = runTest {
        whenever(rwscaApiClient.challenge()).thenReturn(failureApiResponse)

        val result = subject.deleteAccount(fakeMdvmRegistration, fakeRwscaRegistration)

        assertEquals(failureMappedResponse, result)
    }

    @Test
    fun `deleteAccount returns NO_INTERNET when the challenge cannot be sent`() = runTest {
        whenever(rwscaApiClient.challenge()).thenAnswer {
            throw TracedIOException(traceId = "client trace id", cause = UnknownHostException("rwsca"))
        }

        val result = subject.deleteAccount(fakeMdvmRegistration, fakeRwscaRegistration)

        assertTrue((result as ApiResult.Failure).error.isNoInternet)
    }

    @Test
    fun `deleteAccount returns Failure with MDVM_KEY_NOT_FOUND when key is missing from KeyStore`() = runTest {
        whenever(rwscaApiClient.challenge()).thenReturn(
            ApiResult.Success(RwscaChallengeResponse(rwscaAuthChallenge))
        )
        whenever(mdvmKeyManager.getExistingAuthKeys(wiMdvmAuthKeysAlias)).thenReturn(null)

        val result = subject.deleteAccount(fakeMdvmRegistration, fakeRwscaRegistration) as ApiResult.Failure

        assertEquals(MdvmErrorType.MDVM_KEY_NOT_FOUND.code, result.error.code)
    }

    @Test
    fun `deleteAccount returns Failure when deleteAccount API call fails`() = runTest {
        setupHappyPathForDeleteAccount(apiResponse = failureApiResponse)

        val result = subject.deleteAccount(fakeMdvmRegistration, fakeRwscaRegistration)

        assertEquals(failureMappedResponse, result)
    }

    @Test
    fun `deleteAccount returns Success`() = runTest {
        setupHappyPathForDeleteAccount()

        val result = subject.deleteAccount(fakeMdvmRegistration, fakeRwscaRegistration)

        assertEquals(ApiResult.Success(Unit), result)
    }

    @Test
    fun `deleteAccount passes authChallenge mdvmToken and rwscaAccountId to endpoint`() = runTest {
        setupHappyPathForDeleteAccount()

        subject.deleteAccount(fakeMdvmRegistration, fakeRwscaRegistration)

        val authChallengeCaptor = argumentCaptor<String>()
        val mdvmTokenCaptor = argumentCaptor<String>()
        val rwscaAccountIdCaptor = argumentCaptor<String>()
        verify(signingApiClient).deleteAccount(
            authChallenge = authChallengeCaptor.capture(),
            mdvmToken = mdvmTokenCaptor.capture(),
            rwscaAccountId = rwscaAccountIdCaptor.capture(),
        )
        // assertEquals(list, list) shows all failures; 3x assertEquals would stop at the first.
        assertEquals(
            listOf(rwscaAuthChallenge, mdvmToken, rwscaAccountId),
            listOf(authChallengeCaptor.firstValue, mdvmTokenCaptor.firstValue, rwscaAccountIdCaptor.firstValue),
        )
    }

    @Test
    fun `deleteAccount uses mdvmKeyPair private key for HTTP message signing`() = runTest {
        setupHappyPathForDeleteAccount()

        subject.deleteAccount(fakeMdvmRegistration, fakeRwscaRegistration)

        verify(rwscaApiClient).signingApi(mdvmKeyPair.private)
    }

    private suspend fun setupHappyPathForDeleteAccount(
        apiResponse: ApiResult<Unit, RwscaErrorResponse> = ApiResult.Success(Unit)
    ) {
        setupHappyPathForChallengeAndKeys()
        whenever(rwscaApiClient.signingApi(mdvmKeyPair.private)).thenReturn(signingApiClient)
        whenever(signingApiClient.deleteAccount(any(), any(), any())).thenReturn(apiResponse)
    }

    /** The RWSCA answers the attempts in order with [apiResponse] and then [nextResponses]. */
    private suspend fun setupHappyPathForSignData(
        apiResponse: ApiResult<RwscaSignDataResponse, RwscaErrorResponse> =
            ApiResult.Success(RwscaSignDataResponse(fakeKeyBindingSignature)),
        vararg nextResponses: ApiResult<RwscaSignDataResponse, RwscaErrorResponse>,
    ) {
        setupHappyPathForChallengeAndKeys()
        setupWiMetaData()
        whenever(rwscaApiClient.signingApi(mdvmKeyPair.private)).thenReturn(signingApiClient)
        whenever(signingApiClient.signData(any(), any(), any(), any())).thenReturn(apiResponse, *nextResponses)
    }

    /** The metadata serves the current key first and the rotated one on the next fetch. */
    private suspend fun setupRotatedWiMetaData() {
        whenever(rwscaApiClient.wiMetaData()).thenReturn(
            ApiResult.Success(RwscaWiMetaDataResponse(rwsca_wi_enc_pubk = pinEncryptionJwk)),
            ApiResult.Success(RwscaWiMetaDataResponse(rwsca_wi_enc_pubk = rotatedEncryptionJwk)),
        )
    }

    private suspend fun signData() = subject.signData(
        fakeMdvmRegistration, fakeRwscaRegistration, fakePinSession, fakeWrappedPrivateKey, fakeKeyBindingDataHash
    )

    /** The signData request the RWSCA received, the [index]th one when there were several. */
    private suspend fun sentSignDataRequest(index: Int = 0, times: Int = 1): RwscaSignDataRequest {
        val captor = argumentCaptor<RwscaSignDataRequest>()
        verify(signingApiClient, times(times)).signData(
            request = captor.capture(),
            authChallenge = any(),
            mdvmToken = any(),
            rwscaAccountId = any(),
        )
        return captor.allValues[index]
    }

    private suspend fun setupWiMetaData() {
        whenever(rwscaApiClient.wiMetaData()).thenReturn(
            ApiResult.Success(RwscaWiMetaDataResponse(rwsca_wi_enc_pubk = pinEncryptionJwk))
        )
    }

    private suspend fun setupHappyPathForChallengeAndKeys() {
        whenever(rwscaApiClient.challenge()).thenReturn(
            ApiResult.Success(RwscaChallengeResponse(rwscaAuthChallenge))
        )
        whenever(mdvmKeyManager.getExistingAuthKeys(wiMdvmAuthKeysAlias))
            .thenReturn(mdvmKeyPair)
    }

    private suspend fun setupHappyPathForRegister(
        registerResponse: ApiResult<RwscaRegisterResponse, RwscaErrorResponse> = ApiResult.Success(
            RwscaRegisterResponse(rwscaAccountId)
        )
    ) {
        setupHappyPathForChallengeAndKeys()
        whenever(rwscaApiClient.signingApi(mdvmKeyPair.private)).thenReturn(signingApiClient)
        whenever(signingApiClient.register(any(), any())).thenReturn(registerResponse)
    }

    private suspend fun setupHappyPathForCreateKeys(
        apiResponse: ApiResult<RwscaCreateKeysResponse, RwscaErrorResponse> = ApiResult.Success(
            RwscaCreateKeysResponse(
                rwsca_wi_keys = listOf(
                    RwscaWiKeySpec(
                        rwscd_wi_pubk = fakeEncodedPublicKey,
                        rwsca_wi_wrapped_prvk = fakeWrappedPrivateKey,
                    )
                ),
                rwsca_wte = fakeWalletTrustEvidence,
            )
        )
    ) {
        setupHappyPathForChallengeAndKeys()
        whenever(rwscaApiClient.signingApi(mdvmKeyPair.private)).thenReturn(signingApiClient)
        whenever(signingApiClient.createKeys(any(), any(), any(), any())).thenReturn(apiResponse)
    }

    /**
     * By default the faked RWSCA answers like a deployed one (WD-5404): it encrypts the token to
     * the `wi_rwsca_enc_pubk` it receives.
     */
    private suspend fun setupHappyPathForInitialPinSession(
        answer: (RwscaInitializePinAndStartPinSessionRequest) -> ApiResult<RwscaInitializePinAndStartPinSessionResponse, RwscaErrorResponse> = {
            ApiResult.Success(
                RwscaInitializePinAndStartPinSessionResponse(
                    encryptPinSessionToken(to = it.wi_rwsca_enc_pubk.toEcPublicKey())
                )
            )
        }
    ) {
        setupHappyPathForChallengeAndKeys()
        setupWiMetaData()
        whenever(rwscaApiClient.doubleSigningApi(eq(mdvmKeyPair.private), eq(pinKeyPair.private), any()))
            .thenReturn(doubleSigningApiClient)
        whenever(doubleSigningApiClient.initializePinAndStartPinSession(any(), any(), any(), any()))
            .thenAnswer { answer(it.getArgument(0)) }
    }

    /** Like [setupHappyPathForInitialPinSession], for the startPinSession endpoint. */
    private suspend fun setupHappyPathForSubsequentPinSession(
        answer: (RwscaStartPinSessionRequest) -> ApiResult<RwscaStartPinSessionResponse, RwscaErrorResponse> = {
            ApiResult.Success(
                RwscaStartPinSessionResponse(
                    encryptPinSessionToken(to = it.wi_rwsca_enc_pubk.toEcPublicKey())
                )
            )
        }
    ) {
        setupHappyPathForChallengeAndKeys()
        setupWiMetaData()
        whenever(rwscaApiClient.doubleSigningApi(eq(mdvmKeyPair.private), eq(pinKeyPair.private), any()))
            .thenReturn(doubleSigningApiClient)
        whenever(doubleSigningApiClient.startPinSession(any(), any(), any(), any()))
            .thenAnswer { answer(it.getArgument(0)) }
    }

    /** Decodes standard Base64 (not base64url) of a DER SubjectPublicKeyInfo, as the RWSCA does. */
    private fun String.toEcPublicKey(): ECPublicKey =
        KeyFactory.getInstance("EC")
            .generatePublic(X509EncodedKeySpec(Base64.getDecoder().decode(this))) as ECPublicKey

    /** Encrypts as the RWSCA does (backend PR #1221, `PinSessionTokenEncryption.kt`). */
    private fun encryptPinSessionToken(
        to: ECPublicKey,
        type: String = "rwsca-pin-session-token-response+jwe",
    ): String = JWEObject(
        JWEHeader.Builder(JWEAlgorithm.ECDH_ES, EncryptionMethod.A256GCM)
            .type(JOSEObjectType(type))
            .build(),
        Payload(pinSessionToken),
    ).apply { encrypt(ECDHEncrypter(to)) }.serialize()

    private companion object {
        const val CLIENT_TRACE_ID = "client trace id for test"
    }
}
