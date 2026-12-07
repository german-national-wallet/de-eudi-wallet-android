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

package org.sprind.wallet.cardreaderfeature.ui.document.read

import androidx.activity.ComponentActivity
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import eu.europa.ec.resourceslogic.R
import eu.europa.ec.testlogic.base.TestApplication
import eu.europa.ec.uilogic.component.preview.PreviewTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.sprind.wallet.cardreaderfeature.domain.CardReaderRoute
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = TestApplication::class)
class CardReaderRouteScreenTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private fun eidFunctionSheetTitle() = hasText(
        composeRule.activity.getString(R.string.pid_issuance_eid_function_info_title)
    )

    @OptIn(ExperimentalMaterial3Api::class)
    private fun setCardQuestion(isBottomSheetOpen: Boolean) = composeRule.setContent {
        PreviewTheme {
            CardReaderRouteScreen(
                route = CardReaderRoute.ONBOARDING_CARD,
                state = State(isBottomSheetOpen = isBottomSheetOpen),
                locale = Locale.ENGLISH,
                bottomSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
                onEventSend = {},
            )
        }
    }

    @Test
    fun `the card question shows the eID function sheet once the sheet is open`() {
        setCardQuestion(isBottomSheetOpen = true)

        composeRule.onNode(eidFunctionSheetTitle()).assertExists()
    }

    @Test
    fun `the card question keeps the eID function sheet hidden until it is opened`() {
        setCardQuestion(isBottomSheetOpen = false)

        composeRule.onNode(eidFunctionSheetTitle()).assertDoesNotExist()
    }
}