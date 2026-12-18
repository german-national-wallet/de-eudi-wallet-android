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
import org.sprind.wallet.businesslogic.controller.deviceunusable.DeviceUnusableBlock
import org.sprind.wallet.businesslogic.controller.deviceunusable.DeviceUnusableReason
import org.sprind.wallet.resourceslogic.theme.values.ThemeTextStyles
import org.sprind.wallet.uilogic.component.ArtworkBlockingScreen
import org.sprind.wallet.uilogic.component.dialog.ErrorSupportReferences

/**
 * The Figma "use on this phone not possible" blocking screen (Error messages and requests, MDVM
 * errors): artwork, the copy for [DeviceUnusableBlock.reason], the error code and trace ID, and a
 * "More information" link. A dead end: no close button, and system back runs [onBack].
 */
@Composable
internal fun DeviceUnusableBlockingScreen(
    block: DeviceUnusableBlock,
    onMoreInformation: () -> Unit,
    onBack: () -> Unit,
) {
    val copy = block.reason.copy()
    ArtworkBlockingScreen(
        // Placeholder: Figma's phone-with-ID-card art is not exported yet.
        artwork = AppIcons.PhoneSecurityShield,
        titleRes = copy.title,
        bodyRes = copy.body,
        onClose = onBack,
        showClose = false,
        details = { ErrorSupportReferences(errorCode = block.errorCode, traceId = block.traceId) },
    ) {
        WrapButton(
            buttonConfig = ButtonConfig(type = ButtonType.SECONDARY, onClick = onMoreInformation),
            modifier = Modifier.fillMaxWidth(),
        ) {
            TextAndIcon(
                modifier = Modifier,
                iconModifier = Modifier.size(SIZE_MEDIUM_LARGE.dp),
                textModifier = Modifier.padding(end = SPACING_SMALL.dp),
                textValue = stringResource(R.string.global_info_button),
                textConfig = TextConfig(
                    style = ThemeTextStyles.onSecondaryButton,
                    color = ThemeColors.onSecondaryButton,
                ),
                customTint = ThemeColors.onSecondaryButton,
                rightIconData = AppIcons.Launch,
            )
        }
    }
}

private data class DeviceUnusableCopy(
    @StringRes val title: Int,
    @StringRes val body: Int,
)

private fun DeviceUnusableReason.copy(): DeviceUnusableCopy = when (this) {
    DeviceUnusableReason.DEVICE_VULNERABLE_UNFIXABLE -> DeviceUnusableCopy(
        title = R.string.app_onboarding_device_vulnerable_unfixable_title,
        body = R.string.app_onboarding_device_vulnerable_unfixable_paragraph,
    )

    DeviceUnusableReason.INVALID_BOOTLOADER_STATE -> DeviceUnusableCopy(
        title = R.string.app_onboarding_invalid_bootloader_state_title,
        body = R.string.app_onboarding_invalid_bootloader_state_paragraph,
    )

    DeviceUnusableReason.SECURITY_VIOLATION -> DeviceUnusableCopy(
        title = R.string.app_onboarding_security_violation_title,
        body = R.string.app_onboarding_security_violation_paragraph,
    )
}

@ThemeModeWithGermanAndEnglishPreviews
@Composable
private fun DeviceUnusableBlockingScreenPreview() {
    PreviewTheme {
        DeviceUnusableBlockingScreen(
            block = DeviceUnusableBlock(
                reason = DeviceUnusableReason.INVALID_BOOTLOADER_STATE,
                errorCode = "INVALID_BOOTLOADER_STATE",
                traceId = "12344ds1234ff12sd312445235fs234545d",
            ),
            onMoreInformation = {},
            onBack = {},
        )
    }
}
