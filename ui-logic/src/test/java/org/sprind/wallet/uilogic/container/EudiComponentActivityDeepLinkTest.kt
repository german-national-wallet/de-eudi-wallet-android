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

package org.sprind.wallet.uilogic.container

import android.content.Intent
import android.os.Bundle
import android.os.Looper
import androidx.activity.compose.setContent
import androidx.core.net.toUri
import androidx.core.os.bundleOf
import androidx.navigation.compose.composable
import androidx.navigation.compose.navigation
import androidx.navigation.navDeepLink
import eu.europa.ec.businesslogic.config.ConfigLogic
import eu.europa.ec.corelogic.util.CoreActions
import eu.europa.ec.uilogic.BuildConfig
import eu.europa.ec.uilogic.config.ConfigUILogic
import eu.europa.ec.uilogic.container.EudiComponentActivity
import eu.europa.ec.uilogic.navigation.CommonScreens
import eu.europa.ec.uilogic.navigation.DashboardScreens
import eu.europa.ec.uilogic.navigation.ModuleRoute
import eu.europa.ec.uilogic.navigation.RouterHost
import eu.europa.ec.uilogic.navigation.RouterHostImpl
import eu.europa.ec.uilogic.navigation.Screen
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.android.ext.koin.androidContext
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import org.mockito.Answers
import org.mockito.Mockito.mock
import org.mockito.kotlin.any
import org.mockito.kotlin.eq
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.sprind.wallet.analyticslogic.controller.Telemetry
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Regression for BBVDP-28 / WD-5468: a link the wallet does not accept, delivered to a cold-started
 * activity, must be rejected before the NavHost can match it against a `navDeepLink`.
 * Otherwise a logged-out wallet lands on post-auth routes, and routes with a required config
 * argument crash on the attacker's value.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class)
class EudiComponentActivityDeepLinkTest {

    private val telemetry: Telemetry = mock()
    private lateinit var routerHost: RouterHost

    @Before
    fun setUp() {
        visitedRoutes.clear()
        val configUiLogic: ConfigUILogic = mock()
        whenever(configUiLogic.dashboardScreenIdentifier).thenReturn(DashboardScreens.Dashboard)
        whenever(configUiLogic.issuanceScreenIdentifier).thenReturn(DashboardScreens.Dashboard)
        routerHost = RouterHostImpl(configUiLogic, telemetry)

        startKoin {
            androidContext(RuntimeEnvironment.getApplication())
            modules(
                module {
                    single { routerHost }
                    single { telemetry }
                    single<ConfigLogic> { mock(ConfigLogic::class.java, Answers.RETURNS_DEEP_STUBS) }
                }
            )
        }
    }

    @After
    fun tearDown() {
        stopKoin()
    }

    @Test
    fun `cold-boot internal deep link to a post-auth route is not navigated`() {
        coldLaunch("${INTERNAL_SCHEME}${DashboardScreens.Dashboard.screenName}")

        assertStillOnStartup()
        assertRejected()
    }

    @Test
    fun `cold-boot internal deep link with an invalid config argument does not reach the route`() {
        coldLaunch("${INTERNAL_SCHEME}${CommonScreens.Biometric.screenName}?biometricConfig=x")

        assertStillOnStartup()
        assertRejected()
    }

    @Test
    fun `warm internal deep link is rejected without navigating`() {
        val controller = coldLaunch(uri = null)

        controller.newIntent(viewIntent("${INTERNAL_SCHEME}${DashboardScreens.Dashboard.screenName}"))
        shadowOf(Looper.getMainLooper()).idle()

        assertStillOnStartup()
        assertRejected()
    }

    /**
     * The NavController also builds a back stack from the deepLinkIds/deepLinkExtras extras of the
     * launch intent, without any URI or navDeepLink. Compose destination ids are the hash of their
     * route, so any app can address a screen this way.
     */
    @Test
    fun `cold-boot nav deep-link extras cannot build a post-auth back stack`() {
        coldLaunch(
            launchIntent().putExtra(
                DEEP_LINK_IDS_EXTRA,
                intArrayOf(ROOT_GRAPH_ID, destinationId(DashboardScreens.Dashboard))
            )
        )

        assertStillOnStartup()
    }

    @Test
    fun `cold-boot nav deep-link extras cannot inject a config argument`() {
        coldLaunch(
            launchIntent()
                .putExtra(
                    DEEP_LINK_IDS_EXTRA,
                    intArrayOf(ROOT_GRAPH_ID, destinationId(CommonScreens.Biometric))
                )
                .putExtra(DEEP_LINK_EXTRAS_EXTRA, bundleOf("biometricConfig" to "x"))
        )

        assertStillOnStartup()
    }

