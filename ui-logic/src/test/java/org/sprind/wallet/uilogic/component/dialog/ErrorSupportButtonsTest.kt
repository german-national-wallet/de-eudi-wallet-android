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

package org.sprind.wallet.uilogic.component.dialog

import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import eu.europa.ec.resourceslogic.R
import eu.europa.ec.testlogic.base.TestApplication
import eu.europa.ec.uilogic.component.dialog.GenericErrorDialog
import eu.europa.ec.uilogic.component.dialog.GenericErrorDialogConfig
import eu.europa.ec.uilogic.component.preview.PreviewTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** "Contact d-you" hands the support form for the trace to the app's opener (a Custom Tab). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = TestApplication::class)
class ErrorSupportButtonsTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val openedForms = mutableListOf<Uri>()

    private fun string(id: Int) = composeRule.activity.getString(id)

    // Composed inside the real error dialog, as in the app.
    private fun setContent() = composeRule.setContent {
        PreviewTheme {
            CompositionLocalProvider(
                LocalErrorSupportActions provides ErrorSupportActions(
                    supportFormUri = { traceId -> supportFormUri(FORM_URL, traceId) },
                    openSupportForm = { openedForms += it },
                    sendDiagnosticReport = null,
                )
            ) {
                GenericErrorDialog(
                    GenericErrorDialogConfig(
                        titleRes = R.string.global_error_title,
                        bodyTextRes = R.string.global_error_paragraph,
                        traceId = TRACE_ID,
                    )
                )
            }
        }
    }

    @Test
    fun `contact d-you opens the support form for the trace`() {
        setContent()

        composeRule.onNodeWithText(string(R.string.global_error_sec_button)).performClick()

        assertEquals(listOf("$FORM_URL?trace_id=$TRACE_ID"), openedForms.map(Uri::toString))
    }

    private companion object {
        const val FORM_URL = "https://forms.example.org/form"
        const val TRACE_ID = "abc123"
    }
}
