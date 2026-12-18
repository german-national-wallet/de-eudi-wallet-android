package eu.europa.ec.corelogic.controller

import com.nimbusds.jose.jwk.JWK
import com.nimbusds.jwt.SignedJWT
import com.nimbusds.oauth2.sdk.auth.ClientAuthenticationMethod
import eu.europa.ec.eudi.openid4vci.CredentialConfigurationIdentifier
import eu.europa.ec.eudi.openid4vci.CredentialIssuerMetadata
import eu.europa.ec.eudi.openid4vci.CredentialIssuanceError.AccessTokenRequestFailed
import eu.europa.ec.eudi.openid4vci.CredentialIssuerMetadataError.InvalidSignedMetadata
import eu.europa.ec.eudi.openid4vci.CredentialIssuerMetadataError.MissingSignedMetadata
import eu.europa.ec.eudi.openid4vci.CredentialOfferRequestError.UnableToResolveCredentialIssuerMetadata
import eu.europa.ec.eudi.openid4vci.CredentialOfferRequestException
import eu.europa.ec.eudi.openid4vci.Grants
import eu.europa.ec.eudi.wallet.EudiWallet
import eu.europa.ec.eudi.wallet.document.CreateDocumentSettings
import eu.europa.ec.eudi.wallet.document.DeferredDocument
import eu.europa.ec.eudi.wallet.document.IssuedDocument
import eu.europa.ec.eudi.wallet.document.KeyProtectionState
import eu.europa.ec.eudi.wallet.document.Outcome
import eu.europa.ec.eudi.wallet.document.UnsignedDocument
import eu.europa.ec.eudi.wallet.document.format.DocumentFormat
import eu.europa.ec.eudi.wallet.document.format.MsoMdocFormat
import eu.europa.ec.eudi.wallet.document.format.SdJwtVcFormat
import eu.europa.ec.eudi.wallet.issue.openid4vci.DeferredIssueResult
import eu.europa.ec.eudi.wallet.trust.IssuerNotTrustedException
import eu.europa.ec.eudi.wallet.issue.openid4vci.IssueEvent
import eu.europa.ec.eudi.wallet.issue.openid4vci.Offer
import eu.europa.ec.eudi.wallet.issue.openid4vci.OfferResult
import eu.europa.ec.eudi.wallet.issue.openid4vci.OpenId4VciManager
import eu.europa.ec.eudi.wallet.issue.openid4vci.dpop.DPopConfig
import eu.europa.ec.eudi.wallet.issue.openid4vci.reissue.ReissuanceAuthorizationException
import eu.europa.ec.authenticationlogic.controller.appattestation.AppAttestationController
import eu.europa.ec.authenticationlogic.controller.appattestation.WalletAttestationGenerationResult
import eu.europa.ec.authenticationlogic.controller.storage.HardwareKeyStorageController
import eu.europa.ec.authenticationlogic.jwt.JwtParser
import eu.europa.ec.authenticationlogic.model.JwtKeyPair
import eu.europa.ec.authenticationlogic.model.WalletInstanceAttestationSpec
import eu.europa.ec.businesslogic.BuildConfig
import eu.europa.ec.businesslogic.controller.log.LogController
import eu.europa.ec.corelogic.config.WalletCoreConfig
import eu.europa.ec.resourceslogic.R
import eu.europa.ec.resourceslogic.provider.ResourceProvider
import eu.europa.ec.testfeature.mockedExceptionWithNoMessage
import eu.europa.ec.testfeature.mockedGenericErrorMessage
import eu.europa.ec.testlogic.extension.runFlowTest
import eu.europa.ec.testlogic.extension.runTest
import eu.europa.ec.testlogic.rule.CoroutineTestRule
import junit.framework.TestCase.assertEquals
import junit.framework.TestCase.assertFalse
import junit.framework.TestCase.assertNull
import junit.framework.TestCase.assertTrue
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.mockito.Mock
import org.mockito.Mockito.mock
import org.mockito.MockitoAnnotations
import org.mockito.kotlin.any
import org.mockito.kotlin.anyOrNull
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.atLeast
import org.mockito.kotlin.doAnswer
import org.mockito.kotlin.doThrow
import org.mockito.kotlin.eq
import org.mockito.kotlin.never
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import kotlin.time.Instant
import org.sprind.wallet.networklogic.common.HttpRateLimitedException
import org.sprind.wallet.networklogic.common.NetworkFailure
import org.sprind.wallet.corelogic.controller.ReissueDocumentPartialState
import org.sprind.wallet.corelogic.activity.ActivityCredential
import org.sprind.wallet.corelogic.activity.ActivityLogEntry
import org.sprind.wallet.corelogic.activity.ActivityLogRepository
import org.sprind.wallet.corelogic.activity.ActivityResult
import org.sprind.wallet.corelogic.activity.ActivityType
import org.sprind.wallet.corelogic.activity.InteractingParty
import org.sprind.wallet.corelogic.activity.newActivityLogEntry
import org.sprind.wallet.corelogic.config.PidConfigurationOverrides
import org.sprind.wallet.corelogic.controller.buildAsMetadata
import org.sprind.wallet.corelogic.controller.buildOffer
import org.sprind.wallet.corelogic.issuance.CustomTabAuthorizationHandler
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import org.sprind.wallet.corelogic.controller.ReissuanceTracker
import org.multipaz.crypto.Algorithm
import org.multipaz.securearea.AndroidKeystoreSecureArea
import org.multipaz.securearea.SecureArea
import org.multipaz.securearea.SecureAreaRepository
import java.net.SocketTimeoutException
import java.security.PrivateKey
import java.security.interfaces.ECPrivateKey


class WalletCoreDocumentsControllerTest {
    @get:Rule
    val coroutineRule = CoroutineTestRule()

    @Mock
    private lateinit var resourceProvider: ResourceProvider

    @Mock
    private lateinit var eudiWallet: EudiWallet

    @Mock
    private lateinit var openId4VciManager: OpenId4VciManager

    @Mock
    private lateinit var hardwareKeyStorageController: HardwareKeyStorageController

    @Mock
    private lateinit var walletCoreConfig: WalletCoreConfig

    @Mock
    private lateinit var jwtParser: JwtParser

    @Mock
    private lateinit var appAttestationController: AppAttestationController

    private val configIssuerUrl = "https://issuer.eudiw.dev"
    private val attestationBasedIssuerUrl = "https://wallet-provider.eudiw.dev"
    private val unknownEaaIssuerUrl = "https://eaa-provider.example.com"

    private val config: OpenId4VciManager.Config =
        OpenId4VciManager.Config.Builder()
            .withClientAuthenticationType(
                OpenId4VciManager.ClientAuthenticationType.None("https://issuer.eudiw.dev")
            )
            .withAuthFlowRedirectionURI("https://example.com/auth")
            .build()

    private val attestationBasedConfig: OpenId4VciManager.Config =
        OpenId4VciManager.Config.Builder()
            .withClientAuthenticationType(
                OpenId4VciManager.ClientAuthenticationType.AttestationBased(
                    "https://wallet-provider.eudiw.dev"
                )
            )
            .withAuthFlowRedirectionURI("https://example.com/auth")
            .build()

    @Mock
    private lateinit var logController: LogController

    @Mock
    private lateinit var telemetry: org.sprind.wallet.analyticslogic.controller.Telemetry

    private lateinit var closeable: AutoCloseable

    private var pidConfigurationOverrides = PidConfigurationOverrides()

    /** The PID issuer the controller sees; a test may switch it, as the debug config does at runtime. */
    private var pidIssuerUrl = PID_ISSUER_URL

    private val subject: WalletCoreDocumentsController by lazy {
        WalletCoreDocumentsControllerImpl(
            resourceProvider = resourceProvider,
            eudiWallet = eudiWallet,
            walletCoreConfig = walletCoreConfig,
            pidIssuerUrlProvider = { pidIssuerUrl },
            authorizationHandler = mock(),
            customTabAuthorizationHandler = customTabAuthorizationHandler,
            hardwareKeyStorageController = hardwareKeyStorageController,
            appAttestationController = appAttestationController,
            logController = logController,
            ktorHttpClientFactory = null,
            telemetry = telemetry,
            pidConfigurationOverridesProvider = { pidConfigurationOverrides },
            // Runs issuanceEventScope on the test scheduler instead of Dispatchers.IO.
            dispatcher = coroutineRule.testDispatcher,
            activityLog = activityLog,
            reissuanceTracker = reissuanceTracker,
        )
    }

    private val reissuanceTracker = ReissuanceTracker()

    private val activityLog: ActivityLogRepository = mock(ActivityLogRepository::class.java)

    private val customTabAuthorizationHandler = CustomTabAuthorizationHandler { }

    @Before
    fun before() {
        closeable = MockitoAnnotations.openMocks(this)

        whenever(resourceProvider.getString(R.string.issuance_generic_error))
            .thenReturn(mockedGenericErrorMessage)

        whenever(walletCoreConfig.vciConfig).thenReturn(
            mapOf(
                configIssuerUrl to config,
                attestationBasedIssuerUrl to attestationBasedConfig,
            )
        )
        whenever(walletCoreConfig.defaultDPopConfig).thenReturn(DPopConfig.Disabled)
        whenever(eudiWallet.createOpenId4VciManager(any(), anyOrNull()))
            .thenReturn(openId4VciManager)

        // Stub telemetry.startSpan to return a mock SpanHandle so recordResumeFailure
        // doesn't NPE on span.span.recordException / setAttribute / close
        val mockSpanHandle = mock(org.sprind.wallet.analyticslogic.controller.SpanHandle::class.java)
        val mockSpan = mock(io.opentelemetry.api.trace.Span::class.java)
        whenever(mockSpanHandle.span).thenReturn(mockSpan)
        whenever(telemetry.startSpan(any(), any())).thenReturn(mockSpanHandle)
    }

    @After
    fun after() {
        closeable.close()
    }

