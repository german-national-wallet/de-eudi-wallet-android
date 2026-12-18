package org.sprind.wallet.dashboardfeature.ui.documentdetail

import androidx.lifecycle.viewModelScope
import org.sprind.wallet.dashboardfeature.interactor.DashboardDocumentDetailDeleteDocumentPartialState
import org.sprind.wallet.dashboardfeature.interactor.DashboardDocumentDetailInteractor
import org.sprind.wallet.dashboardfeature.interactor.DashboardDocumentDetailInteractorGetDocumentDetail
import eu.europa.ec.commonfeature.model.DocumentType
import eu.europa.ec.commonfeature.ui.issuer_details.model.IssuerInfo
import eu.europa.ec.corelogic.extension.EaaCardData
import eu.europa.ec.eudi.wallet.document.DocumentId
import eu.europa.ec.resourceslogic.R
import eu.europa.ec.uilogic.component.content.ContentErrorConfig
import eu.europa.ec.uilogic.mvi.MviViewModel
import eu.europa.ec.uilogic.mvi.ViewEvent
import eu.europa.ec.uilogic.mvi.ViewSideEffect
import eu.europa.ec.uilogic.mvi.ViewState
import eu.europa.ec.uilogic.navigation.DashboardScreens
import eu.europa.ec.uilogic.navigation.IssuanceScreens
import eu.europa.ec.uilogic.navigation.PresentationScreens
import eu.europa.ec.uilogic.navigation.helper.generateComposableArguments
import eu.europa.ec.uilogic.navigation.helper.generateComposableNavigationLink
import eu.europa.ec.resourceslogic.provider.ResourceProvider
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.koin.android.annotation.KoinViewModel
import org.koin.core.annotation.InjectedParam
import org.sprind.wallet.commonfeature.ui.issuerdetails.withProvider
import org.sprind.wallet.dashboardfeature.ui.activities.CredentialActivitiesRoute

data class State(
    val documentType: String = "",
    val docId: String = "",
    val validTill: String = "",
    val createdOn: String = "",
    val isLoading: Boolean = false,
    val error: ContentErrorConfig? = null,
    val physicalDocumentName: String = "",
    val eaaCardData: EaaCardData? = null,
    val isPid: Boolean = false,
    val canRefreshPid: Boolean = false,
    val showDeleteDialog: Boolean = false,
) : ViewState


sealed class Event : ViewEvent {
    data object Init : Event()
    data class GoToDocumentDetails(val docId: String) : Event()
    data object GoToIssuerDetails : Event()
    data object GoToActivities : Event()
    data object RefreshPidClicked : Event()
    data object DeleteClicked : Event()
    data object DeleteDismissed : Event()
    data object DeleteDocument : Event()
    data object OnBackPressed : Event()
}

sealed class Effect : ViewSideEffect {
    sealed class Navigation : Effect() {
        data object Pop : Navigation()
        data object Restart : Navigation()
        data class OpenActivities(val route: CredentialActivitiesRoute) : Navigation()
        data class OpenIssuerDetails(val issuerInfo: IssuerInfo) : Navigation()
        data class SwitchScreen(
            val screenRoute: String,
            val popUpToScreenRoute: String = DashboardScreens.Dashboard.screenRoute,
            val inclusive: Boolean = false,
        ) : Navigation()
    }
}

