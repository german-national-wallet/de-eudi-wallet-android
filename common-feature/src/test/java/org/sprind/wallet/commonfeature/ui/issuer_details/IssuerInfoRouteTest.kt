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

package org.sprind.wallet.commonfeature.ui.issuer_details

import androidx.navigation.NavHostController
import androidx.navigation.compose.ComposeNavigator
import androidx.navigation.compose.composable
import androidx.navigation.createGraph
import androidx.navigation.toRoute
import androidx.test.core.app.ApplicationProvider
import eu.europa.ec.commonfeature.model.DocumentType
import eu.europa.ec.commonfeature.ui.issuer_details.model.EidCertificateDetails
import eu.europa.ec.commonfeature.ui.issuer_details.model.IssuerInfo
import eu.europa.ec.testlogic.base.TestApplication
import kotlinx.serialization.Serializable
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * [IssuerInfo] is the issuer screen's navigation route, registered without a type map, so every one
 * of its arguments has to be a type Navigation carries on its own.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = TestApplication::class)
class IssuerInfoRouteTest {

    @Test
    fun `the eID provider's details survive the navigation to the issuer screen`() {
        val navController = NavHostController(ApplicationProvider.getApplicationContext()).apply {
            navigatorProvider.addNavigator(ComposeNavigator())
        }
        navController.graph = navController.createGraph(startDestination = Start) {
            composable<Start> {}
            composable<IssuerInfo> {}
        }

        navController.navigate(EID_PROVIDER)

        val route = checkNotNull(navController.currentBackStackEntry).toRoute<IssuerInfo>()
        assertEquals(EID_PROVIDER, route)
        assertEquals(EID_PROVIDER.eidCertificate, route.eidCertificate)
    }
}

@Serializable
internal data object Start

private val EID_PROVIDER = IssuerInfo(
    issuerName = "PID Provider",
    documentType = DocumentType.PID,
    eidCertificate = EidCertificateDetails(
        subjectUrl = "https://pid.example",
        issuerName = "Document Verifier",
        issuerUrl = null,
        termsOfUsage = "Data protection officer\nStreet 1",
        validFromEpochMillis = 1_767_225_600_000,
        validUntilEpochMillis = 1_798_675_200_000,
    ),
)
