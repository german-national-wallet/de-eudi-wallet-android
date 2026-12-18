/*
 * Copyright (c) 2026 European Commission
 *
 * Licensed under the EUPL, Version 1.2 or - as soon they will be approved by the European
 * Commission - subsequent versions of the EUPL (the "Licence"); You may not use this work
 * except in compliance with the Licence.
 *
 * You may obtain a copy of the Licence at:
 * https://joinup.ec.europa.eu/software/page/eupl
 *
 * Unless required by applicable law or agreed to in writing, software distributed under
 * the Licence is distributed on an "AS IS" basis, WITHOUT WARRANTIES OR CONDITIONS OF
 * ANY KIND, either express or implied. See the Licence for the specific language
 * governing permissions and limitations under the Licence.
 */

package eu.europa.ec.corelogic.controller

import android.net.Uri
import androidx.core.net.toUri
import eu.europa.ec.businesslogic.controller.log.LogController
import eu.europa.ec.corelogic.model.DisclosedDocumentDomain
import eu.europa.ec.eudi.iso18013.transfer.TransferEvent
import eu.europa.ec.eudi.iso18013.transfer.response.Request
import eu.europa.ec.eudi.iso18013.transfer.response.RequestProcessor
import eu.europa.ec.eudi.iso18013.transfer.response.Response
import eu.europa.ec.eudi.iso18013.transfer.response.ResponseResult
import eu.europa.ec.eudi.wallet.EudiWallet
import eu.europa.ec.eudi.wallet.document.DocumentExtensions
import eu.europa.ec.eudi.wallet.document.IssuedDocument
import eu.europa.ec.eudi.wallet.document.format.MsoMdocFormat
import eu.europa.ec.eudi.wallet.registration.RegistrationFailureReason
import eu.europa.ec.resourceslogic.provider.ResourceProvider
import eu.europa.ec.testfeature.mockedGenericErrorMessage
import eu.europa.ec.testlogic.extension.runTest
import eu.europa.ec.testlogic.rule.CoroutineTestRule
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.unmockkObject
import io.mockk.unmockkStatic
import junit.framework.TestCase.assertEquals
import junit.framework.TestCase.assertFalse
import junit.framework.TestCase.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import kotlinx.serialization.json.JsonArray
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.mockito.Mock
import org.mockito.MockitoAnnotations
import org.mockito.kotlin.after
import org.mockito.kotlin.any
import org.mockito.kotlin.anyOrNull
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.doAnswer
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.timeout
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import org.multipaz.cbor.Tstr
import org.multipaz.claim.Claim
import org.multipaz.claim.MdocClaim
import org.multipaz.credential.Credential
import org.multipaz.credential.SecureAreaBoundCredential
import org.multipaz.document.Document
import org.multipaz.presentment.CredentialMatchSourceOpenID4VP
import org.multipaz.presentment.CredentialPresentmentSetOptionMemberMatch
import org.multipaz.presentment.CredentialQueryResult
import org.multipaz.presentment.CredentialSelection
import org.multipaz.request.MdocRequestedClaim
import org.multipaz.request.RequestedClaim
import org.multipaz.request.Requester
import org.multipaz.securearea.AndroidKeystoreKeyInfo
import org.multipaz.securearea.AndroidKeystoreKeyUnlockData
import org.multipaz.securearea.AndroidKeystoreSecureArea
import org.multipaz.securearea.KeyUnlockData
import org.multipaz.securearea.SecureArea
import org.sprind.wallet.analyticslogic.controller.Telemetry
import org.sprind.wallet.corelogic.activity.ActivityLogEntry
import org.sprind.wallet.corelogic.activity.ActivityLogRepository
import org.sprind.wallet.corelogic.activity.ActivityRejection
import org.sprind.wallet.corelogic.activity.ActivityResult
import org.sprind.wallet.corelogic.activity.ActivityType
import org.sprind.wallet.corelogic.controller.ReissuanceTracker
import org.sprind.wallet.corelogic.model.RelyingPartyRegistrationStatus
import org.sprind.wallet.corelogic.presentationerror.PresentationError
import org.sprind.wallet.corelogic.presentationerror.VerifierRejectedException
import java.net.SocketTimeoutException
import java.net.URI

