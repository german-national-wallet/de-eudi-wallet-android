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

import androidx.core.net.toUri
import eu.europa.ec.commonfeature.model.DocumentType
import eu.europa.ec.commonfeature.ui.issuer_details.Effect
import eu.europa.ec.commonfeature.ui.issuer_details.Event
import eu.europa.ec.commonfeature.ui.issuer_details.IssuerDetailsViewModel
import eu.europa.ec.commonfeature.ui.issuer_details.model.EidCertificateDetails
import eu.europa.ec.commonfeature.ui.issuer_details.model.IssuerInfo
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

@RunWith(RobolectricTestRunner::class)
@Config(application = TestApplication::class)
class IssuerDetailsViewModelTest {

    @get:Rule
    val coroutineRule = CoroutineTestRule()

    @Test
    fun `support asks before opening the provider's support link`() = coroutineRule.runTest {
        val subject = IssuerDetailsViewModel(issuerInfo = eaaWithSupport())

        subject.setEvent(Event.SupportPressed)

        assertEquals(SUPPORT_URL, subject.viewState.value.pendingLink)
        subject.effect.runFlowTest { expectNoEvents() }
    }

    @Test
    fun `when the support link is confirmed, then it is opened`() = coroutineRule.runTest {
        val subject = IssuerDetailsViewModel(issuerInfo = eaaWithSupport())

        subject.setEvent(Event.SupportPressed)
        subject.setEvent(Event.LinkConfirmed)

        assertNull(subject.viewState.value.pendingLink)
        subject.effect.runFlowTest {
            assertEquals(Effect.Navigation.OpenLink(SUPPORT_URL.toUri()), awaitItem())
        }
    }

    @Test
    fun `a support link with a scheme that is not a link is not offered`() = coroutineRule.runTest {
        val subject = IssuerDetailsViewModel(issuerInfo = eaaWithSupport("intent://scan#Intent;end"))

        subject.setEvent(Event.SupportPressed)

        assertNull(subject.viewState.value.pendingLink)
        subject.effect.runFlowTest { expectNoEvents() }
    }

    @Test
    fun `without an authority there is nothing to report to`() = coroutineRule.runTest {
        val subject = IssuerDetailsViewModel(issuerInfo = eaa())

        subject.setEvent(Event.Report)

        assertNull(subject.viewState.value.reportLink)
        assertNull(subject.viewState.value.pendingLink)
    }

    @Test
    fun `an eID service provider offers no report even with an authority`() = coroutineRule.runTest {
        val subject = IssuerDetailsViewModel(
            issuerInfo = IssuerInfo(
                issuerName = "Bundesdruckerei GmbH",
                documentType = DocumentType.PID,
                eidCertificate = EidCertificateDetails(
                    subjectUrl = null,
                    issuerName = "D-Trust GmbH",
                    issuerUrl = null,
                    termsOfUsage = "",
                    validFromEpochMillis = 0,
                    validUntilEpochMillis = 0,
                ),
            ).copy(supervisoryAuthorityUri = AUTHORITY_URI)
        )

        assertNull(subject.viewState.value.reportLink)
    }

    @Test
    fun `reporting asks before opening the authority`() = coroutineRule.runTest {
        val subject = IssuerDetailsViewModel(issuerInfo = eaa(supervisoryAuthorityUri = AUTHORITY_URI))

        subject.setEvent(Event.Report)

        assertEquals(AUTHORITY_URI, subject.viewState.value.pendingLink)
        subject.effect.runFlowTest { expectNoEvents() }
    }

    @Test
    fun `when the report is confirmed, then the authority is opened`() = coroutineRule.runTest {
        val subject = IssuerDetailsViewModel(issuerInfo = eaa(supervisoryAuthorityUri = AUTHORITY_URI))

        subject.setEvent(Event.Report)
        subject.setEvent(Event.LinkConfirmed)

        assertNull(subject.viewState.value.pendingLink)
        subject.effect.runFlowTest {
            assertEquals(Effect.Navigation.OpenLink(AUTHORITY_URI.toUri()), awaitItem())
        }
    }

    @Test
    fun `when the report is dismissed, then nothing is opened`() = coroutineRule.runTest {
        val subject = IssuerDetailsViewModel(issuerInfo = eaa(supervisoryAuthorityUri = AUTHORITY_URI))

        subject.setEvent(Event.Report)
        subject.setEvent(Event.LinkDismissed)

        assertNull(subject.viewState.value.pendingLink)
        subject.effect.runFlowTest { expectNoEvents() }
    }

    @Test
    fun `an authority with a scheme that is not a link is not reported to`() = coroutineRule.runTest {
        val subject = IssuerDetailsViewModel(issuerInfo = eaa("intent://scan#Intent;end"))

        assertNull(subject.viewState.value.reportLink)
    }

    @Test
    fun `an authority named by an email address is not reported to`() = coroutineRule.runTest {
        val subject = IssuerDetailsViewModel(issuerInfo = eaa("mailto:complaints@authority.example.invalid"))

        assertNull(subject.viewState.value.reportLink)
    }

    @Test
    fun `an authority without a scheme is opened over https`() = coroutineRule.runTest {
        val subject = IssuerDetailsViewModel(issuerInfo = eaa("authority.example.invalid"))

        assertEquals("https://authority.example.invalid", subject.viewState.value.reportLink)
    }

    private fun eaa(supervisoryAuthorityUri: String? = null) = IssuerInfo(
        issuerName = "University XY",
        documentType = DocumentType.EAA,
        supervisoryAuthorityUri = supervisoryAuthorityUri,
    )

    private fun eaaWithSupport(supportUri: String = SUPPORT_URL) = IssuerInfo(
        issuerName = "University XY",
        documentType = DocumentType.EAA,
        supportUri = supportUri,
    )

    private companion object {
        const val SUPPORT_URL = "https://university-xy.de/contact"
        const val AUTHORITY_URI = "https://authority.example.invalid/complaint"
    }
}
