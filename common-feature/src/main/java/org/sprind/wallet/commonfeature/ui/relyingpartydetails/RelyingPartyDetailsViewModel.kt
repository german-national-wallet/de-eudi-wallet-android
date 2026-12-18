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

package org.sprind.wallet.commonfeature.ui.relyingpartydetails

import android.net.Uri
import androidx.core.net.toUri
import eu.europa.ec.uilogic.mvi.MviViewModel
import eu.europa.ec.uilogic.mvi.ViewEvent
import eu.europa.ec.uilogic.mvi.ViewSideEffect
import eu.europa.ec.uilogic.mvi.ViewState
import org.koin.android.annotation.KoinViewModel
import org.koin.core.annotation.InjectedParam
import org.sprind.wallet.commonfeature.util.toOpenableWebLink

data class State(
    val details: RelyingPartyDetails,
    /** The report target the user is asked to confirm before leaving the wallet. */
    val pendingReportLink: String? = null,
) : ViewState {
    /** Where "Report suspicious activity" goes, or null to hide it; only a web link counts. */
    val reportLink: String?
        get() = details.supervisoryAuthorityUri?.toOpenableWebLink()
}

sealed class Event : ViewEvent {
    data object Pop : Event()
    data object Report : Event()
    data object ReportConfirmed : Event()
    data object ReportDismissed : Event()
}

sealed class Effect : ViewSideEffect {
    sealed class Navigation : Effect() {
        data object Pop : Navigation()
        data class OpenLink(val uri: Uri) : Navigation()
    }
}

@KoinViewModel
class RelyingPartyDetailsViewModel(
    @InjectedParam private val details: RelyingPartyDetails,
) : MviViewModel<Event, State, Effect>() {

    override fun setInitialState(): State = State(details = details)

    override fun handleEvents(event: Event) {
        when (event) {
            Event.Pop -> setEffect { Effect.Navigation.Pop }
            // The target comes from a certificate, so it is confirmed before leaving the app.
            Event.Report -> setState { copy(pendingReportLink = reportLink) }
            Event.ReportConfirmed -> {
                val link = viewState.value.pendingReportLink ?: return
                setState { copy(pendingReportLink = null) }
                setEffect { Effect.Navigation.OpenLink(link.toUri()) }
            }

            Event.ReportDismissed -> setState { copy(pendingReportLink = null) }
        }
    }
}
