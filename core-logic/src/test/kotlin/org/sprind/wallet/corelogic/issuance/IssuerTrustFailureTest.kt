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

import eu.europa.ec.eudi.openid4vci.CredentialIssuerMetadataError.MissingSignedMetadata
import eu.europa.ec.eudi.wallet.trust.IssuerNotTrustedException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class IssuerTrustFailureTest {

    private val notTrusted = IssuerNotTrustedException(
        "Issuer certificate chain is not trusted",
        IllegalStateException("no anchor"),
    )

    @Test
    fun `an untrusted issuer is detected, also when wrapped`() {
        assertTrue(notTrusted.isIssuerNotTrusted())
        assertTrue(IllegalStateException(notTrusted).isIssuerNotTrusted())
    }

    @Test
    fun `other failures are not an untrusted issuer`() {
        assertFalse(IllegalStateException("network").isIssuerNotTrusted())
    }

    @Test
    fun `an issuer is not verified when its metadata or its credential signer fails verification`() {
        assertTrue(notTrusted.isIssuerNotVerified())
        assertTrue(MissingSignedMetadata().isIssuerNotVerified())
        assertFalse(IllegalStateException("network").isIssuerNotVerified())
    }

    @Test
    fun `the reason lists the exception messages along the cause chain`() {
        assertEquals(
            "IssuerNotTrustedException: Issuer certificate chain is not trusted <- IllegalStateException: no anchor",
            notTrusted.issuerTrustFailureReason(),
        )
    }
}
