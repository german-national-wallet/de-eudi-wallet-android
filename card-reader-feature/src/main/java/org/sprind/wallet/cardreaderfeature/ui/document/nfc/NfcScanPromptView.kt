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

package org.sprind.wallet.cardreaderfeature.ui.document.nfc

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import eu.europa.ec.resourceslogic.R
import eu.europa.ec.uilogic.component.AppIcons
import eu.europa.ec.uilogic.component.preview.PreviewTheme
import eu.europa.ec.uilogic.component.preview.ThemeModeWithGermanAndEnglishPreviews
import eu.europa.ec.uilogic.component.utils.SPACING_LARGE_32
import eu.europa.ec.uilogic.component.wrap.Banner
import eu.europa.ec.uilogic.component.wrap.BannerStyle
import eu.europa.ec.uilogic.component.wrap.WrapModalBottomSheet
import org.sprind.wallet.cardreaderfeature.domain.NfcAntennaPosition
import org.sprind.wallet.cardreaderfeature.ui.document.bottomsheet.ScanTipsSheetContent
import org.sprind.wallet.cardreaderfeature.ui.document.read.ReadCardBottomSheetConfig
import org.sprind.wallet.uilogic.component.ContentIllustrationPlacement
import org.sprind.wallet.uilogic.component.ContentTemplateBody
import org.sprind.wallet.uilogic.component.ContentTemplateConfig
import org.sprind.wallet.uilogic.component.ContentTemplateDefaults
import org.sprind.wallet.uilogic.component.ProvideContentTemplateStyle
import org.sprind.wallet.uilogic.component.WrapLottieAnimation

enum class NfcScanReason {
    EID_PIN,
    TRANSPORT_PIN,
    PUK,
    CAN,
    EID_NEW_PIN_SET
}

@Composable
fun NfcScanPromptView(
    modifier: Modifier,
    nfcScanReason: NfcScanReason,
    bottomCardSheetConfig: ReadCardBottomSheetConfig,
    antennaPosition: NfcAntennaPosition,
    onFirstStepsClick: () -> Unit,
) {
    val title = when (nfcScanReason) {
        NfcScanReason.EID_PIN,
        NfcScanReason.EID_NEW_PIN_SET -> stringResource(antennaPosition.tapTitle)
        NfcScanReason.TRANSPORT_PIN -> stringResource(R.string.nfc_scanning_nfc_tap_title_transport_pin)
        NfcScanReason.PUK -> stringResource(R.string.nfc_scanning_nfc_tap_title_puk)
        NfcScanReason.CAN -> stringResource(R.string.nfc_scanning_nfc_tap_title_can)
    }

    ProvideContentTemplateStyle(
        style = ContentTemplateDefaults.style.copy(
            titleTextStyle = MaterialTheme.typography.titleLarge,
        ),
    ) {
        ContentTemplateBody(
            modifier = modifier,
            templateConfig = ContentTemplateConfig(
                verticalSpacing = SPACING_LARGE_32.dp,
                illustrationPlacement = ContentIllustrationPlacement.BELOW_TEXT,
            ),
            title = { Text(text = title) },
            illustration = {
                WrapLottieAnimation(
                    animation = antennaPosition.tappingAnimation,
                    iterations = 1,
                    modifier = Modifier
                        .size(NFC_ANIMATION_SIZE)
                        // The title and the banner say what the animation shows.
                        .clearAndSetSemantics { },
                )
            },
            extraContent = {
                Banner(
                    modifier = Modifier.fillMaxWidth(),
                    body = stringResource(antennaPosition.tapBanner),
                    icon = AppIcons.Warning,
                    style = BannerStyle.ACCENTED,
                )
            },
        )
    }

    if (bottomCardSheetConfig.isBottomSheetOpen) {
        WrapModalBottomSheet(
            onDismissRequest = { bottomCardSheetConfig.onBottomSheetDismissRequest() },
            sheetState = bottomCardSheetConfig.sheetState
        ) {
            ScanTipsSheetContent(
                onFirstStepsClick = onFirstStepsClick,
                onCloseClick = { bottomCardSheetConfig.onBottomSheetDismissRequest() },
            )
        }
    }
}

