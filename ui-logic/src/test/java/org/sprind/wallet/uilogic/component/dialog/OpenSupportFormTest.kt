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

import android.content.ActivityNotFoundException
import android.content.Intent
import androidx.activity.ComponentActivity
import androidx.core.net.toUri
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.sprind.wallet.corelogic.issuance.CustomTabLauncher
import kotlin.test.assertEquals
import kotlin.test.assertNull

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class OpenSupportFormTest {

    private val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
    private val form = "https://forms.example.org/form?trace_id=abc123".toUri()

    @Test
    fun `the form opens in a custom tab`() {
        val launched = mutableListOf<String>()

        activity.openSupportForm(launcher = { launched += it.toString() }, uri = form)

        assertEquals(listOf(form.toString()), launched)
        assertNull(shadowOf(activity).nextStartedActivity)
    }

    @Test
    fun `without a browser for a custom tab the form is handed to whatever opens it`() {
        val noBrowser = CustomTabLauncher { throw ActivityNotFoundException("No browser") }

        activity.openSupportForm(launcher = noBrowser, uri = form)

        val started = shadowOf(activity).nextStartedActivity
        assertEquals(Intent.ACTION_VIEW, started.action)
        assertEquals(form, started.data)
    }
}
