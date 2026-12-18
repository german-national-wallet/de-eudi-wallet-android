@file:OptIn(ExperimentalMaterial3Api::class)

package eu.europa.ec.uilogic.component.dialog

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.BasicAlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.core.net.toUri
import kotlinx.coroutines.delay
import eu.europa.ec.resourceslogic.R
import eu.europa.ec.resourceslogic.provider.markdownToAnnotatedString
import eu.europa.ec.resourceslogic.theme.values.ThemeColors
import eu.europa.ec.uilogic.component.AppIcons
import eu.europa.ec.uilogic.component.IconData
import eu.europa.ec.uilogic.component.TextAndIcon
import eu.europa.ec.uilogic.component.preview.PreviewTheme
import eu.europa.ec.uilogic.component.preview.ThemeModeWithGermanAndEnglishPreviews
import eu.europa.ec.uilogic.component.utils.DEFAULT_ICON_SIZE
import eu.europa.ec.uilogic.component.utils.SIZE_MEDIUM_LARGE
import eu.europa.ec.uilogic.component.utils.SPACING_LARGE
import eu.europa.ec.uilogic.component.utils.SPACING_MEDIUM
import eu.europa.ec.uilogic.component.utils.SPACING_SMALL
import eu.europa.ec.uilogic.component.wrap.ButtonConfig
import eu.europa.ec.uilogic.component.wrap.ButtonType
import eu.europa.ec.uilogic.component.wrap.TextConfig
import eu.europa.ec.uilogic.component.wrap.WrapButton
import eu.europa.ec.uilogic.component.wrap.WrapIcon
import eu.europa.ec.uilogic.component.wrap.WrapText
import org.sprind.wallet.resourceslogic.theme.values.ThemeTextStyles
import org.sprind.wallet.uilogic.component.ScrollFadeColumn
import org.sprind.wallet.uilogic.component.dialog.ErrorSupport
import org.sprind.wallet.uilogic.component.dialog.ErrorSupportActions
import org.sprind.wallet.uilogic.component.dialog.ErrorSupportButtons
import org.sprind.wallet.uilogic.component.dialog.LocalErrorSupportActions
import org.sprind.wallet.uilogic.component.dialog.TechnicalErrorDetails
import org.sprind.wallet.uilogic.component.dialog.TimeLeft
import org.sprind.wallet.uilogic.component.dialog.forTrace
import org.sprind.wallet.uilogic.component.dialog.formatTimeLeft
import org.sprind.wallet.uilogic.component.dialog.secondsLeft
import org.sprind.wallet.uilogic.component.dialog.untilNextTick
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

/**
 * @property bodyTextArgs Format arguments for [bodyTextRes], for a body with placeholders. A
 * [TimeLeft] is shown as the time left (`m:ss`), counting down while the dialog is up.
 * @property primaryButtonEnabledAt Keeps the primary button disabled until then, as in the
 * rate-limit dialog.
 */
data class GenericErrorDialogConfig(
    val titleRes: Int,
    val bodyTextRes: Int,
    val bodyTextArgs: List<Any> = emptyList(),
    val errorCode: String? = null,
    val traceId: String? = null,
    val dismissable: Boolean = true,
    val primaryButtonTextRes: Int? = null,
    val onPrimaryButtonClick: () -> Unit = {},
    val primaryButtonOpensExternalLink: Boolean = false,
    val primaryButtonEnabledAt: Instant? = null,
    val secondaryButtonTextRes: Int? = null,
    val onSecondaryButtonClick: () -> Unit = {},
    val tertiaryButtonTextRes: Int? = null,
    val onTertiaryButtonClick: () -> Unit = {},
    val onDismiss: () -> Unit = {},
    val iconData: IconData = AppIcons.Warning,
    val bodyTextAlign: TextAlign = TextAlign.Center,
)

