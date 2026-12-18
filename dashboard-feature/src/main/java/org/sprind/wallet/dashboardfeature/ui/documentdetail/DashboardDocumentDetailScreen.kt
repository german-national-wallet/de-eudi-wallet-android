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

@file:OptIn(ExperimentalMaterial3Api::class)

package org.sprind.wallet.dashboardfeature.ui.documentdetail

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import eu.europa.ec.corelogic.extension.EaaCardData
import eu.europa.ec.resourceslogic.R
import eu.europa.ec.resourceslogic.theme.values.ThemeColors
import eu.europa.ec.resourceslogic.theme.values.parseCssColor
import eu.europa.ec.uilogic.component.AppIcons
import eu.europa.ec.uilogic.component.IconData
import eu.europa.ec.uilogic.component.content.ContentCredentialTopBarBrand
import eu.europa.ec.uilogic.component.content.ContentCredentialTopBarConfig
import eu.europa.ec.uilogic.component.content.ContentScreenWithCredentialTopBar
import eu.europa.ec.uilogic.component.preview.PreviewTheme
import eu.europa.ec.uilogic.component.preview.ThemeModeWithGermanAndEnglishPreviews
import eu.europa.ec.uilogic.component.utils.OneTimeLaunchedEffect
import eu.europa.ec.uilogic.component.utils.SIZE_MEDIUM_LARGE
import eu.europa.ec.uilogic.component.utils.SPACING_EXTRA_MEDIUM
import eu.europa.ec.uilogic.component.utils.SPACING_LARGE
import eu.europa.ec.uilogic.component.utils.SPACING_MEDIUM
import eu.europa.ec.uilogic.component.utils.SPACING_SMALL
import eu.europa.ec.uilogic.component.wrap.ButtonConfig
import eu.europa.ec.uilogic.component.wrap.ButtonType
import eu.europa.ec.uilogic.component.wrap.StickyBottomConfig
import eu.europa.ec.uilogic.component.wrap.StickyBottomType
import eu.europa.ec.uilogic.component.wrap.TextConfig
import eu.europa.ec.uilogic.component.wrap.WrapIcon
import eu.europa.ec.uilogic.component.wrap.WrapStickyBottomContent
import eu.europa.ec.uilogic.component.wrap.WrapText
import eu.europa.ec.uilogic.navigation.ModuleRoute
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.onEach
import org.sprind.wallet.resourceslogic.theme.values.ThemeTextStyles
import org.sprind.wallet.uilogic.component.dialog.ConfirmationDialog
import org.sprind.wallet.uilogic.component.dialog.ConfirmationDialogConfig
import java.time.Instant


@Composable
fun DashboardDocumentDetailScreen(
    navHostController: NavController,
    viewModel: DashboardDocumentDetailViewModel,
) {
    val state: State by viewModel.viewState.collectAsStateWithLifecycle()

    OneTimeLaunchedEffect {
        viewModel.setEvent(Event.Init)
    }

    MainScreen(
        state = state,
        onEventSend = viewModel::setEvent
    )

    LaunchedEffect(Unit) {
        viewModel.effect.onEach { effect ->
            when (effect) {
                is Effect.Navigation -> handleNavigationEffect(effect, navHostController)
            }
        }.collect()
    }
}

