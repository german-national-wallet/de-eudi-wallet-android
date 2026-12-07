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

package org.sprind.wallet.cardreaderfeature.ui.document.read

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import eu.europa.ec.uilogic.component.content.ContentScreen
import eu.europa.ec.resourceslogic.R
import eu.europa.ec.uilogic.component.content.ScreenNavigateAction
import eu.europa.ec.uilogic.component.utils.SPACING_SMALL
import org.sprind.wallet.uilogic.component.dialog.ConfirmationDialog
import org.sprind.wallet.uilogic.component.dialog.ConfirmationDialogConfig
import org.sprind.wallet.uilogic.component.dialog.RedirectInfoDialog
import org.sprind.wallet.uilogic.component.dialog.RedirectInfoDialogConfig
import eu.europa.ec.uilogic.component.AppIcons
import eu.europa.ec.uilogic.component.DeclineConfirmationDialog
import org.sprind.wallet.cardreaderfeature.domain.isNfcPrompt
import java.util.Locale

/**
 * Renders the card-reader flow as route-specific destinations while keeping a
 * single shared [State] and event sink.
 *
 * The content is drawn from [State.currentRoute], like the toolbar and the sticky
 * bottom, so all three change in the same frame. Screen-to-screen transitions
 * are expressed by updating state in the ViewModel, which also owns back.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CardReaderRouteHost(
    state: State,
    onEventSend: (Event) -> Unit,
) {
    val locale: Locale = LocalConfiguration.current.locales[0]
    val bottomSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ContentScreen(
        navigatableAction = if (state.isLoading) ScreenNavigateAction.NONE else ScreenNavigateAction.BACKABLE,
        topBar = {
            CardReaderToolbar(
                state = state,
                onBackEvent = { onEventSend(Event.Pop) },
                onHelpEvent = { onEventSend(Event.OnToolbarHelpClick) },
                onCloseEvent = { onEventSend(Event.OnCloseButtonClick) }
            )
        },
        genericErrorDialogConfig = state.errorDialog,
        isLoading = state.isLoading,
        // Only show the read percentage while an NFC prompt is active, i.e. while
        // the card is actually being read. The SDK also emits progress during the
        // initial authentication handshake, which would otherwise briefly flash a
        // percentage on the startup loader.
        loadingSubText = state.readingProgress
            ?.takeIf { state.currentRoute.isNfcPrompt }
            ?.let { "$it%" },
        onBack = state.onBackAction ?: { onEventSend(Event.Pop) },
        stickyBottom = { padding ->
            CardReaderStickyButtons(
                padding = padding,
                state = state,
                locale = locale,
                onEventSend = onEventSend
            )
        },
        contentErrorConfig = state.error
    ) { paddingValues ->
        if (state.isCancelFlowDialogVisible) {
            CancelFlowDialog(onEventSend = onEventSend)
        }

        if (state.isRejectIssuanceDialogVisible) {
            RejectIssuanceDialog(onEventSend = onEventSend)
        }

        state.pendingRedirect?.let { target ->
            RedirectInfoDialog(
                config = RedirectInfoDialogConfig(
                    target = target,
                    onConfirm = { onEventSend(Event.CitizenOfficeRedirectConfirmed) },
                    onDismiss = { onEventSend(Event.CitizenOfficeRedirectDismissed) },
                )
            )
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = paddingValues.calculateTopPadding(), bottom = SPACING_SMALL.dp)
                .padding(horizontal = paddingValues.calculateStartPadding(LayoutDirection.Ltr))
        ) {
            // Safe because every route keeps its UI state in [State], not in remember.
            key(state.currentRoute) {
                CardReaderRouteScreen(
                    route = state.currentRoute,
                    state = state,
                    locale = locale,
                    bottomSheetState = bottomSheetState,
                    onEventSend = onEventSend
                )
            }
        }
    }
}

/**
 * Asks whether the user really wants to give up the flow, and cancels the issuance only once that is
 * confirmed.
 */
@Composable
private fun CancelFlowDialog(onEventSend: (Event) -> Unit) {
    ConfirmationDialog(
        config = ConfirmationDialogConfig(
            title = stringResource(R.string.pid_issuance_dialog_cancel_title),
            body = stringResource(R.string.pid_issuance_dialog_cancel_paragraph),
            confirmText = stringResource(R.string.pid_issuance_dialog_cancel_prim_button),
            dismissText = stringResource(R.string.pid_issuance_dialog_cancel_sec_button),
            onConfirm = { onEventSend(Event.Close) },
            onDismiss = { onEventSend(Event.DismissCancelFlowDialog) },
        )
    )
}

/**
 * Asks whether the user really wants to turn the credential down, and only then ends the flow.
 *
 * Rejecting is the destructive answer of the two, so it takes the warning styling; the card read
 * behind it cannot be repeated without starting the journey over.
 */
@Composable
private fun RejectIssuanceDialog(onEventSend: (Event) -> Unit) {
    DeclineConfirmationDialog(
        headLineText = stringResource(R.string.pid_issuance_digital_id_consent_reject_info_title),
        contentText = stringResource(R.string.pid_issuance_digital_id_consent_reject_info_paragraph),
        confirmText = stringResource(R.string.pid_issuance_digital_id_consent_reject_info_prim_button),
        cancellationText = stringResource(R.string.pid_issuance_digital_id_consent_reject_info_sec_button),
        iconData = AppIcons.Info,
        onConfirm = { onEventSend(Event.Close) },
        onDismiss = { onEventSend(Event.DismissRejectIssuanceDialog) },
    )
}
