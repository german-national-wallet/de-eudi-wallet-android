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

package org.sprind.wallet.businesslogic.util

import android.util.Log
import eu.europa.ec.businesslogic.BuildConfig
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RedactedKeysTest {

    @Test
    fun `dev and sandbox hide only the known secrets`() {
        listOf(BuildConfig.FLAVOR_NAME_DEV, BuildConfig.FLAVOR_NAME_SANDBOX).forEach { flavor ->
            assertTrue(RedactedKeys.isRedacted("X-Auth-Token", flavor))
            assertTrue(RedactedKeys.isRedacted("Authorization", flavor))
            assertTrue(RedactedKeys.isRedacted("access_token", flavor))
            assertFalse(RedactedKeys.isRedacted("mdvm-token", flavor))
            assertFalse(RedactedKeys.isRedacted("family_name", flavor))
            assertFalse(RedactedKeys.isRedacted("Content-Type", flavor))
        }
    }

    @Test
    fun `staging and production show only the allowed keys`() {
        listOf(BuildConfig.FLAVOR_NAME_STAGING, BuildConfig.FLAVOR_NAME_PRODUCTION).forEach { flavor ->
            assertTrue(RedactedKeys.isRedacted("access_token", flavor))
            assertTrue(RedactedKeys.isRedacted("family_name", flavor))
            assertTrue(RedactedKeys.isRedacted("", flavor))
            assertFalse(RedactedKeys.isRedacted("wi_device_class", flavor))
            assertFalse(RedactedKeys.isRedacted("Content-Type", flavor))
        }
    }

    @Test
    fun `export shows only the allowed keys whatever the flavor`() {
        listOf("X-Auth-Token", "Authorization", "Set-Cookie", "access_token", "family_name")
            .forEach { assertTrue(RedactedKeys.isRedactedForExport(it), it) }
        listOf(
            "Content-Type",
            "traceparent",
            "mdvm-token",
            "MDVM_WI_ID",
            "rwsca-account-id",
            "wpb_auth_challenge",
            "pns_auth_challenge",
            "wi_mdvm_auth_pop",
            "rp_client_id",
        ).forEach { assertFalse(RedactedKeys.isRedactedForExport(it), it) }
    }

    @Test
    fun `only known secrets count as secret`() {
        assertTrue(RedactedKeys.isSecret("apiKey"))
        assertTrue(RedactedKeys.isSecret("Proofs"))
        assertFalse(RedactedKeys.isSecret("data"))
    }

    @Test
    fun `the WPB revocation code is hidden on every flavor`() {
        // Anyone holding it can revoke the wallet; the register response carries it.
        assertTrue(RedactedKeys.isSecret("wpb_wi_revocation_code"))
    }

    @Test
    fun `the WPB encryption public key is shown in exported reports`() {
        assertFalse(RedactedKeys.isRedactedForExport("wi_wpb_enc_pubk"))
    }

    @Test
    fun `the WI ephemeral RWSCA encryption public key is shown in exported reports`() {
        assertFalse(RedactedKeys.isRedactedForExport("wi_rwsca_enc_pubk"))
    }

    @Test
    fun `the RWSCA metadata encryption public key is shown in exported reports`() {
        assertFalse(RedactedKeys.isRedactedForExport("rwsca_wi_enc_pubk"))
    }

    @Test
    fun `no secret is on the allowlist`() {
        assertEquals(emptySet(), RedactedKeys.SECRET_KEYS intersect RedactedKeys.ALLOWED_KEYS)
    }

    @Test
    fun `free text is kept on dev and sandbox`() {
        listOf(BuildConfig.FLAVOR_NAME_DEV, BuildConfig.FLAVOR_NAME_SANDBOX).forEach { flavor ->
            assertEquals("data: $CREDENTIAL at $URL", RedactedKeys.redactedFreeText("data: $CREDENTIAL at $URL", flavor))
            assertEquals(Log.INFO, RedactedKeys.minimumLibraryLogPriority(flavor))
        }
    }

    @Test
    fun `free text loses URL paths and long tokens on staging and production`() {
        listOf(BuildConfig.FLAVOR_NAME_STAGING, BuildConfig.FLAVOR_NAME_PRODUCTION).forEach { flavor ->
            assertEquals(
                "Claim not found: eu.europa.ec.eudi.pid.1/age_over_18, data: REDACTED at https://verifier.example/REDACTED",
                RedactedKeys.redactedFreeText(
                    "Claim not found: eu.europa.ec.eudi.pid.1/age_over_18, data: $CREDENTIAL at $URL",
                    flavor,
                ),
            )
            assertEquals("no digits: ${"a".repeat(40)}", RedactedKeys.redactedFreeText("no digits: ${"a".repeat(40)}", flavor))
            assertEquals(Log.WARN, RedactedKeys.minimumLibraryLogPriority(flavor))
        }
    }

    private companion object {
        const val CREDENTIAL = "eyJ4NWMiOlsiTUlJRG9qQ0NBd09nQXdJQkFnSVFXZHd0UE5EVG5aM2VhNytQSjBPaE5qQUtC"
        const val URL = "https://verifier.example/presentations/2a03271c-d9e1-46d6-990e-564938911255/oid4vp"
    }
}