    /**
     * An OpenID4VCI redirect that cold-starts the wallet (process killed during browser auth) is
     * accepted, and must still reach the nav graph: it is cached and handed to the current back-stack
     * entry. Guards any reordering of the cold-boot handling against running before the NavController
     * exists.
     */
    @Test
    fun `cold-boot issuance redirect is cached and handed to the nav graph`() {
        val redirect = "${BuildConfig.ISSUE_AUTHORIZATION_DEEPLINK}?code=abc&state=xyz"

        val activity = coldLaunch(redirect).get()

        assertEquals(redirect.toUri(), activity.pendingDeepLink)
        verify(telemetry).logEvent(eq("issuance.resume.cold_boot_drop"), any())
        assertEquals(
            redirect,
            routerHost.getNavController().currentBackStackEntry
                ?.savedStateHandle
                ?.get<String>(CoreActions.INTERRUPTED_ISSUANCE_REDIRECT_KEY)
        )
        assertTrue(visitedRoutes.none { it in PROTECTED_ROUTES }, "Visited: $visitedRoutes")
    }

    private fun coldLaunch(uri: String?) = coldLaunch(uri?.let(::viewIntent) ?: launchIntent())

    private fun coldLaunch(intent: Intent) =
        Robolectric.buildActivity(DeepLinkTestActivity::class.java, intent)
            .setup()
            .also { shadowOf(Looper.getMainLooper()).idle() }

    private fun launchIntent() = Intent(RuntimeEnvironment.getApplication(), DeepLinkTestActivity::class.java)

    private fun viewIntent(uri: String) =
        Intent(Intent.ACTION_VIEW, uri.toUri())
            .setClass(RuntimeEnvironment.getApplication(), DeepLinkTestActivity::class.java)

    private fun assertStillOnStartup() {
        assertTrue(
            visitedRoutes.none { it in PROTECTED_ROUTES },
            "Navigated to a protected route: $visitedRoutes"
        )
        assertEquals(STARTUP_ROUTE, routerHost.getNavController().currentDestination?.route)
    }

    private fun assertRejected() {
        verify(telemetry).logEvent(eq("deeplink.rejected"), any())
    }

    /** How Compose Navigation derives a destination id from its route. */
    private fun destinationId(screen: Screen) =
        "android-app://androidx.navigation/${screen.screenRoute}".hashCode()

    /** Mirrors how the feature graphs register their routes on the wallet's own scheme. */
    class DeepLinkTestActivity : EudiComponentActivity() {
        override fun onCreate(savedInstanceState: Bundle?) {
            super.onCreate(savedInstanceState)
            setContent {
                Content(intent) {
                    navigation(
                        startDestination = STARTUP_ROUTE,
                        route = ModuleRoute.StartupModule.route
                    ) {
                        composable(STARTUP_ROUTE) { visitedRoutes += STARTUP_ROUTE }
                    }
                    protectedRoute(DashboardScreens.Dashboard)
                    protectedRoute(CommonScreens.Biometric)
                }
            }
        }

        private fun androidx.navigation.NavGraphBuilder.protectedRoute(screen: Screen) {
            composable(
                route = screen.screenRoute,
                deepLinks = listOf(navDeepLink { uriPattern = INTERNAL_SCHEME + screen.screenRoute })
            ) { visitedRoutes += screen.screenRoute }
        }
    }

    private companion object {
        const val STARTUP_ROUTE = "TEST_STARTUP"

        // The root NavHost graph has no route, so its id is 0.
        const val ROOT_GRAPH_ID = 0

        // The extras NavController.handleDeepLink reads, spelled out as another app would send them.
        const val DEEP_LINK_IDS_EXTRA = "android-support-nav:controller:deepLinkIds"
        const val DEEP_LINK_EXTRAS_EXTRA = "android-support-nav:controller:deepLinkExtras"

        // The wallet no longer registers this scheme or any navDeepLink; the test graph registers
        // both, so the launch ordering stays guarded if a registration is ever added back.
        const val INTERNAL_SCHEME = "eudi-wallet://"
        val PROTECTED_ROUTES = setOf(
            DashboardScreens.Dashboard.screenRoute,
            CommonScreens.Biometric.screenRoute,
        )
        val visitedRoutes = mutableListOf<String>()
    }
}