/**
 * Covers the two things the controller does between a received request and the response: deciding
 * which credentials need a device-authentication prompt, and narrowing the presentment selection
 * to what the user consented to.
 *
 * Both moved off `DisclosedDocument`/`DocumentId` with wallet-core v0.30.0 — consent is now a
 * [CredentialSelection] the controller narrows and hands to `generateResponse`, and key
 * unlock is per `Credential`, not per document — so every test here drives the real listener path:
 * a selection only ever reaches the controller through a `TransferEvent.RequestReceived`.
 */
class WalletCorePresentationControllerTest {

    @get:Rule
    val coroutineRule = CoroutineTestRule()

    @Mock
    private lateinit var eudiWallet: EudiWallet

    @Mock
    private lateinit var resourceProvider: ResourceProvider

    @Mock
    private lateinit var logController: LogController

    @Mock
    private lateinit var telemetry: Telemetry

    @Mock
    private lateinit var activityLog: ActivityLogRepository

    private lateinit var closeable: AutoCloseable

    /**
     * Completed with the listener the controller registers with the wallet. `events` runs its
     * upstream on [kotlinx.coroutines.Dispatchers.IO] (`safeAsync`), so registration happens on a
     * real thread that the test scheduler cannot advance — the tests await this instead.
     */
    private val registeredListener = CompletableDeferred<TransferEvent.Listener>()

    /** Every listener the controller registered, so a test can answer as the verifier would. */
    private val rejectionListeners = mutableListOf<TransferEvent.Listener>()

    /** Every listener the controller took back off the wallet. */
    private val removedListeners = mutableListOf<TransferEvent.Listener>()

    private val subject: WalletCorePresentationControllerImpl by lazy {
        WalletCorePresentationControllerImpl(
            eudiWallet = eudiWallet,
            resourceProvider = resourceProvider,
            logController = logController,
            telemetry = telemetry,
            activityLog = activityLog,
            reissuanceTracker = reissuanceTracker,
            dispatcher = coroutineRule.testDispatcher,
        )
    }

    private val reissuanceTracker = ReissuanceTracker()

    @Before
    fun before() {
        closeable = MockitoAnnotations.openMocks(this)
        whenever(resourceProvider.genericErrorMessage()).thenReturn(mockedGenericErrorMessage)
        whenever(telemetry.currentTraceId()).thenReturn("test-trace-id")
        doAnswer { invocation ->
            val listener = invocation.getArgument<TransferEvent.Listener>(0)
            registeredListener.complete(listener)
            rejectionListeners += listener
            invocation.mock
        }.whenever(eudiWallet).addTransferEventListener(any())
        doAnswer { invocation ->
            removedListeners += invocation.getArgument<TransferEvent.Listener>(0)
            invocation.mock
        }.whenever(eudiWallet).removeTransferEventListener(any())
        subject.setConfig(PresentationControllerConfig.Ble(initiator = "route"))
    }

    @After
    fun after() {
        unmockkObject(DocumentExtensions)
        closeable.close()
    }

    @Test
    fun `checkForKeyUnlock asks for authentication when the credential's keystore key requires it`() =
        coroutineRule.runTest {
            val credential = androidKeystoreCredential(userAuthenticationRequired = true)
            receiveRequest(selectionOf(match(credential)))
            subject.updateRequestedDocuments(mutableListOf(consentTo(DOCUMENT_ID)))

            val result = subject.checkForKeyUnlock().first()

            assertTrue(
                "Expected an authentication request but got $result",
                result is CheckKeyUnlockPartialState.UserAuthenticationRequired,
            )
            assertEquals(
                1,
                (result as CheckKeyUnlockPartialState.UserAuthenticationRequired)
                    .authenticationData.size,
            )
        }

    @Test
    fun `checkForKeyUnlock is ready to send when the keystore key needs no authentication`() =
        coroutineRule.runTest {
            val credential = androidKeystoreCredential(userAuthenticationRequired = false)
            receiveRequest(selectionOf(match(credential)))
            subject.updateRequestedDocuments(mutableListOf(consentTo(DOCUMENT_ID)))

            val result = subject.checkForKeyUnlock().first()

            assertEquals(CheckKeyUnlockPartialState.RequestIsReadyToBeSent, result)
        }