@Composable
fun GenericErrorDialog(
    config: GenericErrorDialogConfig,
) {
    val errorSupportActions = LocalErrorSupportActions.current
    val errorSupport = remember(config.traceId, errorSupportActions) {
        config.traceId?.let { errorSupportActions?.forTrace(it) }
    }
    // The generic paragraph has a variant that explains the diagnostic report, for when it is offered.
    val bodyTextRes = if (
        errorSupport?.sendDiagnosticReport != null && config.bodyTextRes == R.string.global_error_paragraph
    ) {
        R.string.global_error_paragraph_logs
    } else {
        config.bodyTextRes
    }
    GenericErrorDialog(
        config = config,
        errorSupport = errorSupport,
        title = stringResource(config.titleRes),
        // Without args the text is not run through String.format, so a literal '%' stays safe.
        // Markdown bold (`**text**`) from the design tokens is styled, as for getMarkdownString.
        bodyText = if (config.bodyTextArgs.isEmpty()) {
            stringResource(bodyTextRes)
        } else {
            val timeLeft = config.bodyTextArgs.filterIsInstance<TimeLeft>().firstOrNull()
                ?.let { formatTimeLeft(rememberSecondsLeft(it.until)) }
            val args = config.bodyTextArgs.map { arg -> if (arg is TimeLeft) checkNotNull(timeLeft) else arg }
            stringResource(bodyTextRes, *args.toTypedArray())
        }.markdownToAnnotatedString(),
        primaryButtonEnabled = config.primaryButtonEnabledAt?.let { rememberSecondsLeft(it) == 0 } ?: true,
        primaryButtonText = config.primaryButtonTextRes?.let { stringResource(it) },
        secondaryButtonText = config.secondaryButtonTextRes?.let { stringResource(it) },
        tertiaryButtonText = config.tertiaryButtonTextRes?.let { stringResource(it) },
    )
}

@Composable
private fun GenericErrorDialog(
    config: GenericErrorDialogConfig,
    errorSupport: ErrorSupport?,
    title: String,
    bodyText: AnnotatedString,
    primaryButtonEnabled: Boolean,
    primaryButtonText: String?,
    secondaryButtonText: String?,
    tertiaryButtonText: String?,
) {
    BasicAlertDialog(
        onDismissRequest = config.onDismiss,
        properties = DialogProperties(
            dismissOnBackPress = config.dismissable,
            dismissOnClickOutside = config.dismissable
        )
    ) {
        // Figma "Basic dialog" (WD-4274): surface container, 28dp corners, elevation 4.
        Surface(
            shape = RoundedCornerShape(DIALOG_CORNER_RADIUS.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 0.dp,
            shadowElevation = DIALOG_SHADOW_ELEVATION.dp,
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                // Long content scrolls above the pinned buttons, with a fade hinting at the rest.
                ScrollFadeColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false),
                    contentModifier = Modifier.padding(
                        start = SPACING_LARGE.dp,
                        top = SPACING_LARGE.dp,
                        end = SPACING_LARGE.dp,
                    ),
                    verticalArrangement = Arrangement.spacedBy(SPACING_MEDIUM.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    WrapIcon(
                        modifier = Modifier.size(DEFAULT_ICON_SIZE.dp),
                        iconData = config.iconData,
                        customTint = MaterialTheme.colorScheme.error
                    )

                    WrapText(
                        modifier = Modifier.fillMaxWidth(),
                        text = title,
                        textConfig = TextConfig(
                            maxLines = Int.MAX_VALUE,
                            style = ThemeTextStyles.dialogTitle,
                            color = MaterialTheme.colorScheme.onSurface,
                            textAlign = TextAlign.Center
                        )
                    )

                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(SPACING_SMALL.dp),
                    ) {
                        WrapText(
                            modifier = Modifier.fillMaxWidth(),
                            text = bodyText,
                            textConfig = TextConfig(
                                maxLines = Int.MAX_VALUE,
                                style = MaterialTheme.typography.bodyLarge,
                                color = ThemeColors.onBackgroundVariant,
                                textAlign = config.bodyTextAlign,
                            )
                        )

                        TechnicalErrorDetails(errorCode = config.errorCode, traceId = config.traceId)
                    }
                }

                val hasSupportButtons = errorSupport?.hasButtons == true
                if (primaryButtonText != null || secondaryButtonText != null || tertiaryButtonText != null ||
                    hasSupportButtons
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(SPACING_LARGE.dp),
                        verticalArrangement = Arrangement.spacedBy(SPACING_SMALL.dp),
                    ) {
                        primaryButtonText?.let {
                            DialogButton(
                                text = it,
                                type = ButtonType.PRIMARY,
                                enabled = primaryButtonEnabled,
                                onClick = config.onPrimaryButtonClick,
                                opensExternalLink = config.primaryButtonOpensExternalLink,
                            )
                        }
                        secondaryButtonText?.let {
                            DialogButton(
                                text = it,
                                type = ButtonType.SECONDARY,
                                onClick = config.onSecondaryButtonClick,
                            )
                        }
                        tertiaryButtonText?.let {
                            DialogButton(
                                text = it,
                                type = ButtonType.SECONDARY,
                                onClick = config.onTertiaryButtonClick,
                            )
                        }
                        errorSupport?.let { ErrorSupportButtons(it) }
                    }
                } else {
                    Spacer(modifier = Modifier.height(SPACING_LARGE.dp))
                }
            }
        }
    }
}

