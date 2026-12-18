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

package org.sprind.wallet.uilogic.component.dialog

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.toClipEntry
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import eu.europa.ec.resourceslogic.R
import eu.europa.ec.resourceslogic.theme.values.ThemeColors
import eu.europa.ec.uilogic.component.AppIcons
import eu.europa.ec.uilogic.component.dialog.DialogButton
import eu.europa.ec.uilogic.component.utils.SIZE_MEDIUM_LARGE
import eu.europa.ec.uilogic.component.utils.SPACING_MEDIUM
import eu.europa.ec.uilogic.component.utils.SPACING_SMALL
import eu.europa.ec.uilogic.component.wrap.ButtonType
import eu.europa.ec.uilogic.component.wrap.TextConfig
import eu.europa.ec.uilogic.component.wrap.WrapIcon
import eu.europa.ec.uilogic.component.wrap.WrapText
import eu.europa.ec.uilogic.extension.openUrl
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.sprind.wallet.corelogic.issuance.CustomTabLauncher

/**
 * What an error dialog that shows a trace ID offers the user to resolve it.
 *
 * @property supportFormUri The support form for a trace ID, or null when there is none.
 * @property openSupportForm Opens the support form outside the dialog, so the form survives the
 * dialog going away.
 * @property sendDiagnosticReport Sends the recent logs tagged with the trace ID, or null when
 * the build keeps no logs to send.
 * @property isDiagnosticReportSent Whether a report for the trace ID went out already, from any
 * dialog, so it is not offered twice.
 */
data class ErrorSupportActions(
    val supportFormUri: (traceId: String) -> Uri?,
    val openSupportForm: (Uri) -> Unit,
    val sendDiagnosticReport: ((traceId: String) -> Unit)?,
    val isDiagnosticReportSent: (traceId: String) -> Boolean = { false },
)

/** Provided once at the activity root, so no screen has to pass the actions to its dialogs. */
val LocalErrorSupportActions = staticCompositionLocalOf<ErrorSupportActions?> { null }

/** The support form [baseUrl] with [traceId] added as `trace_id`, or null unless it is http(s). */
fun supportFormUri(baseUrl: String, traceId: String): Uri? {
    val uri = baseUrl.takeIf { it.isNotBlank() }?.toUri() ?: return null
    if (uri.scheme?.lowercase() !in setOf("http", "https")) return null
    return uri.buildUpon().appendQueryParameter("trace_id", traceId).build()
}

/** Opens the support form [uri] in a Custom Tab over the app. */
fun Context.openSupportForm(launcher: CustomTabLauncher, uri: Uri) {
    try {
        // the browser handles being offline, redirects and the form's scripts.
        launcher.launch(uri)
    } catch (_: ActivityNotFoundException) {
        // No browser offers Custom Tabs: hand the form to whatever opens https links.
        openUrl(uri)
    }
}

/** Error code and trace ID behind a collapsed "Technical error details" toggle. */
@Composable
internal fun TechnicalErrorDetails(errorCode: String?, traceId: String?) {
    if (errorCode == null && traceId == null) return
    var expanded by rememberSaveable { mutableStateOf(false) }
    val expandedText = stringResource(R.string.content_description_expanded)
    val collapsedText = stringResource(R.string.content_description_collapsed)

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(SPACING_SMALL.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(role = Role.Button) { expanded = !expanded }
                .semantics { stateDescription = if (expanded) expandedText else collapsedText }
                .padding(vertical = SPACING_SMALL.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            WrapText(
                modifier = Modifier.weight(1f),
                text = stringResource(R.string.global_error_dropdown),
                textConfig = TextConfig(
                    maxLines = Int.MAX_VALUE,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                ),
            )
            WrapIcon(
                modifier = Modifier.clearAndSetSemantics { },
                iconData = if (expanded) AppIcons.KeyboardArrowUp else AppIcons.KeyboardArrowDown,
                customTint = ThemeColors.onBackgroundVariant,
            )
        }

        if (expanded) {
            // Selectable so a single value can still be copied on its own (long press).
            SelectionContainer {
                Column(verticalArrangement = Arrangement.spacedBy(SPACING_SMALL.dp)) {
                    errorCode?.let {
                        SupportReference(label = stringResource(R.string.global_error_code_title), value = it)
                    }
                    traceId?.let {
                        SupportReference(label = stringResource(R.string.global_trace_id_title), value = it)
                    }
                }
            }
            CopySupportReferences(errorCode = errorCode, traceId = traceId)
        }
    }
}

/**
 * Error code and trace ID shown as they are, without the toggle of [TechnicalErrorDetails]: the
 * Figma blocking screens list them under the body. Selectable, so the user can copy them for
 * support.
 */
@Composable
fun ErrorSupportReferences(errorCode: String?, traceId: String?, modifier: Modifier = Modifier) {
    if (errorCode == null && traceId == null) return
    SelectionContainer(modifier = modifier) {
        Column(verticalArrangement = Arrangement.spacedBy(SPACING_MEDIUM.dp)) {
            errorCode?.let {
                SupportReference(label = stringResource(R.string.global_error_code_title), value = it)
            }
            traceId?.let {
                SupportReference(label = stringResource(R.string.global_trace_id_title), value = it)
            }
        }
    }
}

