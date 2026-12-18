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
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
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
import org.sprind.wallet.cardreaderfeature.domain.CardReaderFlowType
import org.sprind.wallet.cardreaderfeature.ui.document.read.Event.BottomSheet.UpdateBottomSheetState
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = TestApplication::class)
class PinBlockedRoutesTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val events = mutableListOf<Event>()

    private fun text(@StringRes res: Int) = hasText(composeRule.activity.getString(res))

    private fun stateOn(step: ReadCardScreenStep, flowType: CardReaderFlowType) =
        State().withStep(step = step, flowType = flowType)

    @OptIn(ExperimentalMaterial3Api::class)
    private fun setScreen(
        step: ReadCardScreenStep,
        flowType: CardReaderFlowType = CardReaderFlowType.ISSUANCE,
        isBottomSheetOpen: Boolean = false,
    ) {
        val state = stateOn(step, flowType).copy(isBottomSheetOpen = isBottomSheetOpen)
        composeRule.setContent {
            PreviewTheme {
                CardReaderRouteScreen(
                    route = state.currentRoute,
                    state = state,
                    locale = Locale.ENGLISH,
                    bottomSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
                    onEventSend = { events += it },
                )
            }
        }
    }

    private fun setButtons(
        step: ReadCardScreenStep,
        flowType: CardReaderFlowType = CardReaderFlowType.ISSUANCE,
    ) {
        val state = stateOn(step, flowType)
        composeRule.setContent {
            PreviewTheme {
                CardReaderStickyButtons(
                    padding = PaddingValues(),
                    state = state,
                    locale = Locale.ENGLISH,
                    onEventSend = { events += it },
                )
            }
        }
    }

    @Test
    fun `the last try warning announces its title as a heading`() {
        setScreen(ReadCardScreenStep.LastTryPin)

        composeRule.onNode(text(R.string.pid_issuance_card_pin_last_retry_intro_title)).assert(isHeading())
        composeRule.onNode(text(R.string.pid_issuance_card_pin_last_retry_intro_paragraph)).assertExists()
    }

    @Test
    fun `the last try warning moves on to the card PIN entry`() {
        setButtons(ReadCardScreenStep.LastTryPin)

        composeRule.onNode(text(R.string.pid_issuance_card_pin_last_retry_intro_prim_button)).performClick()

        assertEquals(listOf<Event>(Event.OnEnterLastTryPinClick), events)
    }

    @Test
    fun `the last try warning of a PIN change speaks of the one-time PIN`() {
        setScreen(ReadCardScreenStep.LastTryPin, flowType = CardReaderFlowType.CHANGE_PIN)

        composeRule.onNode(text(R.string.eid_setup_one_time_last_retry_intro_title)).assert(isHeading())
        composeRule.onNode(text(R.string.eid_setup_one_time_last_retry_intro_paragraph)).assertExists()
    }

    @Test
    fun `the last try warning of a PIN change explains the one-time PIN in its sheet`() {
        setScreen(
            ReadCardScreenStep.LastTryPin,
            flowType = CardReaderFlowType.CHANGE_PIN,
            isBottomSheetOpen = true,
        )

        composeRule.onNode(text(R.string.eid_setup_sheet_one_time_pin_title)).assert(isHeading())
        composeRule.onNode(text(R.string.global_office_button)).performClick()

        assertEquals(listOf<Event>(Event.OnSearchCitizenOfficeButtonClick(Locale.ENGLISH)), events)
    }

    @Test
    fun `the last try warning of a PIN change describes where the one-time PIN is`() {
        setScreen(ReadCardScreenStep.LastTryPin, flowType = CardReaderFlowType.CHANGE_PIN)

        composeRule.onNodeWithContentDescription(
            composeRule.activity.getString(R.string.content_description_one_time_pin_last_try)
        ).assertExists()
    }

    @Test
    fun `the last try warning of a PIN change moves on to the one-time PIN and explains it`() {
        setButtons(ReadCardScreenStep.LastTryPin, flowType = CardReaderFlowType.CHANGE_PIN)

        composeRule.onNode(text(R.string.eid_setup_one_time_last_retry_intro_prim_button)).performClick()
        composeRule.onNode(text(R.string.eid_setup_one_time_last_retry_intro_sec_button)).performClick()

        assertEquals(
            listOf(Event.OnEnterLastTryPinClick, UpdateBottomSheetState(isOpen = true)),
            events,
        )
    }

    @Test
    fun `the last try warning explains the card PIN in its sheet`() {
        setButtons(ReadCardScreenStep.LastTryPin)

        composeRule.onNode(text(R.string.pid_issuance_card_pin_last_retry_intro_sec_button)).performClick()

        assertEquals(listOf<Event>(UpdateBottomSheetState(isOpen = true)), events)
    }

    @Test
    fun `the CAN success screen moves on to the last try warning`() {
        setButtons(ReadCardScreenStep.EnterCanSuccess)

        composeRule.onNode(text(R.string.pid_issuance_can_success_prim_button)).performClick()

        assertEquals(listOf<Event>(Event.OnContinueToLastTryClick), events)
    }

    @Test
    fun `the blocked screen announces its title as a heading and says to come back`() {
        setScreen(ReadCardScreenStep.EidBlocked)

        composeRule.onNode(text(R.string.pid_issuance_puk_redirect_to_ausweisapp_title)).assert(isHeading())
        composeRule.onNode(text(R.string.pid_issuance_puk_redirect_to_ausweisapp_paragraph)).assertExists()
        composeRule.onNode(text(R.string.pid_issuance_puk_redirect_to_ausweisapp_banner)).assertExists()
    }

    @Test
    fun `the blocked screen opens the AusweisApp and starts the eID flow over`() {
        setButtons(ReadCardScreenStep.EidBlocked)

        composeRule.onNode(text(R.string.pid_issuance_puk_redirect_to_ausweisapp_prim_button))
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
            .performClick()
        composeRule.onNode(text(R.string.pid_issuance_puk_redirect_to_ausweisapp_sec_button)).performClick()

        assertEquals(
            listOf(Event.OnOpenAusweisAppClick, Event.OnRestartAfterPinBlockedClick),
            events,
        )
    }

    @Test
    fun `the blocked screen of a PIN change speaks of the one-time PIN`() {
        setScreen(ReadCardScreenStep.EidBlocked, flowType = CardReaderFlowType.CHANGE_PIN)

        composeRule.onNode(text(R.string.eid_setup_puk_redirect_to_ausweisapp_title)).assertExists()
    }

    @Test
    fun `the blocked screen of a PIN change starts the eID flow over`() {
        setButtons(ReadCardScreenStep.EidBlocked, flowType = CardReaderFlowType.CHANGE_PIN)

        composeRule.onNode(text(R.string.eid_setup_puk_redirect_to_ausweisapp_sec_button)).performClick()

        assertEquals(listOf<Event>(Event.OnRestartAfterPinBlockedClick), events)
    }
}