    @Test
    fun `checkForKeyUnlock is ready to send for a credential outside the Android Keystore`() =
        // rWSCA credentials are not secure-area bound here and run their own unlock flow; the
        // Android prompt must not be raised for them.
        coroutineRule.runTest {
            val credential = plainCredential(DOCUMENT_ID, CREDENTIAL_ID)
            receiveRequest(selectionOf(match(credential)))
            subject.updateRequestedDocuments(mutableListOf(consentTo(DOCUMENT_ID)))

            val result = subject.checkForKeyUnlock().first()

            assertEquals(CheckKeyUnlockPartialState.RequestIsReadyToBeSent, result)
        }

    @Test
    fun `checkForKeyUnlock prompts once for a credential matched more than once`() =
        // A credential can satisfy several members of the same request; prompting per match would
        // show the user the same device-authentication dialog twice.
        coroutineRule.runTest {
            val credential = androidKeystoreCredential(userAuthenticationRequired = true)
            receiveRequest(selectionOf(match(credential), match(credential)))
            subject.updateRequestedDocuments(mutableListOf(consentTo(DOCUMENT_ID)))

            val result = subject.checkForKeyUnlock().first()

            assertEquals(
                1,
                (result as CheckKeyUnlockPartialState.UserAuthenticationRequired)
                    .authenticationData.size,
            )
        }

    @Test
    fun `checkForKeyUnlock emits nothing before consent has been reported`() =
        // Nothing may be disclosed - not even a key unlock prompt - until the consent UI reports a
        // selection.
        coroutineRule.runTest {
            receiveRequest(selectionOf(match(androidKeystoreCredential(true))))

            assertEquals(emptyList<CheckKeyUnlockPartialState>(), subject.checkForKeyUnlock().toList())
        }

    @Test
    fun `the sent selection carries only the consented claims`() =
        coroutineRule.runTest {
            val credential = plainCredential(DOCUMENT_ID, CREDENTIAL_ID)
            val kept = requestedClaim("family_name")
            val withheld = requestedClaim("birth_date")
            val processed = receiveRequest(
                selectionOf(match(credential, kept, withheld))
            )
            subject.updateRequestedDocuments(
                mutableListOf(consentTo(DOCUMENT_ID, kept))
            )

            subject.sendRequestedDocuments()

            assertEquals(
                listOf(kept),
                processed.generatedFrom?.matches?.single()?.claims?.keys?.toList(),
            )
        }

    @Test
    fun `a document the user did not consent to is dropped from the sent selection`() =
        coroutineRule.runTest {
            val consented = plainCredential(DOCUMENT_ID, CREDENTIAL_ID)
            val refused = plainCredential(OTHER_DOCUMENT_ID, OTHER_CREDENTIAL_ID)
            val claim = requestedClaim("family_name")
            val processed = receiveRequest(
                selectionOf(match(consented, claim), match(refused, claim))
            )
            subject.updateRequestedDocuments(
                mutableListOf(consentTo(DOCUMENT_ID, claim))
            )

            subject.sendRequestedDocuments()

            assertEquals(
                listOf(DOCUMENT_ID),
                processed.generatedFrom?.matches?.map { it.credential.document.identifier },
            )
        }

    @Test
    fun `a match that requests no claims survives narrowing`() =
        // OpenID4VP 6.4.1: a Credential Query without `claims` asks for a presentation with no
        // selectively disclosable claim. There is nothing to narrow, and dropping it would break
        // the verifier's credential_sets.
        coroutineRule.runTest {
            val credential = plainCredential(DOCUMENT_ID, CREDENTIAL_ID)
            val processed = receiveRequest(selectionOf(match(credential)))
            subject.updateRequestedDocuments(mutableListOf(consentTo(DOCUMENT_ID)))

            subject.sendRequestedDocuments()

            assertEquals(1, processed.generatedFrom?.matches?.size)
        }

