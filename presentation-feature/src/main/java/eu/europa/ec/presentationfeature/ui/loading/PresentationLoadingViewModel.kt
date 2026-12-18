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

package eu.europa.ec.presentationfeature.ui.loading

import android.content.Context
import androidx.lifecycle.viewModelScope
import eu.europa.ec.authenticationlogic.controller.authentication.DeviceAuthenticationResult
import eu.europa.ec.businesslogic.controller.log.LogController
import eu.europa.ec.commonfeature.ui.loading.Effect
import eu.europa.ec.commonfeature.ui.loading.Event
import eu.europa.ec.commonfeature.ui.loading.LoadingViewModel
import eu.europa.ec.corelogic.di.closePresentationScope
import eu.europa.ec.corelogic.di.currentPresentationScope
import eu.europa.ec.corelogic.model.AuthenticationData
import eu.europa.ec.presentationfeature.interactor.PresentationLoadingInteractor
import eu.europa.ec.presentationfeature.interactor.PresentationLoadingObserveResponsePartialState
import eu.europa.ec.presentationfeature.interactor.PresentationLoadingReissuePartialState
import eu.europa.ec.presentationfeature.interactor.PresentationLoadingSendRequestedDocumentPartialState
import eu.europa.ec.presentationfeature.interactor.REISSUE_TIMEOUT
import eu.europa.ec.resourceslogic.R
import eu.europa.ec.resourceslogic.provider.ResourceProvider
import eu.europa.ec.uilogic.component.content.ContentErrorConfig
import eu.europa.ec.uilogic.component.content.ContentHeaderConfig
import org.sprind.wallet.analyticslogic.controller.Telemetry
import org.sprind.wallet.analyticslogic.controller.TelemetryConstants
import org.sprind.wallet.corelogic.presentationerror.PresentationError
import org.sprind.wallet.presentationfeature.error.PresentationErrorUiConfig
import org.sprind.wallet.presentationfeature.error.presentationErrorRoute
import eu.europa.ec.uilogic.config.NavigationType
import eu.europa.ec.uilogic.config.NavigationType.PushRoute
import eu.europa.ec.uilogic.navigation.DashboardScreens
import eu.europa.ec.uilogic.navigation.IssuanceScreens
import eu.europa.ec.uilogic.navigation.ModuleRoute
import eu.europa.ec.uilogic.navigation.PresentationScreens
import eu.europa.ec.uilogic.navigation.Screen
import eu.europa.ec.corelogic.controller.IssueDocumentsPartialState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.koin.android.annotation.KoinViewModel
import java.net.URI
import kotlin.time.Duration
import kotlin.time.DurationUnit
import kotlin.time.toDuration

