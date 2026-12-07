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

package org.sprind.wallet.dashboardfeature.ui.documentdetail

import eu.europa.ec.resourceslogic.R
import org.junit.Test
import kotlin.test.assertEquals

class DeleteDialogTextsTest {

    @Test
    fun `given the PID, then the PID texts are used`() {
        assertEquals(
            DeleteDialogTexts(
                title = R.string.pid_inspection_dialog_delete_pid_title,
                body = R.string.pid_inspection_dialog_delete_pid_paragraph,
                confirm = R.string.pid_inspection_dialog_delete_pid_prim_button,
                dismiss = R.string.pid_inspection_dialog_delete_pid_sec_button,
            ),
            deleteDialogTexts(isPid = true),
        )
    }

    @Test
    fun `given an EAA, then the EAA texts are used`() {
        assertEquals(
            DeleteDialogTexts(
                title = R.string.eaa_inspection_dialog_delete_eaa_title,
                body = R.string.eaa_inspection_dialog_delete_eaa_paragraph,
                confirm = R.string.eaa_inspection_dialog_delete_eaa_prim_button,
                dismiss = R.string.eaa_inspection_dialog_delete_eaa_sec_button,
            ),
            deleteDialogTexts(isPid = false),
        )
    }
}