    @Test
    fun `sendRequestedDocuments fails while no consent has been reported`() =
        coroutineRule.runTest {
            val processed = receiveRequest(
                selectionOf(match(plainCredential(DOCUMENT_ID, CREDENTIAL_ID)))
            )

            val result = subject.sendRequestedDocuments()

            assertTrue(
                "Expected a failure but got $result",
                result is SendRequestedDocumentsPartialState.Failure,
            )
            assertEquals(
                "test-trace-id",
                (result as SendRequestedDocumentsPartialState.Failure).traceId,
            )
            assertEquals(null, processed.generatedFrom)
        }

    @Test
    fun `rejecting a remote presentation dispatches the refusal to the verifier`() =
        coroutineRule.runTest {
            remotePresentation()
            answerRejectionWith(TransferEvent.ResponseSent)

            val result = subject.rejectPresentation()

            verify(eudiWallet).rejectRemotePresentation()
            assertEquals(RejectPresentationPartialState.Delivered, result)
        }

    @Test
    fun `a verifier that answers the refusal with a redirect has it reported back`() =
        // The refusal is what the verifier gets; where it wants the user sent afterwards is a
        // separate decision, and one the user still has to be given.
        coroutineRule.runTest {
            remotePresentation()
            val redirect = URI.create("https://verifier.example.com/denied")
            answerRejectionWith(TransferEvent.Redirect(redirect))

            val result = subject.rejectPresentation()

            assertEquals(RejectPresentationPartialState.Redirect(redirect), result)
        }

    @Test
    fun `a verifier that fails the refusal is reported as a failure, not as a redirect`() =
        coroutineRule.runTest {
            remotePresentation()
            answerRejectionWith(TransferEvent.Error(IllegalStateException("response_uri refused")))

            val result = subject.rejectPresentation()

            assertTrue(
                "Expected a failure but got $result",
                result is RejectPresentationPartialState.Failure,
            )
        }

    @Test
    fun `a verifier that rejects the refusal without a redirect is reported as a failure without waiting for the timeout`() =
        // Core reports this as TransferEvent.Rejected; nothing else will complete the wait.
        coroutineRule.runTest {
            remotePresentation()
            answerRejectionWith(TransferEvent.Rejected(null))

            val result = subject.rejectPresentation()

            assertEquals(
                RejectPresentationPartialState.Failure(error = VerifierRejectedException.MESSAGE),
                result,
            )
        }

    @Test
    fun `a verifier that rejects the refusal but asks for a redirect has it reported back`() =
        // The answer to a refusal changes nothing for the user, who has declined either way.
        coroutineRule.runTest {
            remotePresentation()
            val redirect = URI.create("https://verifier.example.com/expired")
            answerRejectionWith(TransferEvent.Rejected(redirect))

            val result = subject.rejectPresentation()

            assertEquals(RejectPresentationPartialState.Redirect(redirect), result)
        }

    @Test
    fun `a verifier that never answers the refusal does not hold the caller`() =
        // The user has already declined and nothing was disclosed, so an unreachable verifier must
        // not keep them on the screen waiting for it.
        coroutineRule.runTest {
            remotePresentation()

            val result = subject.rejectPresentation()

            assertTrue(
                "Expected a failure but got $result",
                result is RejectPresentationPartialState.Failure,
            )
        }

    @Test
    fun `the listener that waits for the answer is taken off the wallet afterwards`() =
        // It outlives nothing: left registered, it would still be holding a completed deferred the
        // next presentation's events land on.
        coroutineRule.runTest {
            remotePresentation()
            answerRejectionWith(TransferEvent.ResponseSent)

            subject.rejectPresentation()

            assertEquals(
                rejectionListeners.size,
                rejectionListeners.count { removedListeners.contains(it) },
            )
        }

    @Test
    fun `a proximity presentation sends no refusal`() =
        // ISO 18013-5 has no error response to carry one; `rejectRemotePresentation` would act on
        // whatever OpenID4VP session happened to be left behind.
        coroutineRule.runTest {
            subject.setConfig(PresentationControllerConfig.Ble(initiator = "route"))

            val result = subject.rejectPresentation()

            verify(eudiWallet, never()).rejectRemotePresentation()
            assertEquals(RejectPresentationPartialState.Delivered, result)
        }

