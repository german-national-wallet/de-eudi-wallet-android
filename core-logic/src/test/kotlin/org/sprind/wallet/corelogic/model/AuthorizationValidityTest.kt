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

package org.sprind.wallet.corelogic.model

import eu.europa.ec.eudi.wallet.issue.openid4vci.AuthorizationInfo
import io.mockk.every
import io.mockk.mockk
import kotlinx.serialization.SerializationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant

class AuthorizationValidityTest {

    private val issuedAt = Instant.ofEpochSecond(1700000000L)

    private fun info(lifetime: () -> Long?): AuthorizationInfo = mockk {
        every { this@mockk.issuedAt } returns this@AuthorizationValidityTest.issuedAt
        every { claim<Long>(any(), eq(AUTHORIZATION_EXPIRES_IN_CLAIM)) } answers { lifetime() }
    }

    @Test
    fun `the expiry is the issued time plus the lifetime the issuer sent`() {
        val validity = info { 63071987L }.toAuthorizationValidity()

        assertEquals(issuedAt, validity.issuedAt)
        assertEquals(issuedAt.plusSeconds(63071987L), validity.expiresAt)
    }

    @Test
    fun `the expiry is null when the issuer did not send a lifetime`() {
        val validity = info { null }.toAuthorizationValidity()

        assertEquals(issuedAt, validity.issuedAt)
        assertNull(validity.expiresAt)
    }

    @Test
    fun `a lifetime that overflows an instant counts as not sent`() {
        val validity = info { Long.MAX_VALUE }.toAuthorizationValidity()

        assertEquals(issuedAt, validity.issuedAt)
        assertNull(validity.expiresAt)
    }

    @Test
    fun `a lifetime that ends beyond the plausible range counts as not sent`() {
        val validity = info { 100_000_000_000L }.toAuthorizationValidity()

        assertEquals(issuedAt, validity.issuedAt)
        assertNull(validity.expiresAt)
    }

    @Test
    fun `a lifetime that is not a number counts as not sent`() {
        val validity = info { throw SerializationException("not a number") }.toAuthorizationValidity()

        assertEquals(issuedAt, validity.issuedAt)
        assertNull(validity.expiresAt)
    }
}
