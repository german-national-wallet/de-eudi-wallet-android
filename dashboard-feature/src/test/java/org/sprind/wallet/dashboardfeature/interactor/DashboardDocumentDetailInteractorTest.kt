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

package org.sprind.wallet.dashboardfeature.interactor

import eu.europa.ec.businesslogic.controller.log.LogController
import eu.europa.ec.businesslogic.util.formatInstantToDateString
import eu.europa.ec.corelogic.controller.WalletCoreDocumentsController
import eu.europa.ec.corelogic.extension.EaaCardData
import eu.europa.ec.eudi.wallet.document.IssuedDocument
import eu.europa.ec.eudi.wallet.document.format.MsoMdocData
import eu.europa.ec.eudi.wallet.document.format.SdJwtVcFormat
import eu.europa.ec.resourceslogic.provider.ResourceProvider
import eu.europa.ec.testfeature.copy
import eu.europa.ec.testfeature.createMockedNamespaceData
import eu.europa.ec.testfeature.getMockedMdlWithBasicFields
import eu.europa.ec.testfeature.getMockedMdlWithNoExpirationDate
import eu.europa.ec.testfeature.getMockedPidWithBasicFields
import eu.europa.ec.testfeature.getMockedSdJwtFullPid
import eu.europa.ec.testfeature.mockedDocumentValidUntilDate
import eu.europa.ec.testfeature.mockedGenericErrorMessage
import eu.europa.ec.testfeature.mockedMdlBasicFields
import eu.europa.ec.testfeature.mockedMdlDocName
import eu.europa.ec.testfeature.mockedMdlDocType
import eu.europa.ec.testfeature.mockedMdlId
import eu.europa.ec.testfeature.mockedMdlNameSpace
import eu.europa.ec.testfeature.mockedMsoMdocMdlFormat
import eu.europa.ec.testfeature.mockedPidDocName
import eu.europa.ec.testfeature.mockedPidId
import eu.europa.ec.testlogic.extension.runFlowTest
import eu.europa.ec.testlogic.extension.runTest
import eu.europa.ec.testlogic.rule.CoroutineTestRule
import junit.framework.TestCase.assertEquals
import junit.framework.TestCase.assertFalse
import junit.framework.TestCase.assertTrue
import kotlinx.coroutines.CancellationException
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.mockito.Mock
import org.mockito.MockitoAnnotations
import org.mockito.kotlin.any
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import org.multipaz.credential.SecureAreaBoundCredential
import org.multipaz.mdoc.credential.MdocCredential
import org.multipaz.mdoc.mso.MobileSecurityObject
import org.sprind.wallet.commonfeature.interactor.RwscaInteractor
import org.sprind.wallet.corelogic.model.AuthorizationValidity
import org.sprind.wallet.corelogic.model.ProviderInfo
import java.time.Instant
import java.util.Locale
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class DashboardDocumentDetailInteractorTest {

    @get:Rule
    val coroutineRule = CoroutineTestRule()

    @Mock
    private lateinit var walletCoreDocumentsController: WalletCoreDocumentsController

    @Mock
    private lateinit var resourceProvider: ResourceProvider

    @Mock
    private lateinit var logController: LogController

    @Mock
    private lateinit var rwscaInteractor: RwscaInteractor

    private lateinit var closeable: AutoCloseable
    private lateinit var interactor: DashboardDocumentDetailInteractor

    @Before
    fun setUp() {
        closeable = MockitoAnnotations.openMocks(this)
        whenever(resourceProvider.genericErrorMessage()).thenReturn(mockedGenericErrorMessage)

        interactor = DashboardDocumentDetailInteractorImpl(
            walletCoreDocumentsController = walletCoreDocumentsController,
            resourceProvider = resourceProvider,
            logController = logController,
            rwscaInteractor = rwscaInteractor,
        )
    }

    @After
    fun tearDown() {
        closeable.close()
    }

    @Test
    fun `Given mDL with an MSO, When getDocumentDetail, Then createdOn is validityInfo signed and validTill is validityInfo validUntil`() {
        coroutineRule.runTest {
            val document = getMockedMdlWithBasicFields()
            val locale = Locale.ENGLISH
            stubMso(document, signed = mockedMsoSigned, validUntil = mockedMsoValidUntil)
            whenever(resourceProvider.getLocale()).thenReturn(locale)
            document.notBatchIssued()
            whenever(walletCoreDocumentsController.getDocumentById(mockedMdlId))
                .thenReturn(document)

            interactor.getDocumentDetail(mockedMdlId).runFlowTest {
                val result = awaitItem()
                assertEquals(
                    expectedMdlSuccess(
                        createdOn = formatted(mockedMsoSigned, locale),
                        validTill = formatted(mockedMsoValidUntil, locale),
                    ),
                    result,
                )
            }
        }
    }

    @Test
    fun `Given a validated issuer registration, When resolveProvider, Then the provider is returned`() {
        coroutineRule.runTest {
            whenever(walletCoreDocumentsController.resolveIssuerProvider(mockedMdlId)).thenReturn(provider)

            assertEquals(provider, interactor.resolveProvider(mockedMdlId))
        }
    }

    @Test
    fun `Given the registration cannot be resolved, When resolveProvider, Then it returns null`() {
        coroutineRule.runTest {
            whenever(walletCoreDocumentsController.resolveIssuerProvider(mockedMdlId))
                .thenThrow(IllegalStateException("offline"))

            assertNull(interactor.resolveProvider(mockedMdlId))
        }
    }

    @Test
    fun `Given the caller is cancelled, When resolveProvider, Then the cancellation propagates`() {
        coroutineRule.runTest {
            whenever(walletCoreDocumentsController.resolveIssuerProvider(mockedMdlId))
                .thenThrow(CancellationException("left the screen"))

            assertFailsWith<CancellationException> { interactor.resolveProvider(mockedMdlId) }
        }
    }

    @Test
    fun `Given mDL with an expiry_date attribute, When getDocumentDetail, Then validTill still is the MSO validUntil`() {
        coroutineRule.runTest {
            val document = getMockedMdlWithBasicFields().copy(
                data = MsoMdocData(
                    format = mockedMsoMdocMdlFormat,
                    issuerMetadata = null,
                    nameSpacedData = createMockedNamespaceData(
                        mockedMdlNameSpace,
                        mockedMdlBasicFields + ("expiry_date" to tdateBytes("2027-12-31")),
                    ),
                ),
            )
            val locale = Locale.ENGLISH
            stubMso(document, signed = mockedMsoSigned, validUntil = mockedMsoValidUntil)
            whenever(resourceProvider.getLocale()).thenReturn(locale)
            document.notBatchIssued()
            whenever(walletCoreDocumentsController.getDocumentById(mockedMdlId))
                .thenReturn(document)

            interactor.getDocumentDetail(mockedMdlId).runFlowTest {
                val result = awaitItem()
                assertEquals(
                    expectedMdlSuccess(
                        createdOn = formatted(mockedMsoSigned, locale),
                        validTill = formatted(mockedMsoValidUntil, locale),
                    ),
                    result,
                )
            }
        }
    }

    @Test
    fun `Given mDL without a readable MSO, When getDocumentDetail, Then createdOn and validTill are dashes`() {
        coroutineRule.runTest {
            val document = getMockedMdlWithNoExpirationDate()
            val locale = Locale.ENGLISH
            whenever(document.getCredentials()).thenReturn(emptyList())
            document.notBatchIssued()
            whenever(resourceProvider.getLocale()).thenReturn(locale)
            whenever(walletCoreDocumentsController.getDocumentById(mockedMdlId))
                .thenReturn(document)

            interactor.getDocumentDetail(mockedMdlId).runFlowTest {
                val result = awaitItem()
                assertEquals(
                    expectedMdlSuccess(createdOn = "-", validTill = "-"),
                    result,
                )
            }
        }
    }

    @Test
    fun `Given PID, When getDocumentDetail, Then Success is marked as PID`() {
        coroutineRule.runTest {
            val document = getMockedPidWithBasicFields()
            val credential = credentialValidUntil(FUTURE)
            whenever(document.getCredentials()).thenReturn(listOf(credential))
            whenever(walletCoreDocumentsController.getAllIssuedDocuments()).thenReturn(listOf(document))
            whenever(resourceProvider.getLocale()).thenReturn(Locale.ENGLISH)
            whenever(resourceProvider.getString(any())).thenReturn(mockedPidDocName)
            whenever(walletCoreDocumentsController.getDocumentById(mockedPidId))
                .thenReturn(document)

            interactor.getDocumentDetail(mockedPidId).runFlowTest {
                val result = awaitItem() as DashboardDocumentDetailInteractorGetDocumentDetail.Success
                assertTrue(result.isPid)
                assertFalse(result.canRefreshPid)
            }
        }
    }

    @Test
    fun `Given an expired PID, When getDocumentDetail, Then it can be refreshed`() {
        coroutineRule.runTest {
            val document = getMockedPidWithBasicFields()
            val credential = credentialValidUntil(PAST)
            whenever(document.getCredentials()).thenReturn(listOf(credential))
            whenever(walletCoreDocumentsController.getAllIssuedDocuments()).thenReturn(listOf(document))
            whenever(resourceProvider.getLocale()).thenReturn(Locale.ENGLISH)
            whenever(resourceProvider.getString(any())).thenReturn(mockedPidDocName)
            whenever(walletCoreDocumentsController.getDocumentById(mockedPidId))
                .thenReturn(document)

            interactor.getDocumentDetail(mockedPidId).runFlowTest {
                val result = awaitItem() as DashboardDocumentDetailInteractorGetDocumentDetail.Success
                assertTrue(result.canRefreshPid)
            }
        }
    }

    @Test
    fun `Given a used-up PID, When getDocumentDetail, Then it can be refreshed`() {
        coroutineRule.runTest {
            val document = getMockedPidWithBasicFields()
            whenever(document.getCredentials()).thenReturn(emptyList())
            whenever(walletCoreDocumentsController.getAllIssuedDocuments()).thenReturn(listOf(document))
            whenever(resourceProvider.getLocale()).thenReturn(Locale.ENGLISH)
            whenever(resourceProvider.getString(any())).thenReturn(mockedPidDocName)
            whenever(walletCoreDocumentsController.getDocumentById(mockedPidId))
                .thenReturn(document)

            interactor.getDocumentDetail(mockedPidId).runFlowTest {
                val result = awaitItem() as DashboardDocumentDetailInteractorGetDocumentDetail.Success
                assertTrue(result.canRefreshPid)
            }
        }
    }

    @Test
    fun `Given a valid PID whose other format is used up, When getDocumentDetail, Then it can be refreshed`() {
        coroutineRule.runTest {
            val document = getMockedPidWithBasicFields()
            val credential = credentialValidUntil(FUTURE)
            whenever(document.getCredentials()).thenReturn(listOf(credential))
            // The German PID vct, unlike the generic one of the shared mock.
            val sdJwtPid = getMockedSdJwtFullPid().copy(format = SdJwtVcFormat("urn:eudi:pid:de:1"))
            whenever(sdJwtPid.getCredentials()).thenReturn(emptyList())
            whenever(walletCoreDocumentsController.getAllIssuedDocuments()).thenReturn(listOf(document, sdJwtPid))
            whenever(resourceProvider.getLocale()).thenReturn(Locale.ENGLISH)
            whenever(resourceProvider.getString(any())).thenReturn(mockedPidDocName)
            whenever(walletCoreDocumentsController.getDocumentById(mockedPidId))
                .thenReturn(document)

            interactor.getDocumentDetail(mockedPidId).runFlowTest {
                val result = awaitItem() as DashboardDocumentDetailInteractorGetDocumentDetail.Success
                assertTrue(result.canRefreshPid)
            }
        }
    }

    private fun credentialValidUntil(instant: kotlin.time.Instant): SecureAreaBoundCredential =
        mock<SecureAreaBoundCredential> {
            on { validFrom } doReturn kotlin.time.Instant.parse("2000-01-01T00:00:00Z")
            on { validUntil } doReturn instant
        }

    @Test
    fun `Given a PID with an authorization validity, When getDocumentDetail, Then the dates are the authorization's`() {
        coroutineRule.runTest {
            val document = getMockedPidWithBasicFields()
            val locale = Locale.ENGLISH
            whenever(resourceProvider.getLocale()).thenReturn(locale)
            whenever(resourceProvider.getString(any())).thenReturn(mockedPidDocName)
            whenever(walletCoreDocumentsController.getDocumentById(mockedPidId)).thenReturn(document)
            whenever(walletCoreDocumentsController.getAuthorizationValidity(document.id))
                .thenReturn(AuthorizationValidity(issuedAt = authorizedAt, expiresAt = authorizationEnds))

            interactor.getDocumentDetail(mockedPidId).runFlowTest {
                val result = awaitItem() as DashboardDocumentDetailInteractorGetDocumentDetail.Success
                assertEquals(authorizedAt.formatInstantToDateString(locale = locale), result.createdOn)
                assertEquals(authorizationEnds.formatInstantToDateString(locale = locale), result.validTill)
            }
        }
    }

    @Test
    fun `Given a batch-issued mDL with an authorization validity, When getDocumentDetail, Then the dates are the authorization's`() {
        coroutineRule.runTest {
            val document = getMockedMdlWithBasicFields()
            whenever(document.initialCredentialsCount()).thenReturn(5)
            val locale = Locale.ENGLISH
            whenever(resourceProvider.getLocale()).thenReturn(locale)
            whenever(walletCoreDocumentsController.getDocumentById(mockedMdlId)).thenReturn(document)
            whenever(walletCoreDocumentsController.getAuthorizationValidity(mockedMdlId))
                .thenReturn(AuthorizationValidity(issuedAt = authorizedAt, expiresAt = authorizationEnds))

            interactor.getDocumentDetail(mockedMdlId).runFlowTest {
                val result = awaitItem() as DashboardDocumentDetailInteractorGetDocumentDetail.Success
                assertEquals(authorizedAt.formatInstantToDateString(locale = locale), result.createdOn)
                assertEquals(authorizationEnds.formatInstantToDateString(locale = locale), result.validTill)
            }
        }
    }

    @Test
    fun `Given a batch-issued SD-JWT VC with an authorization validity, When getDocumentDetail, Then the dates are the authorization's`() {
        coroutineRule.runTest {
            val document = getMockedSdJwtFullPid()
            whenever(document.initialCredentialsCount()).thenReturn(5)
            val locale = Locale.ENGLISH
            whenever(resourceProvider.getLocale()).thenReturn(locale)
            whenever(walletCoreDocumentsController.getDocumentById(document.id)).thenReturn(document)
            whenever(walletCoreDocumentsController.getAuthorizationValidity(document.id))
                .thenReturn(AuthorizationValidity(issuedAt = authorizedAt, expiresAt = authorizationEnds))

            interactor.getDocumentDetail(document.id).runFlowTest {
                val result = awaitItem() as DashboardDocumentDetailInteractorGetDocumentDetail.Success
                assertEquals(authorizedAt.formatInstantToDateString(locale = locale), result.createdOn)
                assertEquals(authorizationEnds.formatInstantToDateString(locale = locale), result.validTill)
            }
        }
    }

    @Test
    fun `Given a batch-issued mDL whose issuer sent no lifetime, When getDocumentDetail, Then the credential's dates are shown`() {
        coroutineRule.runTest {
            val document = getMockedMdlWithBasicFields()
            whenever(document.initialCredentialsCount()).thenReturn(5)
            val locale = Locale.ENGLISH
            whenever(resourceProvider.getLocale()).thenReturn(locale)
            stubMso(document, signed = mockedMsoSigned, validUntil = mockedMsoValidUntil)
            whenever(walletCoreDocumentsController.getDocumentById(mockedMdlId)).thenReturn(document)
            whenever(walletCoreDocumentsController.getAuthorizationValidity(mockedMdlId))
                .thenReturn(AuthorizationValidity(issuedAt = authorizedAt, expiresAt = null))

            interactor.getDocumentDetail(mockedMdlId).runFlowTest {
                val result = awaitItem() as DashboardDocumentDetailInteractorGetDocumentDetail.Success
                assertEquals(formatted(mockedMsoSigned, locale), result.createdOn)
                assertEquals(formatted(mockedMsoValidUntil, locale), result.validTill)
            }
        }
    }

    @Test
    fun `Given a batch-issued mDL with no known authorization validity, When getDocumentDetail, Then the credential's dates are shown`() {
        coroutineRule.runTest {
            val document = getMockedMdlWithBasicFields()
            whenever(document.initialCredentialsCount()).thenReturn(5)
            val locale = Locale.ENGLISH
            stubMso(document, signed = mockedMsoSigned, validUntil = mockedMsoValidUntil)
            whenever(resourceProvider.getLocale()).thenReturn(locale)
            whenever(walletCoreDocumentsController.getDocumentById(mockedMdlId)).thenReturn(document)
            whenever(walletCoreDocumentsController.getAuthorizationValidity(mockedMdlId)).thenReturn(null)

            interactor.getDocumentDetail(mockedMdlId).runFlowTest {
                val result = awaitItem() as DashboardDocumentDetailInteractorGetDocumentDetail.Success
                assertEquals(formatted(mockedMsoSigned, locale), result.createdOn)
                assertEquals(formatted(mockedMsoValidUntil, locale), result.validTill)
            }
        }
    }

    @Test
    fun `Given an mDL that was not issued in a batch, When getDocumentDetail, Then the authorization is not asked for`() {
        coroutineRule.runTest {
            val document = getMockedMdlWithBasicFields()
            whenever(document.initialCredentialsCount()).thenReturn(1)
            stubMso(document, signed = mockedMsoSigned, validUntil = mockedMsoValidUntil)
            whenever(resourceProvider.getLocale()).thenReturn(Locale.ENGLISH)
            whenever(walletCoreDocumentsController.getDocumentById(mockedMdlId)).thenReturn(document)

            interactor.getDocumentDetail(mockedMdlId).runFlowTest {
                val result = awaitItem() as DashboardDocumentDetailInteractorGetDocumentDetail.Success
                assertEquals(formatted(mockedMsoValidUntil, Locale.ENGLISH), result.validTill)
            }
            verify(walletCoreDocumentsController, never()).getAuthorizationValidity(any())
        }
    }

    @Test
    fun `Given an SD-JWT VC that was not issued in a batch, When getDocumentDetail, Then createdOn is iat and validTill is exp`() {
        coroutineRule.runTest {
            // The fixture's JWT carries iat 1747868400 and exp 1755644400
            val document = getMockedSdJwtFullPid().copy(format = SdJwtVcFormat("urn:example:eaa:1"))
            whenever(document.initialCredentialsCount()).thenReturn(1)
            val locale = Locale.ENGLISH
            whenever(resourceProvider.getLocale()).thenReturn(locale)
            whenever(walletCoreDocumentsController.getDocumentById(document.id)).thenReturn(document)

            interactor.getDocumentDetail(document.id).runFlowTest {
                val result = awaitItem() as DashboardDocumentDetailInteractorGetDocumentDetail.Success
                assertEquals(
                    Instant.ofEpochSecond(1747868400L).formatInstantToDateString(locale = locale),
                    result.createdOn,
                )
                assertEquals(
                    Instant.ofEpochSecond(1755644400L).formatInstantToDateString(locale = locale),
                    result.validTill,
                )
            }
            verify(walletCoreDocumentsController, never()).getAuthorizationValidity(any())
        }
    }

    @Test
    fun `Given document not found, When getDocumentDetail, Then Failure`() {
        coroutineRule.runTest {
            val docId = "missing-doc-id"
            whenever(walletCoreDocumentsController.getDocumentById(docId))
                .thenReturn(null)

            interactor.getDocumentDetail(docId).runFlowTest {
                val result = awaitItem()
                assertEquals(
                    DashboardDocumentDetailInteractorGetDocumentDetail.Failure("Document not found"),
                    result,
                )
            }
        }
    }

    @Test
    fun `Given mDL with German locale, When getDocumentDetail, Then the MSO dates use German numeric format`() {
        coroutineRule.runTest {
            val document = getMockedMdlWithBasicFields()
            val locale = Locale.GERMANY
            stubMso(document, signed = mockedMsoSigned, validUntil = mockedMsoValidUntil)
            whenever(resourceProvider.getLocale()).thenReturn(locale)
            document.notBatchIssued()
            whenever(walletCoreDocumentsController.getDocumentById(mockedMdlId))
                .thenReturn(document)

            interactor.getDocumentDetail(mockedMdlId).runFlowTest {
                val result = awaitItem()
                assertEquals(
                    expectedMdlSuccess(
                        createdOn = formatted(mockedMsoSigned, locale),
                        validTill = formatted(mockedMsoValidUntil, locale),
                    ),
                    result,
                )
            }
        }
    }

    private fun formatted(instant: kotlin.time.Instant, locale: Locale): String =
        Instant.ofEpochSecond(instant.epochSeconds)
            .formatInstantToDateString(locale = locale)

    private fun expectedMdlSuccess(createdOn: String, validTill: String) =
        DashboardDocumentDetailInteractorGetDocumentDetail.Success(
            documentType = mockedMdlDocName,
            createdOn = createdOn,
            validTill = validTill,
            physicalDocumentName = mockedMdlDocName,
            topBarBackgroundColor = null,
            topBarBackgroundImageUri = null,
            topBarTextColor = null,
            eaaCardData = expectedMdlEaaCardData(),
        )

    /** Gives [document] one mdoc credential whose MSO carries the given validity info. */
    private suspend fun stubMso(
        document: IssuedDocument,
        signed: kotlin.time.Instant,
        validUntil: kotlin.time.Instant,
    ) {
        val mso = mock<MobileSecurityObject> {
            on { signedAt } doReturn signed
            on { this.validUntil } doReturn validUntil
        }
        val credential = mock<MdocCredential> { on { this.mso } doReturn mso }
        whenever(document.getCredentials()).thenReturn(listOf(credential))
    }

    private val mockedMsoSigned = kotlin.time.Instant.parse("2024-02-01T12:00:00Z")
    private val mockedMsoValidUntil = kotlin.time.Instant.parse("2050-03-30T12:00:00Z")

    private fun tdateBytes(value: String): ByteArray {
        val length = value.length
        require(length < 24) { "CBOR inline text string length must be < 24" }
        val textStringHeader = (0x60 or length).toByte()
        return byteArrayOf(-64, textStringHeader) + value.map { it.code.toByte() }.toByteArray()
    }

    // The fixtures stand for documents issued in a batch; these tests are about the credential's own dates
    private fun IssuedDocument.notBatchIssued() = apply { whenever(initialCredentialsCount()).thenReturn(1) }

    private val authorizedAt = Instant.parse("2026-11-27T08:30:00Z")
    private val authorizationEnds = authorizedAt.plusSeconds(63071987L)

    private val provider = ProviderInfo(
        name = "Kraftfahrt-Bundesamt",
        legalName = null,
        identifier = null,
        country = "DE",
        privacyPolicyUri = null,
        supportUri = null,
    )

    private fun expectedMdlEaaCardData(): EaaCardData = EaaCardData(
        id = mockedMdlId,
        description = mockedMdlDocType,
        name = "",
        backgroundColor = null,
        backgroundImageUri = null,
        logoUri = null,
        validityDate = Instant.parse(mockedDocumentValidUntilDate),
    )

    private companion object {
        val PAST: kotlin.time.Instant = kotlin.time.Instant.parse("2020-01-01T00:00:00Z")
        val FUTURE: kotlin.time.Instant = kotlin.time.Instant.parse("2100-01-01T00:00:00Z")
    }
}
