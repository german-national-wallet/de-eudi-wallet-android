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

import eu.europa.ec.commonfeature.model.DocumentType
import eu.europa.ec.commonfeature.ui.issuer_details.model.IssuerInfo
import org.junit.Assert.assertEquals
import org.junit.Test
import org.sprind.wallet.commonfeature.ui.issuerdetails.withProvider
import org.sprind.wallet.corelogic.model.ProviderInfo

class ProviderIssuerInfoTest {

    @Test
    fun `the registration fills every row and keeps the logo`() {
        val fallback = IssuerInfo(issuerName = "Bundesdruckerei", documentType = DocumentType.PID, imageRes = 1)
        val provider = ProviderInfo(
            name = "EUDI Wallet Playground",
            legalName = "EUDI Wallet Playground",
            identifier = "NTRDE-487352C0F6171CD3",
            country = "DE",
            privacyPolicyUri = "https://www.sprind.org/datenschutz",
            supportUri = "https://www.sprind.org/kontakt",
            supervisoryAuthorityUri = "https://www.bfdi.bund.de",
        )

        val info = fallback.withProvider(provider)

        assertEquals(
            IssuerInfo(
                issuerName = "EUDI Wallet Playground",
                documentType = DocumentType.PID,
                imageRes = 1,
                legalName = "EUDI Wallet Playground",
                identifier = "NTRDE-487352C0F6171CD3",
                country = "DE",
                supportUri = "https://www.sprind.org/kontakt",
                supervisoryAuthorityUri = "https://www.bfdi.bund.de",
            ),
            info,
        )
    }
}