@Composable
private fun MainScreen(
    state: State,
    onEventSend: (Event) -> Unit,
) {
    val detailTexts = detailScreenTexts(state.isPid)

    ContentScreenWithCredentialTopBar(
        isLoading = state.isLoading,
        contentErrorConfig = state.error,
        contentCredentialTopBarConfig = topBarConfig(
            state = state,
            onBackIconPress = { onEventSend(Event.OnBackPressed) },
        ),
        onBack = { onEventSend(Event.OnBackPressed) },
        stickyBottom = { paddingValues ->
            WrapStickyBottomContent(
                stickyBottomModifier = Modifier
                    .fillMaxWidth()
                    .padding(
                        top = SPACING_MEDIUM.dp,
                        bottom = paddingValues.calculateBottomPadding()
                    )
                    .padding(horizontal = SPACING_MEDIUM.dp),
                stickyBottomConfig = StickyBottomConfig(
                    showDivider = false,
                    type = StickyBottomType.OneButton(
                        config = ButtonConfig(
                            enabled = true,
                            type = ButtonType.TEXT,
                            contentPadding = PaddingValues(
                                vertical = SPACING_EXTRA_MEDIUM.dp,
                                horizontal = SPACING_LARGE.dp
                            ),
                            onClick = { onEventSend(Event.DeleteClicked) }
                        )
                    )
                )
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(SPACING_SMALL.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    WrapIcon(
                        iconData = AppIcons.Delete,
                        customTint = ThemeColors.error,
                        modifier = Modifier.size(SIZE_MEDIUM_LARGE.dp)
                    )
                    WrapText(
                        text = stringResource(detailTexts.delete),
                        textConfig = TextConfig(
                            style = ThemeTextStyles.onSecondaryButton,
                            color = ThemeColors.error,
                            textAlign = TextAlign.Center
                        ),
                    )
                }
            }
        }
    ) {
        Column(
            modifier = Modifier.padding(horizontal = SPACING_MEDIUM.dp, vertical = SPACING_EXTRA_MEDIUM.dp),
            verticalArrangement = Arrangement.spacedBy(DETAIL_SECTIONS_SPACING.dp),
        ) {
            DetailTopItems(
                docId = state.docId,
                canRefreshPid = state.canRefreshPid,
                texts = detailTexts,
                onEventSend = onEventSend,
            )
            DetailBottomItems(
                validTill = state.validTill,
                createdOn = state.createdOn,
                texts = detailTexts,
            )
        }
    }

    if (state.showDeleteDialog) {
        val texts = deleteDialogTexts(state.isPid)
        ConfirmationDialog(
            config = ConfirmationDialogConfig(
                title = stringResource(texts.title),
                body = stringResource(texts.body),
                confirmText = stringResource(texts.confirm),
                dismissText = stringResource(texts.dismiss),
                onConfirm = { onEventSend(Event.DeleteDocument) },
                onDismiss = { onEventSend(Event.DeleteDismissed) },
                icon = AppIcons.Warning,
                iconTint = ThemeColors.error,
            )
        )
    }
}

/** The PID shows the federal eagle on the pattern; an EAA shows its issuer's picture, name and logo. */
@Composable
private fun topBarConfig(
    state: State,
    onBackIconPress: () -> Unit,
): ContentCredentialTopBarConfig {
    if (state.isPid) {
        return ContentCredentialTopBarConfig(
            title = state.documentType,
            subtitle = stringResource(R.string.eaa_presentation_data_consent_credential_subline),
            onBackIconPress = onBackIconPress,
        )
    }

    val eaa = state.eaaCardData
    return ContentCredentialTopBarConfig(
        title = eaa?.description ?: state.documentType,
        subtitle = eaa?.name,
        onBackIconPress = onBackIconPress,
        brand = ContentCredentialTopBarBrand.Issuer(
            logoUri = eaa?.logoUri?.toString(),
            issuerColor = parseCssColor(eaa?.backgroundColor, ThemeColors.defaultEaa),
        ),
        backgroundImageUri = eaa?.backgroundImageUri?.toString(),
    )
}

@Composable
private fun DetailTopItems(
    docId: String,
    canRefreshPid: Boolean,
    texts: DetailScreenTexts,
    onEventSend: (Event) -> Unit,
) {
    Column {
        if (canRefreshPid) {
            DetailListItem(
                icon = AppIcons.Renew,
                text = stringResource(R.string.pid_refresh_button),
                onClick = { onEventSend(Event.RefreshPidClicked) },
            )
        }
        DetailListItem(
            icon = AppIcons.UserBw,
            text = stringResource(texts.personalData),
            onClick = { onEventSend(Event.GoToDocumentDetails(docId)) }
        )
        DetailListItem(
            icon = AppIcons.Building,
            text = stringResource(texts.issuer),
            onClick = { onEventSend(Event.GoToIssuerDetails) },
        )
        // Activities are not part of the go-live scope (WD-4527). The row is still laid out,
        // invisible and inert, so the dates keep the design's position at every font scale.
        // Set SHOW_ACTIVITIES to bring it back.
        DetailListItem(
            icon = AppIcons.History,
            text = stringResource(texts.activities),
            onClick = { onEventSend(Event.GoToActivities) },
            visible = SHOW_ACTIVITIES,
        )
    }
}

@Composable
private fun DetailBottomItems(
    createdOn: String,
    validTill: String,
    texts: DetailScreenTexts,
) {
    Column {
        DetailDateItem(
            label = stringResource(texts.createdOn),
            value = createdOn
        )
        DetailDateItem(
            label = stringResource(texts.validUntil),
            value = validTill
        )
    }
}

