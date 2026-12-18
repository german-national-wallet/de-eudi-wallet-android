package eu.europa.ec.authenticationlogic.controller.appattestation

import eu.europa.ec.authenticationlogic.controller.storage.RegistrationData
import eu.europa.ec.authenticationlogic.controller.storage.WalletRegistrationStorageController
import eu.europa.ec.authenticationlogic.jwt.JwtBuilder
import eu.europa.ec.authenticationlogic.model.WalletInstanceAttestationSpec
import eu.europa.ec.authenticationlogic.model.WalletWiaPopSpec
import eu.europa.ec.businesslogic.controller.log.LogController
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import org.sprind.wallet.analyticslogic.controller.Telemetry
import org.sprind.wallet.authenticationlogic.provider.MdvmAuthContext
import org.sprind.wallet.authenticationlogic.provider.MdvmAuthContextProvider
import org.sprind.wallet.authenticationlogic.provider.WalletRevocationConfirmer
import org.sprind.wallet.businesslogic.extensions.runSuspendCatching
import org.sprind.wallet.networklogic.common.NetworkFailure
import org.sprind.wallet.networklogic.common.model.ApiResult
import org.sprind.wallet.networklogic.mdvm.model.error.MdvmErrorType
import java.security.PrivateKey


sealed class WalletAttestationGenerationResult {
    data class Success(val walletInstanceAttestationSpec: WalletInstanceAttestationSpec) :
        WalletAttestationGenerationResult()

    /**
     * @property networkFailure Set when a request failed in transit (see [NetworkFailure]).
     * @property mdvmErrorType Set when the MDVM registration or renewal failed, not the wallet
     *   backend, so that [MdvmErrorType.category] is never read on a wallet backend code.
     */
    data class Failure(
        val errorCode: String,
        val traceId: String?,
        val networkFailure: NetworkFailure? = null,
        val mdvmErrorType: MdvmErrorType? = null,
    ) : WalletAttestationGenerationResult()
}

/**
 * Controller for registering the wallet with the app attestation and generating attestation from server
 * */
interface AppAttestationController {

    /**
     * Registers the wallet by getting challenge from the server, creating instance PoP Jwt,
     * and requesting wallet instance id from the server
     * */
    fun registerWallet(): Flow<WalletRegistrationPartialState>

    /**
     * Requests a wallet instance attestation (WIA) from the wallet backend.
     *
     * @param popKeystoreAlias alias of an existing Android KeyStore key the WIA must be bound
     *        to. When null, a new PoP key pair is generated under
     *        KEYSTORE_ALIAS_WALLET_INSTANCE_ATTESTATION_KEYS, replacing the key stored there.
     * */
    fun generateAttestation(popKeystoreAlias: String? = null): Flow<WalletAttestationGenerationResult>
}