@KoinViewModel
class PresentationLoadingViewModel(
    private val resourceProvider: ResourceProvider,
    private val interactor: PresentationLoadingInteractor,
    private val logController: LogController,
    private val telemetry: Telemetry,
) : LoadingViewModel() {
    private var handledTerminalState = false

    private val presentationScope = currentPresentationScope()

    private val logTag = "PresentationLoadingViewModel"

    fun resumeOpenId4VciWithAuthorization(uri: String) {
        interactor.resumeOpenId4VciWithAuthorization(uri)
        viewModelScope.launch {
            try {
                withTimeout(RESUME_ISSUANCE_TIMEOUT_MS) {
                    interactor.issuanceState.first { response ->
                        when (response) {
                            is IssueDocumentsPartialState.Failure -> {
                                setState {
                                    copy(
                                        error = ContentErrorConfig(
                                            errorSubTitle = response.errorMessage,
                                            onCancel = {
                                                setEvent(Event.DismissError)
                                                doNavigation(
                                                    NavigationType.PopTo(
                                                        getPreviousScreen()
                                                    )
                                                )
                                            }
                                        )
                                    )
                                }
                                true
                            }

                            is IssueDocumentsPartialState.Success,
                            is IssueDocumentsPartialState.DeferredSuccess,
                            is IssueDocumentsPartialState.PartialSuccess -> {
                                true
                            }

                            else -> { false }
                        }
                    }
                }
            } catch (e: TimeoutCancellationException) {
                setState {
                    copy(
                        error = ContentErrorConfig(
                            errorSubTitle = resourceProvider.getString(R.string.issuance_interrupted_error),
                            onCancel = {
                                setEvent(Event.DismissError)
                                doNavigation(
                                    NavigationType.PopTo(
                                        getPreviousScreen()
                                    )
                                )
                            }
                        )
                    )
                }
            }
        }
    }

    override fun getHeaderConfig(): ContentHeaderConfig {
        return ContentHeaderConfig(
            description = resourceProvider.getString(R.string.loading_header_description),
        )
    }

    override fun getPreviousScreen(): Screen {
        return PresentationScreens.PresentationRequest
    }

    override fun getCallerScreen(): Screen {
        return PresentationScreens.PresentationLoading
    }

    override fun getCancellableTimeout(): Duration = 5.toDuration(DurationUnit.SECONDS)

    override fun doWork(context: Context) {
        viewModelScope.launch {
            interactor.observeResponse().collect {
                when (it) {
                    is PresentationLoadingObserveResponsePartialState.Failure -> {
                        finalizeAfterPresentationEvent(
                            context = context,
                            notifyOnAuthenticationFailure = viewState.value.notifyOnAuthenticationFailure,
                            failure = it.error,
                        )
                    }

                    is PresentationLoadingObserveResponsePartialState.Success -> {
                        finalizeAfterPresentationEvent(
                            context = context,
                            notifyOnAuthenticationFailure = viewState.value.notifyOnAuthenticationFailure,
                        )
                    }

                    is PresentationLoadingObserveResponsePartialState.Redirect -> {
                        finalizeAfterPresentationEvent(
                            context = context,
                            notifyOnAuthenticationFailure = viewState.value.notifyOnAuthenticationFailure,
                            redirectUri = it.uri,
                        )
                    }

                    is PresentationLoadingObserveResponsePartialState.RequestReadyToBeSent -> {
                        sendRequestedDocuments(Event.DoWork(context))
                    }

                    is PresentationLoadingObserveResponsePartialState.UserAuthenticationRequired -> {
                        val popEffect = Effect.Navigation.PopBackStackUpTo(
                            screenRoute = PresentationScreens.PresentationRequest.screenRoute,
                            inclusive = false
                        )

                        openAuthenticationPrompt(
                            context,
                            popEffect,
                            it.authenticationData,
                            {
                                sendRequestedDocuments(Event.DoWork(context))
                            }
                        )
                    }
                }
            }
        }
    }

    private suspend fun sendRequestedDocuments(event: Event) {
        when (val result = interactor.sendRequestedDocuments()) {
            is PresentationLoadingSendRequestedDocumentPartialState.Success -> { /*no op*/
            }

            is PresentationLoadingSendRequestedDocumentPartialState.Failure -> {
                showPresentationError(
                    error = result.error,
                    onRetry = { setEvent(event) },
                    onCancel = {
                        setEvent(Event.DismissError)
                        doNavigation(
                            NavigationType.PopTo(
                                getPreviousScreen()
                            )
                        )
                    },
                )
            }
        }
    }

    /**
     * Blocking errors open [PresentationScreens.PresentationError] (WD-4274); any other
     * [PresentationError] (WD-4272) is shown as the error dialog over the loading screen,
     * with retry gated by the taxonomy (WD-4273). Dismissing it leaves the loading screen.
     */
    private fun showPresentationError(
        error: PresentationError,
        onRetry: () -> Unit,
        onCancel: () -> Unit,
    ) {
        // The loading screen holds no relying party registration to contact or return to.
        val uiConfig = PresentationErrorUiConfig.from(error) { telemetry.currentTraceId() }
            .withoutContactService()
            .withoutBackToServiceProvider()
        val blockingReason = uiConfig.blockingReason

        if (blockingReason != null) {
            doNavigation(
                PushRoute(
                    presentationErrorRoute(reason = blockingReason, traceId = uiConfig.traceId)
                )
            )
            return
        }

        val errorDialog = uiConfig.toGenericErrorDialogConfig(
            onRetry = {
                setState { copy(errorDialog = null) }
                onRetry()
            },
            // Non-blocking presentation errors never offer reporting; leaving is the fallback.
            onReportIssue = onCancel,
            onDismiss = onCancel,
        )
        setState { copy(errorDialog = errorDialog) }
    }

    private fun openAuthenticationPrompt(
        context: Context,
        popEffect: Effect,
        authenticationDataList: List<AuthenticationData>,
        sendRequestedDocumentsAction: suspend () -> Unit,
        index: Int = 0,
    ) {
        val authenticationData = authenticationDataList[index]
        val isFinalAuthentication = index == authenticationDataList.lastIndex
        interactor.handleUserAuthentication(
            context = context,
            crypto = authenticationData.crypto,
            notifyOnAuthenticationFailure = viewState.value.notifyOnAuthenticationFailure,
            resultHandler = DeviceAuthenticationResult(
                onAuthenticationSuccess = {
                    authenticationData.onAuthenticationSuccess()
                    if (isFinalAuthentication) {
                        sendRequestedDocumentsAction()
                    } else {
                        delay(500)
                        openAuthenticationPrompt(
                            context,
                            popEffect,
                            authenticationDataList,
                            sendRequestedDocumentsAction,
                            index + 1
                        )
                    }
                },
                onAuthenticationError = { setEffect { popEffect } }
            )
        )
    }

    private fun onSuccess() {
        setState {
            copy(
                error = null
            )
        }
        // Same teardown as onRedirect(), just with no URI to open: no later screen does it now,
        // and a scope left open hands its replayed outcome to the next presentation.
        cleanUpPresentation()
        navigateToDashboard()
    }

    /** Leaves the presentation for the Dashboard, dropping the whole presentation flow from the back stack. */
    private fun navigateToDashboard() {
        doNavigation(
            PushRoute(
                route = DashboardScreens.Dashboard.screenRoute,
                popUpToRoute = ModuleRoute.PresentationModule.route,
            )
        )
    }

    private fun onRedirect(uri: URI) {
        setState {
            copy(
                error = null
            )
        }
        cleanUpPresentation()

        val initiator = interactor.initiatorRoute
        val isDynamicIssuance = initiator == IssuanceScreens.DocumentOffer.screenRoute
            || initiator == IssuanceScreens.AddDocument.screenRoute

        doNavigation(
            NavigationType.Deeplink(
                link = uri.toString(),
                routeToPop = null
            )
        )
        if (isDynamicIssuance) {
            val initiatorScreen = when (initiator) {
                IssuanceScreens.DocumentOffer.screenRoute -> IssuanceScreens.DocumentOffer
                IssuanceScreens.AddDocument.screenRoute -> IssuanceScreens.AddDocument
                else -> null
            }
            if (initiatorScreen != null) {
                doNavigation(NavigationType.PopTo(initiatorScreen))
            } else {
                navigateToDashboard()
            }
        } else {
            navigateToDashboard()
        }
    }

    /**
     * Like [onRedirect], but always ends on the Dashboard: the verifier rejected the presentation,
     * so a dynamic issuance waiting for it has nothing to resume with. The request screen leaves
     * this exit to the loading screen, so the presentation's span ends here.
     */
    private fun onRejectionRedirect(uri: URI) {
        telemetry.endSpan(TelemetryConstants.PRESENTATION)
        cleanUpPresentation()
        doNavigation(NavigationType.Deeplink(link = uri.toString(), routeToPop = null))
        navigateToDashboard()
    }

    private suspend fun reissueIfNeeded(
        context: Context,
        notifyOnAuthenticationFailure: Boolean,
    ): String? {
        var failureMessage: String? = null
        interactor.reissueLowBatchDocuments()
            .collect { reissueState ->
                when (reissueState) {
                    is PresentationLoadingReissuePartialState.UserAuthenticationRequired -> {
                        interactor.handleUserAuthentication(
                            context = context,
                            crypto = reissueState.crypto,
                            notifyOnAuthenticationFailure = notifyOnAuthenticationFailure,
                            resultHandler = reissueState.resultHandler
                        )
                    }

                    is PresentationLoadingReissuePartialState.Failure -> {
                        failureMessage = reissueState.error
                    }

                    PresentationLoadingReissuePartialState.NotNeeded,
                    PresentationLoadingReissuePartialState.Success -> Unit
                }
            }
        return failureMessage
    }

    private fun finalizeAfterPresentationEvent(
        context: Context,
        notifyOnAuthenticationFailure: Boolean,
        redirectUri: URI? = null,
        failure: PresentationError? = null,
    ) {
        // observeSentDocumentsRequest() can surface more than one terminal state (e.g. a
        // ResponseSent Success followed by a Redirect); only the first one drives the flow.
        if (handledTerminalState) return
        handledTerminalState = true

        // A verifier that rejects the response can still ask to send the user back to it (WD-5480).
        // The credentials were sent, so this leaves like a redirect, batch refresh included.
        val rejectionRedirect = (failure as? PresentationError.RelyingPartySide)?.redirectUri

        // Any other failed presentation presented nothing, so there is no batch to refresh: just
        // tear the presentation down and go back.
        if (failure != null && rejectionRedirect == null) {
            logController.d(logTag) { failure.displayMessage }
            cleanUpPresentation()
            doNavigation(NavigationType.PopTo(getPreviousScreen()))
            return
        }

        // The refresh runs before navigation, as on the request screen: both exits below tear
        // down the presentation and clear the rWSCA PIN session that RwscaSecureArea.sign() needs,
        // and a refresh reached from here can raise its own biometric prompt, which would be broken
        // UX after the user has navigated away. A failure is only logged — it must never disrupt an
        // already-completed presentation nor send the user back.
        viewModelScope.launch {
            try {
                var reissueFailure: String? = null
                val completed = withTimeoutOrNull(REISSUE_TIMEOUT) {
                    reissueFailure = reissueIfNeeded(
                        context = context,
                        notifyOnAuthenticationFailure = notifyOnAuthenticationFailure,
                    )
                }
                if (completed == null) {
                    logController.d(logTag) { "Batch refresh timed out after $REISSUE_TIMEOUT" }
                } else {
                    reissueFailure?.let { failure -> logController.d(logTag) { failure } }
                }
            } catch (e: CancellationException) {
                // The user left via the cancel affordance mid-refresh, so nothing below will
                // navigate. Tear down here or the next presentation inherits this one's controller,
                // replayed terminal events and all.
                cleanUpPresentation()
                throw e
            } catch (e: Exception) {
                // The refresh performs a network WIA call that can throw; it must never strand the
                // already-completed presentation on the loading spinner, so navigation still runs.
                logController.d(logTag) { "Batch refresh threw: ${e.localizedMessage}" }
            }

            when {
                rejectionRedirect != null -> onRejectionRedirect(rejectionRedirect)
                redirectUri != null -> onRedirect(redirectUri)
                else -> onSuccess()
            }
        }
    }

    private fun cleanUpPresentation() {
        interactor.stopPresentation()
        closePresentationScope(presentationScope)
    }
}

private const val RESUME_ISSUANCE_TIMEOUT_MS = 5_000L