    /** Puts the controller on the OpenID4VP transport, the only one that can carry a refusal. */
    private fun remotePresentation() = subject.setConfig(
        PresentationControllerConfig.OpenId4VP(uri = "openid4vp://request", initiator = "route")
    )

    /**
     * Makes the verifier answer [event] the moment the refusal is dispatched, which is what a real
     * one does through the listener the controller registers for exactly this.
     */
    private fun answerRejectionWith(event: TransferEvent) {
        doAnswer {
            rejectionListeners.forEach { it.onTransferEvent(event) }
            Unit
        }.whenever(eudiWallet).rejectRemotePresentation()
    }

    @Test
    fun `a sent presentation is logged with what was requested and what was shared`() =
        coroutineRule.runTest {
            walletHolds(DOCUMENT_ID)
            val kept = requestedClaim("family_name")
            val withheld = requestedClaim("birth_date")
            receiveRequest(selectionOf(match(plainCredential(DOCUMENT_ID, CREDENTIAL_ID), kept, withheld)))
            subject.updateRequestedDocuments(mutableListOf(consentTo(DOCUMENT_ID, kept)))

            subject.sendRequestedDocuments()
            subject.stopPresentation()

            val entry = recordedEntry()
            assertEquals(ActivityType.PRESENTATION, entry.type)
            assertEquals(ActivityResult.COMPLETED, entry.result)
            val credential = entry.credentials.single()
            assertEquals(DOC_TYPE, credential.credentialIdentifier)
            assertEquals(
                listOf(listOf(NAMESPACE, "family_name"), listOf(NAMESPACE, "birth_date")),
                credential.requestedClaims,
            )
            assertEquals(listOf(listOf(NAMESPACE, "family_name")), credential.presentedClaims)
        }

    @Test
    fun `a refused presentation is logged once, with nothing shared`() =
        coroutineRule.runTest {
            walletHolds(DOCUMENT_ID)
            receiveRequest(
                selectionOf(match(plainCredential(DOCUMENT_ID, CREDENTIAL_ID), requestedClaim("family_name")))
            )

            subject.rejectPresentation()
            subject.stopPresentation()

            val entry = recordedEntry()
            assertEquals(ActivityResult.NOT_COMPLETED, entry.result)
            assertEquals(ActivityRejection.BY_USER, entry.rejection)
            assertEquals(emptyList<List<String>>(), entry.credentials.single().presentedClaims)
        }

    @Test
    fun `a request the wallet declines for overasking is logged as such`() =
        coroutineRule.runTest {
            walletHolds(DOCUMENT_ID)
            receiveRequest(
                selectionOf(match(plainCredential(DOCUMENT_ID, CREDENTIAL_ID), requestedClaim("family_name")))
            )
            subject.relyingPartyRegistration = RelyingPartyRegistrationStatus.OverAsking(overAskedClaims = emptyList())

            subject.rejectPresentation()

            assertEquals(ActivityRejection.OVERASKING, recordedEntry().rejection)
        }

    @Test
    fun `a request the wallet declines for an unregistered relying party is logged as such`() =
        coroutineRule.runTest {
            walletHolds(DOCUMENT_ID)
            receiveRequest(
                selectionOf(match(plainCredential(DOCUMENT_ID, CREDENTIAL_ID), requestedClaim("family_name")))
            )
            subject.relyingPartyRegistration =
                RelyingPartyRegistrationStatus.NotRegistered(RegistrationFailureReason.CERTIFICATE_ABSENT)

            subject.rejectPresentation()

            assertEquals(ActivityRejection.UNKNOWN_SERVICE, recordedEntry().rejection)
        }

    @Test
    fun `a request nothing in the wallet matches is declined without a rejection reason`() =
        coroutineRule.runTest {
            receiveRequest(selectionOf())

            subject.rejectPresentation()

            val entry = recordedEntry()
            assertEquals(ActivityResult.NOT_COMPLETED, entry.result)
            assertEquals(null, entry.rejection)
        }

