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

package org.sprind.wallet.assemblylogic.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import eu.europa.ec.resourceslogic.R
import eu.europa.ec.resourceslogic.theme.values.ThemeColors
import eu.europa.ec.uilogic.component.AppIcons
import eu.europa.ec.uilogic.component.TextAndIcon
import eu.europa.ec.uilogic.component.preview.PreviewTheme
import eu.europa.ec.uilogic.component.preview.ThemeModeWithGermanAndEnglishPreviews
import eu.europa.ec.uilogic.component.utils.SIZE_MEDIUM_LARGE
import eu.europa.ec.uilogic.component.utils.SPACING_SMALL
import eu.europa.ec.uilogic.component.wrap.ButtonConfig
import eu.europa.ec.uilogic.component.wrap.ButtonType
import eu.europa.ec.uilogic.component.wrap.TextConfig
import eu.europa.ec.uilogic.component.wrap.WrapButton
import org.sprind.wallet.businesslogic.controller.appversion.AppVersionOutdatedBlock
import org.sprind.wallet.resourceslogic.theme.values.ThemeTextStyles
import org.sprind.wallet.uilogic.component.ArtworkBlockingScreen
import org.sprind.wallet.uilogic.component.dialog.ErrorSupportReferences

/**
 * The Figma "app update required" blocking screen (Error messages and requests, MDVM errors):
 * artwork, copy, the error code and trace ID, and a button to the store listing. There is no close
 * button; system back runs [onBack].
 *
 * @param block the MDVM error that rejected the app version; null when the minimum app version
 *   feature flag blocks the app instead, which has no error code or trace ID to show.
 */
@Composable
internal fun AppUpdateBlockingScreen(
    block: AppVersionOutdatedBlock?,
    onUpdate: () -> Unit,
    onBack: () -> Unit,
) {
    ArtworkBlockingScreen(
        artwork = AppIcons.AppUpdateRequired,
        titleRes = R.string.app_onboarding_outdated_app_version_title,
        bodyRes = R.string.app_onboarding_outdated_app_version_paragraph,
        onClose = onBack,
        showClose = false,
        details = block?.let { { ErrorSupportReferences(errorCode = it.errorCode, traceId = it.traceId) } },
    ) {
        WrapButton(
            buttonConfig = ButtonConfig(type = ButtonType.PRIMARY, onClick = onUpdate),
            modifier = Modifier.fillMaxWidth(),
        ) {
            TextAndIcon(
                modifier = Modifier,
                iconModifier = Modifier.size(SIZE_MEDIUM_LARGE.dp),
                textModifier = Modifier.padding(end = SPACING_SMALL.dp),
                textValue = stringResource(R.string.app_onboarding_outdated_app_version_prim_button),
                textConfig = TextConfig(
                    style = ThemeTextStyles.onPrimaryButton,
                    color = ThemeColors.onPrimaryButton,
                ),
                // The button content colour, as for the text; colorScheme.onPrimary renders white here.
                customTint = ThemeColors.onPrimaryButton,
                rightIconData = AppIcons.Launch,
            )
        }
    }
}

@ThemeModeWithGermanAndEnglishPreviews
@Composable
private fun AppUpdateBlockingScreenPreview() {
    PreviewTheme {
        AppUpdateBlockingScreen(
            block = AppVersionOutdatedBlock(
                errorCode = "OUTDATED_APP_VERSION",
                traceId = "12344ds1234ff12sd312445235fs234545d",
            ),
            onUpdate = {},
            onBack = {},
        )
    }
}
