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

package org.sprind.wallet.commonfeature.ui.relyingpartydetails

import androidx.navigation.NavHostController
import androidx.navigation.compose.ComposeNavigator
import androidx.navigation.compose.composable
import androidx.navigation.createGraph
import androidx.navigation.toRoute
import androidx.test.core.app.ApplicationProvider
import eu.europa.ec.testlogic.base.TestApplication
import kotlinx.serialization.Serializable
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * [RelyingPartyDetails] is its screen's navigation route, registered without a type map, so every
 * one of its arguments has to be a type Navigation carries on its own, and survive URL encoding.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = TestApplication::class)
class RelyingPartyDetailsRouteTest {

    @Test
    fun `a relying party's details survive the navigation to its screen`() {
        val navController = NavHostController(ApplicationProvider.getApplicationContext()).apply {
            navigatorProvider.addNavigator(ComposeNavigator())
        }
        navController.graph = navController.createGraph(startDestination = RouteStart) {
            composable<RouteStart> {}
            composable<RelyingPartyDetails> {}
        }
        val details = RelyingPartyDetails(
            title = "Example Service & Co.",
            name = "Example Service GmbH",
            country = "DE",
            identifier = "LEIXG-529900T8BM49AURSDO55",
            supervisoryAuthorityUri = "https://authority.example.invalid/complaint?lang=de&x=1",
        )

        navController.navigate(details)

        assertEquals(details, checkNotNull(navController.currentBackStackEntry).toRoute<RelyingPartyDetails>())
    }
}

@Serializable
internal data object RouteStart