class AppAttestationControllerImpl(
    private val walletRegistrationController: WalletRegistrationController,
    private val jwtBuilder: JwtBuilder,
    private val walletRegistrationStorageController: WalletRegistrationStorageController,
    private val mdvmAuthContextProvider: MdvmAuthContextProvider,
    private val walletAttestationController: WalletAttestationController,
    private val walletRevocationConfirmer: WalletRevocationConfirmer,
    private val logController: LogController,
    private val telemetry: Telemetry,
) : AppAttestationController {
    private val logTag = "AppAttestationController"

    private companion object {
        const val REGISTRATION_STORAGE_ERROR = "WALLET_REGISTRATION_STORAGE_ERROR"
        const val ACCOUNT_REVOKED = "ACCOUNT_REVOKED"
    }

    override fun registerWallet(): Flow<WalletRegistrationPartialState> = flow {
        walletRegistrationController.getChallenge()
            .collect { challengeResult ->
                when (challengeResult) {
                    is RegistrationChallengePartialState.Failure -> {
                        logController.d(logTag) { "registerWallet, challenge error : ${challengeResult.errorCode}" }
                        emit(
                            WalletRegistrationPartialState.Failure(
                                errorCode = challengeResult.errorCode,
                                traceId = challengeResult.traceId,
                                networkFailure = challengeResult.networkFailure,
                            )
                        )
                    }

                    is RegistrationChallengePartialState.Success -> {
                        when (val mdvmAuthContextResult =
                            mdvmAuthContextProvider.getMdvmAuthContext()) {
                            is ApiResult.Failure -> {
                                emit(
                                    WalletRegistrationPartialState.Failure(
                                        errorCode = mdvmAuthContextResult.error.code,
                                        traceId = mdvmAuthContextResult.error.traceId,
                                        networkFailure = mdvmAuthContextResult.error.networkFailure,
                                        mdvmErrorType = mdvmAuthContextResult.error.type,
                                    )
                                )
                            }

                            is ApiResult.Success -> {
                                requestAndSaveWalletInstanceId(
                                    authChallenge = challengeResult.challenge,
                                    mdvmAuthContext = mdvmAuthContextResult.response,
                                ).collect { instanceRequestResult ->
                                    when (instanceRequestResult) {
                                        is WalletInstancePartialState.Success ->
                                            emit(WalletRegistrationPartialState.Success)

                                        is WalletInstancePartialState.Failure ->
                                            emit(
                                                WalletRegistrationPartialState.Failure(
                                                    errorCode = instanceRequestResult.errorCode,
                                                    traceId = instanceRequestResult.traceId,
                                                    networkFailure = instanceRequestResult.networkFailure,
                                                )
                                            )
                                    }
                                }
                            }
                        }
                    }
                }
            }
    }

    private fun requestAndSaveWalletInstanceId(
        authChallenge: String,
        mdvmAuthContext: MdvmAuthContext,
    ): Flow<WalletInstancePartialState> =
        flow {
            walletRegistrationController.getWalletInstanceId(
                authChallenge = authChallenge,
                mdvmToken = mdvmAuthContext.mdvmToken,
                mdvmAuthPrvk = mdvmAuthContext.mdvmAuthPrvk,
            ).collect {
                when (it) {
                    is WalletInstancePartialState.Success -> {
                        val saved = walletRegistrationStorageController.saveWalletRegistration(
                            RegistrationData(
                                walletInstanceId = it.walletInstanceId,
                                walletInstanceRevocationCode = it.walletInstanceRevocationCode,
                            )
                        )
                        saved.onFailure { error ->
                            logController.e(logTag) { "requestAndSaveWalletInstanceId, saving registration failed: ${error::class.simpleName}" }
                            emit(
                                WalletInstancePartialState.Failure(
                                    errorCode = REGISTRATION_STORAGE_ERROR,
                                    traceId = telemetry.currentTraceId(),
                                )
                            )
                            return@collect
                        }
                    }

                    is WalletInstancePartialState.Failure -> logController.d(logTag) { "requestAndSaveWalletInstanceId, walletRegistrationController.getWalletInstanceId returns error" }
                }
                emit(it)
            }
        }

    override fun generateAttestation(popKeystoreAlias: String?): Flow<WalletAttestationGenerationResult> =
        flow {
            val registrationData = walletRegistrationStorageController.getWalletRegistration()
                .getOrElse { error ->
                    logController.e(logTag) { "generateAttestation, registration data cannot be read: ${error::class.simpleName}" }
                    null
                }
            if (registrationData == null) {
                logController.e(logTag) { "generateAttestation , registration data from storage is null" }
                emit(
                    WalletAttestationGenerationResult.Failure(
                        errorCode = "WB_ACCOUNT_UNKNOWN",
                        traceId = telemetry.currentTraceId()
                    )
                )
                return@flow
            }

            walletRegistrationController.getChallenge()
                .collect { result ->
                    when (result) {
                        is RegistrationChallengePartialState.Failure -> {
                            logController.e(logTag) { "generateAttestation , challenge error from server ${result.errorCode}" }
                            emit(
                                WalletAttestationGenerationResult.Failure(
                                    errorCode = result.errorCode,
                                    traceId = result.traceId,
                                    networkFailure = result.networkFailure,
                                )
                            )
                        }

                        is RegistrationChallengePartialState.Success -> {
                            val mdvmAuthContext = when (val mdvmAuthContextResult =
                                mdvmAuthContextProvider.getMdvmAuthContext()) {
                                is ApiResult.Failure -> {
                                    emit(
                                        WalletAttestationGenerationResult.Failure(
                                            errorCode = mdvmAuthContextResult.error.code,
                                            traceId = mdvmAuthContextResult.error.traceId,
                                            networkFailure = mdvmAuthContextResult.error.networkFailure,
                                            mdvmErrorType = mdvmAuthContextResult.error.type,
                                        )
                                    )
                                    return@collect
                                }

                                is ApiResult.Success -> mdvmAuthContextResult.response
                            }

                            val attestation = prepareAttestation(
                                challenge = result.challenge,
                                walletInstanceId = registrationData.walletInstanceId,
                                mdvmAuthContext = mdvmAuthContext,
                                popKeystoreAlias = popKeystoreAlias,
                            )

                            generateWalletInstanceAttestation(attestation).collect(::emit)
                        }
                    }
                }
        }

    private fun prepareAttestation(
        challenge: String,
        walletInstanceId: String,
        mdvmAuthContext: MdvmAuthContext,
        popKeystoreAlias: String?,
    ): Attestation {
        val walletWiaPopSpec = jwtBuilder.createOAuthClientAttestationJwt(
            nonce = challenge,
            existingKeystoreAlias = popKeystoreAlias,
        )

        return Attestation(
            walletInstanceId = walletInstanceId,
            authChallenge = challenge,
            mdvmToken = mdvmAuthContext.mdvmToken,
            mdvmAuthPrvk = mdvmAuthContext.mdvmAuthPrvk,
            walletWiaPopSpec = walletWiaPopSpec,
        )
    }

    private fun generateWalletInstanceAttestation(
        attestation: Attestation,
    ): Flow<WalletAttestationGenerationResult> = flow {
        walletAttestationController.generateAttestation(
            walletInstanceId = attestation.walletInstanceId,
            authChallenge = attestation.authChallenge,
            mdvmToken = attestation.mdvmToken,
            mdvmAuthPrvk = attestation.mdvmAuthPrvk,
            walletWiaPopSpec = attestation.walletWiaPopSpec,
        ).collect {
            when (it) {
                is WalletAttestationGenerationFromServerResult.Failure -> {
                    logController.e(logTag) { "generateWalletInstanceAttestation , attestation error ${it.errorCode}" }
                    if (it.errorCode == ACCOUNT_REVOKED) confirmRevocation()
                    emit(
                        WalletAttestationGenerationResult.Failure(
                            errorCode = it.errorCode,
                            traceId = it.traceId,
                            networkFailure = it.networkFailure,
                        )
                    )
                }

                is WalletAttestationGenerationFromServerResult.Success -> {
                    logController.d(logTag) { "generateWalletInstanceAttestation , attestation ${it.walletInstanceAttestationSpec}" }
                    emit(WalletAttestationGenerationResult.Success(it.walletInstanceAttestationSpec))
                }
            }
        }
    }

    /**
     * The WPB refused the WIA with `ACCOUNT_REVOKED`. Backends learn about a revocation
     * independently, so ask the MDVM to confirm: only its own `ACCOUNT_REVOKED` locks the wallet.
     * Matched on the WIA server response only; MDVM refusals have already locked the wallet in the
     * MDVM decorator. The caller still gets the original failure.
     */
    private suspend fun confirmRevocation() {
        runSuspendCatching { walletRevocationConfirmer.confirmRevocation() }
            .onFailure { logController.e(logTag, it) }
    }
}

private data class Attestation(
    /** Serialized name in comms with wallet backend: wb_wi_id */
    val walletInstanceId: String,
    val authChallenge: String,
    val mdvmToken: String,
    val mdvmAuthPrvk: PrivateKey,
    /** spec (JWT + signing key) for element of wi_wia_pop_list */
    val walletWiaPopSpec: WalletWiaPopSpec,
)
