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

import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertNull

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SupportFormUriTest {

    @Test
    fun `the trace id is appended as a query parameter`() {
        assertEquals(
            "https://forms.example.org/form?trace_id=abc123",
            supportFormUri("https://forms.example.org/form", "abc123").toString(),
        )
    }

    @Test
    fun `an existing query is kept`() {
        assertEquals(
            "https://forms.example.org/form?lang=de&trace_id=abc123",
            supportFormUri("https://forms.example.org/form?lang=de", "abc123").toString(),
        )
    }

    @Test
    fun `a blank or non-web link gives no form`() {
        assertNull(supportFormUri("", "abc123"))
        assertNull(supportFormUri("javascript:alert(1)", "abc123"))
        assertNull(supportFormUri("PLACEHOLDER_SUPPORT_FORM_LINK", "abc123"))
    }
}