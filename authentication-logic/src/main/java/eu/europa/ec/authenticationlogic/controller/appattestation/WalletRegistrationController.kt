package eu.europa.ec.authenticationlogic.controller.appattestation

import eu.europa.ec.businesslogic.controller.log.LogController
import org.sprind.wallet.analyticslogic.controller.Telemetry
import org.sprind.wallet.businesslogic.extensions.runSuspendCatching
import org.sprind.wallet.networklogic.walletbackend.api.WalletApiClient
import org.sprind.wallet.networklogic.common.NetworkFailure
import org.sprind.wallet.networklogic.common.toNetworkFailure
import org.sprind.wallet.networklogic.trace.traceId
import org.sprind.wallet.networklogic.utils.getErrorCode
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withContext
import org.sprind.wallet.networklogic.common.model.ApiResult
import org.sprind.wallet.networklogic.walletbackend.model.WalletApiResult
import org.sprind.wallet.networklogic.walletbackend.model.response.WalletRegisterResponse
import org.sprind.wallet.networklogic.walletbackend.model.request.WalletRegisterRequest
import org.sprind.wallet.authenticationlogic.jwt.generateEphemeralEncryptionKey
import org.sprind.wallet.authenticationlogic.jwt.decryptJwe
import com.nimbusds.jose.jwk.ECKey
import okio.ByteString.Companion.toByteString
import org.sprind.wallet.networklogic.mdvm.model.error.MdvmErrorType
import java.security.PrivateKey

/** JOSE `typ` of the encrypted `wpb_wi_revocation_code` in the WPB register response. */
private const val REVOCATION_CODE_JWE_TYPE = "wpb-wi-revocation-code+jwe"

private const val REVOCATION_CODE_DECRYPTION_ERROR = "WALLET_REGISTRATION_REVOCATION_CODE_DECRYPTION_ERROR"

sealed class WalletInstancePartialState {
    data class Success(val walletInstanceId: String, val walletInstanceRevocationCode: String) :
        WalletInstancePartialState()
    /** @property networkFailure Set when the request failed in transit (see [toNetworkFailure]). */
    data class Failure(
        val errorCode: String,
        val traceId: String?,
        val networkFailure: NetworkFailure? = null,
    ) : WalletInstancePartialState()
}

sealed class WalletRegistrationPartialState {
    data object Success : WalletRegistrationPartialState()
    /**
     * @property networkFailure Set when the request failed in transit (see [toNetworkFailure]).
     * @property mdvmErrorType Set when the MDVM registration or renewal failed, not the wallet
     *   backend, so that [MdvmErrorType.category] is never read on a wallet backend code.
     */
    data class Failure(
        val errorCode: String,
        val traceId: String?,
        val networkFailure: NetworkFailure? = null,
        val mdvmErrorType: MdvmErrorType? = null,
    ) : WalletRegistrationPartialState()
}

sealed class RegistrationChallengePartialState {
    data class Success(val challenge: String) : RegistrationChallengePartialState()
    /** @property networkFailure Set when the request failed in transit (see [toNetworkFailure]). */
    data class Failure(
        val errorCode: String,
        val traceId: String?,
        val networkFailure: NetworkFailure? = null,
    ) : RegistrationChallengePartialState()
}

/**
 * Controller for interacting with api client for wallet registration
 * */
interface WalletRegistrationController {
    /**
     * Gets the challenge from the server
     * */
    fun getChallenge(): Flow<RegistrationChallengePartialState>

    /**
     * Gets the wallet instance id from the server
     * */
    fun getWalletInstanceId(
        authChallenge: String,
        mdvmToken: String,
        mdvmAuthPrvk: PrivateKey,
    ): Flow<WalletInstancePartialState>
}

class WalletRegistrationControllerImpl(
    private val apiClient: WalletApiClient,
    private val logController: LogController,
    private val telemetry: Telemetry,
    private val cryptoDispatcher: CoroutineDispatcher = Dispatchers.Default,
) : WalletRegistrationController {
    private val logTag = "WalletRegistrationController"
    override fun getChallenge(): Flow<RegistrationChallengePartialState> = flow {
        runSuspendCatching {
            when (val result = apiClient.getChallenge()) {
                is ApiResult.Success -> RegistrationChallengePartialState.Success(result.response.challenge)
                is ApiResult.Failure -> RegistrationChallengePartialState.Failure(
                    errorCode = result.error.errorCode,
                    traceId = result.error.traceId
                )
            }
        }.onSuccess { result ->
            emit(result)
        }.onFailure { exception ->
            logController.e(logTag, exception)
            val errorCode = exception.getErrorCode()
            emit(
                RegistrationChallengePartialState.Failure(
                    errorCode = errorCode,
                    traceId = exception.traceId(),
                    networkFailure = exception.toNetworkFailure(),
                )
            )
        }
    }

    override fun getWalletInstanceId(
        authChallenge: String,
        mdvmToken: String,
        mdvmAuthPrvk: PrivateKey,
    ): Flow<WalletInstancePartialState> = flow {
        runSuspendCatching {
            val signingApiClient = apiClient.signingApi(mdvmAuthPrvk)
            // Ephemeral key for this request only; the WPB encrypts the revocation code to it.
            val encryptionKey = withContext(cryptoDispatcher) { generateEphemeralEncryptionKey() }

            signingApiClient.register(
                request = WalletRegisterRequest(
                    walletInstanceEncryptionPublicKey = encryptionKey.toECPublicKey().encoded
                        .toByteString()
                        .base64(),
                ),
                authChallenge = authChallenge,
                mdvmToken = mdvmToken,
            ).toWalletInstancePartialState(encryptionKey)

        }.onSuccess { result ->
            emit(result)
        }.onFailure { exception ->
            logController.e(logTag, exception)
            val errorCode = exception.getErrorCode()
            emit(
                WalletInstancePartialState.Failure(
                    errorCode = errorCode,
                    traceId = exception.traceId(),
                    networkFailure = exception.toNetworkFailure(),
                )
            )
        }
    }

    /**
     * @param encryptionKey the ephemeral key whose public part was sent in the register request; the
     *   WPB encrypts the revocation code to it.
     */
    private suspend fun WalletApiResult<WalletRegisterResponse>.toWalletInstancePartialState(
        encryptionKey: ECKey,
    ): WalletInstancePartialState = when (this) {
        is ApiResult.Success ->
            withContext(cryptoDispatcher) {
                decryptJwe(
                    compactJwe = response.encryptedWalletInstanceRevocationCode,
                    recipientKey = encryptionKey,
                    expectedType = REVOCATION_CODE_JWE_TYPE,
                )
            }.fold(
                onSuccess = { revocationCode ->
                    WalletInstancePartialState.Success(
                        walletInstanceId = response.walletInstanceId,
                        walletInstanceRevocationCode = revocationCode,
                    )
                },
                // Also covers an unencrypted code: it is never accepted, so that an intermediary
                // cannot strip the encryption.
                onFailure = { cause ->
                    // The class name only: the response value may be the plain code.
                    logController.e(logTag) { "revocation code decryption failed: ${cause::class.simpleName}" }
                    WalletInstancePartialState.Failure(
                        errorCode = REVOCATION_CODE_DECRYPTION_ERROR,
                        // The register request's trace, under which the WPB created the account.
                        traceId = telemetry.currentTraceId(),
                    )
                },
            )

        is ApiResult.Failure ->
            WalletInstancePartialState.Failure(
                errorCode = error.errorCode,
                traceId = error.traceId
            )
    }
}
