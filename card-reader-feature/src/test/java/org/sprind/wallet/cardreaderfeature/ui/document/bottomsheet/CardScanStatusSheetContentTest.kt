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

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import eu.europa.ec.resourceslogic.R
import eu.europa.ec.testlogic.base.TestApplication
import eu.europa.ec.uilogic.component.preview.PreviewTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.sprind.wallet.cardreaderfeature.domain.CardScanStatus
import org.sprind.wallet.cardreaderfeature.domain.NfcAntennaPosition
import org.sprind.wallet.cardreaderfeature.ui.document.nfc.NfcScanReason

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = TestApplication::class)
class CardScanStatusSheetContentTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private fun setContent(scanReason: NfcScanReason, readingProgress: Int?) = composeRule.setContent {
        PreviewTheme {
            CardScanStatusSheetContent(
                status = CardScanStatus.IN_PROGRESS,
                antennaPosition = NfcAntennaPosition.MIDDLE,
                scanReason = scanReason,
                readingProgress = readingProgress,
                onCancelClick = {},
                onContinueClick = {},
                onRetryClick = {},
            )
        }
    }

    private fun percentage(value: Int) =
        composeRule.activity.getString(R.string.nfc_scanning_progress_percentage, value)

    @Test
    fun `an eID PIN read shows how far it is`() {
        setContent(NfcScanReason.EID_PIN, readingProgress = 40)

        composeRule.onNodeWithText(percentage(40)).assertExists()
    }

    @Test
    fun `a read without reported progress shows no percentage`() {
        setContent(NfcScanReason.EID_PIN, readingProgress = null)

        composeRule.onNodeWithText(percentage(0)).assertDoesNotExist()
    }

    @Test
    fun `a CAN read shows no percentage, as the SDK reports none for it`() {
        setContent(NfcScanReason.CAN, readingProgress = 0)

        composeRule.onNodeWithText(percentage(0)).assertDoesNotExist()
    }

    @Test
    fun `a transport PIN read shows no percentage`() {
        setContent(NfcScanReason.TRANSPORT_PIN, readingProgress = 0)

        composeRule.onNodeWithText(percentage(0)).assertDoesNotExist()
    }
}