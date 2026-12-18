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

package org.sprind.wallet.commonfeature.navigation

import eu.europa.ec.eudi.openid4vci.CredentialConfigurationIdentifier
import kotlinx.serialization.json.Json
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CardReaderIssuanceRouteTest {

    private val credentialTypes = setOf(
        CredentialConfigurationIdentifier("pid-sd-jwt"),
        CredentialConfigurationIdentifier("pid-mso-mdoc"),
    )

    @Test
    fun `the credential types written for the route are read back`() {
        assertEquals(credentialTypes, credentialTypesFromArg(Json.encodeToString(credentialTypes)))
    }

    @Test
    fun `an absent argument yields no credential types`() {
        assertTrue(credentialTypesFromArg(null).isEmpty())
    }

    @Test
    fun `an empty argument yields no credential types`() {
        assertTrue(credentialTypesFromArg("").isEmpty())
    }

    @Test
    fun `a malformed argument yields no credential types`() {
        assertTrue(credentialTypesFromArg("not json").isEmpty())
        assertTrue(credentialTypesFromArg("{\"a\":1}").isEmpty())
    }
}
