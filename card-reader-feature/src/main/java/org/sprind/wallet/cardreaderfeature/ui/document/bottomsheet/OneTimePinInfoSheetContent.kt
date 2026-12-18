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

package org.sprind.wallet.cardreaderfeature.ui.document.bottomsheet

import androidx.compose.foundation.layout.fillMaxWidth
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
import eu.europa.ec.uilogic.component.utils.SIZE_LARGE
import eu.europa.ec.uilogic.component.wrap.ButtonType
import org.sprind.wallet.uilogic.component.ExternalLinkButton

/**
 * What the one-time PIN is, opened from the last try warning of the PIN change, and where the card
 * PIN is set instead when the PIN letter is gone.
 *
 * @param onSearchCitizenOfficeClick opens the office finder, which leaves the app.
 * @param onCloseClick dismisses the sheet.
 */
@Composable
fun OneTimePinInfoSheetContent(
    onSearchCitizenOfficeClick: () -> Unit,
    onCloseClick: () -> Unit,
) {
    ExplanationSheet(
        header = ExplanationSheetHeader(
            icon = AppIcons.Help,
            title = stringResource(R.string.eid_setup_sheet_one_time_pin_title),
            markSize = SIZE_LARGE.dp,
        ),
        onCloseClick = onCloseClick,
        primaryAction = {
            ExternalLinkButton(
                type = ButtonType.PRIMARY,
                textRes = R.string.global_office_button,
                onClick = onSearchCitizenOfficeClick,
            )
        },
    ) {
        Text(
            modifier = Modifier.fillMaxWidth(),
            text = stringResource(R.string.eid_setup_sheet_one_time_pin_paragraph),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

@ThemeModeWithGermanAndEnglishPreviews
@Composable
private fun OneTimePinInfoSheetContentPreview() {
    PreviewTheme {
        OneTimePinInfoSheetContent(
            onSearchCitizenOfficeClick = {},
            onCloseClick = {},
        )
    }
}