@KoinViewModel
class DashboardDocumentDetailViewModel(
    private val dashboardDocumentDetailInteractor: DashboardDocumentDetailInteractor,
    private val resourceProvider: ResourceProvider,
    @InjectedParam private val documentId: DocumentId,
) : MviViewModel<Event, State, Effect>() {

    private var issuerDetailsJob: Job? = null
    override fun setInitialState(): State {
        // Loading until the document is known, so no header is drawn before the first Init.
        return State(docId = documentId, isLoading = true)
    }

    override fun handleEvents(event: Event) {
        when (event) {
            Event.Init -> getMainDocument(documentId)
            is Event.GoToDocumentDetails -> goToDocumentDetailsData(event.docId)
            Event.DeleteClicked -> setState { copy(showDeleteDialog = true) }
            Event.DeleteDismissed -> setState { copy(showDeleteDialog = false) }
            Event.DeleteDocument -> deleteDocument(documentId)
            Event.GoToActivities -> setEffect {
                Effect.Navigation.OpenActivities(CredentialActivitiesRoute(documentId))
            }
            Event.GoToIssuerDetails -> goToIssuerDetails()
            Event.RefreshPidClicked -> setEffect {
                Effect.Navigation.SwitchScreen(PresentationScreens.PidRefresh.screenRoute)
            }
            Event.OnBackPressed -> setEffect { Effect.Navigation.Pop }
        }
    }

    // The issuer is asked for its registration certificate only when its details are opened.
    private fun goToIssuerDetails() {
        if (issuerDetailsJob?.isActive == true) return
        val state = viewState.value
        val issuerInfo = if (state.isPid) {
            IssuerInfo(
                issuerName = resourceProvider.getString(R.string.__variable_text_pid_service_provider_var_issuer_name),
                imageRes = R.drawable.bundesdruckerei_logo_squared,
                documentType = DocumentType.PID,
            )
        } else {
            IssuerInfo(
                issuerName = state.eaaCardData?.name.orEmpty(),
                logoUri = state.eaaCardData?.logoUri?.toString(),
                documentType = DocumentType.EAA,
            )
        }
        issuerDetailsJob = viewModelScope.launch {
            val provider = dashboardDocumentDetailInteractor.resolveProvider(documentId)
            setEffect {
                Effect.Navigation.OpenIssuerDetails(provider?.let(issuerInfo::withProvider) ?: issuerInfo)
            }
        }
    }

    private fun goToDocumentDetailsData(docId: DocumentId) {
        setEffect {
            Effect.Navigation.SwitchScreen(
                screenRoute = generateComposableNavigationLink(
                    screen = IssuanceScreens.DocumentDetails,
                    arguments = generateComposableArguments(
                        mapOf(
                            IssuanceScreens.DocumentDetails.ParamKey.DOCUMENT_ID to docId
                        )
                    )
                )
            )
        }
    }

    private fun getMainDocument(docId: String) {
        setState {
            copy(
                isLoading = true
            )
        }

        viewModelScope.launch {
            dashboardDocumentDetailInteractor.getDocumentDetail(docId).collect { response ->
                when (response) {
                    is DashboardDocumentDetailInteractorGetDocumentDetail.Failure -> {
                        setState {
                            copy(
                                isLoading = false,
                                error = ContentErrorConfig(
                                    onRetry = { getMainDocument(documentId) },
                                    errorSubTitle = response.error,
                                    onCancel = {
                                        setEffect {
                                            Effect.Navigation.Pop
                                        }
                                    }
                                )
                            )
                        }
                    }

                    is DashboardDocumentDetailInteractorGetDocumentDetail.Success -> {
                        setState {
                            copy(
                                isLoading = false,
                                validTill = response.validTill,
                                createdOn = response.createdOn,
                                documentType = response.documentType,
                                physicalDocumentName = response.physicalDocumentName,
                                eaaCardData = response.eaaCardData,
                                isPid = response.isPid,
                                canRefreshPid = response.canRefreshPid,
                            )
                        }
                    }
                }
            }
        }
    }

    private fun deleteDocument(documentId: String) {
        setState {
            copy(
                isLoading = true,
                error = null,
                showDeleteDialog = false
            )
        }

        viewModelScope.launch {
            dashboardDocumentDetailInteractor.deleteDocument(
                documentId = documentId
            ).collect { response ->
                when (response) {
                    is DashboardDocumentDetailDeleteDocumentPartialState.Success -> {
                        setState {
                            copy(
                                isLoading = false,
                                error = null
                            )
                        }

                        setEffect {
                            Effect.Navigation.Restart
                        }
                    }

                    is DashboardDocumentDetailDeleteDocumentPartialState.Failure -> {
                        setState {
                            copy(
                                isLoading = false,
                                error = ContentErrorConfig(
                                    onRetry = { setEvent(Event.DeleteDocument) },
                                    errorSubTitle = response.error,
                                    onCancel = {
                                        setState {
                                            copy(error = null)
                                        }
                                    }
                                )
                            )
                        }
                    }
                }
            }
        }
    }
}