    /**
     * Re-issuance now generates a wallet instance attestation (WIA) and passes it to
     * OpenId4VciManager.reissueDocument(), so tests that reach that call must stub a successful
     * attestation. The concrete JWT/keys are irrelevant here — the manager is mocked.
     */
    private fun stubWalletAttestation() {
        val spec = WalletInstanceAttestationSpec(
            wbWiaJwt = mock(SignedJWT::class.java),
            wiWiaPopKeyPair = JwtKeyPair(
                public = mock(JWK::class.java),
                private = mock(PrivateKey::class.java),
            ),
        )
        whenever(appAttestationController.generateAttestation())
            .thenReturn(flowOf(WalletAttestationGenerationResult.Success(spec)))
    }


    @Test
    fun `Given api client throws error, issueDocumentByConfigurationIdentifierAttested() returns Failure result`() =
        coroutineRule.runTest {
            // Given
            val mockJwt: SignedJWT = mock()
            val fakeWalletAttestation =
                "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJzdWIiOiIxMjM0NTY3ODkwIiwibmFtZSI6IkpvaG4gRG9lIiwiaWF0IjoxNTE2MjM5MDIyfQ.SflKxwRJSMeKKF2QT4fwpMeJf36POk6yJV_adQssw5c"
            whenever(jwtParser.parseJwt(fakeWalletAttestation)).thenReturn(mockJwt)

            val mockAttestationSpec = mock(WalletInstanceAttestationSpec::class.java)

            val key: ECPrivateKey = mock()
            whenever(key.algorithm).thenReturn("EC")

            doThrow(mockedExceptionWithNoMessage as Throwable)
                .whenever(openId4VciManager).issueDocumentByConfigurationIdentifiersAttested(
                    issuerUrl = any(),
                    credentialConfigurationIds = eq(
                        listOf(WalletCoreDocumentsController.PID_CONFIGURATION_ID_MDOC.value)
                    ),
                    walletAttestation = any<SignedJWT>(),
                    walletWiaPopPublicKey = any(),
                    walletWiaPopPrivateKey = any(),
                    onIssueEvent = any(),
                    txCode = any(),
                    executor = any()
                )

            // When
            val result = subject.issueDocumentAttested(
                configId = WalletCoreDocumentsController.PID_CONFIGURATION_ID_MDOC.value,
                walletInstanceAttestationSpec = mockAttestationSpec,
                issuerId = "issuerId",
                issuanceMethod = IssuanceMethod.OPENID4VCI
            )

            result.runFlowTest {
                //Then

                val state = awaitItem()
                assertEquals(
                    IssueDocumentPartialState.Failure(
                        mockedGenericErrorMessage
                    ),
                    state
                )
                cancelAndIgnoreRemainingEvents()
            }
        }
    @Test
    fun `Given the PID issuance times out, issueDocumentAttested reports the timeout`() =
        coroutineRule.runTest {
            givenAttestedIssuanceFails(SocketTimeoutException("timeout"))

            issueAttestedPid().runFlowTest {
                val state = awaitItem() as IssueDocumentPartialState.Failure
                assertEquals(NetworkFailure.Timeout, state.networkFailure)
                assertFalse(state.isAuthorizationExpired)
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `Given the authorization expired after the eID step, issueDocumentAttested says so`() =
        coroutineRule.runTest {
            givenAttestedIssuanceFails(AccessTokenRequestFailed("invalid_request", "code expired"))

            issueAttestedPid().runFlowTest {
                val state = awaitItem() as IssueDocumentPartialState.Failure
                assertTrue(state.isAuthorizationExpired)
                assertNull(state.networkFailure)
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `Given one PID format is rate limited, the formats stored after it are deleted and the rate limit is reported once`() =
        coroutineRule.runTest {
            val retryAt = Instant.parse("2026-11-27T10:05:00Z")
            givenAttestedIssuanceSends(
                IssueEvent.Started(total = 2),
                IssueEvent.Failure(HttpRateLimitedException(retryAt = retryAt, fromGateway = true)),
                IssueEvent.Finished(issuedDocuments = listOf(STORED_PID_ID)),
            )
            whenever(eudiWallet.deleteDocumentById(STORED_PID_ID)).thenReturn(Outcome.success(null))

            issueAttestedPid().runFlowTest {
                val state = awaitItem() as IssueDocumentPartialState.Failure
                assertEquals(NetworkFailure.RateLimited(retryAt), state.networkFailure)
                expectNoEvents()
            }
            verify(eudiWallet).deleteDocumentById(STORED_PID_ID)
            verify(activityLog, never()).record(any())
        }

    @Test
    fun `Given the PID issuance finishes with fewer formats than requested, the stored ones are deleted and it fails`() =
        coroutineRule.runTest {
            givenAttestedIssuanceSends(
                IssueEvent.Started(total = 2),
                IssueEvent.Finished(issuedDocuments = listOf(STORED_PID_ID)),
            )
            whenever(eudiWallet.deleteDocumentById(STORED_PID_ID)).thenReturn(Outcome.success(null))

            issueAttestedPid().runFlowTest {
                assertTrue(awaitItem() is IssueDocumentPartialState.Failure)
                expectNoEvents()
            }
            verify(eudiWallet).deleteDocumentById(STORED_PID_ID)
            verify(activityLog, never()).record(any())
        }

    @Test
    fun `Given the PID issuance ends with a failure after a format was stored, the stored format is deleted`() =
        coroutineRule.runTest {
            // A failure outside the per-document processing ends the issuance without Finished.
            givenAttestedIssuanceSends(
                IssueEvent.Started(total = 2),
                IssueEvent.DocumentIssued(issuedPid(STORED_PID_ID)),
                IssueEvent.Failure(SocketTimeoutException("timeout")),
            )
            whenever(eudiWallet.deleteDocumentById(STORED_PID_ID)).thenReturn(Outcome.success(null))

            issueAttestedPid().runFlowTest {
                val state = awaitItem() as IssueDocumentPartialState.Failure
                assertEquals(NetworkFailure.Timeout, state.networkFailure)
                expectNoEvents()
            }
            verify(eudiWallet).deleteDocumentById(STORED_PID_ID)
        }

    @Test
    fun `Given a PID format is stored before a failure and Finished follows, it is deleted once`() =
        coroutineRule.runTest {
            givenAttestedIssuanceSends(
                IssueEvent.Started(total = 2),
                IssueEvent.DocumentIssued(issuedPid(STORED_PID_ID)),
                IssueEvent.Failure(SocketTimeoutException("timeout")),
                IssueEvent.Finished(issuedDocuments = listOf(STORED_PID_ID)),
            )
            whenever(eudiWallet.deleteDocumentById(STORED_PID_ID)).thenReturn(Outcome.success(null))

            issueAttestedPid().runFlowTest {
                assertTrue(awaitItem() is IssueDocumentPartialState.Failure)
                expectNoEvents()
            }
            verify(eudiWallet, times(1)).deleteDocumentById(STORED_PID_ID)
        }

    @Test
    fun `Given wallet-core reports further failures after the first, only the first is reported`() =
        coroutineRule.runTest {
            val retryAt = Instant.parse("2026-11-27T10:05:00Z")
            givenAttestedIssuanceSends(
                IssueEvent.Started(total = 2),
                IssueEvent.Failure(HttpRateLimitedException(retryAt = retryAt, fromGateway = true)),
                IssueEvent.Failure(RuntimeException("Document creation was cancelled")),
            )

            issueAttestedPid().runFlowTest {
                val state = awaitItem() as IssueDocumentPartialState.Failure
                assertEquals(NetworkFailure.RateLimited(retryAt), state.networkFailure)
                expectNoEvents()
            }
        }

    @Test
    fun `Given one PID format is deferred and the other failed, the deferred one is deleted and it fails`() =
        coroutineRule.runTest {
            givenAttestedIssuanceSends(
                IssueEvent.Started(total = 2),
                IssueEvent.DocumentDeferred(deferredPid(STORED_PID_ID)),
                IssueEvent.Finished(issuedDocuments = listOf(STORED_PID_ID)),
            )
            whenever(eudiWallet.deleteDocumentById(STORED_PID_ID)).thenReturn(Outcome.success(null))

            issueAttestedPid().runFlowTest {
                assertTrue(awaitItem() is IssueDocumentPartialState.Failure)
                expectNoEvents()
            }
            verify(eudiWallet).deleteDocumentById(STORED_PID_ID)
        }

    @Test
    fun `Given every PID format is issued, nothing is deleted`() =
        coroutineRule.runTest {
            givenAttestedIssuanceSends(
                IssueEvent.Started(total = 1),
                IssueEvent.Finished(issuedDocuments = listOf(STORED_PID_ID)),
            )

            issueAttestedPid().runFlowTest {
                assertEquals(
                    IssueDocumentPartialState.Success(documentIds = listOf(STORED_PID_ID)),
                    awaitItem(),
                )
                cancelAndIgnoreRemainingEvents()
            }
            verify(eudiWallet, never()).deleteDocumentById(any())
        }

    private fun givenAttestedIssuanceFails(cause: Throwable) =
        givenAttestedIssuanceSends(IssueEvent.Failure(cause))

    private fun givenAttestedIssuanceSends(vararg events: IssueEvent) {
        doAnswer { invocation ->
            val callback = invocation.getArgument<OpenId4VciManager.OnIssueEvent>(7)
            events.forEach { callback(it) }
            null
        }.whenever(openId4VciManager).issueDocumentByConfigurationIdentifiersAttested(
            issuerUrl = any(),
            credentialConfigurationIds = any(),
            walletAttestation = any(),
            walletWiaPopPublicKey = any(),
            walletWiaPopPrivateKey = any(),
            txCode = anyOrNull(),
            executor = anyOrNull(),
            onIssueEvent = any(),
        )
    }

    private fun issueAttestedPid() = subject.issueDocumentAttested(
        configId = WalletCoreDocumentsController.PID_CONFIGURATION_ID_MDOC.value,
        walletInstanceAttestationSpec = WalletInstanceAttestationSpec(
            wbWiaJwt = mock(SignedJWT::class.java),
            wiWiaPopKeyPair = JwtKeyPair(
                public = mock(JWK::class.java),
                private = mock(PrivateKey::class.java),
            ),
        ),
        issuerId = "issuerId",
        issuanceMethod = IssuanceMethod.OPENID4VCI,
    )

    @Test
    fun `Given api client returns success, issueDocumentByConfigurationIdentifierAttested() returns Success result`() {
        // TODO needs work and we need to update based on latest logic
    }

    @Test
    fun `Given reissue authorization exception then reissueDocument forwards upstream reauth message`() =
        coroutineRule.runTest {
            val issuedDocument = mock(IssuedDocument::class.java)
            // PID document → the attested re-issuance path (WIA required by its /token endpoint).
            whenever(issuedDocument.format).thenReturn(MsoMdocFormat("eu.europa.ec.eudi.pid.1"))
            whenever(issuedDocument.id).thenReturn("doc-1")
            stubWalletAttestation()

            doAnswer { invocation ->
                val callback = invocation.getArgument<OpenId4VciManager.OnIssueEvent>(6)
                callback(IssueEvent.Failure(ReissuanceAuthorizationException()))
                null
            }.whenever(openId4VciManager).reissueDocumentAttested(
                documentId = eq("doc-1"),
                walletAttestation = any(),
                walletWiaPopPublicKey = any(),
                walletWiaPopPrivateKey = any(),
                allowAuthorizationFallback = eq(false),
                executor = anyOrNull(),
                onIssueEvent = any()
            )

            subject.reissueDocument(document = issuedDocument)
                .runFlowTest {
                    val first = awaitItem()
                    val failure = when (first) {
                        is ReissueDocumentPartialState.Failure -> first
                        else -> awaitItem() as ReissueDocumentPartialState.Failure
                    }
                    assertEquals(
                        "Re-issuance requires user authorization",
                        failure.errorMessage,
                    )
                    assertTrue(failure.refreshRejected)
                    cancelAndIgnoreRemainingEvents()
                }
        }

    @Test
    fun `Given reissue failure with unauthorized message then reissueDocument forwards unauthorized message`() =
        coroutineRule.runTest {
            val issuedDocument = mock(IssuedDocument::class.java)
            // PID document → the attested re-issuance path (WIA required by its /token endpoint).
            whenever(issuedDocument.format).thenReturn(MsoMdocFormat("eu.europa.ec.eudi.pid.1"))
            whenever(issuedDocument.id).thenReturn("doc-2")
            stubWalletAttestation()

            doAnswer { invocation ->
                val callback = invocation.getArgument<OpenId4VciManager.OnIssueEvent>(6)
                callback(IssueEvent.Failure(IllegalStateException("401 Unauthorized")))
                null
            }.whenever(openId4VciManager).reissueDocumentAttested(
                documentId = eq("doc-2"),
                walletAttestation = any(),
                walletWiaPopPublicKey = any(),
                walletWiaPopPrivateKey = any(),
                allowAuthorizationFallback = eq(false),
                executor = anyOrNull(),
                onIssueEvent = any()
            )

            subject.reissueDocument(document = issuedDocument)
                .runFlowTest {
                    val first = awaitItem()
                    val failure = when (first) {
                        is ReissueDocumentPartialState.Failure -> first
                        else -> awaitItem() as ReissueDocumentPartialState.Failure
                    }
                    assertEquals(
                        "401 Unauthorized",
                        failure.errorMessage,
                    )
                    assertFalse(failure.refreshRejected)
                    cancelAndIgnoreRemainingEvents()
                }
        }

    @Test
    fun `a re-issuance whose collector has gone is tracked until wallet-core finishes it`() =
        coroutineRule.runTest {
            val issuedDocument = mock(IssuedDocument::class.java)
            whenever(issuedDocument.format).thenReturn(MsoMdocFormat("eu.europa.ec.eudi.pid.1"))
            whenever(issuedDocument.id).thenReturn("doc-3")
            stubWalletAttestation()
            val walletCore = CompletableDeferred<OpenId4VciManager.OnIssueEvent>()
            doAnswer { invocation ->
                walletCore.complete(invocation.getArgument(6))
                null
            }.whenever(openId4VciManager).reissueDocumentAttested(
                documentId = eq("doc-3"),
                walletAttestation = any(),
                walletWiaPopPublicKey = any(),
                walletWiaPopPrivateKey = any(),
                allowAuthorizationFallback = eq(false),
                executor = anyOrNull(),
                onIssueEvent = any()
            )

            val collector = launch { subject.reissueDocument(document = issuedDocument).collect { } }
            val onIssueEvent = walletCore.await()
            collector.cancelAndJoin()
            assertFalse(reissuanceTracker.awaitIdle(30.seconds))

            onIssueEvent(IssueEvent.Finished(listOf("doc-4")))
            assertTrue(reissuanceTracker.awaitIdle(30.seconds))
        }

    @Test
    fun `a re-issuance that never reached wallet-core ends its tracking`() =
        coroutineRule.runTest {
            val issuedDocument = mock(IssuedDocument::class.java)
            whenever(issuedDocument.format).thenReturn(MsoMdocFormat("eu.europa.ec.eudi.pid.1"))
            whenever(issuedDocument.id).thenReturn("doc-5")
            whenever(appAttestationController.generateAttestation())
                .thenReturn(flowOf(WalletAttestationGenerationResult.Failure("WIA_FAILED", traceId = null)))

            subject.reissueDocument(document = issuedDocument).toList()

            assertTrue(reissuanceTracker.awaitIdle(30.seconds))
        }

    // TODO: Add explicit test for metadata-missing upstream reissuance errors once error contract is stabilized.

    // ---------------------------------------------------------------------
    // Regression tests for issueDocumentsByOfferUri offer cache.
    //
    // Some issuers (e.g. the eudiplo.eudi-wallet.org playground) treat
    // credential-offer URIs as single-use: a second GET to the same offer
    // URI after the first successful resolution returns HTTP 404. The
    // controller must therefore reuse the cached Offer on the issue path
    // instead of re-resolving by URI.
    // ---------------------------------------------------------------------

    // ---------------------------------------------------------------------
    // WD-3993: consent shown after browser authorization for the
    // authorization-code flow.
    //
    // An offer with no pre-authorized-code grant requires browser auth. Its
    // first DocumentRequiresCreateSettings — which always fires right after
    // authorization and right before credential submission — is withheld
    // (instead of auto-resumed) until the app calls continueIssuanceAfterConsent,
    // so the UI can show consent only now, after the browser step.
    // ---------------------------------------------------------------------

    @Test
    fun `Given auth-code-flow offer, first DocumentRequiresCreateSettings arms the consent gate instead of auto-resuming`() =
        coroutineRule.runTest {
            val offerUri = "openid-credential-offer://?credential_offer_uri=https://offer.uri"
            val offer = buildOffer(
                configIssuerUrl,
                grants = Grants.AuthorizationCode(),
            )
            subject.cacheOffer(offerUri, offer)

            var resumeCalled = false
            var cancelCalled = false
            val gateEvent = IssueEvent.DocumentRequiresCreateSettings.OptionalReusePolicy(
                offeredDocument = mock(Offer.OfferedDocument::class.java),
                resume = { resumeCalled = true },
                cancel = { cancelCalled = true },
            )

            doAnswer { invocation ->
                val callback = invocation.getArgument<OpenId4VciManager.OnIssueEvent>(3)
                callback(gateEvent)
                null
            }.whenever(openId4VciManager).issueDocumentByOffer(
                offer = eq(offer),
                txCode = anyOrNull(),
                executor = anyOrNull(),
                onIssueEvent = any(),
            )

            subject.issueDocumentsByOfferUri(offerUri = offerUri, txCode = null)
                .runFlowTest {
                    val state = awaitItem()
                    assertTrue(state is IssueDocumentsPartialState.AwaitingConsent)
                    cancelAndIgnoreRemainingEvents()
                }

            // Withheld, not auto-resumed.
            assertTrue(!resumeCalled)
            assertTrue(!cancelCalled)
            // The persistent flow carries it too, so a recovery path (e.g. after the
            // ViewModel is recreated while the browser round-trip is in flight) can
            // still observe it.
            assertEquals(
                IssueDocumentsPartialState.AwaitingConsent,
                subject.issuanceState.replayCache.lastOrNull()
            )
        }

    @Test
    fun `Given auth-code-flow offer, DocumentRequiresUserAuth after the consent gate is published on issuanceState`() =
        coroutineRule.runTest {
            val offerUri = "openid-credential-offer://?credential_offer_uri=https://offer.uri"
            val offer = buildOffer(
                configIssuerUrl,
                grants = Grants.AuthorizationCode(),
            )
            subject.cacheOffer(offerUri, offer)

            val gateEvent = IssueEvent.DocumentRequiresCreateSettings.OptionalReusePolicy(
                offeredDocument = mock(Offer.OfferedDocument::class.java),
                resume = {},
                cancel = {},
            )
            val callback = argumentCaptor<OpenId4VciManager.OnIssueEvent>()
            doAnswer { invocation ->
                invocation.getArgument<OpenId4VciManager.OnIssueEvent>(3)(gateEvent)
                null
            }.whenever(openId4VciManager).issueDocumentByOffer(
                offer = eq(offer),
                txCode = anyOrNull(),
                executor = anyOrNull(),
                onIssueEvent = callback.capture(),
            )

            // The UI stops collecting at the consent gate, which cancels the
            // callbackFlow's producer scope.
            subject.issueDocumentsByOfferUri(offerUri = offerUri, txCode = null)
                .first { it is IssueDocumentsPartialState.AwaitingConsent }

            // After consent, credential submission hits a key that needs user auth.
            val unsignedDocument = mock(UnsignedDocument::class.java)
            whenever(unsignedDocument.id).thenReturn("doc-1")
            whenever(unsignedDocument.name).thenReturn("University Diploma")
            callback.lastValue(
                IssueEvent.DocumentRequiresUserAuth(
                    document = unsignedDocument,
                    signingAlgorithm = Algorithm.ESP256,
                    keysRequireAuth = mapOf("alias" to mock(SecureArea::class.java)),
                    resume = {},
                    cancel = {},
                )
            )

            // Must still reach the UI (previously it was launched into the cancelled
            // producer scope and dropped, so the biometric prompt never showed).
            // (issuanceEventScope runs on the test dispatcher; awaiting lets it run.)
            val state = subject.issuanceState.first { it !is IssueDocumentsPartialState.AwaitingConsent }
            assertTrue(state is IssueDocumentsPartialState.UserAuthRequired)
        }

    @Test
    fun `Given auth-code-flow offer, when a post-consent event handler throws, then a Failure is published and issuance is cancelled`() =
        coroutineRule.runTest {
            val offerUri = "openid-credential-offer://?credential_offer_uri=https://offer.uri"
            val offer = buildOffer(
                configIssuerUrl,
                grants = Grants.AuthorizationCode(),
            )
            subject.cacheOffer(offerUri, offer)

            val gateEvent = IssueEvent.DocumentRequiresCreateSettings.OptionalReusePolicy(
                offeredDocument = mock(Offer.OfferedDocument::class.java),
                resume = {},
                cancel = {},
            )
            val callback = argumentCaptor<OpenId4VciManager.OnIssueEvent>()
            doAnswer { invocation ->
                invocation.getArgument<OpenId4VciManager.OnIssueEvent>(3)(gateEvent)
                null
            }.whenever(openId4VciManager).issueDocumentByOffer(
                offer = eq(offer),
                txCode = anyOrNull(),
                executor = anyOrNull(),
                onIssueEvent = callback.capture(),
            )

            subject.issueDocumentsByOfferUri(offerUri = offerUri, txCode = null)
                .first { it is IssueDocumentsPartialState.AwaitingConsent }

            // A second document's create-settings event arrives after the gate. Its
            // offeredDocument mock has no offer, so the handler throws an exception.
            var cancelled = false
            callback.lastValue(
                IssueEvent.DocumentRequiresCreateSettings.OptionalReusePolicy(
                    offeredDocument = mock(Offer.OfferedDocument::class.java),
                    resume = {},
                    cancel = { cancelled = true },
                )
            )

            // As with the producer scope before, the failure must surface as a Failure
            // state rather than escape as an uncaught exception.
            val state = subject.issuanceState.first { it !is IssueDocumentsPartialState.AwaitingConsent }
            assertTrue(state is IssueDocumentsPartialState.Failure)
            assertTrue(cancelled)
        }

    @Test
    fun `continueIssuanceAfterConsent is a safe no-op when nothing is awaiting consent`() =
        coroutineRule.runTest {
            // Should not throw even though no issuance ever gated.
            subject.continueIssuanceAfterConsent()
        }

    @Test
    fun `Given cached offer, issueDocumentsByOfferUri reuses it and does not re-resolve`() =
        coroutineRule.runTest {
            // Given: an offer cached for this URI, pointing at the configured issuer.
            val offerUri = "openid-credential-offer://?credential_offer_uri=https://offer.uri"
            val offer = buildOffer(configIssuerUrl)
            subject.cacheOffer(offerUri, offer)

            // The manager is the one returned by getManagerForIssuer(issuerUrl).
            // Stub issueDocumentByOffer to emit a terminal Failure so the flow
            // completes without requiring CreateDocumentSettings / biometrics.
            doAnswer { invocation ->
                val callback = invocation.getArgument<OpenId4VciManager.OnIssueEvent>(3)
                callback(IssueEvent.Failure(IllegalStateException("stubbed issuance failure")))
                null
            }.whenever(openId4VciManager).issueDocumentByOffer(
                offer = eq(offer),
                txCode = anyOrNull(),
                executor = anyOrNull(),
                onIssueEvent = any(),
            )

            // When
            subject.issueDocumentsByOfferUri(offerUri = offerUri, txCode = null)
                .runFlowTest {
                    val state = awaitItem()
                    assertTrue(state is IssueDocumentsPartialState.Failure)
                    cancelAndIgnoreRemainingEvents()
                }

            // Then: the cached offer was used — issueDocumentByOffer was
            // invoked with the cached offer, and resolveDocumentOffer was
            // NOT called (no second GET to the single-use offer URI).
            verify(openId4VciManager).issueDocumentByOffer(
                offer = eq(offer),
                txCode = anyOrNull(),
                executor = anyOrNull(),
                onIssueEvent = any(),
            )
            verify(openId4VciManager, never()).resolveDocumentOffer(
                offerUri = any(),
                executor = anyOrNull(),
                onResolvedOffer = any(),
            )
        }

    @Test
    fun `Given the issuer rejects the transaction code, issueDocumentsByOfferUri reports a grant rejection`() =
        coroutineRule.runTest {
            val offerUri = "openid-credential-offer://?credential_offer_uri=https://offer.uri"
            val offer = buildOffer(configIssuerUrl)
            subject.cacheOffer(offerUri, offer)

            doAnswer { invocation ->
                val callback = invocation.getArgument<OpenId4VciManager.OnIssueEvent>(3)
                callback(IssueEvent.Failure(AccessTokenRequestFailed("invalid_grant", null)))
                null
            }.whenever(openId4VciManager).issueDocumentByOffer(
                offer = eq(offer),
                txCode = eq("111111"),
                executor = anyOrNull(),
                onIssueEvent = any(),
            )

            subject.issueDocumentsByOfferUri(offerUri = offerUri, txCode = "111111")
                .runFlowTest {
                    val state = awaitItem()
                    assertTrue(state is IssueDocumentsPartialState.Failure && state.isGrantRejection)
                    cancelAndIgnoreRemainingEvents()
                }
        }

    @Test
    fun `Given the issuer metadata cannot be verified, issueDocumentsByOfferUri says the provider is not verified`() =
        coroutineRule.runTest {
            val offerUri = "openid-credential-offer://?credential_offer_uri=https://offer.uri"
            val offer = buildOffer(configIssuerUrl)
            subject.cacheOffer(offerUri, offer)
            whenever(resourceProvider.getString(R.string.issuance_issuer_not_verified_error))
                .thenReturn(ISSUER_NOT_VERIFIED_MESSAGE)

            doAnswer { invocation ->
                val callback = invocation.getArgument<OpenId4VciManager.OnIssueEvent>(3)
                callback(IssueEvent.Failure(MissingSignedMetadata()))
                null
            }.whenever(openId4VciManager).issueDocumentByOffer(
                offer = eq(offer),
                txCode = anyOrNull(),
                executor = anyOrNull(),
                onIssueEvent = any(),
            )

            subject.issueDocumentsByOfferUri(offerUri = offerUri, txCode = null)
                .runFlowTest {
                    val state = awaitItem()
                    assertTrue(state is IssueDocumentsPartialState.Failure && state.isIssuerNotVerified)
                    assertEquals(ISSUER_NOT_VERIFIED_MESSAGE, (state as IssueDocumentsPartialState.Failure).errorMessage)
                    cancelAndIgnoreRemainingEvents()
                }
        }

    @Test
    fun `Given the issued PID comes from an untrusted issuer, issueDocumentsByOfferUri says the provider is not verified`() =
        coroutineRule.runTest {
            val offerUri = "openid-credential-offer://?credential_offer_uri=https://offer.uri"
            val offer = buildOffer(configIssuerUrl)
            subject.cacheOffer(offerUri, offer)
            whenever(resourceProvider.getString(R.string.issuance_issuer_not_verified_error))
                .thenReturn(ISSUER_NOT_VERIFIED_MESSAGE)

            doAnswer { invocation ->
                val callback = invocation.getArgument<OpenId4VciManager.OnIssueEvent>(3)
                callback(IssueEvent.DocumentFailed(untrustedPid(), issuerNotTrusted()))
                callback(IssueEvent.Finished(emptyList()))
                null
            }.whenever(openId4VciManager).issueDocumentByOffer(
                offer = eq(offer),
                txCode = anyOrNull(),
                executor = anyOrNull(),
                onIssueEvent = any(),
            )

            subject.issueDocumentsByOfferUri(offerUri = offerUri, txCode = null)
                .runFlowTest {
                    val state = awaitItem()
                    assertTrue(state is IssueDocumentsPartialState.Failure && state.isIssuerNotVerified)
                    assertEquals(ISSUER_NOT_VERIFIED_MESSAGE, (state as IssueDocumentsPartialState.Failure).errorMessage)
                    cancelAndIgnoreRemainingEvents()
                }
        }

    @Test
    fun `Given the re-issued PID comes from an untrusted issuer, reissueDocument fails and keeps the document`() =
        coroutineRule.runTest {
            val issuedDocument = mock(IssuedDocument::class.java)
            whenever(issuedDocument.format).thenReturn(MsoMdocFormat("eu.europa.ec.eudi.pid.1"))
            whenever(issuedDocument.id).thenReturn("doc-3")
            stubWalletAttestation()
            whenever(resourceProvider.getString(R.string.issuance_issuer_not_verified_error))
                .thenReturn(ISSUER_NOT_VERIFIED_MESSAGE)

            doAnswer { invocation ->
                val callback = invocation.getArgument<OpenId4VciManager.OnIssueEvent>(6)
                callback(IssueEvent.DocumentFailed(untrustedPid(), issuerNotTrusted()))
                callback(IssueEvent.Finished(emptyList()))
                null
            }.whenever(openId4VciManager).reissueDocumentAttested(
                documentId = eq("doc-3"),
                walletAttestation = any(),
                walletWiaPopPublicKey = any(),
                walletWiaPopPrivateKey = any(),
                allowAuthorizationFallback = eq(false),
                executor = anyOrNull(),
                onIssueEvent = any()
            )

            subject.reissueDocument(document = issuedDocument)
                .runFlowTest {
                    assertEquals(ReissueDocumentPartialState.InProgress, awaitItem())
                    // Success(emptyList()) here would make batch refresh drop the document's id.
                    val outcome = awaitItem()
                    assertTrue(outcome is ReissueDocumentPartialState.Failure)
                    assertEquals(ISSUER_NOT_VERIFIED_MESSAGE, (outcome as ReissueDocumentPartialState.Failure).errorMessage)
                    cancelAndIgnoreRemainingEvents()
                }
        }

    @Test
    fun `Given the re-issued document fails for another reason, reissueDocument fails instead of reporting no documents`() =
        coroutineRule.runTest {
            val issuedDocument = mock(IssuedDocument::class.java)
            whenever(issuedDocument.format).thenReturn(MsoMdocFormat("eu.europa.ec.eudi.pid.1"))
            whenever(issuedDocument.id).thenReturn("doc-4")
            stubWalletAttestation()

            doAnswer { invocation ->
                val callback = invocation.getArgument<OpenId4VciManager.OnIssueEvent>(6)
                callback(IssueEvent.DocumentFailed(untrustedPid(), IllegalStateException("key creation failed")))
                callback(IssueEvent.Finished(emptyList()))
                null
            }.whenever(openId4VciManager).reissueDocumentAttested(
                documentId = eq("doc-4"),
                walletAttestation = any(),
                walletWiaPopPublicKey = any(),
                walletWiaPopPrivateKey = any(),
                allowAuthorizationFallback = eq(false),
                executor = anyOrNull(),
                onIssueEvent = any()
            )

            subject.reissueDocument(document = issuedDocument)
                .runFlowTest {
                    assertEquals(ReissueDocumentPartialState.InProgress, awaitItem())
                    val outcome = awaitItem()
                    assertTrue(outcome is ReissueDocumentPartialState.Failure)
                    assertEquals(mockedGenericErrorMessage, (outcome as ReissueDocumentPartialState.Failure).errorMessage)
                    cancelAndIgnoreRemainingEvents()
                }
        }

    @Test
    fun `Given a deferred PID comes from an untrusted issuer, issueDeferredDocument deletes it and reports the failure`() =
        coroutineRule.runTest {
            val deferredDocument = mock(DeferredDocument::class.java)
            whenever(deferredDocument.id).thenReturn("deferred-1")
            whenever(deferredDocument.name).thenReturn("PID")
            whenever(deferredDocument.format).thenReturn(MsoMdocFormat("eu.europa.ec.eudi.pid.1"))
            whenever(eudiWallet.deleteDocumentById("deferred-1")).thenReturn(Outcome.success(null))
            whenever(resourceProvider.getString(R.string.issuance_issuer_not_verified_error))
                .thenReturn(ISSUER_NOT_VERIFIED_MESSAGE)

            doAnswer { invocation ->
                val callback = invocation.getArgument<OpenId4VciManager.OnDeferredIssueResult>(2)
                callback(DeferredIssueResult.DocumentFailed(deferredDocument, issuerNotTrusted()))
                null
            }.whenever(openId4VciManager).issueDeferredDocument(
                deferredDocument = eq(deferredDocument),
                executor = anyOrNull(),
                onIssueResult = any(),
            )

            subject.issueDeferredDocument(deferredDocument)
                .runFlowTest {
                    val state = awaitItem() as IssueDeferredDocumentPartialState.Failed
                    assertEquals("deferred-1", state.documentId)
                    assertEquals(ISSUER_NOT_VERIFIED_MESSAGE, state.errorMessage)
                    cancelAndIgnoreRemainingEvents()
                }
            verify(eudiWallet).deleteDocumentById(eq("deferred-1"))
        }

    private fun untrustedPid(): UnsignedDocument = mock(UnsignedDocument::class.java).also {
        whenever(it.id).thenReturn("pid-1")
        whenever(it.name).thenReturn("PID")
        whenever(it.format).thenReturn(MsoMdocFormat("eu.europa.ec.eudi.pid.1"))
    }

    private fun issuerNotTrusted() = IssuerNotTrustedException(
        "Issuer certificate chain is not trusted",
        IllegalStateException("The PID signing chain does not lead to a PID Provider trust anchor"),
    )

    @Test
    fun `Given the offer issuer metadata cannot be verified, resolveDocumentOffer says the provider is not verified`() =
        coroutineRule.runTest {
            val offerUri = "openid-credential-offer://?credential_offer_uri=https://offer.uri"
            whenever(resourceProvider.getString(R.string.issuance_issuer_not_verified_error))
                .thenReturn(ISSUER_NOT_VERIFIED_MESSAGE)

            doAnswer { invocation ->
                val callback = invocation.getArgument<OpenId4VciManager.OnResolvedOffer>(2)
                callback(
                    OfferResult.Failure(
                        CredentialOfferRequestException(
                            UnableToResolveCredentialIssuerMetadata(
                                InvalidSignedMetadata(IllegalStateException("untrusted chain"))
                            )
                        )
                    )
                )
                null
            }.whenever(openId4VciManager).resolveDocumentOffer(
                offerUri = any(),
                executor = anyOrNull(),
                onResolvedOffer = any(),
            )

            subject.resolveDocumentOffer(offerUri)
                .runFlowTest {
                    assertEquals(
                        ResolveDocumentOfferPartialState.Failure(ISSUER_NOT_VERIFIED_MESSAGE),
                        awaitItem(),
                    )
                    cancelAndIgnoreRemainingEvents()
                }
        }

    // ---------------------------------------------------------------------
    // WD-4477: Metadata-driven WIA decision for unknown EAA issuers.
    //
    // When an EAA provider is not in the static vciConfig map, the wallet
    // must inspect the AS metadata for `attest_jwt_client_auth` to decide
    // whether to send a Wallet Instance Attestation at the PAR/token
    // endpoints.
    // ---------------------------------------------------------------------

    @Test
    fun `Given unknown EAA issuer with attest_jwt_client_auth, issueDocumentsByOfferUri uses AttestationBased config`() =
        coroutineRule.runTest {
            val offerUri = "openid-credential-offer://?credential_offer_uri=https://offer.uri"
            val asMetadata = buildAsMetadata(
                listOf(ClientAuthenticationMethod("attest_jwt_client_auth"))
            )
            val offer = buildOffer(unknownEaaIssuerUrl, asMetadata)
            subject.cacheOffer(offerUri, offer)

            doAnswer { invocation ->
                val callback = invocation.getArgument<OpenId4VciManager.OnIssueEvent>(3)
                callback(IssueEvent.Failure(IllegalStateException("stubbed issuance failure")))
                null
            }.whenever(openId4VciManager).issueDocumentByOffer(
                offer = eq(offer),
                txCode = anyOrNull(),
                executor = anyOrNull(),
                onIssueEvent = any(),
            )

            subject.issueDocumentsByOfferUri(offerUri = offerUri, txCode = null)
                .runFlowTest {
                    val state = awaitItem()
                    assertTrue(state is IssueDocumentsPartialState.Failure)
                    cancelAndIgnoreRemainingEvents()
                }

            // The manager for the unknown EAA issuer must be created with an
            // AttestationBased config (metadata-driven fallback). The lazy
            // delegate also pre-creates managers for known issuers, so match
            // on the fallback config itself: fallbackConfig() is the only path
            // that overrides authFlowRedirectionURI to the deep link, whereas
            // every known-issuer config keeps its configured redirect URI.
            val configCaptor = argumentCaptor<OpenId4VciManager.Config>()
            verify(eudiWallet, atLeast(1)).createOpenId4VciManager(configCaptor.capture(), anyOrNull())
            val fallbackConfigs = configCaptor.allValues.filter {
                it.authFlowRedirectionURI == BuildConfig.ISSUE_AUTHORIZATION_DEEPLINK
            }
            assertEquals(
                "Expected exactly one fallback (unknown EAA issuer) config, but found " +
                    "${fallbackConfigs.map { it.clientAuthenticationType }}",
                1,
                fallbackConfigs.size
            )
            val eaaConfig = fallbackConfigs.single()
            assertTrue(
                "Expected the unknown EAA issuer's config to use AttestationBased client auth, " +
                    "but was ${eaaConfig.clientAuthenticationType}",
                eaaConfig.clientAuthenticationType is OpenId4VciManager.ClientAuthenticationType.AttestationBased
            )
            assertNonPidProofProfile(eaaConfig)
        }

    @Test
    fun `Given unknown EAA issuer without attest_jwt_client_auth, issueDocumentsByOfferUri uses None config`() =
        coroutineRule.runTest {
            val offerUri = "openid-credential-offer://?credential_offer_uri=https://offer.uri"
            val asMetadata = buildAsMetadata(
                listOf(ClientAuthenticationMethod("client_secret_basic"))
            )
            val offer = buildOffer(unknownEaaIssuerUrl, asMetadata)
            subject.cacheOffer(offerUri, offer)

            doAnswer { invocation ->
                val callback = invocation.getArgument<OpenId4VciManager.OnIssueEvent>(3)
                callback(IssueEvent.Failure(IllegalStateException("stubbed issuance failure")))
                null
            }.whenever(openId4VciManager).issueDocumentByOffer(
                offer = eq(offer),
                txCode = anyOrNull(),
                executor = anyOrNull(),
                onIssueEvent = any(),
            )

            subject.issueDocumentsByOfferUri(offerUri = offerUri, txCode = null)
                .runFlowTest {
                    val state = awaitItem()
                    assertTrue(state is IssueDocumentsPartialState.Failure)
                    cancelAndIgnoreRemainingEvents()
                }

            // The manager for the unknown EAA issuer must be created with a
            // None config (metadata-driven fallback: no attest_jwt_client_auth
            // in AS metadata). The lazy delegate also pre-creates managers for
            // known issuers, so match on the fallback config itself:
            // fallbackConfig() is the only path that overrides
            // authFlowRedirectionURI to the deep link.
            val configCaptor = argumentCaptor<OpenId4VciManager.Config>()
            verify(eudiWallet, atLeast(1)).createOpenId4VciManager(configCaptor.capture(), anyOrNull())
            val fallbackConfigs = configCaptor.allValues.filter {
                it.authFlowRedirectionURI == BuildConfig.ISSUE_AUTHORIZATION_DEEPLINK
            }
            assertEquals(
                "Expected exactly one fallback (unknown EAA issuer) config, but found " +
                    "${fallbackConfigs.map { it.clientAuthenticationType }}",
                1,
                fallbackConfigs.size
            )
            val eaaConfig = fallbackConfigs.single()
            assertTrue(
                "Expected the unknown EAA issuer's config to use None client auth, " +
                    "but was ${eaaConfig.clientAuthenticationType}",
                eaaConfig.clientAuthenticationType is OpenId4VciManager.ClientAuthenticationType.None
            )
            assertNonPidProofProfile(eaaConfig)
        }

    /**
     * EAA issuers get plain JWT proofs only (WD-5215): no proof type that would fetch a key
     * attestation for a local EAA key may be in the profile, not even as a fallback.
     */
    private fun assertNonPidProofProfile(eaaConfig: OpenId4VciManager.Config) {
        assertEquals(
            listOf(OpenId4VciManager.IssuanceProofProfile.ProofType.JWT_WITHOUT_KEY_ATTESTATION),
            eaaConfig.issuanceProofProfile.preferenceOrder.map { it.proofType },
        )
    }

    @Test
    fun `Given the PID issuer, its manager keeps the Etsi proof profile`() =
        coroutineRule.runTest {
            whenever(openId4VciManager.getIssuerMetadata(any()))
                .thenReturn(Result.failure(IllegalStateException("stubbed metadata failure")))

            subject.resolvePreferredPidConfigurations()

            // The PID issuer has no static config here, so its manager is built from the
            // fallback template, which carries the default Etsi profile. configForIssuer must
            // leave that profile alone: PID issuance sends the rWSCA WTE as attestation proof.
            val configCaptor = argumentCaptor<OpenId4VciManager.Config>()
            verify(eudiWallet, atLeast(1)).createOpenId4VciManager(configCaptor.capture(), anyOrNull())
            // configForIssuer's PID branch is the only one that keeps the eID handler;
            // every non-PID issuer gets the Custom Tab handler.
            val pidConfig = configCaptor.allValues.single {
                it.authorizationHandler != null && it.authorizationHandler !== customTabAuthorizationHandler
            }
            assertEquals(
                OpenId4VciManager.IssuanceProofProfile.Etsi,
                pidConfig.issuanceProofProfile,
            )
        }

    //region resumeOpenId4VciWithAuthorization

    private val mockedInterruptedErrorMessage = "issuance was interrupted"

    @Test
    fun `Given no pending authorization, resumeOpenId4VciWithAuthorization emits Failure to issuanceState`() =
        coroutineRule.runTest {
            whenever(resourceProvider.getString(R.string.issuance_interrupted_error))
                .thenReturn(mockedInterruptedErrorMessage)

            subject.issuanceState.runFlowTest {
                subject.resumeOpenId4VciWithAuthorization("https://redirect.example/code=abc")

                val state = awaitItem()
                assertTrue(state is IssueDocumentsPartialState.Failure)
                val failure = state as IssueDocumentsPartialState.Failure
                assertEquals(mockedInterruptedErrorMessage, failure.errorMessage)
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `Given no pending authorization, resumeOpenId4VciWithAuthorization records telemetry`() =
        coroutineRule.runTest {
            whenever(resourceProvider.getString(R.string.issuance_interrupted_error))
                .thenReturn(mockedInterruptedErrorMessage)

            subject.resumeOpenId4VciWithAuthorization("https://redirect.example/code=abc")

            verify(telemetry).logEvent(
                eq("issuance.resume.failed"),
                any()
            )
        }

    @Test
    fun `Given no cached offer, issueDocumentsByOfferUri falls back to resolveDocumentOffer`() =
        coroutineRule.runTest {
            // Given: no cache entry for this URI.
            val offerUri = "openid-credential-offer://?credential_offer_uri=https://offer.uri"
            val offer = buildOffer(configIssuerUrl)

            doAnswer { invocation ->
                val callback = invocation.getArgument<OpenId4VciManager.OnResolvedOffer>(2)
                callback(OfferResult.Success(offer))
                null
            }.whenever(openId4VciManager).resolveDocumentOffer(
                offerUri = any(),
                executor = anyOrNull(),
                onResolvedOffer = any(),
            )
            doAnswer { invocation ->
                val callback = invocation.getArgument<OpenId4VciManager.OnIssueEvent>(3)
                callback(IssueEvent.Failure(IllegalStateException("stubbed issuance failure")))
                null
            }.whenever(openId4VciManager).issueDocumentByOffer(
                offer = any(),
                txCode = anyOrNull(),
                executor = anyOrNull(),
                onIssueEvent = any(),
            )

            // When
            subject.issueDocumentsByOfferUri(offerUri = offerUri, txCode = null)
                .runFlowTest {
                    val state = awaitItem()
                    assertTrue(state is IssueDocumentsPartialState.Failure)
                    cancelAndIgnoreRemainingEvents()
                }

            // Then: fallback path was taken — resolveDocumentOffer WAS
            // called, and issueDocumentByOffer was invoked with the
            // resolved offer.
            verify(openId4VciManager).resolveDocumentOffer(
                offerUri = any(),
                executor = anyOrNull(),
                onResolvedOffer = any(),
            )
            verify(openId4VciManager).issueDocumentByOffer(
                offer = any(),
                txCode = anyOrNull(),
                executor = anyOrNull(),
                onIssueEvent = any(),
            )
        }

    @Test
    fun `Given no pending authorization, resumeOpenId4VciWithAuthorization records no_pending_authorization reason`() =
        coroutineRule.runTest {
            whenever(resourceProvider.getString(R.string.issuance_interrupted_error))
                .thenReturn(mockedInterruptedErrorMessage)

            subject.resumeOpenId4VciWithAuthorization("https://redirect.example/code=abc")

            // The first emit is the Failure state; drain it so it doesn't block
            subject.issuanceState.first<IssueDocumentsPartialState>()

            // Verify startSpan was called with the ISSUANCE span name
            verify(telemetry).startSpan(
                eq(org.sprind.wallet.analyticslogic.controller.TelemetryConstants.ISSUANCE),
                any()
            )
        }

    @Test
    fun `clearCachedOffer removes a cached offer so the next issue falls back to resolve`() =
        coroutineRule.runTest {
            val offerUri = "openid-credential-offer://?credential_offer_uri=https://offer.uri"
            val offer = buildOffer(configIssuerUrl)
            subject.cacheOffer(offerUri, offer)
            subject.clearCachedOffer(offerUri)

            doAnswer { invocation ->
                val callback = invocation.getArgument<OpenId4VciManager.OnResolvedOffer>(2)
                callback(OfferResult.Success(offer))
                null
            }.whenever(openId4VciManager).resolveDocumentOffer(
                offerUri = any(),
                executor = anyOrNull(),
                onResolvedOffer = any(),
            )
            doAnswer { invocation ->
                val callback = invocation.getArgument<OpenId4VciManager.OnIssueEvent>(3)
                callback(IssueEvent.Failure(IllegalStateException("stubbed issuance failure")))
                null
            }.whenever(openId4VciManager).issueDocumentByOffer(
                offer = any(),
                txCode = anyOrNull(),
                executor = anyOrNull(),
                onIssueEvent = any(),
            )

            subject.issueDocumentsByOfferUri(offerUri = offerUri, txCode = null)
                .runFlowTest {
                    assertTrue(awaitItem() is IssueDocumentsPartialState.Failure)
                    cancelAndIgnoreRemainingEvents()
                }

            // Cache was cleared → resolveDocumentOffer was invoked.
            verify(openId4VciManager).resolveDocumentOffer(
                offerUri = any(),
                executor = anyOrNull(),
                onResolvedOffer = any(),
            )
        }

    @Test
    fun `Given manager throws, resumeOpenId4VciWithAuthorization emits Failure to issuanceState`() =
        coroutineRule.runTest {
            whenever(resourceProvider.getString(R.string.issuance_interrupted_error))
                .thenReturn(mockedInterruptedErrorMessage)

            // Populate pendingAuthorizationIssuerUrl via reflection so the non-null branch is taken
            val issuerUrl = configIssuerUrl
            val field = WalletCoreDocumentsControllerImpl::class.java
                .getDeclaredField("pendingAuthorizationIssuerUrl")
            field.isAccessible = true
            field.set(subject, issuerUrl)

            // Stub resumeWithAuthorization to throw
            doThrow(IllegalStateException("No suspended authorization found"))
                .whenever(openId4VciManager).resumeWithAuthorization(any<String>())

            subject.issuanceState.runFlowTest {
                subject.resumeOpenId4VciWithAuthorization("https://redirect.example/code=abc")

                val state = awaitItem()
                assertTrue(state is IssueDocumentsPartialState.Failure)
                val failure = state as IssueDocumentsPartialState.Failure
                assertEquals(mockedInterruptedErrorMessage, failure.errorMessage)
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `Given manager throws, resumeOpenId4VciWithAuthorization clears pendingAuthorizationIssuerUrl`() =
        coroutineRule.runTest {
            whenever(resourceProvider.getString(R.string.issuance_interrupted_error))
                .thenReturn(mockedInterruptedErrorMessage)

            val field = WalletCoreDocumentsControllerImpl::class.java
                .getDeclaredField("pendingAuthorizationIssuerUrl")
            field.isAccessible = true
            field.set(subject, configIssuerUrl)

            doThrow(IllegalStateException("No suspended authorization found"))
                .whenever(openId4VciManager).resumeWithAuthorization(any<String>())

            subject.resumeOpenId4VciWithAuthorization("https://redirect.example/code=abc")

            // Drain the emission
            subject.issuanceState.first<IssueDocumentsPartialState>()

            // The finally block should have cleared the field
            assertEquals(null, field.get(subject))
        }

    @Test
    fun `Given no pending authorization, second resumeOpenId4VciWithAuthorization also emits Failure`() =
        coroutineRule.runTest {
            whenever(resourceProvider.getString(R.string.issuance_interrupted_error))
                .thenReturn(mockedInterruptedErrorMessage)

            // First call — no pending auth (field is null)
            subject.resumeOpenId4VciWithAuthorization("https://redirect.example/code=abc1")
            subject.issuanceState.first<IssueDocumentsPartialState>()

            // Second call — field is still null
            subject.resumeOpenId4VciWithAuthorization("https://redirect.example/code=abc2")

            // Verify telemetry.logEvent was called twice (once per resume failure)
            verify(telemetry, times(2)).logEvent(
                eq("issuance.resume.failed"),
                any()
            )
        }

    //endregion

    //region resolvePreferredPidConfigurationIds / resolvePreferredPidConfigurations


    @Test
    fun `resolvePreferredPidConfigurationIds picks only the advertised format`() {
        val advertised = setOf(WalletCoreDocumentsController.PID_CONFIGURATION_ID_MDOC)
        val selected = WalletCoreDocumentsController.resolvePreferredPidConfigurationIds(advertised)
        assertEquals(setOf(WalletCoreDocumentsController.PID_CONFIGURATION_ID_MDOC), selected)
    }

    @Test
    fun `Given issuer advertises both PID configurations, resolvePreferredPidConfigurations returns them`() =
        coroutineRule.runTest {
            val metadata = mock(CredentialIssuerMetadata::class.java)
            // CredentialConfiguration is a sealed interface and cannot be mocked,
            // so use real MsoMdocCredential / SdJwtVcCredential instances. The
            // resolver only inspects the map keys, so the values are irrelevant.
            val mdoc = eu.europa.ec.eudi.openid4vci.MsoMdocCredential(
                credentialMetadata = null,
                docType = "eu.europa.ec.eudi.pid.1",
            )
            val sdjwt = eu.europa.ec.eudi.openid4vci.SdJwtVcCredential(
                credentialMetadata = null,
                type = "urn:eu.europa.ec.eudi.pid:1",
            )
            whenever(metadata.credentialConfigurationsSupported).thenReturn(
                mapOf(
                    WalletCoreDocumentsController.PID_CONFIGURATION_ID_MDOC to mdoc,
                    WalletCoreDocumentsController.PID_CONFIGURATION_ID_SD_JWT to sdjwt,
                )
            )
            whenever(openId4VciManager.getIssuerMetadata(any())).thenReturn(Result.success(metadata))

            val result = subject.resolvePreferredPidConfigurations()

            assertTrue(result is ResolvePreferredPidConfigurationsPartialState.Success)
            assertEquals(
                setOf(
                    WalletCoreDocumentsController.PID_CONFIGURATION_ID_MDOC,
                    WalletCoreDocumentsController.PID_CONFIGURATION_ID_SD_JWT,
                ),
                (result as ResolvePreferredPidConfigurationsPartialState.Success).configurationIds,
            )
        }

    @Test
    fun `Given issuer advertises no known PID, resolvePreferredPidConfigurations returns NoPidConfigurationsAdvertised`() =
        coroutineRule.runTest {
            val metadata = mock(CredentialIssuerMetadata::class.java)
            val mdoc = eu.europa.ec.eudi.openid4vci.MsoMdocCredential(
                credentialMetadata = null,
                docType = "some-other-doctype",
            )
            whenever(metadata.credentialConfigurationsSupported).thenReturn(
                mapOf(
                    CredentialConfigurationIdentifier("some-other-credential") to mdoc,
                )
            )
            whenever(openId4VciManager.getIssuerMetadata(any())).thenReturn(Result.success(metadata))

            val result = subject.resolvePreferredPidConfigurations()

            assertTrue(result is ResolvePreferredPidConfigurationsPartialState.NoPidConfigurationsAdvertised)
        }

    @Test
    fun `Given issuer metadata fetch fails, resolvePreferredPidConfigurations returns Failure`() =
        coroutineRule.runTest {
            whenever(openId4VciManager.getIssuerMetadata(any()))
                .thenReturn(Result.failure(IllegalStateException("network down")))

            val result = subject.resolvePreferredPidConfigurations()

            assertTrue(result is ResolvePreferredPidConfigurationsPartialState.Failure)
        }

    @Test
    fun `Given both PID config overrides are set, resolvePreferredPidConfigurations returns them without fetching metadata`() =
        coroutineRule.runTest {
            pidConfigurationOverrides = PidConfigurationOverrides(mdoc = "pid-mso-mdoc_5", sdJwt = "pid-sd-jwt_5")

            val result = subject.resolvePreferredPidConfigurations()

            assertEquals(
                ResolvePreferredPidConfigurationsPartialState.Success(
                    setOf(
                        CredentialConfigurationIdentifier("pid-mso-mdoc_5"),
                        CredentialConfigurationIdentifier("pid-sd-jwt_5"),
                    )
                ),
                result,
            )
            verify(openId4VciManager, never()).getIssuerMetadata(any())
        }

    @Test
    fun `Given only the mdoc override is set, resolvePreferredPidConfigurations combines it with the advertised sd-jwt`() =
        coroutineRule.runTest {
            pidConfigurationOverrides = PidConfigurationOverrides(mdoc = "pid-mso-mdoc_5")
            val metadata = mock(CredentialIssuerMetadata::class.java)
            whenever(metadata.credentialConfigurationsSupported).thenReturn(
                mapOf(
                    WalletCoreDocumentsController.PID_CONFIGURATION_ID_MDOC to pidMdocConfiguration,
                    WalletCoreDocumentsController.PID_CONFIGURATION_ID_SD_JWT to pidSdJwtConfiguration,
                )
            )
            whenever(openId4VciManager.getIssuerMetadata(any())).thenReturn(Result.success(metadata))

            val result = subject.resolvePreferredPidConfigurations()

            assertEquals(
                ResolvePreferredPidConfigurationsPartialState.Success(
                    setOf(
                        CredentialConfigurationIdentifier("pid-mso-mdoc_5"),
                        WalletCoreDocumentsController.PID_CONFIGURATION_ID_SD_JWT,
                    )
                ),
                result,
            )
        }

    @Test
    fun `Given only one override is set and metadata fetch fails, resolvePreferredPidConfigurations returns Failure`() =
        coroutineRule.runTest {
            pidConfigurationOverrides = PidConfigurationOverrides(mdoc = "pid-mso-mdoc_5")
            whenever(openId4VciManager.getIssuerMetadata(any()))
                .thenReturn(Result.failure(IllegalStateException("network down")))

            val result = subject.resolvePreferredPidConfigurations()

            assertTrue(result is ResolvePreferredPidConfigurationsPartialState.Failure)
        }

    @Test
    fun `Given a PID config override, getScopedDocuments marks that configuration as PID`() =
        coroutineRule.runTest {
            pidConfigurationOverrides = PidConfigurationOverrides(mdoc = "pid-mso-mdoc_5")
            val metadata = mock(CredentialIssuerMetadata::class.java)
            whenever(metadata.credentialConfigurationsSupported).thenReturn(
                mapOf(
                    CredentialConfigurationIdentifier("pid-mso-mdoc_5") to pidMdocConfiguration,
                    CredentialConfigurationIdentifier("some-eaa") to eu.europa.ec.eudi.openid4vci.MsoMdocCredential(
                        credentialMetadata = null,
                        docType = "org.example.eaa",
                    ),
                )
            )
            whenever(openId4VciManager.getIssuerMetadata(any())).thenReturn(Result.success(metadata))

            val result = subject.getScopedDocuments(java.util.Locale.ENGLISH)

            assertTrue(result is FetchScopedDocumentsPartialState.Success)
            val isPidById = (result as FetchScopedDocumentsPartialState.Success).documents
                .associate { it.configurationId to it.isPid }
            assertEquals(mapOf("pid-mso-mdoc_5" to true, "some-eaa" to false), isPidById)
        }

    // WD-5560: a known PID configuration ID alone must not make an offer a PID offer; only the
    // configured PID Provider may send the wallet down the rWSCA key path.
    @Test
    fun `isPidIssuer ignores a trailing slash on either side and nothing else`() {
        val pid = "https://pid.example.com"
        assertTrue(WalletCoreDocumentsController.isPidIssuer(pid, pid))
        assertTrue(WalletCoreDocumentsController.isPidIssuer("$pid/", pid))
        assertTrue(WalletCoreDocumentsController.isPidIssuer(pid, "$pid/"))
        assertFalse(WalletCoreDocumentsController.isPidIssuer("https://other.example.com", pid))
        assertFalse(WalletCoreDocumentsController.isPidIssuer("$pid/tenant", pid))
    }

    @Test
    fun `isPidOffer is false for a known PID configuration ID from another issuer`() {
        listOf(
            WalletCoreDocumentsController.PID_CONFIGURATION_ID_MDOC to null,
            WalletCoreDocumentsController.PID_CONFIGURATION_ID_MDOC to PID_DOC_TYPE,
            WalletCoreDocumentsController.PID_CONFIGURATION_ID_SD_JWT to null,
            WalletCoreDocumentsController.PID_CONFIGURATION_ID_SD_JWT to PID_VCT,
        ).forEach { (configurationId, formatType) ->
            assertFalse(
                "configurationId=$configurationId, formatType=$formatType",
                WalletCoreDocumentsController.isPidOffer(
                    configurationId = configurationId,
                    formatType = formatType,
                    issuerId = FOREIGN_ISSUER_URL,
                    knownPidConfigurationIds = WalletCoreDocumentsController.PIDS_ALL_CONFIGURATION_IDS,
                    pidIssuerUrl = PID_ISSUER_URL,
                )
            )
        }
    }

    @Test
    fun `isPidOffer is true for a known PID configuration ID from the PID issuer, trailing slash ignored`() {
        listOf(PID_ISSUER_URL, PID_ISSUER_URL.trimEnd('/')).forEach { issuerId ->
            assertTrue(
                "issuerId=$issuerId",
                WalletCoreDocumentsController.isPidOffer(
                    configurationId = WalletCoreDocumentsController.PID_CONFIGURATION_ID_MDOC,
                    formatType = null,
                    issuerId = issuerId,
                    knownPidConfigurationIds = WalletCoreDocumentsController.PIDS_ALL_CONFIGURATION_IDS,
                    pidIssuerUrl = PID_ISSUER_URL,
                )
            )
        }
    }

    @Test
    fun `isPidOffer is true for an unknown configuration ID with a PID doctype from the PID issuer`() {
        assertTrue(
            WalletCoreDocumentsController.isPidOffer(
                configurationId = CredentialConfigurationIdentifier("pid-mso-mdoc_5"),
                formatType = "eu.europa.ec.eudi.pid.1",
                issuerId = PID_ISSUER_URL.trimEnd('/'),
                knownPidConfigurationIds = WalletCoreDocumentsController.PIDS_ALL_CONFIGURATION_IDS,
                pidIssuerUrl = PID_ISSUER_URL,
            )
        )
        assertTrue(
            WalletCoreDocumentsController.isPidOffer(
                configurationId = CredentialConfigurationIdentifier("pid-sd-jwt_5"),
                formatType = "urn:eudi:pid:de:1",
                issuerId = PID_ISSUER_URL,
                knownPidConfigurationIds = WalletCoreDocumentsController.PIDS_ALL_CONFIGURATION_IDS,
                pidIssuerUrl = PID_ISSUER_URL,
            )
        )
    }

    @Test
    fun `isPidOffer is false for an unknown configuration ID with a PID doctype from another issuer`() {
        assertEquals(
            false,
            WalletCoreDocumentsController.isPidOffer(
                configurationId = CredentialConfigurationIdentifier("pid-mso-mdoc_5"),
                formatType = "eu.europa.ec.eudi.pid.1",
                issuerId = "https://other.issuer.example.com",
                knownPidConfigurationIds = WalletCoreDocumentsController.PIDS_ALL_CONFIGURATION_IDS,
                pidIssuerUrl = PID_ISSUER_URL,
            )
        )
    }

    @Test
    fun `isPidOffer is false for a non-PID doctype from the PID issuer`() {
        assertEquals(
            false,
            WalletCoreDocumentsController.isPidOffer(
                configurationId = CredentialConfigurationIdentifier("some-eaa"),
                formatType = "org.example.eaa",
                issuerId = PID_ISSUER_URL,
                knownPidConfigurationIds = WalletCoreDocumentsController.PIDS_ALL_CONFIGURATION_IDS,
                pidIssuerUrl = PID_ISSUER_URL,
            )
        )
    }

    // ---------------------------------------------------------------------
    // WD-5560: an offer from an issuer other than the PID Provider must not
    // reach the rWSCA, even if it uses a known PID configuration ID. Otherwise
    // the issuer's nonce endpoint is called and the backend HSM creates keys
    // and signs a Wallet Trust Evidence over a nonce of that issuer's choosing.
    // ---------------------------------------------------------------------

    @Test
    fun `Given a pre-authorized offer with a known PID configuration ID from another issuer, keys are not created in the RWSCA`() =
        coroutineRule.runTest {
            val offer = buildOffer(FOREIGN_ISSUER_URL, grants = Grants.PreAuthorizedCode("pre-auth-code"))

            val outcome = runCreateSettings(
                offer = offer,
                configurationId = WalletCoreDocumentsController.PID_CONFIGURATION_ID_MDOC,
                configuration = pidMdocConfiguration,
            )

            // No request to the foreign issuer's nonce endpoint ...
            verify(offer.credentialOffer.credentialIssuerMetadata, never()).nonceEndpoint
            // ... and the document keys go to the Android Keystore, not the rWSCA.
            assertFalse(outcome.cancelled)
            assertEquals(
                AndroidKeystoreSecureArea.IDENTIFIER,
                outcome.settings?.secureAreaIdentifier,
            )
        }

    @Test
    fun `Given a pre-authorized offer with a known PID configuration ID from the PID issuer, the RWSCA key path is taken`() =
        coroutineRule.runTest {
            // Control case for the test above: proves this setup does reach the rWSCA branch.
            val offer = buildOffer(PID_ISSUER_URL, grants = Grants.PreAuthorizedCode("pre-auth-code"))

            val outcome = runCreateSettings(
                offer = offer,
                configurationId = WalletCoreDocumentsController.PID_CONFIGURATION_ID_MDOC,
                configuration = pidMdocConfiguration,
            )

            // The rWSCA branch asks the PID issuer's metadata for its nonce endpoint. The mock
            // has none, so the issuance is cancelled before any key is created.
            verify(offer.credentialOffer.credentialIssuerMetadata).nonceEndpoint
            assertNull(outcome.settings)
            assertTrue(outcome.cancelled)
        }

    private class CreateSettingsOutcome {
        var settings: CreateDocumentSettings? = null
        var cancelled = false
        var cancelReason: String? = null
    }

    /**
     * Issues [offer] through [WalletCoreDocumentsController.issueDocumentsByOfferUri] and lets
     * wallet-core ask for the create settings of a single offered document. Returns what the
     * controller answered.
     */
    private suspend fun runCreateSettings(
        offer: Offer,
        configurationId: CredentialConfigurationIdentifier,
        configuration: eu.europa.ec.eudi.openid4vci.CredentialConfiguration,
    ): CreateSettingsOutcome {
        val secureAreaRepository = mock(SecureAreaRepository::class.java)
        whenever(secureAreaRepository.getImplementation(any())).thenReturn(mock(SecureArea::class.java))
        whenever(eudiWallet.secureAreaRepository).thenReturn(secureAreaRepository)
        whenever(eudiWallet.keyProtectionState).thenReturn(
            KeyProtectionState(userAuthenticationRequired = false, useStrongBox = false)
        )

        val outcome = CreateSettingsOutcome()
        val event = IssueEvent.DocumentRequiresCreateSettings.OptionalReusePolicy(
            offeredDocument = Offer.OfferedDocument(offer, configurationId, configuration),
            resume = { outcome.settings = it },
            cancel = { reason ->
                outcome.cancelled = true
                outcome.cancelReason = reason
            },
        )
        doAnswer { invocation ->
            invocation.getArgument<OpenId4VciManager.OnIssueEvent>(3)(event)
            null
        }.whenever(openId4VciManager).issueDocumentByOffer(
            offer = eq(offer),
            txCode = anyOrNull(),
            executor = anyOrNull(),
            onIssueEvent = any(),
        )

        val offerUri = "openid-credential-offer://?credential_offer_uri=https://offer.uri"
        subject.cacheOffer(offerUri, offer)
        // The handler runs on the unconfined test dispatcher, so it has finished by the time
        // the flow is cancelled.
        subject.issueDocumentsByOfferUri(offerUri = offerUri, txCode = null)
            .runFlowTest { cancelAndIgnoreRemainingEvents() }

        return outcome
    }

    private val pidMdocConfiguration = eu.europa.ec.eudi.openid4vci.MsoMdocCredential(
        credentialMetadata = null,
        docType = "eu.europa.ec.eudi.pid.1",
    )

    private val pidSdJwtConfiguration = eu.europa.ec.eudi.openid4vci.SdJwtVcCredential(
        credentialMetadata = null,
        type = "urn:eudi:pid:de:1",
    )

    //endregion

    @Test
    fun `a deleted credential is logged with the issuer links of its issuance`() =
        coroutineRule.runTest {
            val issuer = InteractingParty(
                name = "Stadt Köln",
                isTrusted = true,
                privacyPolicyUri = "https://stadt.koeln/privacy",
            )
            whenever(activityLog.entries).thenReturn(
                flowOf(
                    listOf(
                        newActivityLogEntry(
                            type = ActivityType.ISSUANCE,
                            result = ActivityResult.COMPLETED,
                            interactingParty = issuer,
                            credentials = listOf(
                                ActivityCredential(documentId = DELETED_DOCUMENT_ID, credentialIdentifier = DOC_TYPE)
                            ),
                        )
                    )
                )
            )
            val document = deletableDocument()
            whenever(eudiWallet.getDocumentById(DELETED_DOCUMENT_ID)).thenReturn(document)

            subject.deleteDocument(DELETED_DOCUMENT_ID).first()

            val captor = argumentCaptor<ActivityLogEntry>()
            verify(activityLog).record(captor.capture())
            val entry = captor.firstValue
            assertEquals(ActivityType.DELETION, entry.type)
            assertEquals(issuer, entry.interactingParty)
            assertEquals(DELETED_DOCUMENT_ID, entry.credentials.single().documentId)
        }

    @Test
    fun `deleting the PID logs once, when its last format goes`() =
        coroutineRule.runTest {
            whenever(activityLog.entries).thenReturn(flowOf(emptyList()))
            deletableDocument(id = "pid-mdoc", format = MsoMdocFormat(PID_DOC_TYPE))
            val sdJwt = deletableDocument(id = "pid-sd-jwt", format = SdJwtVcFormat(PID_VCT))
            whenever(eudiWallet.getDocuments()).thenReturn(listOf(sdJwt), emptyList())

            subject.deleteDocument("pid-mdoc").first()
            verify(activityLog, never()).record(any())

            subject.deleteDocument("pid-sd-jwt").first()
            val captor = argumentCaptor<ActivityLogEntry>()
            verify(activityLog).record(captor.capture())
            assertEquals("pid-sd-jwt", captor.firstValue.credentials.single().documentId)
        }

    @Test
    fun `wiping the wallet logs no deletions`() =
        coroutineRule.runTest {
            val document = deletableDocument()
            whenever(eudiWallet.getDocuments(any())).thenReturn(listOf(document))
            whenever(eudiWallet.getDocumentById(DELETED_DOCUMENT_ID)).thenReturn(document)

            subject.wipeAllDocuments().first()

            verify(activityLog, never()).record(any())
        }

    private fun issuedPid(id: String): IssuedDocument {
        val document = mock(IssuedDocument::class.java)
        whenever(document.id).thenReturn(id)
        whenever(document.name).thenReturn(PID_DOC_TYPE)
        whenever(document.format).thenReturn(MsoMdocFormat(PID_DOC_TYPE))
        return document
    }

    private fun deferredPid(id: String): DeferredDocument {
        val document = mock(DeferredDocument::class.java)
        whenever(document.id).thenReturn(id)
        whenever(document.name).thenReturn(PID_DOC_TYPE)
        whenever(document.format).thenReturn(MsoMdocFormat(PID_DOC_TYPE))
        return document
    }

    private fun deletableDocument(
        id: String = DELETED_DOCUMENT_ID,
        format: DocumentFormat = MsoMdocFormat(DOC_TYPE),
    ): IssuedDocument {
        val document = mock(IssuedDocument::class.java)
        whenever(document.id).thenReturn(id)
        whenever(document.format).thenReturn(format)
        whenever(eudiWallet.getDocumentById(id)).thenReturn(document)
        whenever(eudiWallet.deleteDocumentById(id)).thenReturn(Outcome.success(null))
        return document
    }
}

private const val DELETED_DOCUMENT_ID = "deleted-document"
private const val STORED_PID_ID = "stored-pid"
private const val DOC_TYPE = "org.example.sozialpass"
private const val PID_DOC_TYPE = "eu.europa.ec.eudi.pid.1"
private const val PID_VCT = "urn:eudi:pid:de:1"

private const val PID_ISSUER_URL = "https://fake.issuer.example.com/"
private const val FOREIGN_ISSUER_URL = "https://other.issuer.example.com"

private const val ISSUER_NOT_VERIFIED_MESSAGE = "The provider could not be verified"
