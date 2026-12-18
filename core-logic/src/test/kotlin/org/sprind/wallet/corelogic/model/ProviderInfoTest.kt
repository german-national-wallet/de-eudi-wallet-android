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

import eu.europa.ec.eudi.wallet.registration.RegistrationCertificate
import eu.europa.ec.eudi.wallet.registration.RegistrationCertificateResult
import eu.europa.ec.eudi.wallet.registration.RegistrationFailureReason
import eu.europa.ec.eudi.wallet.registration.RegistrationIdentifier
import eu.europa.ec.eudi.wallet.registration.SupervisoryAuthority
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ProviderInfoTest {

    private val certificate = RegistrationCertificate(
        identifiers = listOf(RegistrationIdentifier("LEIXG-529900T8BM49AURSDO55")),
        name = "FU Berlin Test",
        legalName = "Freie Universität Berlin",
        country = "DE",
        privacyPolicyUri = "https://fu-berlin.de/datenschutz",
        supportUri = "https://fu-berlin.de/kontakt",
        supervisoryAuthority = SupervisoryAuthority(name = "Berliner Beauftragte für Datenschutz", uri = AUTHORITY_URI),
    )

    @Test
    fun `a validated certificate describes the provider`() {
        val provider = RegistrationCertificateResult.Verified(certificate).toProviderInfo()

        assertEquals("FU Berlin Test", provider?.name)
        assertEquals("Freie Universität Berlin", provider?.legalName)
        assertEquals("LEIXG-529900T8BM49AURSDO55", provider?.identifier)
        assertEquals("DE", provider?.country)
        assertEquals("https://fu-berlin.de/datenschutz", provider?.privacyPolicyUri)
        assertEquals("https://fu-berlin.de/kontakt", provider?.supportUri)
        assertEquals(AUTHORITY_URI, provider?.supervisoryAuthorityUri)
    }

    @Test
    fun `without a trade name the legal name, then the person's name, names the provider`() {
        val legal = certificate.copy(name = " ")
        val person = certificate.copy(name = null, legalName = null, givenName = "Erika", familyName = "Mustermann")

        assertEquals("Freie Universität Berlin", RegistrationCertificateResult.Verified(legal).toProviderInfo()?.name)
        assertEquals("Erika Mustermann", RegistrationCertificateResult.Verified(person).toProviderInfo()?.name)
    }

    @Test
    fun `a certificate missing only the entitlement still names its provider`() {
        val failed = RegistrationCertificateResult.Failed(RegistrationFailureReason.ENTITLEMENT_MISSING, certificate)

        assertEquals("FU Berlin Test", failed.toProviderInfo()?.name)
    }

    @Test
    fun `a certificate that failed validation or names no one gives no provider`() {
        val failed = RegistrationCertificateResult.Failed(RegistrationFailureReason.SIGNATURE_INVALID, certificate)
        val nameless = RegistrationCertificateResult.Verified(RegistrationCertificate())

        assertNull(failed.toProviderInfo())
        assertNull(nameless.toProviderInfo())
        assertNull((null as RegistrationCertificateResult?).toProviderInfo())
    }

    @Test
    fun `an authority without a usable URI gives none`() {
        val nameOnly = certificate.copy(supervisoryAuthority = SupervisoryAuthority(name = "Berliner Beauftragte für Datenschutz"))
        val blank = certificate.copy(supervisoryAuthority = SupervisoryAuthority(uri = " "))
        val absent = certificate.copy(supervisoryAuthority = null)

        assertNull(RegistrationCertificateResult.Verified(nameOnly).toProviderInfo()?.supervisoryAuthorityUri)
        assertNull(RegistrationCertificateResult.Verified(blank).toProviderInfo()?.supervisoryAuthorityUri)
        assertNull(RegistrationCertificateResult.Verified(absent).toProviderInfo()?.supervisoryAuthorityUri)
    }

    private companion object {
        const val AUTHORITY_URI = "https://authority.example.invalid/complaint"
    }
}