    @Test
    fun `a response the relying party rejects is logged as rejected by the service`() =
        coroutineRule.runTest {
            walletHolds(DOCUMENT_ID)
            val claim = requestedClaim("family_name")
            receiveRequest(selectionOf(match(plainCredential(DOCUMENT_ID, CREDENTIAL_ID), claim)))
            subject.updateRequestedDocuments(mutableListOf(consentTo(DOCUMENT_ID, claim)))
            subject.sendRequestedDocuments()

            val outcome = async { subject.mappedCallbackStateFlow().first() }
            yield()
            registeredListener.await().onTransferEvent(
                TransferEvent.Rejected(null)
            )
            outcome.await()

            val entry = recordedEntry()
            assertEquals(ActivityResult.NOT_COMPLETED, entry.result)
            assertEquals(ActivityRejection.BY_SERVICE, entry.rejection)
            assertEquals(emptyList<List<String>>(), entry.credentials.single().presentedClaims)
        }

    @Test
    fun `an abandoned presentation is logged as rejected by the user`() =
        coroutineRule.runTest {
            walletHolds(DOCUMENT_ID)
            receiveRequest(
                selectionOf(match(plainCredential(DOCUMENT_ID, CREDENTIAL_ID), requestedClaim("family_name")))
            )

            subject.stopPresentation()

            val entry = recordedEntry()
            assertEquals(ActivityResult.NOT_COMPLETED, entry.result)
            assertEquals(ActivityRejection.BY_USER, entry.rejection)
        }

    @Test
    fun `a sent response that then fails is logged as shared`() =
        coroutineRule.runTest {
            walletHolds(DOCUMENT_ID)
            val claim = requestedClaim("family_name")
            receiveRequest(selectionOf(match(plainCredential(DOCUMENT_ID, CREDENTIAL_ID), claim)))
            subject.updateRequestedDocuments(mutableListOf(consentTo(DOCUMENT_ID, claim)))
            subject.sendRequestedDocuments()

            val outcome = async { subject.mappedCallbackStateFlow().first() }
            yield()
            registeredListener.await().onTransferEvent(TransferEvent.Error(IllegalStateException("timeout")))
            outcome.await()

            val entry = recordedEntry()
            assertEquals(ActivityResult.COMPLETED, entry.result)
            assertEquals(listOf(listOf(NAMESPACE, "family_name")), entry.credentials.single().presentedClaims)
        }

    @Test
    fun `nothing is logged without a request`() =
        coroutineRule.runTest {
            subject.stopPresentation()

            verify(activityLog, never()).recordFrom(any())
        }

    private fun walletHolds(documentId: String) {
        val document = mock<IssuedDocument> {
            on { id } doReturn documentId
            on { format } doReturn MsoMdocFormat(DOC_TYPE)
        }
        whenever(eudiWallet.getDocumentById(documentId)).thenReturn(document)
    }

    private fun recordedEntry(): ActivityLogEntry {
        val captor = argumentCaptor<() -> ActivityLogEntry>()
        verify(activityLog).recordFrom(captor.capture())
        return captor.firstValue()
    }

    @Test
    fun `a remote request is fetched only once a running re-issuance is done`() =
        coroutineRule.runTest {
            remotePresentation()
            val reissuance = reissuanceTracker.begin()

            val collector = launch { subject.events.collect { } }
            // events runs on a real thread the test scheduler cannot advance.
            withContext(Dispatchers.Default) {
                withTimeout(5.seconds) { reissuanceTracker.waiters.first { it > 0 } }
            }
            // The listener goes on right before the request is fetched.
            assertFalse(registeredListener.isCompleted)

            reissuanceTracker.end(reissuance)
            registeredListener.await()
            collector.cancel()
        }

