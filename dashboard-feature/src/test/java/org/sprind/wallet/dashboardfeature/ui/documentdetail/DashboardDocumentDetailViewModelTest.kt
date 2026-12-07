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

package org.sprind.wallet.dashboardfeature.ui.documentdetail

import eu.europa.ec.commonfeature.model.DocumentType
import eu.europa.ec.corelogic.extension.EaaCardData
import eu.europa.ec.resourceslogic.R
import eu.europa.ec.resourceslogic.provider.ResourceProvider
import org.sprind.wallet.corelogic.model.ProviderInfo
import eu.europa.ec.testlogic.extension.runFlowTest
import eu.europa.ec.testlogic.extension.runTest
import eu.europa.ec.testlogic.rule.CoroutineTestRule
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.mockito.Mock
import org.mockito.MockitoAnnotations
import org.mockito.kotlin.never
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import org.sprind.wallet.dashboardfeature.interactor.DashboardDocumentDetailDeleteDocumentPartialState
import org.sprind.wallet.dashboardfeature.interactor.DashboardDocumentDetailInteractor
import org.sprind.wallet.dashboardfeature.interactor.DashboardDocumentDetailInteractorGetDocumentDetail
import java.net.URI
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DashboardDocumentDetailViewModelTest {

    @get:Rule
    val coroutineRule = CoroutineTestRule()

    @Mock
    private lateinit var interactor: DashboardDocumentDetailInteractor

    @Mock
    private lateinit var resourceProvider: ResourceProvider

    private lateinit var closeable: AutoCloseable

    private val subject by lazy {
        DashboardDocumentDetailViewModel(
            dashboardDocumentDetailInteractor = interactor,
            resourceProvider = resourceProvider,
            documentId = DOCUMENT_ID,
        )
    }

    @Before
    fun setUp() {
        closeable = MockitoAnnotations.openMocks(this)
    }

    @After
    fun tearDown() {
        closeable.close()
    }

    @Test
    fun `when the screen opens, then no delete dialog is shown`() =
        coroutineRule.runTest {
            assertFalse(subject.viewState.value.showDeleteDialog)
        }

    @Test
    fun `when delete is clicked, then the dialog is shown and nothing is deleted yet`() =
        coroutineRule.runTest {
            subject.setEvent(Event.DeleteClicked)

            assertTrue(subject.viewState.value.showDeleteDialog)
            verify(interactor, never()).deleteDocument(DOCUMENT_ID)
        }

    @Test
    fun `when the dialog is dismissed, then it closes and nothing is deleted`() =
        coroutineRule.runTest {
            subject.setEvent(Event.DeleteClicked)

            subject.setEvent(Event.DeleteDismissed)

            assertFalse(subject.viewState.value.showDeleteDialog)
            verify(interactor, never()).deleteDocument(DOCUMENT_ID)
        }

    @Test
    fun `when the deletion is confirmed, then the dialog closes and the document is deleted`() =
        coroutineRule.runTest {
            whenever(interactor.deleteDocument(DOCUMENT_ID))
                .thenReturn(flowOf(DashboardDocumentDetailDeleteDocumentPartialState.Success))
            subject.setEvent(Event.DeleteClicked)

            subject.setEvent(Event.DeleteDocument)

            assertFalse(subject.viewState.value.showDeleteDialog)
            verify(interactor).deleteDocument(DOCUMENT_ID)
        }

    @Test
    fun `when the deletion succeeds, then the app restarts`() =
        coroutineRule.runTest {
            whenever(interactor.deleteDocument(DOCUMENT_ID))
                .thenReturn(flowOf(DashboardDocumentDetailDeleteDocumentPartialState.Success))

            subject.setEvent(Event.DeleteDocument)

            subject.effect.runFlowTest {
                assertEquals(Effect.Navigation.Restart, awaitItem())
            }
        }

    @Test
    fun `when the deletion fails, then the error is shown and the dialog stays closed`() =
        coroutineRule.runTest {
            whenever(interactor.deleteDocument(DOCUMENT_ID))
                .thenReturn(flowOf(DashboardDocumentDetailDeleteDocumentPartialState.Failure(ERROR)))
            subject.setEvent(Event.DeleteClicked)

            subject.setEvent(Event.DeleteDocument)

            val state = subject.viewState.value
            assertEquals(ERROR, state.error?.errorSubTitle)
            assertFalse(state.showDeleteDialog)
        }

    @Test
    fun `when the deletion is retried after an error, then it runs again without asking again`() =
        coroutineRule.runTest {
            whenever(interactor.deleteDocument(DOCUMENT_ID))
                .thenReturn(flowOf(DashboardDocumentDetailDeleteDocumentPartialState.Failure(ERROR)))
            subject.setEvent(Event.DeleteDocument)
            val onRetry = assertNotNull(assertNotNull(subject.viewState.value.error).onRetry)

            onRetry()

            verify(interactor, times(2)).deleteDocument(DOCUMENT_ID)
            assertFalse(subject.viewState.value.showDeleteDialog)
        }

    @Test
    fun `when the error is cancelled after a failed deletion, then the error is cleared`() =
        coroutineRule.runTest {
            whenever(interactor.deleteDocument(DOCUMENT_ID))
                .thenReturn(flowOf(DashboardDocumentDetailDeleteDocumentPartialState.Failure(ERROR)))
            subject.setEvent(Event.DeleteDocument)

            assertNotNull(subject.viewState.value.error).onCancel()

            assertNull(subject.viewState.value.error)
        }

    @Test
    fun `when the issuer of an EAA is opened, then its own name and logo are shown, not the PID provider's`() =
        coroutineRule.runTest {
            whenever(interactor.getDocumentDetail(DOCUMENT_ID)).thenReturn(
                flowOf(
                    DashboardDocumentDetailInteractorGetDocumentDetail.Success(
                        documentType = "University Diploma",
                        createdOn = "",
                        validTill = "",
                        physicalDocumentName = "University Diploma",
                        eaaCardData = EaaCardData(
                            id = DOCUMENT_ID,
                            description = "University Diploma",
                            name = "EUDI Wallet Playground",
                            backgroundColor = null,
                            backgroundImageUri = null,
                            logoUri = URI("https://example.org/logo.png"),
                            validityDate = null,
                        ),
                        isPid = false,
                    ),
                ),
            )
            subject.setEvent(Event.Init)
            verify(interactor, never()).resolveProvider(DOCUMENT_ID)

            subject.setEvent(Event.GoToIssuerDetails)

            subject.effect.runFlowTest {
                val issuerInfo = (awaitItem() as Effect.Navigation.OpenIssuerDetails).issuerInfo
                assertEquals("EUDI Wallet Playground", issuerInfo.issuerName)
                assertEquals("https://example.org/logo.png", issuerInfo.logoUri)
                assertEquals(DocumentType.EAA, issuerInfo.documentType)
                assertNull(issuerInfo.imageRes)
            }
        }

    @Test
    fun `when the issuer is opened, then the provider from its registration certificate is shown`() =
        coroutineRule.runTest {
            whenever(resourceProvider.getString(R.string.__variable_text_pid_service_provider_var_issuer_name))
                .thenReturn("Bundesdruckerei GmbH")
            whenever(interactor.resolveProvider(DOCUMENT_ID)).thenReturn(
                ProviderInfo(
                    name = "Bundesdruckerei GmbH",
                    legalName = "Bundesdruckerei GmbH",
                    identifier = "DP:DE-du-f553fd5845a0ee9c936c1ac60af8cad8479627a3",
                    country = "DE",
                    privacyPolicyUri = null,
                    supportUri = "https://www.bundesdruckerei.de/de/support",
                ),
            )

            subject.setEvent(Event.GoToIssuerDetails)

            subject.effect.runFlowTest {
                val issuerInfo = (awaitItem() as Effect.Navigation.OpenIssuerDetails).issuerInfo
                assertEquals("DP:DE-du-f553fd5845a0ee9c936c1ac60af8cad8479627a3", issuerInfo.identifier)
                assertEquals("https://www.bundesdruckerei.de/de/support", issuerInfo.supportUri)
            }
        }

    private companion object {
        const val DOCUMENT_ID = "document-id"
        const val ERROR = "Something went wrong"
    }
}
