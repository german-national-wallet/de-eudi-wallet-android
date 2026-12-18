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

package org.sprind.wallet.corelogic.extension

import eu.europa.ec.eudi.wallet.document.IssuedDocument
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.multipaz.credential.SecureAreaBoundCredential
import org.multipaz.mdoc.credential.MdocCredential
import org.multipaz.mdoc.mso.MobileSecurityObject
import java.time.Instant

class MdocValidityExtensionsTest {

    private val signed = kotlin.time.Instant.parse("2024-02-01T12:00:00Z")
    private val validUntil = kotlin.time.Instant.parse("2050-03-30T12:00:00Z")

    private fun mdocCredential(): MdocCredential {
        val mso = mockk<MobileSecurityObject> {
            every { signedAt } returns signed
            every { this@mockk.validUntil } returns this@MdocValidityExtensionsTest.validUntil
        }
        return mockk { every { this@mockk.mso } returns mso }
    }

    private val expected = MdocValidityInfo(
        signed = Instant.parse("2024-02-01T12:00:00Z"),
        validUntil = Instant.parse("2050-03-30T12:00:00Z"),
    )

    @Test
    fun `the credential found for presentation is used`() = runTest {
        val document = mockk<IssuedDocument> {
            coEvery { findCredential() } returns mdocCredential()
            coEvery { getCredentials() } returns emptyList()
        }

        assertEquals(expected, document.mdocValidityInfo())
    }

    @Test
    fun `the first mdoc credential is used when none is found for presentation`() = runTest {
        val document = mockk<IssuedDocument> {
            coEvery { findCredential() } returns null
            coEvery { getCredentials() } returns listOf(mdocCredential())
        }

        assertEquals(expected, document.mdocValidityInfo())
    }

    @Test
    fun `a found credential that is not an mdoc does not hide an mdoc credential`() = runTest {
        val document = mockk<IssuedDocument> {
            coEvery { findCredential() } returns mockk<SecureAreaBoundCredential>()
            coEvery { getCredentials() } returns listOf(mockk<SecureAreaBoundCredential>(), mdocCredential())
        }

        assertEquals(expected, document.mdocValidityInfo())
    }

    @Test
    fun `a document without an mdoc credential has no validity info`() = runTest {
        val document = mockk<IssuedDocument> {
            coEvery { findCredential() } returns null
            coEvery { getCredentials() } returns listOf(mockk<SecureAreaBoundCredential>())
        }

        assertNull(document.mdocValidityInfo())
    }

    @Test
    fun `an MSO that cannot be read has no validity info`() = runTest {
        val credential = mockk<MdocCredential> {
            every { mso } throws IllegalStateException("no MSO")
        }
        val document = mockk<IssuedDocument> {
            coEvery { findCredential() } returns credential
            coEvery { getCredentials() } returns emptyList()
        }

        assertNull(document.mdocValidityInfo())
    }
}
