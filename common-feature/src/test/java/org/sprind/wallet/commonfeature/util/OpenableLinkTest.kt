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

package org.sprind.wallet.commonfeature.util

import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class OpenableLinkTest {

    @Test
    fun `a link without a scheme opens over https`() {
        assertEquals("https://issuer.de/privacy", " issuer.de/privacy ".toOpenableLink())
    }

    @Test
    fun `a host with a port is not taken for a scheme`() {
        assertEquals("https://issuer.de:8443/help", "issuer.de:8443/help".toOpenableLink())
    }

    @Test
    fun `web and mail links open unchanged`() {
        assertEquals("http://issuer.de", "http://issuer.de".toOpenableLink())
        assertEquals("HTTPS://issuer.de", "HTTPS://issuer.de".toOpenableLink())
        assertEquals("mailto:help@issuer.de", "mailto:help@issuer.de".toOpenableLink())
    }

    @Test
    fun `another app's scheme and a blank link do not open`() {
        assertNull("org.example.verifier://callback".toOpenableLink())
        assertNull("intent://scan#Intent;end".toOpenableLink())
        assertNull("   ".toOpenableLink())
    }

    @Test
    fun `a web link keeps web links and drops mail links`() {
        assertEquals("https://authority.de", "authority.de".toOpenableWebLink())
        assertEquals("http://authority.de", "http://authority.de".toOpenableWebLink())
        assertNull("mailto:complaints@authority.de".toOpenableWebLink())
        assertNull("intent://scan#Intent;end".toOpenableWebLink())
    }
}