@Composable
internal fun DialogButton(
    text: String,
    type: ButtonType,
    onClick: () -> Unit,
    opensExternalLink: Boolean = false,
    enabled: Boolean = true,
) {
    val color = when {
        type != ButtonType.PRIMARY -> ThemeColors.onSecondaryButton
        enabled -> ThemeColors.onPrimaryButton
        else -> ThemeColors.onDisabledPrimaryButton
    }
    val textConfig = TextConfig(
        style = if (type == ButtonType.PRIMARY) {
            ThemeTextStyles.onPrimaryButton
        } else {
            ThemeTextStyles.onSecondaryButton
        },
        color = color,
    )
    WrapButton(
        modifier = Modifier.fillMaxWidth(),
        buttonConfig = ButtonConfig(type = type, enabled = enabled, onClick = onClick),
    ) {
        if (opensExternalLink) {
            TextAndIcon(
                iconModifier = Modifier.size(SIZE_MEDIUM_LARGE.dp),
                textModifier = Modifier.padding(end = SPACING_SMALL.dp),
                textValue = text,
                textConfig = textConfig,
                rightIconData = AppIcons.Launch,
                customTint = color,
            )
        } else {
            WrapText(text = text, textConfig = textConfig)
        }
    }
}

/**
 * The whole seconds left until [until] ([secondsLeft]), updated as they count down; 0 once the wait
 * is over. The state changes only when the number does ([untilNextTick]).
 */
@Composable
private fun rememberSecondsLeft(until: Instant): Int {
    var secondsLeft by remember(until) { mutableIntStateOf(until.secondsLeft(Clock.System.now())) }
    LaunchedEffect(until) {
        while (true) {
            val now = Clock.System.now()
            secondsLeft = until.secondsLeft(now)
            val untilNextTick = until.untilNextTick(now)
            if (untilNextTick == Duration.ZERO) break
            delay(untilNextTick)
        }
    }
    return secondsLeft
}

private const val DIALOG_CORNER_RADIUS = 28
private const val DIALOG_SHADOW_ELEVATION = 6

@ThemeModeWithGermanAndEnglishPreviews
@Composable
private fun GenericErrorDialogWithErrorCodeAndTraceIdTextPreview() {
    PreviewTheme {
        GenericErrorDialog(
            config = GenericErrorDialogConfig(
                titleRes = R.string.pid_inspection_dialog_delete_pid_title,
                bodyTextRes = R.string.pid_inspection_dialog_delete_pid_paragraph,
                errorCode = "WB_ATTESTATION_VERIFICATION_FAILED",
                traceId = "34iu234082034u02934j23o420394j32",
                primaryButtonTextRes = R.string.pid_inspection_dialog_delete_pid_prim_button,
                onDismiss = {},
                onPrimaryButtonClick = {},
                secondaryButtonTextRes = R.string.global_cancel_button,
                onSecondaryButtonClick = {},
            )
        )
    }
}

