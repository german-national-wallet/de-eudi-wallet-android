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

package org.sprind.wallet.cardreaderfeature.ui.document.onboarding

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
import eu.europa.ec.uilogic.component.preview.PreviewTheme
import eu.europa.ec.uilogic.component.preview.ThemeModeWithGermanAndEnglishPreviews
import eu.europa.ec.uilogic.component.utils.SPACING_MEDIUM
import org.sprind.wallet.uilogic.component.ContentTemplateBody
import org.sprind.wallet.uilogic.component.ContentTemplateConfig
import org.sprind.wallet.uilogic.component.ContentTemplateDefaults
import org.sprind.wallet.uilogic.component.ProvideContentTemplateStyle

/**
 * A dead end of the onboarding questions: without a suitable ID card, or without a PIN letter or
 * with the card PIN forgotten, only a citizen's office can help. The screen says so and offers the
 * office finder, which is the only way on from here.
 *
 * The cityscape the designs put above the text is not part of this body: it spans the screen and
 * reaches behind the status bar, so the route draws it as its toolbar instead, see
 * [org.sprind.wallet.cardreaderfeature.ui.document.read.CardReaderToolbar]. The office finder lives
 * in the flow's sticky bottom bar, see
 * [org.sprind.wallet.cardreaderfeature.ui.document.read.CardReaderStickyButtons].
 */
@Composable
fun CitizenOfficeInfoView(
    modifier: Modifier,
    @StringRes titleRes: Int,
    @StringRes bodyRes: Int,
) {
    ProvideContentTemplateStyle(
        style = ContentTemplateDefaults.style.copy(
            titleTextStyle = MaterialTheme.typography.titleMedium,
            bodyTextStyle = MaterialTheme.typography.bodyLarge,
        ),
    ) {
        ContentTemplateBody(
            modifier = modifier.padding(top = SPACING_MEDIUM.dp),
            templateConfig = ContentTemplateConfig(verticalSpacing = SPACING_MEDIUM.dp),
            title = { Text(text = stringResource(titleRes)) },
            body = { Text(text = stringResource(bodyRes)) },
        )
    }
}

@ThemeModeWithGermanAndEnglishPreviews
@Composable
private fun CitizenOfficeInfoViewPreview() {
    PreviewTheme {
        CitizenOfficeInfoView(
            modifier = Modifier.fillMaxSize(),
            titleRes = R.string.pid_issuance_no_card_available_info_title,
            bodyRes = R.string.pid_issuance_no_card_available_info_paragraph,
        )
    }
}