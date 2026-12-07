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
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.performClick
import eu.europa.ec.resourceslogic.R
import eu.europa.ec.testlogic.base.TestApplication
import eu.europa.ec.uilogic.component.preview.PreviewTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.sprind.wallet.cardreaderfeature.ui.document.read.Event.BottomSheet.UpdateBottomSheetState
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = TestApplication::class)
class CardReaderStickyButtonsTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val events = mutableListOf<Event>()

    private fun eidFunctionLink() = hasText(
        composeRule.activity.getString(R.string.pid_issuance_onboarding_cards_tert_button)
    )

    private fun setContent() = composeRule.setContent {
        PreviewTheme {
            CardReaderStickyButtons(
                padding = PaddingValues(),
                state = State(),
                locale = Locale.ENGLISH,
                onEventSend = { events += it },
            )
        }
    }

    @Test
    fun `the eID function link on the card question opens its explanation sheet`() {
        setContent()

        composeRule.onNode(eidFunctionLink()).performClick()

        assertEquals(listOf<Event>(UpdateBottomSheetState(isOpen = true)), events)
    }

    @Test
    fun `the eID function link is announced as a button`() {
        setContent()

        composeRule.onNode(eidFunctionLink())
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
    }
}