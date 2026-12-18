package eu.europa.ec.startupfeature.interactor.registration

import eu.europa.ec.authenticationlogic.controller.appattestation.AppAttestationController
import eu.europa.ec.authenticationlogic.controller.appattestation.WalletRegistrationPartialState
import eu.europa.ec.authenticationlogic.controller.storage.WalletRegistrationStorageController
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.transform
import org.sprind.wallet.analyticslogic.controller.Telemetry
import org.sprind.wallet.authenticationlogic.controller.storage.MdvmRegistrationStorageController
import org.sprind.wallet.authenticationlogic.model.MdvmRegistration
import org.sprind.wallet.authenticationlogic.model.MdvmResult
import org.sprind.wallet.businesslogic.controller.revocation.WalletRevocationStore
import org.sprind.wallet.commonfeature.interactor.MdvmInteractor
import org.sprind.wallet.networklogic.common.NetworkFailure
import org.sprind.wallet.networklogic.common.model.ApiResult
import org.sprind.wallet.networklogic.mdvm.model.error.MdvmErrorType

sealed class WalletInitialRegistrationPartialState {
    data object AlreadyRegistered : WalletInitialRegistrationPartialState()

    /**
     * The wallet is self-locked after a confirmed revocation: registration must not run.
     * The wallet-revoked blocking overlay is the user-facing surface; the splash stays put.
     */
    data object Revoked : WalletInitialRegistrationPartialState()
    data object Success : WalletInitialRegistrationPartialState()
    /**
     * @property errorCode The recognised code, used to pick the message shown to the user.
     * @property backendErrorCode The code exactly as the backend reported it, so that a code this
     * app does not recognise is still shown to the user instead of being flattened to
     * [ErrorCode.UNKNOWN].
     * @property networkFailure Set when a request timed out or was rate limited; it has its own
     * dialog, which takes precedence over the one for [errorCode].
     * @property mdvmErrorType Set when the MDVM registration failed, not the wallet backend, so
     *   that [MdvmErrorType.category] is never read on a wallet backend code.
     */
    data class Failure(
        val errorCode: ErrorCode,
        val traceId: String?,
        val backendErrorCode: String = errorCode.name,
        val networkFailure: NetworkFailure? = null,
        val mdvmErrorType: MdvmErrorType? = null,
    ) : WalletInitialRegistrationPartialState()

    enum class ErrorCode {
        WB_SERVICE_UNAVAILABLE,
        WB_BAD_REQUEST,
        WB_INTERNAL_ERROR,
        NO_INTERNET,
        UNKNOWN
    }
}

interface WalletRegistrationInteractor {
    /**
     * Registers wallet on server
     */
    suspend fun registerWallet(): Flow<WalletInitialRegistrationPartialState>
}

class WalletRegistrationInteractorImpl(
    private val appAttestationController: AppAttestationController,
    private val walletRegistrationStorageController: WalletRegistrationStorageController,
    private val mdvmInteractor: MdvmInteractor,
    private val mdvmRegistrationStorageController: MdvmRegistrationStorageController,
    private val walletRevocationStore: WalletRevocationStore,
    private val telemetry: Telemetry,
) : WalletRegistrationInteractor {
    override suspend fun registerWallet(): Flow<WalletInitialRegistrationPartialState> = flow {
        if (walletRevocationStore.isRevoked()) {
            emit(WalletInitialRegistrationPartialState.Revoked)
            return@flow
        }

        val storedRegistration = walletRegistrationStorageController.getWalletRegistration()
            .getOrElse {
                emit(
                    WalletInitialRegistrationPartialState.Failure(
                        errorCode = WalletInitialRegistrationPartialState.ErrorCode.UNKNOWN,
                        traceId = telemetry.currentTraceId(),
                    )
                )
                return@flow
            }
        if (storedRegistration != null) {
            emit(WalletInitialRegistrationPartialState.AlreadyRegistered)
            return@flow
        }

        when (val mdvmResult = mdvmRegistrationRecoveringUnknownAccount()) {
            is ApiResult.Failure -> {
                emit(
                    WalletInitialRegistrationPartialState.Failure(
                        errorCode = if (mdvmResult.error.type == MdvmErrorType.NO_INTERNET) {
                            WalletInitialRegistrationPartialState.ErrorCode.NO_INTERNET
                        } else {
                            WalletInitialRegistrationPartialState.ErrorCode.UNKNOWN
                        },
                        traceId = mdvmResult.error.traceId,
                        backendErrorCode = mdvmResult.error.code,
                        networkFailure = mdvmResult.error.networkFailure,
                        mdvmErrorType = mdvmResult.error.type,
                    )
                )
                return@flow
            }

            is ApiResult.Success -> Unit
        }

        registerWalletRecoveringLostAccount().collect { registrationResult ->
            when (registrationResult) {
                is WalletRegistrationPartialState.Success -> {
                    emit(WalletInitialRegistrationPartialState.Success)
                }

                is WalletRegistrationPartialState.Failure -> emit(
                    WalletInitialRegistrationPartialState.Failure(
                        errorCode = runCatching {
                            WalletInitialRegistrationPartialState.ErrorCode.valueOf(
                                registrationResult.errorCode
                            )
                        }.getOrDefault(WalletInitialRegistrationPartialState.ErrorCode.UNKNOWN),
                        traceId = registrationResult.traceId,
                        backendErrorCode = registrationResult.errorCode,
                        networkFailure = registrationResult.networkFailure,
                        mdvmErrorType = registrationResult.mdvmErrorType,
                    )
                )
            }
        }
    }

    // Without a WPB account nothing is bound to the MDVM registration yet, so one the MDVM no longer knows is registered again
    private suspend fun mdvmRegistrationRecoveringUnknownAccount(): MdvmResult<MdvmRegistration> {
        val result = mdvmInteractor.mdvmRegistration()
        if (result is ApiResult.Failure && result.error.type == MdvmErrorType.ACCOUNT_NOT_FOUND) {
            mdvmRegistrationStorageController.clearMdvmRegistration()
            return mdvmInteractor.mdvmRegistration()
        }
        return result
    }

    // WPB registers once per MDVM account, so a WPB account whose ID got lost needs a new MDVM registration
    private fun registerWalletRecoveringLostAccount(): Flow<WalletRegistrationPartialState> =
        appAttestationController.registerWallet().transform { result ->
            if (result is WalletRegistrationPartialState.Failure && result.errorCode == KEY_ALREADY_REGISTERED) {
                mdvmRegistrationStorageController.clearMdvmRegistration()
                emitAll(appAttestationController.registerWallet())
            } else {
                emit(result)
            }
        }

    private companion object {
        const val KEY_ALREADY_REGISTERED = "KEY_ALREADY_REGISTERED"
    }
}
