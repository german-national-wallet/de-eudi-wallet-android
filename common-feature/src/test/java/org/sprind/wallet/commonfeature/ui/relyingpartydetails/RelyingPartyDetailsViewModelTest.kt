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

import androidx.core.net.toUri
import eu.europa.ec.testlogic.base.TestApplication
import eu.europa.ec.testlogic.extension.runFlowTest
import eu.europa.ec.testlogic.extension.runTest
import eu.europa.ec.testlogic.rule.CoroutineTestRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.sprind.wallet.corelogic.model.ProviderInfo

@RunWith(RobolectricTestRunner::class)
@Config(application = TestApplication::class)
class RelyingPartyDetailsViewModelTest {

    @get:Rule
    val coroutineRule = CoroutineTestRule()

    @Test
    fun `the rows come from the certificate, the title from the request screen`() {
        val details = RelyingPartyDetails.of(
            title = "Verifier",
            provider = ProviderInfo(
                name = "Example Service",
                legalName = "Example Service GmbH",
                identifier = "LEIXG-529900T8BM49AURSDO55",
                country = "DE",
                privacyPolicyUri = null,
                supportUri = null,
                supervisoryAuthorityUri = AUTHORITY_URI,
            ),
            reportUri = AUTHORITY_URI,
        )

        assertEquals(
            RelyingPartyDetails(
                title = "Verifier",
                name = "Example Service",
                country = "DE",
                identifier = "LEIXG-529900T8BM49AURSDO55",
                supervisoryAuthorityUri = AUTHORITY_URI,
            ),
            details,
        )
    }

    @Test
    fun `without a certificate the name is the title and the report link is the request screen's`() {
        val details = RelyingPartyDetails.of(title = "Verifier", provider = null, reportUri = AUTHORITY_URI)

        assertEquals(
            RelyingPartyDetails(title = "Verifier", name = "Verifier", supervisoryAuthorityUri = AUTHORITY_URI),
            details,
        )
    }

    @Test
    fun `without an authority there is nothing to report to`() = coroutineRule.runTest {
        val subject = RelyingPartyDetailsViewModel(details())

        subject.setEvent(Event.Report)

        assertNull(subject.viewState.value.reportLink)
        assertNull(subject.viewState.value.pendingReportLink)
    }

    @Test
    fun `an authority that is not a web link is not reported to`() = coroutineRule.runTest {
        assertNull(RelyingPartyDetailsViewModel(details("mailto:dpa@authority.example.invalid")).viewState.value.reportLink)
        assertNull(RelyingPartyDetailsViewModel(details("intent://scan#Intent;end")).viewState.value.reportLink)
    }

    @Test
    fun `reporting asks before opening the authority`() = coroutineRule.runTest {
        val subject = RelyingPartyDetailsViewModel(details(AUTHORITY_URI))

        subject.setEvent(Event.Report)

        assertEquals(AUTHORITY_URI, subject.viewState.value.pendingReportLink)
        subject.effect.runFlowTest { expectNoEvents() }
    }

    @Test
    fun `when the report is confirmed, then the authority is opened`() = coroutineRule.runTest {
        val subject = RelyingPartyDetailsViewModel(details(AUTHORITY_URI))

        subject.setEvent(Event.Report)
        subject.setEvent(Event.ReportConfirmed)

        assertNull(subject.viewState.value.pendingReportLink)
        subject.effect.runFlowTest {
            assertEquals(Effect.Navigation.OpenLink(AUTHORITY_URI.toUri()), awaitItem())
        }
    }

    @Test
    fun `when the report is dismissed, then nothing is opened`() = coroutineRule.runTest {
        val subject = RelyingPartyDetailsViewModel(details(AUTHORITY_URI))

        subject.setEvent(Event.Report)
        subject.setEvent(Event.ReportDismissed)

        assertNull(subject.viewState.value.pendingReportLink)
        subject.effect.runFlowTest { expectNoEvents() }
    }

    private fun details(supervisoryAuthorityUri: String? = null) = RelyingPartyDetails(
        title = "Verifier",
        name = "Example Service",
        supervisoryAuthorityUri = supervisoryAuthorityUri,
    )

    private companion object {
        const val AUTHORITY_URI = "https://authority.example.invalid/complaint"
    }
}
