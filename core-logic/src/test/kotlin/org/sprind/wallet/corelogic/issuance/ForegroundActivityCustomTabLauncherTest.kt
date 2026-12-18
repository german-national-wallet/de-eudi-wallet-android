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

package org.sprind.wallet.corelogic.issuance

import android.app.Activity
import android.app.Application
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import androidx.browser.customtabs.CustomTabsIntent
import androidx.browser.customtabs.CustomTabsService
import androidx.core.net.toUri
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
class ForegroundActivityCustomTabLauncherTest {

    private val application: Application = ApplicationProvider.getApplicationContext()

    private val subject = ForegroundActivityCustomTabLauncher(application) { BROWSER }

    @Test
    fun `the tab opens in the browser on top of the resumed activity, in its task`() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()

        subject.launch(AUTHORIZATION_URL.toUri())

        val intent = shadowOf(activity).nextStartedActivity
        assertCustomTab(intent)
        assertFalse(intent.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
        assertNull(shadowOf(application).nextStartedActivity)
    }

    @Test
    fun `without a resumed activity the tab opens in a task of its own`() {
        Robolectric.buildActivity(Activity::class.java).setup().pause()

        subject.launch(AUTHORIZATION_URL.toUri())

        val intent = shadowOf(application).nextStartedActivity
        assertCustomTab(intent)
        assertTrue(intent.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
    }

    @Test
    fun `without a browser nothing opens`() {
        val noBrowser = ForegroundActivityCustomTabLauncher(application) { null }

        assertThrows(ActivityNotFoundException::class.java) {
            noBrowser.launch(AUTHORIZATION_URL.toUri())
        }
        assertNull(shadowOf(application).nextStartedActivity)
    }

    @Test
    fun `without a default browser the authorization uses a browser that offers Custom Tabs`() {
        val component = ComponentName(CUSTOM_TABS_BROWSER, "$CUSTOM_TABS_BROWSER.CustomTabsService")
        shadowOf(application.packageManager).apply {
            addOrUpdateService(ServiceInfo().apply {
                packageName = component.packageName
                name = component.className
            })
            addIntentFilterForService(
                component,
                IntentFilter(CustomTabsService.ACTION_CUSTOM_TABS_CONNECTION),
            )
        }

        assertEquals(CUSTOM_TABS_BROWSER, authorizationBrowser(application.packageManager))
    }

    @Test
    fun `without any browser there is none to authorize in`() {
        assertNull(authorizationBrowser(application.packageManager))
    }

    private fun assertCustomTab(intent: Intent) {
        assertEquals(Intent.ACTION_VIEW, intent.action)
        assertEquals(AUTHORIZATION_URL.toUri(), intent.data)
        assertEquals(BROWSER, intent.`package`)
        assertTrue(intent.hasExtra(CustomTabsIntent.EXTRA_SESSION))
        assertEquals(
            CustomTabsIntent.SHARE_STATE_OFF,
            intent.getIntExtra(CustomTabsIntent.EXTRA_SHARE_STATE, -1),
        )
    }

    private companion object {
        const val AUTHORIZATION_URL = "https://issuer.example.com/authorize?request_uri=urn:par:1"
        const val BROWSER = "org.example.browser"
        const val CUSTOM_TABS_BROWSER = "org.example.customtabs"
    }
}