@ThemeModeWithGermanAndEnglishPreviews
@Composable
private fun GenericErrorDialogWithSupportActionsPreview() {
    CompositionLocalProvider(
        LocalErrorSupportActions provides ErrorSupportActions(
            supportFormUri = { "https://example.invalid/form?trace_id=$it".toUri() },
            openSupportForm = {},
            sendDiagnosticReport = {},
        )
    ) {
        GenericErrorDialogWithErrorCodeAndTraceIdTextPreview()
    }
}

@ThemeModeWithGermanAndEnglishPreviews
@Composable
private fun GenericErrorDialogWithoutPrimaryButtonPreview() {
    PreviewTheme {
        GenericErrorDialog(
            config = GenericErrorDialogConfig(
                titleRes = R.string.app_onboarding_wb_internal_error_title,
                bodyTextRes = R.string.app_onboarding_wb_internal_error_paragraph,
                errorCode = "WB_ATTESTATION_VERIFICATION_FAILED",
                traceId = "34iu234082034u02934j23o420394j32",
                onDismiss = {},
                onPrimaryButtonClick = {},
                onSecondaryButtonClick = {},
            )
        )
    }
}

@ThemeModeWithGermanAndEnglishPreviews
@Composable
private fun GenericErrorDialogWithoutErrorCodeAndTraceIdPreview() {
    PreviewTheme {
        GenericErrorDialog(
            config = GenericErrorDialogConfig(
                titleRes = R.string.pid_inspection_dialog_delete_pid_title,
                bodyTextRes = R.string.pid_inspection_dialog_delete_pid_paragraph,
                primaryButtonTextRes = R.string.pid_inspection_dialog_delete_pid_prim_button,
            )
        )
    }
}

@ThemeModeWithGermanAndEnglishPreviews
@Composable
private fun GenericErrorDialogNoInternetPreview() {
    PreviewTheme {
        GenericErrorDialog(
            config = GenericErrorDialogConfig(
                titleRes = R.string.global_no_internet_error_title,
                bodyTextRes = R.string.global_no_internet_error_paragraph,
                primaryButtonTextRes = R.string.global_no_internet_error_prim_button,
                secondaryButtonTextRes = R.string.global_no_internet_error_sec_button_android,
                tertiaryButtonTextRes = R.string.global_close_button,
                iconData = AppIcons.Warning,
                bodyTextAlign = TextAlign.Center,
            )
        )
    }
}

@ThemeModeWithGermanAndEnglishPreviews
@Composable
private fun GenericErrorDialogRetryCountdownPreview() {
    val retryAt = remember { Clock.System.now() + PREVIEW_COUNTDOWN_SECONDS.seconds }
    PreviewTheme {
        GenericErrorDialog(
            config = GenericErrorDialogConfig(
                titleRes = R.string.global_server_busy_title,
                bodyTextRes = R.string.global_timeout_too_many_requests_paragraph_dev,
                bodyTextArgs = listOf(TimeLeft(until = retryAt)),
                primaryButtonTextRes = R.string.global_timeout_slow_internet_error_prim_button,
                primaryButtonEnabledAt = retryAt,
                secondaryButtonTextRes = R.string.global_cancel_button,
            )
        )
    }
}

private const val PREVIEW_COUNTDOWN_SECONDS = 10

/** Large font scale so the content overflows: it scrolls and shows the bottom fade. */
@Preview(name = "Overflowing content", showBackground = true, fontScale = 2f, locale = "de")
@Composable
private fun GenericErrorDialogOverflowingPreview() {
    GenericErrorDialogWithErrorCodeAndTraceIdTextPreview()
}
