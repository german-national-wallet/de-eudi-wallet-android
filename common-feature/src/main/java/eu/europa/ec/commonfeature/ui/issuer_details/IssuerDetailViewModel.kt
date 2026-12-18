package eu.europa.ec.commonfeature.ui.issuer_details

import android.net.Uri
import androidx.core.net.toUri
import eu.europa.ec.commonfeature.ui.issuer_details.model.IssuerInfo
import eu.europa.ec.uilogic.config.NavigationType
import eu.europa.ec.uilogic.mvi.MviViewModel
import eu.europa.ec.uilogic.mvi.ViewEvent
import eu.europa.ec.uilogic.mvi.ViewSideEffect
import eu.europa.ec.uilogic.mvi.ViewState
import org.koin.android.annotation.KoinViewModel
import org.koin.core.annotation.InjectedParam
import org.sprind.wallet.commonfeature.util.toOpenableLink
import org.sprind.wallet.commonfeature.util.toOpenableWebLink

data class State(
    val issuerData: IssuerInfo,
    /** The provider link (report or support) the user is asked to confirm before leaving the wallet. */
    val pendingLink: String? = null,
) : ViewState {
    /**
     * Where "Report" goes, or null to hide it: only an authority named by the issuer's certificate
     * (WD-5516). An eID certificate names no one a problem could be reported to. Only a web link
     * counts (see [toOpenableWebLink]).
     */
    val reportLink: String?
        get() = issuerData.supervisoryAuthorityUri
            ?.takeIf { issuerData.eidCertificate == null }
            ?.toOpenableWebLink()
}

sealed class Event : ViewEvent {
    data object Pop : Event()
    data object Report : Event()
    data object LinkConfirmed : Event()
    data object LinkDismissed : Event()
    data object SupportPressed : Event()
}

sealed class Effect : ViewSideEffect {

    sealed class Navigation : Effect() {
        data object Pop : Navigation()
        data class SwitchScreen(val route: String) : Navigation()
        data class OpenLink(val uri: Uri) : Navigation()
    }
}

@KoinViewModel
class IssuerDetailsViewModel(
    @InjectedParam private val issuerInfo: IssuerInfo,
) :
    MviViewModel<Event, State, Effect>() {
    override fun setInitialState(): State {
        return State(
            issuerData = issuerInfo
        )
    }

    override fun handleEvents(event: Event) {
        when (event) {
            Event.Pop -> doNavigation(NavigationType.Pop)
            // Both targets come from the provider's certificate, so they are confirmed before
            // leaving the app.
            Event.Report -> setState { copy(pendingLink = reportLink) }
            Event.SupportPressed -> setState {
                copy(pendingLink = issuerData.supportUri.toOpenableLink())
            }

            Event.LinkConfirmed -> {
                val link = viewState.value.pendingLink ?: return
                setState { copy(pendingLink = null) }
                setEffect { Effect.Navigation.OpenLink(link.toUri()) }
            }

            Event.LinkDismissed -> setState { copy(pendingLink = null) }
        }
    }

    private fun doNavigation(navigationType: NavigationType) {
        when (navigationType) {
            is NavigationType.PushScreen -> {
                setEffect { Effect.Navigation.SwitchScreen(navigationType.screen.screenRoute) }
            }

            is NavigationType.Pop, NavigationType.Finish -> {
                setEffect { Effect.Navigation.Pop }
            }

            is NavigationType.PushRoute -> {
                setEffect { Effect.Navigation.SwitchScreen(navigationType.route) }
            }

            else -> {}
        }
    }
}