    @Test
    fun `a replaced presentation stopping late leaves the newer one's remote session running`() =
        coroutineRule.runTest {
            mockkStatic(Uri::class)
            every { any<String>().toUri() } returns mockk()
            remotePresentation()
            val newer = WalletCorePresentationControllerImpl(
                eudiWallet = eudiWallet,
                resourceProvider = resourceProvider,
                logController = logController,
                telemetry = telemetry,
                activityLog = activityLog,
                reissuanceTracker = reissuanceTracker,
                dispatcher = coroutineRule.testDispatcher,
            ).apply {
                setConfig(PresentationControllerConfig.OpenId4VP(uri = "openid4vp://newer", initiator = "route"))
            }

            val olderCollector = launch { subject.events.collect { } }
            verify(eudiWallet, timeout(5_000).times(1)).startRemotePresentation(anyOrNull(), anyOrNull())
            val newerCollector = launch { newer.events.collect { } }
            verify(eudiWallet, timeout(5_000).times(2)).startRemotePresentation(anyOrNull(), anyOrNull())

            subject.stopPresentation()
            verify(eudiWallet, after(500).never()).stopRemotePresentation()

            newer.stopPresentation()
            verify(eudiWallet, timeout(5_000).times(1)).stopRemotePresentation()
            olderCollector.cancel()
            newerCollector.cancel()
            unmockkStatic(Uri::class)
        }

    @Test
    fun `TransferEvent Error is mapped to a typed PresentationError`() =
        coroutineRule.runTest {
            val collector = launch { subject.events.collect { } }
            val listener = registeredListener.await()

            listener.onTransferEvent(
                TransferEvent.Error(RuntimeException("something went wrong"))
            )

            val errorState = subject.events.first { it is TransferEventPartialState.Error }
            collector.cancel()

            assertTrue(errorState is TransferEventPartialState.Error)
            val presentationError = (errorState as TransferEventPartialState.Error).error
            assertTrue(
                "Expected Unclassified but got ${presentationError.bucket}",
                presentationError is PresentationError.Unclassified,
            )
            assertEquals("test-trace-id", presentationError.traceId)
        }

    @Test
    fun `a relying party that does not answer the request in time is a relying party timeout`() =
        coroutineRule.runTest {
            val error = transferErrorFor(SocketTimeoutException("timeout"))

            assertEquals(
                PresentationError.RelyingPartySideSubType.RELYING_PARTY_TIMEOUT,
                (error as PresentationError.RelyingPartySide).subType,
            )
        }

    @Test
    fun `a slow response endpoint is a slow connection, not a relying party timeout`() =
        coroutineRule.runTest {
            receiveRequest(
                selectionOf(match(plainCredential(DOCUMENT_ID, CREDENTIAL_ID), requestedClaim("family_name")))
            )

            val error = transferErrorFor(SocketTimeoutException("timeout"))

            assertEquals(
                PresentationError.IntermittentSubType.NETWORK,
                (error as PresentationError.Intermittent).subType,
            )
        }

    /** Delivers [throwable] as a [TransferEvent.Error] and returns what the controller emits for it. */
    private suspend fun CoroutineScope.transferErrorFor(throwable: Throwable): PresentationError {
        val collector = launch { subject.events.collect { } }
        registeredListener.await().onTransferEvent(TransferEvent.Error(throwable))
        val errorState = subject.events.first { it is TransferEventPartialState.Error }
        collector.cancel()
        return (errorState as TransferEventPartialState.Error).error
    }

    /**
     * Subscribes to [WalletCorePresentationControllerImpl.events] so the controller registers its
     * listener with the wallet, then delivers [selection] through it the way a real transfer does.
     */
    private suspend fun CoroutineScope.receiveRequest(
        selection: CredentialSelection,
    ): FakeProcessedRequest {
        val collector = launch { subject.events.collect { } }
        val listener = registeredListener.await()

        // The controller records the selection synchronously while handling the event, so it is in
        // place the moment this returns.
        val processed = FakeProcessedRequest(selection)
        listener.onTransferEvent(TransferEvent.RequestReceived(processed, FakeRequest))

        // The shared flow was started lazily and stays started, so the controller keeps the
        // request; only this test's collection of it ends here.
        collector.cancel()
        return processed
    }

    private fun selectionOf(vararg matches: CredentialPresentmentSetOptionMemberMatch) =
        CredentialSelection(matches = matches.toList())

