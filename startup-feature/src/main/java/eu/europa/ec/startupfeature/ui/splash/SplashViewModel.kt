/*
 * Copyright (c) 2023 European Commission
 *
 * Licensed under the EUPL, Version 1.2 or - as soon they will be approved by the European
 * Commission - subsequent versions of the EUPL (the "Licence"); You may not use this work
 * except in compliance with the Licence.
 *
 * You may obtain a copy of the Licence at:
 * https://joinup.ec.europa.eu/software/page/eupl
 *
 * Unless required by applicable law or agreed to in writing, software distributed under
 * the Licence is distributed on an "AS IS" basis, WITHOUT WARRANTIES OR CONDITIONS OF
 * ANY KIND, either express or implied. See the Licence for the specific language
 * governing permissions and limitations under the Licence.
 */

package eu.europa.ec.startupfeature.ui.splash

import androidx.compose.ui.text.style.TextAlign
import androidx.lifecycle.viewModelScope
import eu.europa.ec.businesslogic.controller.log.LogController
import eu.europa.ec.resourceslogic.R
import eu.europa.ec.startupfeature.interactor.registration.WalletInitialRegistrationPartialState
import eu.europa.ec.startupfeature.interactor.registration.WalletRegistrationInteractor
import eu.europa.ec.startupfeature.interactor.splash.SplashInteractor
import eu.europa.ec.uilogic.component.AppIcons
import eu.europa.ec.uilogic.component.dialog.GenericErrorDialogConfig
import eu.europa.ec.uilogic.mvi.MviViewModel
import eu.europa.ec.uilogic.mvi.ViewEvent
import eu.europa.ec.uilogic.mvi.ViewSideEffect
import eu.europa.ec.uilogic.mvi.ViewState
import eu.europa.ec.uilogic.navigation.ModuleRoute
import org.sprind.wallet.uilogic.navigation.NavigationGuard
import org.sprind.wallet.uilogic.navigation.getDirection
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.koin.android.annotation.KoinViewModel
import org.sprind.wallet.commonfeature.ui.error.toErrorDialogConfig
import org.sprind.wallet.commonfeature.ui.error.transientMdvmErrorDialogConfig
import org.sprind.wallet.networklogic.common.NetworkFailure

data class State(
    val logoAnimationDuration: Int = 1500,
    val errorDialog: GenericErrorDialogConfig? = null,
) : ViewState

sealed class Event : ViewEvent {
    data object Initialize : Event()
    data object DismissError : Event()
}

sealed class Effect : ViewSideEffect {

    sealed class Navigation : Effect() {
        data class SwitchModule(val moduleRoute: ModuleRoute) : Navigation()
        data class SwitchScreen(val route: String) : Navigation()

        /** Closes the app: the user acknowledged an error that leaves nothing to do here. */
        data object Finish : Navigation()
    }
}

