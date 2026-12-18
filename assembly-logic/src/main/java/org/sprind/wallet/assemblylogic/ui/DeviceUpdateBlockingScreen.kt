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

import androidx.annotation.StringRes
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
import org.sprind.wallet.businesslogic.controller.deviceupdate.DeviceUpdateBlock
import org.sprind.wallet.businesslogic.controller.deviceupdate.DeviceUpdateReason
import org.sprind.wallet.resourceslogic.theme.values.ThemeTextStyles
import org.sprind.wallet.uilogic.component.ArtworkBlockingScreen
import org.sprind.wallet.uilogic.component.dialog.ErrorSupportReferences

/**
 * The Figma "phone update required" blocking screen (Error messages and requests, MDVM errors):
 * artwork, the copy for [DeviceUpdateBlock.reason], the error code and trace ID, and a button to
 * the system update. There is no close button; system back runs [onBack].
 */
@Composable
internal fun DeviceUpdateBlockingScreen(
    block: DeviceUpdateBlock,
    onUpdate: () -> Unit,
    onBack: () -> Unit,
) {
    val copy = block.reason.copy()
    ArtworkBlockingScreen(
        artwork = AppIcons.PhoneUpdateRequired,
        titleRes = copy.title,
        bodyRes = copy.body,
        onClose = onBack,
        showClose = false,
        details = { ErrorSupportReferences(errorCode = block.errorCode, traceId = block.traceId) },
    ) {
        WrapButton(
            buttonConfig = ButtonConfig(type = ButtonType.PRIMARY, onClick = onUpdate),
            modifier = Modifier.fillMaxWidth(),
        ) {
            TextAndIcon(
                modifier = Modifier,
                iconModifier = Modifier.size(SIZE_MEDIUM_LARGE.dp),
                textModifier = Modifier.padding(end = SPACING_SMALL.dp),
                textValue = stringResource(copy.button),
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

private data class DeviceUpdateCopy(
    @StringRes val title: Int,
    @StringRes val body: Int,
    @StringRes val button: Int,
)

private fun DeviceUpdateReason.copy(): DeviceUpdateCopy = when (this) {
    DeviceUpdateReason.OUTDATED_OS_VERSION -> DeviceUpdateCopy(
        title = R.string.app_onboarding_outdated_os_version_title,
        body = R.string.app_onboarding_outdated_os_version_paragraph,
        button = R.string.app_onboarding_outdated_os_version_prim_button,
    )

    DeviceUpdateReason.OUTDATED_PATCH_LEVEL -> DeviceUpdateCopy(
        title = R.string.app_onboarding_outdated_patch_level_title,
        body = R.string.app_onboarding_outdated_patch_level_paragraph,
        button = R.string.app_onboarding_outdated_patch_level_prim_button,
    )

    DeviceUpdateReason.DEVICE_VULNERABLE_FIXABLE -> DeviceUpdateCopy(
        title = R.string.app_onboarding_device_vulnerable_fixable_title,
        body = R.string.app_onboarding_device_vulnerable_fixable_paragraph,
        button = R.string.app_onboarding_device_vulnerable_fixable_prim_button,
    )
}

@ThemeModeWithGermanAndEnglishPreviews
@Composable
private fun DeviceUpdateBlockingScreenPreview() {
    PreviewTheme {
        DeviceUpdateBlockingScreen(
            block = DeviceUpdateBlock(
                reason = DeviceUpdateReason.OUTDATED_PATCH_LEVEL,
                errorCode = "OUTDATED_PATCH_LEVEL",
                traceId = "12344ds1234ff12sd312445235fs234545d",
            ),
            onUpdate = {},
            onBack = {},
        )
    }
}
