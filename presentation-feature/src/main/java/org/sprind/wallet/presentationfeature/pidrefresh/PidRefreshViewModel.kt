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

package org.sprind.wallet.presentationfeature.pidrefresh

import androidx.lifecycle.viewModelScope
import eu.europa.ec.authenticationlogic.controller.storage.WalletPinUnBlockTimeStorageController
import eu.europa.ec.commonfeature.interactor.RwscaPinHandler
import eu.europa.ec.commonfeature.interactor.StartPinSessionResult
import eu.europa.ec.resourceslogic.R
import eu.europa.ec.resourceslogic.provider.ResourceProvider
import eu.europa.ec.uilogic.component.dialog.GenericErrorDialogConfig
import eu.europa.ec.uilogic.mvi.MviViewModel
import eu.europa.ec.uilogic.mvi.ViewEvent
import eu.europa.ec.uilogic.mvi.ViewSideEffect
import eu.europa.ec.uilogic.mvi.ViewState
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.koin.android.annotation.KoinViewModel
import org.sprind.wallet.authenticationlogic.model.RwscaError
import org.sprind.wallet.networklogic.connectivity.ConnectivityChecker
import org.sprind.wallet.networklogic.rwsca.model.error.RwscaErrorType
import org.sprind.wallet.presentationfeature.error.BlockingErrorReason
import org.sprind.wallet.presentationfeature.error.presentationErrorRoute
import org.sprind.wallet.presentationfeature.wrongPinMessage
import org.sprind.wallet.uilogic.component.CodeEntryBuffer
import org.sprind.wallet.uilogic.component.CodeEntryState
import org.sprind.wallet.uilogic.component.CodeLength
import org.sprind.wallet.uilogic.component.cleared
import org.sprind.wallet.uilogic.component.dialog.offlineErrorDialogConfig
import kotlin.time.Clock
import kotlin.time.Instant

data class State(
    val pinState: CodeEntryState = CodeEntryState(CodeEntryBuffer(CodeLength.WALLET_PIN)),
    val isLoading: Boolean = false,
    val errorDialog: GenericErrorDialogConfig? = null,
) : ViewState

sealed class Event : ViewEvent {
    data object PinChanged : Event()
    data object Confirm : Event()
    data object Back : Event()
}

sealed class Effect : ViewSideEffect {
    data object HideKeyboard : Effect()
    data object OpenInternetSettings : Effect()

    sealed class Navigation : Effect() {
        data object Pop : Navigation()

        /** The PID was re-issued under new document ids, so the overview is opened afresh. */
        data object ToDashboardRefreshed : Navigation()

        /** Leaves for a screen of the presentation flow, e.g. to add the PID with the eID card. */
        data class Replace(val route: String) : Navigation()
    }
}