@KoinViewModel
class SplashViewModel(
    private val interactor: SplashInteractor,
    private val walletRegistrationInteractor: WalletRegistrationInteractor,
    private val logController: LogController,
    private val navigationGuards: List<NavigationGuard>,
) : MviViewModel<Event, State, Effect>() {
    private val logTag = "SplashViewModel"

    override fun setInitialState(): State = State()

    /** The running registration, so that a second tap on Retry does not register the wallet twice. */
    private var registrationJob: Job? = null

    override fun handleEvents(event: Event) {
        when (event) {
            Event.Initialize -> {
                initializeWallet()
            }

            Event.DismissError -> setState {
                copy(
                    errorDialog = null
                )
            }
        }
    }

    /**
     * @param isRetry The logo animation has already played, so a retry registers right away.
     */
    private fun initializeWallet(isRetry: Boolean = false) {
        // registerWallet() is not idempotent: on a fresh install it creates a wallet instance
        if (registrationJob?.isActive == true) return
        registrationJob = viewModelScope.launch {
            if (!isRetry) {
                delay((viewState.value.logoAnimationDuration).toLong())
            }
            walletRegistrationInteractor.registerWallet().collect { result ->
                logController.d(logTag) { "wallet registration result: $result" }
                when (result) {
                    WalletInitialRegistrationPartialState.AlreadyRegistered, WalletInitialRegistrationPartialState.Success -> {
                        enterApplication()
                    }

                    WalletInitialRegistrationPartialState.Revoked -> {
                        logController.d(logTag) { "wallet is revoked; staying on splash" }
                    }

                    is WalletInitialRegistrationPartialState.Failure -> {
                        result.networkFailure?.let { networkFailure ->
                            setState { copy(errorDialog = networkFailureDialog(networkFailure)) }
                            return@collect
                        }

                        transientMdvmErrorDialogConfig(
                            type = result.mdvmErrorType,
                            traceId = result.traceId,
                            onPrimaryButtonClick = ::closeApp,
                        )?.let { dialog ->
                            setState { copy(errorDialog = dialog) }
                            return@collect
                        }

                        val (titleRes, bodyTextRes, primaryButtonTextRes) = when (result.errorCode) {
                            WalletInitialRegistrationPartialState.ErrorCode.WB_SERVICE_UNAVAILABLE -> Triple(
                                R.string.app_onboarding_wb_service_unavailable_title,
                                R.string.app_onboarding_wb_service_unavailable_paragraph,
                                R.string.app_onboarding_wb_service_unavailable_prim_button
                            )

                            WalletInitialRegistrationPartialState.ErrorCode.WB_BAD_REQUEST -> Triple(
                                R.string.app_onboarding_wb_bad_request_title,
                                R.string.app_onboarding_wb_bad_request_paragraph,
                                R.string.app_onboarding_wb_bad_request_prim_button
                            )

                            WalletInitialRegistrationPartialState.ErrorCode.WB_INTERNAL_ERROR -> Triple(
                                R.string.app_onboarding_wb_internal_error_title,
                                R.string.app_onboarding_wb_internal_error_paragraph,
                                R.string.app_onboarding_wb_internal_error_prim_button
                            )

                            WalletInitialRegistrationPartialState.ErrorCode.NO_INTERNET -> Triple(
                                R.string.global_no_internet_error_title,
                                R.string.global_no_internet_error_paragraph,
                                R.string.global_no_internet_error_prim_button
                            )

                            else -> Triple(
                                R.string.global_error_title,
                                R.string.global_error_paragraph,
                                R.string.global_error_prim_button
                            )
                        }

                        // The no-internet design shows neither code nor trace id: the request
                        // never reached the backend, so there is nothing for support to look up.
                        val isOffline = result.errorCode ==
                            WalletInitialRegistrationPartialState.ErrorCode.NO_INTERNET

                        setState {
                            copy(
                                errorDialog = GenericErrorDialogConfig(
                                    titleRes = titleRes,
                                    bodyTextRes = bodyTextRes,
                                    errorCode = result.backendErrorCode.takeUnless { isOffline },
                                    traceId = result.traceId.takeUnless { isOffline },
                                    primaryButtonTextRes = primaryButtonTextRes,
                                    onDismiss = { setEvent(Event.DismissError) },
                                    onPrimaryButtonClick = ::retry,
                                    iconData = if (isOffline) AppIcons.Warning else AppIcons.InfoFilled,
                                    bodyTextAlign = if (isOffline) TextAlign.Center else TextAlign.Start,
                                ),
                            )
                        }

                    }
                }
            }
        }
    }

    /** Dismissing leaves the splash in place, like the other registration errors (and iOS). */
    private fun networkFailureDialog(networkFailure: NetworkFailure): GenericErrorDialogConfig =
        networkFailure.toErrorDialogConfig(
            onRetry = ::retry,
            onDismiss = { setEvent(Event.DismissError) },
        )

    /**
     * "Got it" on the transient MDVM error sheet: the server is down, so retrying right away
     * would fail again (and add load). The next app start registers again (WD-5499).
     */
    private fun closeApp() {
        setEvent(Event.DismissError)
        setEffect { Effect.Navigation.Finish }
    }

    private fun retry() {
        setEvent(Event.DismissError)
        initializeWallet(isRetry = true)
    }

    private fun enterApplication() {
        setEffect {
            Effect.Navigation.SwitchScreen(
                route = navigationGuards.getDirection(
                    destination = ModuleRoute.DashboardModule.route
                )
            )
        }
    }
}