/**
 * A row of the detail list: a leading [icon], the [text] and an arrow, the whole row tappable. A row
 * that is not [visible] still takes up its space but is drawn as nothing, cannot be tapped and is not
 * announced.
 */
@Composable
private fun DetailListItem(
    icon: IconData,
    text: String,
    onClick: () -> Unit,
    visible: Boolean = true,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (visible) Modifier else Modifier.alpha(0f).clearAndSetSemantics { })
            .clickable(enabled = visible, onClick = onClick)
            .padding(vertical = SPACING_EXTRA_MEDIUM.dp),
        horizontalArrangement = Arrangement.spacedBy(SPACING_MEDIUM.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        WrapIcon(
            iconData = icon,
            customTint = MaterialTheme.colorScheme.onBackground
        )
        WrapText(
            modifier = Modifier.weight(1f),
            text = text,
            textConfig = TextConfig(
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onBackground
            )
        )
        WrapIcon(
            iconData = AppIcons.ArrowRight,
            customTint = MaterialTheme.colorScheme.onBackground
        )
    }
}

@Composable
private fun DetailDateItem(
    label: String,
    value: String,
) {
    if (value.isBlank()) return
    Column(modifier = Modifier.fillMaxWidth().padding(vertical = SPACING_SMALL.dp)) {
        WrapText(
            text = label,
            textConfig = TextConfig(
                style = MaterialTheme.typography.labelLarge,
                color = ThemeColors.onBackgroundVariant
            )
        )
        WrapText(
            text = value,
            textConfig = TextConfig(
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onBackground
            )
        )
    }
}

private const val DETAIL_SECTIONS_SPACING = 52

/** Activities are not part of the go-live scope (WD-4527). */
private const val SHOW_ACTIVITIES = false

private fun handleNavigationEffect(
    navigationEffect: Effect.Navigation,
    navController: NavController,
) {
    when (navigationEffect) {
        is Effect.Navigation.SwitchScreen -> {
            navController.navigate(navigationEffect.screenRoute)
        }

        is Effect.Navigation.Pop -> {
            navController.popBackStack()
        }

        Effect.Navigation.Restart -> restartApp(navController)
        is Effect.Navigation.OpenActivities -> navController.navigate(navigationEffect.route)
        is Effect.Navigation.OpenIssuerDetails -> navController.navigate(navigationEffect.issuerInfo)
    }
}

/**
 * Resets the app to the startup flow after a terminal state change (e.g. PID deletion), which
 * re-routes to onboarding when no PID is present. This is a soft navigation reset — the whole back
 * stack is popped and screen ViewModels are recreated — rather than a process restart.
 */
fun restartApp(navController: NavController) {
    navController.navigate(ModuleRoute.StartupModule.route) {
        popUpTo(navController.graph.id) {
            inclusive = true
        }
        launchSingleTop = true
    }
}


@Composable
@ThemeModeWithGermanAndEnglishPreviews
private fun DocumentDetailScreenPreview() {
    PreviewTheme {
        MainScreen(
            state = State(
                isPid = true,
                documentType = stringResource(R.string.pid_inspection_pid_details_title),
                validTill = "12.03.2028",
                createdOn = "12.03.2026",
                physicalDocumentName = stringResource(R.string.pid_inspection_pid_details_title)
            ),
        ) {}
    }
}

@Composable
@ThemeModeWithGermanAndEnglishPreviews
private fun EaaDocumentDetailScreenPreview() {
    PreviewTheme {
        MainScreen(
            state = State(
                documentType = "Mitgliedskarte",
                validTill = "12.03.2028",
                createdOn = "12.03.2026",
                physicalDocumentName = "Mitgliedskarte",
                eaaCardData = EaaCardData(
                    id = "preview-eaa",
                    description = "Mitgliedskarte",
                    name = "VERS",
                    backgroundColor = "#FFCD00",
                    backgroundImageUri = null,
                    logoUri = null,
                    validityDate = Instant.parse("2028-03-12T00:00:00Z"),
                ),
            ),
        ) {}
    }
}

@Composable
@ThemeModeWithGermanAndEnglishPreviews
private fun DeleteDialogPreview() {
    PreviewTheme {
        MainScreen(
            state = State(
                isPid = true,
                showDeleteDialog = true,
                documentType = stringResource(R.string.pid_inspection_pid_details_title),
                validTill = "12.03.2028",
                createdOn = "12.03.2026",
            ),
        ) {}
    }
}