/** Lets the user re-issue an expired or used-up PID with the refresh token. */
@KoinViewModel
class PidRefreshViewModel(
    private val pidRefreshInteractor: PidRefreshInteractor,
    private val rwscaPinHandler: RwscaPinHandler,
    private val connectivityChecker: ConnectivityChecker,
    private val resourceProvider: ResourceProvider,
    private val walletPinUnBlockTimeStorageController: WalletPinUnBlockTimeStorageController,
) : MviViewModel<Event, State, Effect>() {

    private var refreshJob: Job? = null

    override fun setInitialState(): State = State()

    override fun handleEvents(event: Event) {
        when (event) {
            Event.PinChanged -> {
                val entered = viewState.value.pinState.buffer
                setState {
                    copy(
                        pinState = pinState.copy(
                            isValid = entered.isComplete,
                            supportingText = if (entered.length == 0) pinState.supportingText else null,
                        )
                    )
                }
            }

            Event.Confirm -> confirm()
            Event.Back -> if (!viewState.value.isLoading) setEffect { Effect.Navigation.Pop }
        }
    }

    private fun confirm() {
        if (refreshJob?.isActive == true || !viewState.value.pinState.buffer.isComplete) return
        setEffect { Effect.HideKeyboard }
        if (!connectivityChecker.isOnline()) {
            showOffline()
            return
        }
        val blockedUntil = walletPinUnBlockTimeStorageController.retrievePinTime()
        if (isInFuture(blockedUntil)) {
            setState { copy(pinState = pinState.cleared()) }
            showPinBlocked(blockedUntil)
            return
        }
        val pin = viewState.value.pinState.buffer.consumeAsPin()
        setState { copy(isLoading = true, pinState = pinState.cleared()) }
        refreshJob = viewModelScope.launch {
            val session = rwscaPinHandler.startPinSession(pin)
            if (session is StartPinSessionResult.Failure) {
                rwscaPinHandler.clearPinSession()
                handlePinSessionFailure(session.error)
                return@launch
            }
            val outcome = try {
                pidRefreshInteractor.refreshPid()
            } finally {
                rwscaPinHandler.clearPinSession()
            }
            when (outcome) {
                PidRefreshOutcome.REFRESHED -> {
                    setState { copy(isLoading = false) }
                    setEffect { Effect.Navigation.ToDashboardRefreshed }
                }

                PidRefreshOutcome.REJECTED -> {
                    setState { copy(isLoading = false) }
                    setEffect {
                        Effect.Navigation.Replace(
                            presentationErrorRoute(reason = BlockingErrorReason.MISSING_PID, traceId = null)
                        )
                    }
                }

                PidRefreshOutcome.FAILED -> showGenericError(code = null, traceId = null)
            }
        }
    }

    private fun handlePinSessionFailure(error: RwscaError) {
        when {
            error.isNoInternet -> showOffline()

            error is RwscaError.FromRwsca && error.type == RwscaErrorType.PIN_VERIFICATION_FAILED ->
                setState {
                    copy(
                        isLoading = false,
                        pinState = pinState.cleared(
                            supportingText = resourceProvider.wrongPinMessage(error.serverResponse?.tryCounter),
                        ),
                    )
                }

            error is RwscaError.FromRwsca && error.type == RwscaErrorType.ACCOUNT_LOCKED -> {
                setState { copy(isLoading = false) }
                setEffect {
                    Effect.Navigation.Replace(
                        presentationErrorRoute(reason = BlockingErrorReason.PID_LOCKED, traceId = error.traceId)
                    )
                }
            }

            error is RwscaError.FromRwsca && error.type == RwscaErrorType.PIN_RETRY_BLOCKED ->
                error.serverResponse?.tryAllowedAfter?.takeIf(::isInFuture)
                    ?.let(::showPinBlocked)
                    ?: showPinBlockedWithoutTime()

            else -> showGenericError(code = error.code, traceId = error.traceId)
        }
    }

    private fun showGenericError(code: String?, traceId: String?) = setState {
        copy(
            isLoading = false,
            errorDialog = GenericErrorDialogConfig(
                titleRes = R.string.global_error_title,
                bodyTextRes = R.string.global_error_paragraph,
                errorCode = code,
                traceId = traceId,
                primaryButtonTextRes = R.string.global_error_prim_button,
                onDismiss = ::dismissDialog,
                onPrimaryButtonClick = ::dismissDialog,
            ),
        )
    }

    /** The PIN was entered wrongly too often; it can be tried again after [untilIso8601]. */
    private fun showPinBlocked(untilIso8601: String) = setState {
        copy(
            isLoading = false,
            errorDialog = GenericErrorDialogConfig(
                titleRes = R.string.pid_presentation_retry_counter_counter_title,
                bodyTextRes = R.string.pid_refresh_pin_blocked_paragraph,
                bodyTextArgs = listOf(remainingTime(untilIso8601)),
                primaryButtonTextRes = R.string.global_error_prim_button,
                onDismiss = ::dismissDialog,
                onPrimaryButtonClick = ::dismissDialog,
            ),
        )
    }

    private fun showPinBlockedWithoutTime() = setState {
        copy(
            isLoading = false,
            errorDialog = GenericErrorDialogConfig(
                titleRes = R.string.pid_presentation_retry_counter_counter_title,
                bodyTextRes = R.string.pid_refresh_pin_blocked_later_paragraph,
                primaryButtonTextRes = R.string.global_error_prim_button,
                onDismiss = ::dismissDialog,
                onPrimaryButtonClick = ::dismissDialog,
            ),
        )
    }

    private fun isInFuture(iso8601: String): Boolean =
        runCatching { Instant.parse(iso8601) > Clock.System.now() }.getOrDefault(false)

    private fun remainingTime(untilIso8601: String): String {
        val seconds = runCatching { (Instant.parse(untilIso8601) - Clock.System.now()).inWholeSeconds }
            .getOrDefault(0L)
            .coerceAtLeast(0L)
        return "%d:%02d".format(seconds / 60, seconds % 60)
    }

    private fun showOffline() {
        setState {
            copy(
                isLoading = false,
                errorDialog = offlineErrorDialogConfig(
                    onRetry = ::dismissDialog,
                    onOpenSettings = { setEffect { Effect.OpenInternetSettings } },
                    onClose = ::dismissDialog,
                ),
            )
        }
    }

    private fun dismissDialog() = setState { copy(errorDialog = null) }

    override fun onCleared() {
        super.onCleared()
        rwscaPinHandler.clearPinSession()
        viewState.value.pinState.buffer.wipe()
    }
}
