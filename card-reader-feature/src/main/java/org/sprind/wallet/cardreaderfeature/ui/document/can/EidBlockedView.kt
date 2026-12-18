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
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import eu.europa.ec.resourceslogic.R
import eu.europa.ec.uilogic.component.AppIcons
import eu.europa.ec.uilogic.component.preview.PreviewTheme
import eu.europa.ec.uilogic.component.preview.ThemeModeWithGermanAndEnglishPreviews
import eu.europa.ec.uilogic.component.utils.SPACING_MEDIUM
import eu.europa.ec.uilogic.component.wrap.BannerStyle
import org.sprind.wallet.cardreaderfeature.domain.CardReaderFlowType
import org.sprind.wallet.uilogic.component.ContentNotice
import org.sprind.wallet.uilogic.component.ContentTemplateBody
import org.sprind.wallet.uilogic.component.ContentTemplateConfig
import org.sprind.wallet.uilogic.component.ContentTemplateDefaults
import org.sprind.wallet.uilogic.component.ProvideContentTemplateStyle

/**
 * The dead end of a blocked PIN: the PUK that unblocks it is entered in the AusweisApp, not in this
 * app (WD-4778), so the screen sends the user there and asks them to come back afterwards.
 *
 * The AusweisApp artwork the designs put above the text spans the screen and reaches behind the
 * status bar, so the route draws it as its toolbar, see
 * [org.sprind.wallet.cardreaderfeature.ui.document.read.CardReaderToolbar]; the actions live in the
 * flow's sticky bottom bar, see
 * [org.sprind.wallet.cardreaderfeature.ui.document.read.CardReaderStickyButtons].
 */
@Composable
fun EidBlockedView(
    modifier: Modifier,
    flowType: CardReaderFlowType,
) {
    val texts = EidBlockedTexts.forFlow(flowType)

    ProvideContentTemplateStyle(
        style = ContentTemplateDefaults.style.copy(
            titleTextStyle = MaterialTheme.typography.titleMedium,
            bodyTextStyle = MaterialTheme.typography.bodyLarge,
        ),
    ) {
        ContentTemplateBody(
            modifier = modifier.padding(top = SPACING_MEDIUM.dp),
            templateConfig = ContentTemplateConfig(verticalSpacing = SPACING_MEDIUM.dp),
            title = { Text(text = stringResource(texts.title)) },
            body = { Text(text = stringResource(texts.paragraph)) },
            extraContent = {
                ContentNotice(icon = AppIcons.Info, style = BannerStyle.ACCENTED) {
                    Text(text = stringResource(texts.banner))
                }
            },
        )
    }
}

/**
 * The blocked screen's texts. Until it is changed, the PIN a PIN change asks for is the one-time PIN,
 * so that flow has its own wording.
 */
internal data class EidBlockedTexts(
    @StringRes val title: Int,
    @StringRes val paragraph: Int,
    @StringRes val banner: Int,
    @StringRes val openAusweisAppButton: Int,
    @StringRes val restartButton: Int,
) {
    companion object {
        fun forFlow(flowType: CardReaderFlowType): EidBlockedTexts = when (flowType) {
            CardReaderFlowType.ISSUANCE -> EidBlockedTexts(
                title = R.string.pid_issuance_puk_redirect_to_ausweisapp_title,
                paragraph = R.string.pid_issuance_puk_redirect_to_ausweisapp_paragraph,
                banner = R.string.pid_issuance_puk_redirect_to_ausweisapp_banner,
                openAusweisAppButton = R.string.pid_issuance_puk_redirect_to_ausweisapp_prim_button,
                restartButton = R.string.pid_issuance_puk_redirect_to_ausweisapp_sec_button,
            )

            CardReaderFlowType.CHANGE_PIN -> EidBlockedTexts(
                title = R.string.eid_setup_puk_redirect_to_ausweisapp_title,
                paragraph = R.string.eid_setup_puk_redirect_to_ausweisapp_paragraph,
                banner = R.string.eid_setup_puk_redirect_to_ausweisapp_banner,
                openAusweisAppButton = R.string.eid_setup_puk_redirect_to_ausweisapp_prim_button,
                restartButton = R.string.eid_setup_puk_redirect_to_ausweisapp_sec_button,
            )
        }
    }
}

@ThemeModeWithGermanAndEnglishPreviews
@Composable
private fun EidBlockedViewPreview() {
    PreviewTheme {
        EidBlockedView(
            modifier = Modifier.fillMaxSize(),
            flowType = CardReaderFlowType.ISSUANCE,
        )
    }
}