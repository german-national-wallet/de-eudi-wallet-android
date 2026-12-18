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

package org.sprind.wallet.cardreaderfeature.ui.document.can

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import eu.europa.ec.resourceslogic.R
import eu.europa.ec.uilogic.component.AppIcons
import eu.europa.ec.uilogic.component.preview.PreviewTheme
import eu.europa.ec.uilogic.component.preview.ThemeModeWithGermanAndEnglishPreviews
import eu.europa.ec.uilogic.component.utils.SPACING_MEDIUM
import eu.europa.ec.uilogic.component.wrap.WrapImage
import org.sprind.wallet.cardreaderfeature.domain.CardReaderFlowType
import org.sprind.wallet.uilogic.component.ContentIllustration
import org.sprind.wallet.uilogic.component.ContentTemplateBody
import org.sprind.wallet.uilogic.component.ContentTemplateConfig
import org.sprind.wallet.uilogic.component.ContentTemplateDefaults
import org.sprind.wallet.uilogic.component.ProvideContentTemplateStyle

/**
 * Shown after the CAN, before the PIN is entered for the last time: one more wrong entry blocks the
 * PIN, which can then only be unblocked in the AusweisApp with the PUK. The issuance asks for the
 * card PIN; until it is changed, the PIN a PIN change asks for is the one-time PIN.
 *
 * The actions, entering the PIN and its explanation, live in the flow's sticky bottom bar, see
 * [org.sprind.wallet.cardreaderfeature.ui.document.read.CardReaderStickyButtons].
 */
@Composable
fun LastTryPinView(
    modifier: Modifier,
    flowType: CardReaderFlowType,
) {
    val texts = LastTryPinTexts.forFlow(flowType)

    ProvideContentTemplateStyle(
        style = ContentTemplateDefaults.style.copy(
            titleTextStyle = MaterialTheme.typography.titleLarge,
            bodyTextStyle = MaterialTheme.typography.bodyLarge,
        ),
    ) {
        ContentTemplateBody(
            modifier = modifier.padding(top = SPACING_MEDIUM.dp),
            templateConfig = ContentTemplateConfig(verticalSpacing = SPACING_MEDIUM.dp),
            title = { Text(text = stringResource(texts.title)) },
            body = { Text(text = stringResource(texts.paragraph)) },
            // The issuance's cards only picture what the title names, so they are decoration; the PIN
            // letter shows where the one-time PIN is, which no text on the screen says, so it is
            // instruction and keeps its description.
            illustration = {
                ContentIllustration(
                    contentDescription = when (flowType) {
                        CardReaderFlowType.ISSUANCE -> null
                        CardReaderFlowType.CHANGE_PIN ->
                            stringResource(R.string.content_description_one_time_pin_last_try)
                    },
                ) {
                    when (flowType) {
                        CardReaderFlowType.ISSUANCE -> WrapImage(
                            iconData = AppIcons.StackedIdCardsWithPin,
                            modifier = Modifier
                                .width(CARDS_WIDTH)
                                .height(CARDS_HEIGHT),
                            contentScale = ContentScale.Fit,
                        )

                        // Drawn for the whole panel; Fit keeps the circled PIN whatever the panel ratio.
                        CardReaderFlowType.CHANGE_PIN -> WrapImage(
                            iconData = AppIcons.OneTimePinLastTry,
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Fit,
                        )
                    }
                }
            },
        )
    }
}

/** The last try warning's texts, which name the PIN the flow asks for. */
internal data class LastTryPinTexts(
    @StringRes val title: Int,
    @StringRes val paragraph: Int,
    @StringRes val primaryButton: Int,
    @StringRes val secondaryButton: Int,
) {
    companion object {
        fun forFlow(flowType: CardReaderFlowType): LastTryPinTexts = when (flowType) {
            CardReaderFlowType.ISSUANCE -> LastTryPinTexts(
                title = R.string.pid_issuance_card_pin_last_retry_intro_title,
                paragraph = R.string.pid_issuance_card_pin_last_retry_intro_paragraph,
                primaryButton = R.string.pid_issuance_card_pin_last_retry_intro_prim_button,
                secondaryButton = R.string.pid_issuance_card_pin_last_retry_intro_sec_button,
            )

            CardReaderFlowType.CHANGE_PIN -> LastTryPinTexts(
                title = R.string.eid_setup_one_time_last_retry_intro_title,
                paragraph = R.string.eid_setup_one_time_last_retry_intro_paragraph,
                primaryButton = R.string.eid_setup_one_time_last_retry_intro_prim_button,
                secondaryButton = R.string.eid_setup_one_time_last_retry_intro_sec_button,
            )
        }
    }
}

private val CARDS_WIDTH = 214.dp
private val CARDS_HEIGHT = 154.dp

@ThemeModeWithGermanAndEnglishPreviews
@Composable
private fun LastTryPinViewPreview() {
    PreviewTheme {
        LastTryPinView(modifier = Modifier.fillMaxSize(), flowType = CardReaderFlowType.ISSUANCE)
    }
}

@ThemeModeWithGermanAndEnglishPreviews
@Composable
private fun LastTryOneTimePinViewPreview() {
    PreviewTheme {
        LastTryPinView(modifier = Modifier.fillMaxSize(), flowType = CardReaderFlowType.CHANGE_PIN)
    }
}