@ThemeModeWithGermanAndEnglishPreviews
@Composable
private fun NfcInfoCardPinPreview() {
    PreviewTheme {
        val sheet = rememberModalBottomSheetState(
            skipPartiallyExpanded = false
        )

        NfcScanPromptView(
            modifier = Modifier.fillMaxSize(),
            nfcScanReason = NfcScanReason.EID_PIN,
            bottomCardSheetConfig = ReadCardBottomSheetConfig(
                title = "",
                sheetState = sheet,
                isBottomSheetOpen = false,
                onBottomSheetDismissRequest = {}
            ),
            antennaPosition = NfcAntennaPosition.MIDDLE,
            onFirstStepsClick = {},
        )
    }
}

@ThemeModeWithGermanAndEnglishPreviews
@Composable
private fun NfcInfoTransportPinPreview() {
    PreviewTheme {
        val sheet = rememberModalBottomSheetState(
            skipPartiallyExpanded = false
        )

        NfcScanPromptView(
            modifier = Modifier.fillMaxSize(),
            nfcScanReason = NfcScanReason.TRANSPORT_PIN,
            bottomCardSheetConfig = ReadCardBottomSheetConfig(
                title = "",
                sheetState = sheet,
                isBottomSheetOpen = false,
                onBottomSheetDismissRequest = {}
            ),
            antennaPosition = NfcAntennaPosition.MIDDLE,
            onFirstStepsClick = {},
        )
    }
}

@ThemeModeWithGermanAndEnglishPreviews
@Composable
private fun NfcInfoNewPinSetPreview() {
    PreviewTheme {
        val sheet = rememberModalBottomSheetState(
            skipPartiallyExpanded = false
        )

        NfcScanPromptView(
            modifier = Modifier.fillMaxSize(),
            nfcScanReason = NfcScanReason.EID_NEW_PIN_SET,
            bottomCardSheetConfig = ReadCardBottomSheetConfig(
                title = "",
                sheetState = sheet,
                isBottomSheetOpen = false,
                onBottomSheetDismissRequest = {}
            ),
            antennaPosition = NfcAntennaPosition.MIDDLE,
            onFirstStepsClick = {},
        )
    }
}

@ThemeModeWithGermanAndEnglishPreviews
@Composable
private fun NfcInfoCanPreview() {
    PreviewTheme {
        val sheet = rememberModalBottomSheetState(
            skipPartiallyExpanded = false
        )

        NfcScanPromptView(
            modifier = Modifier.fillMaxSize(),
            nfcScanReason = NfcScanReason.CAN,
            bottomCardSheetConfig = ReadCardBottomSheetConfig(
                title = "",
                sheetState = sheet,
                isBottomSheetOpen = false,
                onBottomSheetDismissRequest = {}
            ),
            antennaPosition = NfcAntennaPosition.MIDDLE,
            onFirstStepsClick = {},
        )
    }
}

@ThemeModeWithGermanAndEnglishPreviews
@Composable
private fun NfcInfoPukPreview() {
    PreviewTheme {
        val sheet = rememberModalBottomSheetState(
            skipPartiallyExpanded = false
        )

        NfcScanPromptView(
            modifier = Modifier.fillMaxSize(),
            nfcScanReason = NfcScanReason.PUK,
            bottomCardSheetConfig = ReadCardBottomSheetConfig(
                title = "",
                sheetState = sheet,
                isBottomSheetOpen = false,
                onBottomSheetDismissRequest = {}
            ),
            antennaPosition = NfcAntennaPosition.MIDDLE,
            onFirstStepsClick = {},
        )
    }
}

/** The size the designs export the animation at. */
private val NFC_ANIMATION_SIZE = 204.dp