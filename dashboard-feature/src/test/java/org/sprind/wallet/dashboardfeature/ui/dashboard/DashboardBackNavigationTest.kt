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

package org.sprind.wallet.dashboardfeature.ui.dashboard

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import eu.europa.ec.dashboardfeature.ui.dashboard.MainScreen
import eu.europa.ec.dashboardfeature.ui.dashboard.State
import eu.europa.ec.testlogic.base.TestApplication
import eu.europa.ec.uilogic.component.preview.PreviewTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Regression test: the dashboard used to swallow the system back press, because
 * ContentScreen always registers a BackHandler and the dashboard gave it no onBack.
 * Back on the dashboard must reach the screen's onBack, which sends the app to the background.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = TestApplication::class)
class DashboardBackNavigationTest {

    @get:Rule
    val composeTestRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun systemBackOnDashboardInvokesOnBack() {
        var backInvocations = 0

        composeTestRule.setContent {
            PreviewTheme {
                MainScreen(
                    state = State(isLoading = false, pidDocument = null),
                    onEventSend = {},
                    onBottomNavigationTabSelected = {},
                    onBack = { backInvocations++ },
                )
            }
        }

        composeTestRule.runOnUiThread {
            composeTestRule.activity.onBackPressedDispatcher.onBackPressed()
        }
        composeTestRule.waitForIdle()

        assertEquals(1, backInvocations)
    }
}