/** A "Label:" / value pair such as the error code or trace ID, as in the Figma sheets. */
@Composable
private fun SupportReference(label: String, value: String) {
    WrapText(
        modifier = Modifier.fillMaxWidth(),
        text = "$label:\n$value",
        textConfig = TextConfig(
            maxLines = Int.MAX_VALUE,
            style = MaterialTheme.typography.bodyMedium,
            color = ThemeColors.onBackgroundVariant,
        )
    )
}

@Composable
private fun CopySupportReferences(errorCode: String?, traceId: String?) {
    val clipboard = LocalClipboard.current
    val coroutineScope = rememberCoroutineScope()
    var copied by rememberSaveable { mutableStateOf(false) }
    val copiedText = stringResource(R.string.settings_revocation_key_button_activated)
    val errorCodeLabel = stringResource(R.string.global_error_code_title)
    val traceIdLabel = stringResource(R.string.global_trace_id_title)
    val clipLabel = stringResource(R.string.global_error_dropdown)
    val text = listOfNotNull(
        errorCode?.let { "$errorCodeLabel: $it" },
        traceId?.let { "$traceIdLabel: $it" },
    ).joinToString("\n")

    LaunchedEffect(copied) {
        if (copied) {
            delay(COPIED_STATE_MILLIS)
            copied = false
        }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button) {
                coroutineScope.launch {
                    clipboard.setClipEntry(ClipData.newPlainText(clipLabel, text).toClipEntry())
                    copied = true
                }
            }
            // As in the design only the icon shows the copy; TalkBack hears it as the state. Live
            // only while copied, so the reset to the plain button is not announced again.
            .semantics(mergeDescendants = true) {
                if (copied) {
                    liveRegion = LiveRegionMode.Polite
                    stateDescription = copiedText
                }
            }
            .padding(vertical = SPACING_SMALL.dp),
        horizontalArrangement = Arrangement.spacedBy(SPACING_SMALL.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        WrapIcon(
            modifier = Modifier
                .size(SIZE_MEDIUM_LARGE.dp)
                .clearAndSetSemantics { },
            iconData = if (copied) AppIcons.Check else AppIcons.CopyContent,
            customTint = MaterialTheme.colorScheme.onSurface,
        )
        WrapText(
            text = stringResource(R.string.global_copy_code_id_button),
            textConfig = TextConfig(
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface,
            ),
        )
    }
}

/** What an error dialog for [traceId] offers: a support form and a report to send, if any. */
internal data class ErrorSupport(
    val traceId: String,
    val openSupportForm: (() -> Unit)?,
    val sendDiagnosticReport: ((traceId: String) -> Unit)?,
    val isDiagnosticReportSent: (traceId: String) -> Boolean,
) {
    val hasButtons: Boolean get() = openSupportForm != null || sendDiagnosticReport != null
}

internal fun ErrorSupportActions.forTrace(traceId: String) = ErrorSupport(
    traceId = traceId,
    openSupportForm = supportFormUri(traceId)?.let { uri -> { openSupportForm(uri) } },
    sendDiagnosticReport = sendDiagnosticReport,
    isDiagnosticReportSent = isDiagnosticReportSent,
)

/**
 * "Contact d-you", opening the support form, and "Send diagnostic report", which
 * turns into a sent confirmation once a report for the trace went out.
 */
@Composable
internal fun ErrorSupportButtons(support: ErrorSupport) {
    support.openSupportForm?.let { openSupportForm ->
        DialogButton(
            text = stringResource(R.string.global_error_sec_button),
            type = ButtonType.SECONDARY,
            onClick = openSupportForm,
        )
    }

    val sendDiagnosticReport = support.sendDiagnosticReport ?: return
    var sent by remember(support.traceId) { mutableStateOf(support.isDiagnosticReportSent(support.traceId)) }
    if (sent) {
        DiagnosticReportSent()
    } else {
        DialogButton(
            text = stringResource(R.string.global_error_ter_button),
            type = ButtonType.SECONDARY,
            // Fire-and-forget, as on iOS: the export runs in the background and a failed one is
            // not reported back, only made sendable again for a later dialog.
            onClick = {
                sendDiagnosticReport(support.traceId)
                sent = true
            },
        )
    }
}

@Composable
private fun DiagnosticReportSent() {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }
            .padding(vertical = SPACING_MEDIUM.dp),
        horizontalArrangement = Arrangement.spacedBy(SPACING_SMALL.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        WrapIcon(
            modifier = Modifier
                .size(SIZE_MEDIUM_LARGE.dp)
                .clearAndSetSemantics { },
            iconData = AppIcons.Check,
            customTint = MaterialTheme.colorScheme.primary,
        )
        WrapText(
            text = stringResource(R.string.global_error_ter_button_success),
            textConfig = TextConfig(
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface,
            ),
        )
    }
}

private const val COPIED_STATE_MILLIS = 2_000L
