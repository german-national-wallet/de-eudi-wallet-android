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

import android.widget.Toast
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import eu.europa.ec.resourceslogic.R
import eu.europa.ec.resourceslogic.theme.values.ThemeColors
import eu.europa.ec.uilogic.component.content.ContentHeader
import eu.europa.ec.uilogic.component.content.ContentHeaderConfig
import eu.europa.ec.uilogic.component.content.ContentScreen
import eu.europa.ec.uilogic.component.content.ImePaddingConfig
import eu.europa.ec.uilogic.component.preview.PreviewTheme
import eu.europa.ec.uilogic.component.preview.ThemeModeWithGermanAndEnglishPreviews
import eu.europa.ec.uilogic.component.utils.SPACING_EXTRA_MEDIUM
import eu.europa.ec.uilogic.component.utils.SPACING_MEDIUM
import eu.europa.ec.uilogic.component.wrap.ButtonConfig
import eu.europa.ec.uilogic.component.wrap.ButtonType
import eu.europa.ec.uilogic.component.wrap.TextConfig
import eu.europa.ec.uilogic.component.wrap.WrapButton
import eu.europa.ec.uilogic.component.wrap.WrapText
import eu.europa.ec.uilogic.extension.openInternetSettings
import eu.europa.ec.uilogic.navigation.DashboardScreens
import eu.europa.ec.uilogic.navigation.PresentationScreens
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.onEach
import org.sprind.wallet.resourceslogic.theme.values.ThemeTextStyles
import org.sprind.wallet.uilogic.component.CodeEntryField
import org.sprind.wallet.uilogic.component.CodeLength
import org.sprind.wallet.uilogic.component.codeEntryStateForPreview

@Composable
fun PidRefreshScreen(
    navController: NavController,
    viewModel: PidRefreshViewModel,
) {
    val state by viewModel.viewState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val keyboardController = LocalSoftwareKeyboardController.current

    PidRefreshContent(state = state, onEvent = viewModel::setEvent)

    LaunchedEffect(Unit) {
        viewModel.effect.onEach { effect ->
            when (effect) {
                Effect.HideKeyboard -> keyboardController?.hide()
                Effect.OpenInternetSettings -> context.openInternetSettings()
                Effect.Navigation.Pop -> navController.popBackStack()
                Effect.Navigation.ToDashboardRefreshed -> {
                    Toast.makeText(context, R.string.pid_refresh_success, Toast.LENGTH_LONG).show()
                    navController.navigate(DashboardScreens.Dashboard.screenRoute) {
                        popUpTo(DashboardScreens.Dashboard.screenRoute) { inclusive = true }
                    }
                }

                is Effect.Navigation.Replace -> navController.navigate(effect.route) {
                    popUpTo(PresentationScreens.PidRefresh.screenRoute) { inclusive = true }
                }
            }
        }.collect()
    }
}

@Composable
private fun PidRefreshContent(
    state: State,
    onEvent: (Event) -> Unit,
) {
    ContentScreen(
        isLoading = state.isLoading,
        loadingText = stringResource(R.string.pid_refresh_loading),
        onBack = { onEvent(Event.Back) },
        genericErrorDialogConfig = state.errorDialog,
        imePaddingConfig = ImePaddingConfig.ONLY_CONTENT,
        stickyBottom = { paddingValues ->
            WrapButton(
                buttonConfig = ButtonConfig(
                    type = ButtonType.PRIMARY,
                    enabled = state.pinState.isValid,
                    onClick = { onEvent(Event.Confirm) },
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = SPACING_MEDIUM.dp)
                    .padding(bottom = paddingValues.calculateBottomPadding()),
            ) {
                WrapText(
                    text = stringResource(R.string.pid_refresh_button),
                    textConfig = TextConfig(
                        style = ThemeTextStyles.onPrimaryButton,
                        color = if (state.pinState.isValid) {
                            ThemeColors.onPrimaryButton
                        } else {
                            ThemeColors.onDisabledPrimaryButton
                        },
                    ),
                )
            }
        },
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .padding(paddingValues)
                .verticalScroll(rememberScrollState()),
        ) {
            ContentHeader(
                modifier = Modifier.fillMaxWidth(),
                config = ContentHeaderConfig(
                    title = stringResource(R.string.pid_refresh_title),
                    description = stringResource(R.string.pid_refresh_paragraph),
                ),
            )
            CodeEntryField(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = SPACING_EXTRA_MEDIUM.dp),
                state = state.pinState,
                onCodeChange = { onEvent(Event.PinChanged) },
            )
        }
    }
}

@ThemeModeWithGermanAndEnglishPreviews
@Composable
private fun PidRefreshContentPreview() {
    PreviewTheme {
        PidRefreshContent(
            state = State(pinState = codeEntryStateForPreview(CodeLength.WALLET_PIN, code = "123")),
            onEvent = {},
        )
    }
}