    private fun match(
        credential: Credential,
        vararg claims: RequestedClaim,
    ) = CredentialPresentmentSetOptionMemberMatch(
        credential = credential,
        claims = claims.associateWith { claimValue() },
        // Narrowing and key unlock never read the source; only the credential and claims matter.
        source = mock<CredentialMatchSourceOpenID4VP>(),
        transactionData = emptyList(),
    )

    private fun consentTo(documentId: String, vararg claims: RequestedClaim) =
        DisclosedDocumentDomain(documentId = documentId, disclosedClaims = claims.toSet())

    private fun requestedClaim(dataElementName: String): RequestedClaim = MdocRequestedClaim(
        id = null,
        docType = DOC_TYPE,
        namespaceName = NAMESPACE,
        dataElementName = dataElementName,
        intentToRetain = false,
        values = JsonArray(emptyList()),
    )

    private fun claimValue(): Claim = MdocClaim(
        displayName = "Claim",
        attribute = null,
        docType = DOC_TYPE,
        namespaceName = NAMESPACE,
        dataElementName = "claim",
        value = Tstr("value"),
    )

    private fun plainCredential(documentId: String, credentialId: String): Credential {
        val document = mock<Document> { on { identifier } doReturn documentId }
        return mock<Credential> {
            on { this.document } doReturn document
            on { identifier } doReturn credentialId
        }
    }

    /** A credential whose key lives in the Android Keystore, as a PID or EAA credential does. */
    private fun androidKeystoreCredential(
        userAuthenticationRequired: Boolean,
    ): SecureAreaBoundCredential {
        val document = mock<Document> { on { identifier } doReturn DOCUMENT_ID }
        val secureArea = mockk<AndroidKeystoreSecureArea>()
        val keyInfo = mockk<AndroidKeystoreKeyInfo>()
        coEvery { secureArea.getKeyInfo(KEY_ALIAS) } returns keyInfo
        every { keyInfo.isUserAuthenticationRequired } returns userAuthenticationRequired

        if (userAuthenticationRequired) {
            val unlockData = mockk<AndroidKeystoreKeyUnlockData>()
            coEvery { unlockData.getCryptoObjectForSigning() } returns null
            mockkObject(DocumentExtensions)
            every {
                DocumentExtensions.getDefaultKeyUnlockData(secureArea as SecureArea, KEY_ALIAS)
            } returns unlockData
        }

        return mock<SecureAreaBoundCredential> {
            on { this.document } doReturn document
            on { identifier } doReturn CREDENTIAL_ID
            on { this.secureArea } doReturn secureArea
            on { alias } doReturn KEY_ALIAS
        }
    }

    /** The raw request is only carried through the event; nothing under test reads it. */
    private object FakeRequest : Request

    /**
     * Stands in for the transport's `ProcessedRequest.Success`, recording the selection the
     * controller hands to `generateResponse` — that narrowed selection is what actually gets sent.
     */
    private class FakeProcessedRequest(
        selection: CredentialSelection,
    ) : RequestProcessor.ProcessedRequest.Success(
        presentmentData = CredentialQueryResult(credentialSets = emptyList()),
        requester = Requester(requesterIdentities = emptyList()),
        trustMetadata = null,
    ) {
        override val presentmentSelections: List<CredentialSelection> =
            listOf(selection)

        var generatedFrom: CredentialSelection? = null
            private set

        var unlockDataUsed: Map<String, KeyUnlockData> = emptyMap()
            private set

        override suspend fun generateResponse(
            selection: CredentialSelection,
            keyUnlockData: Map<String, KeyUnlockData>,
        ): ResponseResult {
            generatedFrom = selection
            unlockDataUsed = keyUnlockData
            return ResponseResult.Success(FakeResponse)
        }

        private object FakeResponse : Response
    }

    private companion object {
        const val DOCUMENT_ID = "pid-document"
        const val OTHER_DOCUMENT_ID = "eaa-document"
        const val CREDENTIAL_ID = "pid-credential"
        const val OTHER_CREDENTIAL_ID = "eaa-credential"
        const val KEY_ALIAS = "android-key-alias"
        const val DOC_TYPE = "eu.europa.ec.eudi.pid.1"
        const val NAMESPACE = "eu.europa.ec.eudi.pid.1"
    }
}
