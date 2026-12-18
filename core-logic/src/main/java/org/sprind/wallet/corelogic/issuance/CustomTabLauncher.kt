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
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import androidx.browser.customtabs.CustomTabsIntent
import androidx.browser.customtabs.CustomTabsService
import androidx.core.net.toUri
import java.lang.ref.WeakReference

/**
 * Opens a page in a Custom Tab over the wallet. Used for issuer authorization and for the support
 * form of error dialogs, so its browser policy applies to both.
 */
fun interface CustomTabLauncher {
    fun launch(uri: Uri)
}

/**
 * Opens the Custom Tab on top of the wallet's resumed activity, in the wallet's own task. The
 * authorization redirect then brings the single-task main activity back and closes the tab with it.
 * Without a resumed activity the tab opens in a task of its own.
 *
 * The tab is pinned to a browser, so no other app that handles https links can take the page: the
 * user's default browser, as a Custom Tab if it offers them and otherwise as the full browser (with
 * its address bar, as RFC 8252 asks), or without a default, a browser that offers Custom Tabs.
 *
 * Created when the app starts, so that no resumed activity is missed.
 */
class ForegroundActivityCustomTabLauncher(
    private val application: Application,
    private val browserPackage: () -> String? = { authorizationBrowser(application.packageManager) },
) : CustomTabLauncher {

    @Volatile
    private var resumedActivity: WeakReference<Activity>? = null

    init {
        application.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityResumed(activity: Activity) {
                resumedActivity = WeakReference(activity)
            }

            override fun onActivityPaused(activity: Activity) {
                if (resumedActivity?.get() === activity) resumedActivity = null
            }

            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
            override fun onActivityStarted(activity: Activity) = Unit
            override fun onActivityStopped(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        })
    }

    override fun launch(uri: Uri) {
        val browser = browserPackage() ?: throw ActivityNotFoundException("No browser to open the page in")
        val customTab = CustomTabsIntent.Builder()
            .setShowTitle(true)
            .setShareState(CustomTabsIntent.SHARE_STATE_OFF)
            .build()
        customTab.intent.setPackage(browser)
        val activity = resumedActivity?.get()
        if (activity != null) {
            customTab.launchUrl(activity, uri)
        } else {
            customTab.intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            customTab.launchUrl(application, uri)
        }
    }
}

/**
 * The browser to authorize in: the default browser, or without one, the first browser that offers
 * Custom Tabs. Null when there is neither.
 */
internal fun authorizationBrowser(packageManager: PackageManager): String? =
    defaultBrowser(packageManager)
        ?: packageManager.queryIntentServices(Intent(CustomTabsService.ACTION_CUSTOM_TABS_CONNECTION), 0)
            .firstOrNull()?.serviceInfo?.packageName

private fun defaultBrowser(packageManager: PackageManager): String? =
    packageManager.resolveActivity(
        Intent(Intent.ACTION_VIEW, "https://".toUri()).addCategory(Intent.CATEGORY_BROWSABLE),
        PackageManager.MATCH_DEFAULT_ONLY,
    )?.activityInfo?.packageName
        // Without a default, the system's chooser resolves instead.
        ?.takeIf { it != "android" }