package org.sprind.wallet.presentationfeature.ui.request

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import eu.europa.ec.authenticationlogic.jwt.InstantProvider
import eu.europa.ec.businesslogic.config.ConfigLogic
import eu.europa.ec.commonfeature.config.PresentationMode
import eu.europa.ec.commonfeature.config.RequestUriConfig
import eu.europa.ec.commonfeature.interactor.RwscaPinHandler
import eu.europa.ec.commonfeature.interactor.StartPinSessionResult
import eu.europa.ec.commonfeature.model.DocumentType
import eu.europa.ec.commonfeature.ui.request.Effect
import eu.europa.ec.commonfeature.ui.request.Event
import eu.europa.ec.commonfeature.ui.request.RequestScreenStep
import eu.europa.ec.commonfeature.ui.request.model.CollapsedUiItem
import eu.europa.ec.commonfeature.ui.request.model.DocumentPayloadDomain
import eu.europa.ec.commonfeature.ui.request.model.ExpandedUiItem
import eu.europa.ec.commonfeature.ui.request.model.RequestDocumentClaim
import eu.europa.ec.commonfeature.ui.request.model.RequestDocumentItemUi
import eu.europa.ec.corelogic.di.AppCoroutineScope
import eu.europa.ec.corelogic.di.PRESENTATION_SCOPE_ID
import eu.europa.ec.corelogic.di.WalletPresentationScope
import eu.europa.ec.corelogic.di.closePresentationScope
import eu.europa.ec.corelogic.di.currentPresentationScope
import eu.europa.ec.corelogic.di.getOrCreatePresentationScope
import eu.europa.ec.presentationfeature.interactor.PresentationDocumentSubmissionPartialState
import eu.europa.ec.presentationfeature.interactor.PresentationRejectionPartialState
import eu.europa.ec.presentationfeature.interactor.PresentationRequestInteractor
import eu.europa.ec.presentationfeature.interactor.PresentationRequestInteractorPartialState
import eu.europa.ec.presentationfeature.interactor.PresentationRequestProcessPartialState
import eu.europa.ec.presentationfeature.interactor.RequestRejectionReason
import eu.europa.ec.presentationfeature.ui.request.PresentationRequestViewModel
import eu.europa.ec.resourceslogic.R
import eu.europa.ec.resourceslogic.provider.ResourceProvider
import eu.europa.ec.testlogic.base.TestApplication
import eu.europa.ec.testlogic.extension.awaitFirstOf
import eu.europa.ec.testlogic.extension.runFlowTest
import eu.europa.ec.testlogic.extension.runTest
import eu.europa.ec.testlogic.rule.CoroutineTestRule
import eu.europa.ec.uilogic.component.ListItemData
import eu.europa.ec.uilogic.component.ListItemMainContentData
import eu.europa.ec.uilogic.component.dialog.GenericErrorDialogConfig
import eu.europa.ec.uilogic.navigation.DashboardScreens
import eu.europa.ec.uilogic.navigation.IssuanceScreens
import eu.europa.ec.uilogic.navigation.ModuleRoute
import eu.europa.ec.uilogic.navigation.PresentationScreens
import eu.europa.ec.uilogic.serializer.UiSerializer
import eu.europa.ec.uilogic.serializer.UiSerializerImpl
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.serialization.json.JsonArray
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import org.koin.mp.KoinPlatform
import org.mockito.Mock
import org.mockito.MockitoAnnotations
import org.mockito.kotlin.any
import org.mockito.kotlin.anyOrNull
import org.mockito.kotlin.doSuspendableAnswer
import org.mockito.kotlin.eq
import org.mockito.kotlin.inOrder
import org.mockito.kotlin.never
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import org.mockito.kotlin.wheneverBlocking
import org.multipaz.request.MdocRequestedClaim
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.sprind.wallet.analyticslogic.controller.Telemetry
import org.sprind.wallet.analyticslogic.controller.TelemetryConstants
import org.sprind.wallet.authenticationlogic.model.MdvmError
import org.sprind.wallet.authenticationlogic.model.RwscaError
import org.sprind.wallet.authenticationlogic.provider.RwscaPinSessionHolder
import org.sprind.wallet.authenticationlogic.provider.RwscaPinSessionHolderImpl
import org.sprind.wallet.businesslogic.model.UserPinImpl
import org.sprind.wallet.commonfeature.interactor.DocumentDeletionPartialState
import org.sprind.wallet.commonfeature.ui.relyingpartydetails.RelyingPartyDetails
import org.sprind.wallet.corelogic.model.ProviderInfo
import org.sprind.wallet.corelogic.presentationerror.PresentationError
import org.sprind.wallet.networklogic.connectivity.ConnectivityChecker
import org.sprind.wallet.networklogic.mdvm.model.error.MdvmErrorType
import org.sprind.wallet.networklogic.rwsca.model.error.RwscaErrorResponse
import org.sprind.wallet.networklogic.rwsca.model.error.RwscaErrorType
import org.sprind.wallet.presentationfeature.error.BlockingErrorReason
import org.sprind.wallet.presentationfeature.error.presentationErrorRoute
import org.sprind.wallet.presentationfeature.interactor.PidDeletionInteractor
import java.net.URI
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue


@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = TestApplication::class)
class PresentationRequestViewModelTest {
    @get:Rule
    val coroutineRule = CoroutineTestRule()
    private lateinit var closeable: AutoCloseable

    @Mock
    private lateinit var presentationRequestInteractor: PresentationRequestInteractor

    @Mock
    private lateinit var pidDeletionInteractor: PidDeletionInteractor
    @Mock
    private lateinit var resourceProvider: ResourceProvider
    @Mock
    private lateinit var uiSerializer: UiSerializer
    @Mock
    private lateinit var rwscaPinHandler: RwscaPinHandler
    @Mock
    private lateinit var instantProvider: InstantProvider
    @Mock
    private lateinit var telemetry: Telemetry
    @Mock
    private lateinit var configLogic: ConfigLogic
    @Mock
    private lateinit var connectivityChecker: ConnectivityChecker

    val subject: PresentationRequestViewModel by lazy {
        PresentationRequestViewModel(
            presentationRequestInteractor = presentationRequestInteractor,
            pidDeletionInteractor = pidDeletionInteractor,
            resourceProvider = resourceProvider,
            uiSerializer = uiSerializer,
            rwscaPinHandler = rwscaPinHandler,
            instantProvider = instantProvider,
            appCoroutineScope = AppCoroutineScope(coroutineRule.testScope),
            requestUriConfigRaw = "",
            telemetry = telemetry,
            configLogic = configLogic,
            connectivityChecker = connectivityChecker,
        )
    }

    @Before
    fun setUp() {
        closeable = MockitoAnnotations.openMocks(this)
        whenever(resourceProvider.getString(any())).thenReturn("")
        whenever(presentationRequestInteractor.getWalletPinBlockTime()).thenReturn("")
        whenever(telemetry.currentTraceId()).thenReturn("")
        whenever(connectivityChecker.isOnline()).thenReturn(true)
        // OpenID4VP by default, so the WD-4685 offline checks apply. givenRequestDocuments()
        // switches to BLE, where only the PIN session needs the internet.
        whenever(uiSerializer.fromBase64(anyOrNull(), eq(RequestUriConfig::class.java), any()))
            .thenReturn(RequestUriConfig(PresentationMode.OpenId4Vp(uri = "", initiatorRoute = "")))
    }

    @After
    fun tearDown() {
        closeable.close()
    }

    @Test
    fun `when request contains PID, credential preview continue opens wallet PIN step`() =
        coroutineRule.runTest {
            subject.updateData(
                listOf(
                    requestDocumentItemUi(documentType = DocumentType.PID)
                )
            )

            subject.setEvent(Event.CredentialDetailsView)
            subject.viewState.value.onContinueAction()

            assertEquals(RequestScreenStep.EnterPin, subject.viewState.value.currentStep)
        }

    @Test
    fun `when PID deletion confirmation is confirmed, then PID documents are deleted`() =
        coroutineRule.runTest {
            whenever(pidDeletionInteractor.deletePid()).thenReturn(
                flowOf(DocumentDeletionPartialState.Success)
            )

            subject.effect.runFlowTest {
                subject.setEvent(Event.PidDeletionRequested)

                assertEquals(true, subject.viewState.value.shouldDisplayPidDeletionConfirmDialog)

                subject.setEvent(Event.DeletePidDocumentsRequested)
                coroutineRule.testScope.advanceUntilIdle()

                verify(pidDeletionInteractor).deletePid()
                assertEquals(
                    RequestScreenStep.DocumentDeletedConfirmation,
                    subject.viewState.value.currentStep
                )
                assertEquals(false, subject.viewState.value.shouldDisplayPidDeletionConfirmDialog)

                val effect = assertIs<Effect.Navigation.SwitchScreen>(awaitItem())
                assertEquals(DashboardScreens.Dashboard.screenRoute, effect.screenRoute)
                verify(presentationRequestInteractor).stopPresentation()
            }
        }

    @Test
    fun `when cancel confirmation is confirmed, then presentation is stopped and dashboard is opened`() =
        coroutineRule.runTest {
            whenever(presentationRequestInteractor.rejectPresentation())
                .thenReturn(PresentationRejectionPartialState.Delivered)

            subject.effect.runFlowTest {
                subject.setEvent(Event.CancelButtonPressed)

                assertEquals(true, subject.viewState.value.shouldDisplayConfirmCancelDialog)

                subject.setEvent(Event.ConfirmClickOnCancelConfirmationDialog)
                coroutineRule.testScope.advanceUntilIdle()

                verify(presentationRequestInteractor).stopPresentation()
                assertEquals(false, subject.viewState.value.shouldDisplayConfirmCancelDialog)

                val effect = assertIs<Effect.Navigation.SwitchScreen>(awaitItem())
                assertEquals(DashboardScreens.Dashboard.screenRoute, effect.screenRoute)
            }
        }

    @Test
    fun `declining tells the relying party before the presentation is torn down`() =
        // The refusal is dispatched over the session stopPresentation() closes, so the reverse
        // order sends nothing and the verifier is left unable to tell a denial from an abandoned
        // flow - which is the whole point of answering at all (WD-4265).
        coroutineRule.runTest {
            whenever(presentationRequestInteractor.rejectPresentation())
                .thenReturn(PresentationRejectionPartialState.Delivered)

            subject.setEvent(Event.ConfirmClickOnCancelConfirmationDialog)
            coroutineRule.testScope.advanceUntilIdle()

            inOrder(presentationRequestInteractor) {
                verify(presentationRequestInteractor).rejectPresentation()
                verify(presentationRequestInteractor).stopPresentation()
            }
        }

    @Test
    fun `a redirect the relying party answers with is followed, then the flow is left`() =
        // Leaving first cancels the collector that carries the deep link, so the link would be
        // dropped and the user would simply land on the dashboard.
        coroutineRule.runTest {
            whenever(presentationRequestInteractor.rejectPresentation()).thenReturn(
                PresentationRejectionPartialState.Redirect(
                    uri = URI.create("https://verifier.example.com/denied")
                )
            )

            subject.effect.runFlowTest {
                subject.setEvent(Event.ConfirmClickOnCancelConfirmationDialog)
                coroutineRule.testScope.advanceUntilIdle()

                val deepLink = assertIs<Effect.Navigation.DeepLink>(awaitItem())
                assertEquals("https://verifier.example.com/denied", deepLink.link.toString())

                val exit = assertIs<Effect.Navigation.SwitchScreen>(awaitItem())
                assertEquals(DashboardScreens.Dashboard.screenRoute, exit.screenRoute)
                verify(presentationRequestInteractor).stopPresentation()
            }
        }

    @Test
    fun `a refusal the relying party never receives still lets the user out`() =
        // The user declined and nothing was disclosed; an unreachable verifier is the verifier's
        // problem, not something to strand the user on. Nothing is opened either - a failure
        // carries no link.
        coroutineRule.runTest {
            whenever(presentationRequestInteractor.rejectPresentation())
                .thenReturn(PresentationRejectionPartialState.Failure("response_uri unreachable"))

            subject.effect.runFlowTest {
                subject.setEvent(Event.ConfirmClickOnCancelConfirmationDialog)
                coroutineRule.testScope.advanceUntilIdle()

                val exit = assertIs<Effect.Navigation.SwitchScreen>(awaitItem())
                assertEquals(DashboardScreens.Dashboard.screenRoute, exit.screenRoute)
                verify(presentationRequestInteractor).stopPresentation()
                assertFalse(subject.viewState.value.isLoading)
            }
        }

    @Test
    fun `a refusal the verifier turns down does not put the screen into its error state`() =
        // Tearing a session down makes it talk: a verifier that refuses the `access_denied` post
        // emits an error on the very flow this screen subscribes to for the request. Left
        // subscribed, the screen would show "something went wrong" for the moment before it
        // navigates - which says nothing true, since the user declined and declining worked.
        coroutineRule.runTest {
            val typedFailureError = PresentationError.Unclassified(
                traceId = "test-trace-id",
                cause = null,
                displayMessage = "response_uri said 400",
            )
            val sessionEvents = MutableSharedFlow<PresentationRequestInteractorPartialState>()
            whenever(presentationRequestInteractor.getRequestDocuments()).thenReturn(sessionEvents)
            whenever(
                uiSerializer.fromBase64(
                    anyOrNull(),
                    eq(RequestUriConfig::class.java),
                    any(),
                )
            ).thenReturn(RequestUriConfig(PresentationMode.Ble(initiatorRoute = "")))
            whenever(presentationRequestInteractor.rejectPresentation())
                .thenReturn(PresentationRejectionPartialState.Failure("response_uri said 400"))

            subject.setEvent(Event.DoWork)
            coroutineRule.testScope.advanceUntilIdle()

            subject.setEvent(Event.ConfirmClickOnCancelConfirmationDialog)
            coroutineRule.testScope.advanceUntilIdle()

            // What wallet-core emits as the refused dispatch unwinds.
            sessionEvents.emit(
                PresentationRequestInteractorPartialState.Failure(error = typedFailureError)
            )
            coroutineRule.testScope.advanceUntilIdle()

            assertNull(subject.viewState.value.error)
        }

    @Test
    fun `declining closes the presentation telemetry span`() =
        // A declined request reaches neither the success nor the failure path that ends the span,
        // so without this the span is left open for the rest of the process.
        coroutineRule.runTest {
            whenever(presentationRequestInteractor.rejectPresentation())
                .thenReturn(PresentationRejectionPartialState.Delivered)

            subject.setEvent(Event.ConfirmClickOnCancelConfirmationDialog)
            coroutineRule.testScope.advanceUntilIdle()

            verify(telemetry).endSpan(TelemetryConstants.PRESENTATION)
        }

    @Test
    fun `a request nothing in the wallet can satisfy is refused before the missing-credential screen opens`() =
        // Leaving the flow stops the presentation, which cancels a refusal still in flight, so the
        // screen may only open once the verifier has its answer (WD-4430).
        coroutineRule.runTest {
            val verifierAnswer = CompletableDeferred<PresentationRejectionPartialState>()
            whenever(presentationRequestInteractor.rejectPresentation())
                .doSuspendableAnswer { verifierAnswer.await() }
            whenever(telemetry.currentTraceId()).thenReturn("trace-4808")
            val sessionEvents = startRequest()

            subject.effect.runFlowTest {
                sessionEvents.emit(noData())
                coroutineRule.testScope.advanceUntilIdle()

                verify(presentationRequestInteractor).rejectPresentation()
                expectNoEvents()

                verifierAnswer.complete(PresentationRejectionPartialState.Delivered)
                coroutineRule.testScope.advanceUntilIdle()

                val effect = assertIs<Effect.Navigation.SwitchScreen>(awaitItem())
                assertEquals(
                    presentationErrorRoute(BlockingErrorReason.MISSING_CREDENTIAL, "trace-4808"),
                    effect.screenRoute,
                )
            }
        }

    @Test
    fun `a refusal of an unmatched request that fails still shows the missing-credential screen`() =
        coroutineRule.runTest {
            whenever(presentationRequestInteractor.rejectPresentation())
                .thenReturn(PresentationRejectionPartialState.Failure("response_uri unreachable"))
            val sessionEvents = startRequest()

            subject.effect.runFlowTest {
                sessionEvents.emit(noData())
                coroutineRule.testScope.advanceUntilIdle()

                val effect = assertIs<Effect.Navigation.SwitchScreen>(awaitItem())
                assertEquals(
                    presentationErrorRoute(BlockingErrorReason.MISSING_CREDENTIAL, traceId = ""),
                    effect.screenRoute,
                )
                assertNull(subject.viewState.value.error)
            }
        }

    @Test
    fun `a request that needs a PID the wallet lacks is refused, then blocked by the missing-PID screen`() =
        coroutineRule.runTest {
            whenever(presentationRequestInteractor.rejectPresentation())
                .thenReturn(PresentationRejectionPartialState.Delivered)
            whenever(telemetry.currentTraceId()).thenReturn("trace-4759")
            val sessionEvents = startRequest()

            subject.effect.runFlowTest {
                sessionEvents.emit(noData().copy(missingPid = true))
                coroutineRule.testScope.advanceUntilIdle()

                verify(presentationRequestInteractor).rejectPresentation()
                val effect = assertIs<Effect.Navigation.SwitchScreen>(awaitItem())
                assertEquals(
                    presentationErrorRoute(BlockingErrorReason.MISSING_PID, "trace-4759"),
                    effect.screenRoute,
                )
            }
        }

    @Test
    fun `a request the held credential cannot satisfy is refused, then explained in a dialog`() =
        // Same outcome as the iOS wallet's "malformed presentation" popup, plus the refusal the
        // verifier needs to close its session (WD-4430).
        coroutineRule.runTest {
            whenever(presentationRequestInteractor.rejectPresentation())
                .thenReturn(PresentationRejectionPartialState.Delivered)
            whenever(telemetry.currentTraceId()).thenReturn("trace-4430")
            val sessionEvents = startRequest()

            subject.effect.runFlowTest {
                sessionEvents.emit(
                    PresentationRequestInteractorPartialState.Unsatisfiable(
                        verifierName = "Verifier",
                        verifierIsTrusted = true,
                    )
                )
                coroutineRule.testScope.advanceUntilIdle()

                verify(presentationRequestInteractor).rejectPresentation()
                val dialog = requireNotNull(subject.viewState.value.errorDialog)
                assertEquals(R.string.pid_presentation_malformed_presentation_title, dialog.titleRes)
                assertEquals(
                    R.string.pid_presentation_malformed_presentation_paragraph,
                    dialog.bodyTextRes
                )
                assertEquals(
                    R.string.pid_presentation_malformed_presentation_prim_button,
                    dialog.primaryButtonTextRes
                )
                assertEquals("trace-4430", dialog.traceId)

                dialog.onPrimaryButtonClick()
                assertIs<Effect.Navigation.Pop>(awaitItem())
            }
        }

    @Test
    fun `a redirect answering the refusal is followed once the dialog is closed`() =
        coroutineRule.runTest {
            whenever(presentationRequestInteractor.rejectPresentation()).thenReturn(
                PresentationRejectionPartialState.Redirect(
                    uri = URI.create("https://verifier.example.com/denied")
                )
            )
            val sessionEvents = startRequest()

            subject.effect.runFlowTest {
                sessionEvents.emit(
                    PresentationRequestInteractorPartialState.Unsatisfiable(
                        verifierName = "Verifier",
                        verifierIsTrusted = true,
                    )
                )
                coroutineRule.testScope.advanceUntilIdle()
                expectNoEvents()

                requireNotNull(subject.viewState.value.errorDialog).onDismiss()

                val deepLink = assertIs<Effect.Navigation.DeepLink>(awaitItem())
                assertEquals("https://verifier.example.com/denied", deepLink.link.toString())
                assertIs<Effect.Navigation.Pop>(awaitItem())
            }
        }

    @Test
    fun `refusing an unmatched request closes the presentation telemetry span`() =
        coroutineRule.runTest {
            whenever(presentationRequestInteractor.rejectPresentation())
                .thenReturn(PresentationRejectionPartialState.Delivered)
            val sessionEvents = startRequest()

            sessionEvents.emit(noData())
            coroutineRule.testScope.advanceUntilIdle()

            verify(telemetry).endSpan(TelemetryConstants.PRESENTATION)
        }

    @Test
    fun `a request the wallet refuses itself is answered with access_denied before the teardown`() =
        // stopPresentation() cancels the access_denied dispatch, so it must come second.
        coroutineRule.runTest {
            givenRequest(rejected(RequestRejectionReason.OVER_ASKING))
            whenever(presentationRequestInteractor.rejectPresentation())
                .thenReturn(PresentationRejectionPartialState.Delivered)

            subject.setEvent(Event.DoWork)
            coroutineRule.testScope.advanceUntilIdle()

            inOrder(presentationRequestInteractor) {
                verify(presentationRequestInteractor).rejectPresentation()
                verify(presentationRequestInteractor).stopPresentation()
            }
            verify(telemetry).endSpan(TelemetryConstants.PRESENTATION)
        }

    @Test
    fun `a refused request hands the verifier's redirect to the rejection screen`() =
        coroutineRule.runTest {
            givenRequest(rejected(RequestRejectionReason.NOT_REGISTERED))
            whenever(presentationRequestInteractor.rejectPresentation()).thenReturn(
                PresentationRejectionPartialState.Redirect(
                    uri = URI.create("https://verifier.example.com/denied?state=1")
                )
            )

            subject.effect.runFlowTest {
                subject.setEvent(Event.DoWork)
                coroutineRule.testScope.advanceUntilIdle()

                val route = assertIs<Effect.Navigation.SwitchScreen>(awaitItem()).screenRoute
                assertTrue(route.startsWith("PRESENTATION_REQUEST_REJECTED"), route)
                assertTrue("rejectionReason=NOT_REGISTERED" in route, route)
                assertTrue(
                    "redirectUri=${Uri.encode("https://verifier.example.com/denied?state=1")}" in route,
                    route,
                )
            }
        }

    @Test
    fun `a request the verifier was already answered for is not answered again`() =
        coroutineRule.runTest {
            givenRequest(
                rejected(RequestRejectionReason.NOT_REGISTERED).copy(verifierAnswered = true)
            )

            subject.effect.runFlowTest {
                subject.setEvent(Event.DoWork)
                coroutineRule.testScope.advanceUntilIdle()

                val route = assertIs<Effect.Navigation.SwitchScreen>(awaitItem()).screenRoute
                assertTrue("rejectionReason=NOT_REGISTERED" in route, route)
                assertTrue(route.endsWith("redirectUri="), route)
            }
            verify(presentationRequestInteractor, never()).rejectPresentation()
            verify(presentationRequestInteractor).stopPresentation()
        }

    @Test
    fun `a request within the registered scope shows the registered purpose and report target`() =
        coroutineRule.runTest {
            givenRequest(
                PresentationRequestInteractorPartialState.Success(
                    verifierName = "Verifier",
                    verifierIsTrusted = true,
                    requestDocuments = listOf(requestDocumentItemUi(DocumentType.EAA)),
                    purpose = "Age verification",
                    reportUri = "https://authority.example.invalid/complaint",
                )
            )

            subject.setEvent(Event.DoWork)
            coroutineRule.testScope.advanceUntilIdle()

            assertEquals("Age verification", subject.viewState.value.purpose)
            assertEquals(
                "https://authority.example.invalid/complaint",
                subject.viewState.value.reportUrl,
            )
        }

    @Test
    fun `the relying party row opens its service details, titled with the name the screen shows`() =
        coroutineRule.runTest {
            val relyingParty = ProviderInfo(
                name = "Example Service",
                legalName = "Example Service GmbH",
                identifier = "LEIXG-529900T8BM49AURSDO55",
                country = "DE",
                privacyPolicyUri = null,
                supportUri = "https://service.example.invalid/support",
                supervisoryAuthorityUri = "https://authority.example.invalid/complaint",
            )
            givenRequest(
                PresentationRequestInteractorPartialState.Success(
                    verifierName = "Verifier",
                    verifierIsTrusted = true,
                    requestDocuments = listOf(requestDocumentItemUi(DocumentType.EAA)),
                    reportUri = "https://authority.example.invalid/complaint",
                    relyingParty = relyingParty,
                )
            )
            subject.setEvent(Event.DoWork)
            coroutineRule.testScope.advanceUntilIdle()

            subject.effect.runFlowTest {
                subject.setEvent(Event.RelyingPartyDetailsClicked)

                val details = assertIs<Effect.Navigation.OpenRelyingPartyDetails>(awaitItem()).details
                assertEquals(
                    RelyingPartyDetails(
                        title = "Verifier",
                        name = "Example Service",
                        country = "DE",
                        identifier = "LEIXG-529900T8BM49AURSDO55",
                        supervisoryAuthorityUri = "https://authority.example.invalid/complaint",
                    ),
                    details,
                )
            }
        }

    @Test
    fun `without a validated certificate the service details show only the name and offer no report`() =
        coroutineRule.runTest {
            whenever(resourceProvider.getString(R.string.generic_default_relying_party_name))
                .thenReturn("Unknown service")
            givenRequest(
                PresentationRequestInteractorPartialState.Success(
                    verifierName = null,
                    verifierIsTrusted = false,
                    requestDocuments = listOf(requestDocumentItemUi(DocumentType.EAA)),
                )
            )
            subject.setEvent(Event.DoWork)
            coroutineRule.testScope.advanceUntilIdle()

            subject.effect.runFlowTest {
                subject.setEvent(Event.RelyingPartyDetailsClicked)

                val details = assertIs<Effect.Navigation.OpenRelyingPartyDetails>(awaitItem()).details
                assertEquals(RelyingPartyDetails(title = "Unknown service", name = "Unknown service"), details)
            }
        }

    @Test
    fun `a certificate that names no one still offers its report in the service details`() =
        coroutineRule.runTest {
            givenRequest(
                PresentationRequestInteractorPartialState.Success(
                    verifierName = "Verifier",
                    verifierIsTrusted = true,
                    requestDocuments = listOf(requestDocumentItemUi(DocumentType.EAA)),
                    reportUri = "https://authority.example.invalid/complaint",
                    relyingParty = null,
                )
            )
            subject.setEvent(Event.DoWork)
            coroutineRule.testScope.advanceUntilIdle()

            subject.effect.runFlowTest {
                subject.setEvent(Event.RelyingPartyDetailsClicked)

                val details = assertIs<Effect.Navigation.OpenRelyingPartyDetails>(awaitItem()).details
                assertEquals("Verifier", details.name)
                assertEquals("https://authority.example.invalid/complaint", details.supervisoryAuthorityUri)
            }
        }

    @Test
    fun `when request hands off to loading, cleanup keeps presentation alive`() =
        coroutineRule.runTest {
            subject.updateData(
                listOf(
                    requestDocumentItemUi(documentType = DocumentType.EAA)
                )
            )

            subject.setEvent(Event.CredentialDetailsView)
            subject.viewState.value.onContinueAction()
            subject.cleanUp()

            verify(presentationRequestInteractor, never()).stopPresentation()
            verify(rwscaPinHandler, never()).clearPinSession()
        }

    @Test
    fun `when the presentation completes, the credential batch refresh is triggered`() =
        // PID presentations complete on this screen (RWSCA/PIN, no device auth) and never reach the
        // loading screen, so this is where the post-presentation batch refresh (spec step 043) must
        // be triggered. See the redirect test below for the ordering that path has to keep.
        coroutineRule.runTest {
            whenever(rwscaPinHandler.startPinSession(any())).thenReturn(StartPinSessionResult.Success)
            whenever(presentationRequestInteractor.processRequest()).thenReturn(
                flowOf(PresentationRequestProcessPartialState.Success)
            )

            subject.typeIntoPinField("123456")
            subject.setEvent(Event.ConfirmPin)

            verify(presentationRequestInteractor).reissueLowBatchDocumentsIfNeeded()
        }

    @Test
    fun `when the verifier asks for a redirect, the batch refresh finishes before the teardown`() =
        // Either ordering reversed breaks the refresh silently while the presentation still looks
        // fine: redirecting first loses network to the background restriction, tearing down first
        // clears the PIN session the refresh signs with.
        coroutineRule.runTest {
            whenever(rwscaPinHandler.startPinSession(any())).thenReturn(StartPinSessionResult.Success)
            whenever(presentationRequestInteractor.initiatorRoute).thenReturn("")
            whenever(presentationRequestInteractor.processRequest()).thenReturn(
                flowOf(
                    PresentationRequestProcessPartialState.Redirect(
                        uri = URI.create("https://verifier.example.com/done")
                    )
                )
            )

            subject.typeIntoPinField("123456")
            subject.setEvent(Event.ConfirmPin)

            inOrder(presentationRequestInteractor) {
                verify(presentationRequestInteractor).reissueLowBatchDocumentsIfNeeded()
                verify(presentationRequestInteractor).stopPresentation()
            }
        }

    @Test
    fun `when the verifier asks for a redirect, the URI is opened, then the Dashboard, dropping the presentation flow from the back stack`() =
        coroutineRule.runTest {
            whenever(rwscaPinHandler.startPinSession(any())).thenReturn(StartPinSessionResult.Success)
            whenever(presentationRequestInteractor.initiatorRoute).thenReturn("")
            whenever(presentationRequestInteractor.processRequest()).thenReturn(
                flowOf(
                    PresentationRequestProcessPartialState.Redirect(
                        uri = URI.create("https://verifier.example.com/done")
                    )
                )
            )

            subject.typeIntoPinField("123456")
            subject.setEvent(Event.ConfirmPin)

            val deepLink = subject.effect.awaitFirstOf<Effect.Navigation.DeepLink>()
            assertEquals("https://verifier.example.com/done", deepLink.link.toString())
            val exit = subject.effect.awaitFirstOf<Effect.Navigation.SwitchScreen>()
            assertEquals(DashboardScreens.Dashboard.screenRoute, exit.screenRoute)
            assertEquals(ModuleRoute.PresentationModule.route, exit.popUpRoute)
        }

    // region WD-5303: a presentation that succeeds on this screen goes to the Dashboard

    @Test
    fun `an OpenID4VP presentation that succeeds on this screen goes to the Dashboard, dropping the presentation flow from the back stack`() =
        coroutineRule.runTest {
            givenPresentationSucceeds()

            subject.typeIntoPinField("123456")
            subject.setEvent(Event.ConfirmPin)

            val effect = subject.effect.awaitFirstOf<Effect.Navigation.SwitchScreen>()
            assertEquals(DashboardScreens.Dashboard.screenRoute, effect.screenRoute)
            assertEquals(ModuleRoute.PresentationModule.route, effect.popUpRoute)
        }

    @Test
    fun `an OpenID4VP presentation that succeeds on this screen is torn down after the batch refresh, then goes to the Dashboard`() =
        coroutineRule.runTest {
            withPresentationScope {
                givenPresentationSucceeds()
                assertTrue(presentationScopeIsOpen())

                subject.typeIntoPinField("123456")
                subject.setEvent(Event.ConfirmPin)

                val effect = subject.effect.awaitFirstOf<Effect.Navigation.SwitchScreen>()
                assertEquals(DashboardScreens.Dashboard.screenRoute, effect.screenRoute)
                inOrder(presentationRequestInteractor) {
                    verify(presentationRequestInteractor).reissueLowBatchDocumentsIfNeeded()
                    verify(presentationRequestInteractor).stopPresentation()
                }
                assertFalse(presentationScopeIsOpen())
            }
        }

    @Test
    fun `an OpenID4VP presentation started from issuance that succeeds goes to the Dashboard and closes its scope`() =
        // Without a redirect the interrupted issuance cannot continue, so unlike a redirect the
        // scope is not kept for it.
        coroutineRule.runTest {
            withPresentationScope {
                givenPresentationSucceeds()
                whenever(presentationRequestInteractor.initiatorRoute)
                    .thenReturn(IssuanceScreens.DocumentOffer.screenRoute)
                assertTrue(presentationScopeIsOpen())

                subject.typeIntoPinField("123456")
                subject.setEvent(Event.ConfirmPin)

                val effect = subject.effect.awaitFirstOf<Effect.Navigation.SwitchScreen>()
                assertEquals(DashboardScreens.Dashboard.screenRoute, effect.screenRoute)
                verify(presentationRequestInteractor).stopPresentation()
                assertFalse(presentationScopeIsOpen())
            }
        }

    @Test
    fun `after an OpenID4VP presentation succeeds, clearing this screen later leaves the next presentation's scope open`() =
        // The request entry stays on the back stack below the Dashboard and is cleared only when
        // the next presentation's link pops it, after that presentation opened its own scope.
        coroutineRule.runTest {
            withPresentationScope {
                givenPresentationSucceeds()

                subject.typeIntoPinField("123456")
                subject.setEvent(Event.ConfirmPin)
                subject.effect.awaitFirstOf<Effect.Navigation.SwitchScreen>()
                assertFalse(presentationScopeIsOpen())

                getOrCreatePresentationScope()
                // What onCleared() runs once the request screen leaves the back stack.
                subject.cleanUp()
                coroutineRule.testScope.advanceUntilIdle()

                assertTrue(presentationScopeIsOpen())
                verify(presentationRequestInteractor, times(1)).stopPresentation()
            }
        }

    @Test
    fun `for contrast, a redirect tears the presentation down and closes its scope`() =
        coroutineRule.runTest {
            withPresentationScope {
                whenever(rwscaPinHandler.startPinSession(any())).thenReturn(StartPinSessionResult.Success)
                whenever(presentationRequestInteractor.initiatorRoute).thenReturn("")
                whenever(presentationRequestInteractor.processRequest()).thenReturn(
                    flowOf(
                        PresentationRequestProcessPartialState.Redirect(
                            uri = URI.create("https://verifier.example.com/done")
                        )
                    )
                )
                assertTrue(presentationScopeIsOpen())

                subject.typeIntoPinField("123456")
                subject.setEvent(Event.ConfirmPin)
                coroutineRule.testScope.advanceUntilIdle()

                verify(presentationRequestInteractor).stopPresentation()
                assertFalse(presentationScopeIsOpen())
            }
        }

    private suspend fun givenPresentationSucceeds() {
        whenever(rwscaPinHandler.startPinSession(any())).thenReturn(StartPinSessionResult.Success)
        whenever(presentationRequestInteractor.processRequest()).thenReturn(
            flowOf(PresentationRequestProcessPartialState.Success)
        )
    }

    /**
     * Runs [block] with the app's presentation scope open, as the dashboard opens it before a
     * presentation, so a test can tell whether the view model closed it.
     *
     * `subject` must be built inside [block] (it is `by lazy` for this): the view model captures the
     * scope when it is constructed, and one built before the scope opens captures nothing, which
     * would make a test that expects the scope to stay open pass vacuously.
     */
    private inline fun withPresentationScope(block: () -> Unit) {
        startKoin {
            modules(
                module {
                    // Resolved by the scope's close callback.
                    single<RwscaPinSessionHolder> { RwscaPinSessionHolderImpl() }
                    scope<WalletPresentationScope> { }
                }
            )
        }
        try {
            getOrCreatePresentationScope()
            block()
        } finally {
            closePresentationScope(currentPresentationScope())
            stopKoin()
        }
    }

    private fun presentationScopeIsOpen(): Boolean =
        KoinPlatform.getKoin().getScopeOrNull(PRESENTATION_SCOPE_ID)?.closed == false

    // endregion

    // region WD-5340: a request closes only its own presentation scope

    @Test
    fun `a declined request removed from the back stack after the next presentation started leaves THAT presentation's scope open`() =
        coroutineRule.runTest {
            withPresentationScope {
                whenever(presentationRequestInteractor.rejectPresentation())
                    .thenReturn(PresentationRejectionPartialState.Delivered)
                val backStackEntry = ViewModelStore()
                ViewModelProvider(backStackEntry, providing(subject))[PresentationRequestViewModel::class.java]

                subject.setEvent(Event.ConfirmClickOnCancelConfirmationDialog)
                subject.effect.awaitFirstOf<Effect.Navigation.SwitchScreen>()
                coroutineRule.testScope.advanceUntilIdle()
                assertFalse(presentationScopeIsOpen())

                getOrCreatePresentationScope()
                // What Navigation does when the entry leaves the back stack.
                backStackEntry.clear()
                coroutineRule.testScope.advanceUntilIdle()

                assertTrue(presentationScopeIsOpen())
            }
        }

    @Test
    fun `leaving the request screen without a decision closes its presentation scope`() =
        coroutineRule.runTest {
            withPresentationScope {
                val backStackEntry = ViewModelStore()
                ViewModelProvider(backStackEntry, providing(subject))[PresentationRequestViewModel::class.java]

                backStackEntry.clear()
                coroutineRule.testScope.advanceUntilIdle()

                assertFalse(presentationScopeIsOpen())
            }
        }

    @Test
    fun `a presentation started from issuance that redirects keeps the scope for that issuance, also once the request screen is gone`() =
        coroutineRule.runTest {
            withPresentationScope {
                whenever(rwscaPinHandler.startPinSession(any())).thenReturn(StartPinSessionResult.Success)
                whenever(presentationRequestInteractor.initiatorRoute)
                    .thenReturn(IssuanceScreens.DocumentOffer.screenRoute)
                whenever(presentationRequestInteractor.processRequest()).thenReturn(
                    flowOf(
                        PresentationRequestProcessPartialState.Redirect(
                            uri = URI.create("https://verifier.example.com/done")
                        )
                    )
                )
                val backStackEntry = ViewModelStore()
                ViewModelProvider(backStackEntry, providing(subject))[PresentationRequestViewModel::class.java]

                subject.typeIntoPinField("123456")
                subject.setEvent(Event.ConfirmPin)
                subject.effect.awaitFirstOf<Effect.Navigation.PopTo>()
                coroutineRule.testScope.advanceUntilIdle()
                assertTrue(presentationScopeIsOpen())

                backStackEntry.clear()
                coroutineRule.testScope.advanceUntilIdle()

                assertTrue(presentationScopeIsOpen())
            }
        }

    private fun providing(viewModel: ViewModel) = object : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = viewModel as T
    }

    // endregion

    @Test
    fun `a locked Digital ID code refuses the request, then opens the locked Digital ID screen`() =
        coroutineRule.runTest {
            whenever(rwscaPinHandler.startPinSession(any())).thenReturn(
                StartPinSessionResult.Failure(
                    RwscaError.FromRwsca(
                        type = RwscaErrorType.ACCOUNT_LOCKED,
                        serverResponse = RwscaErrorResponse(code = RwscaErrorType.ACCOUNT_LOCKED.code),
                    )
                )
            )
            whenever(presentationRequestInteractor.rejectPresentation())
                .thenReturn(PresentationRejectionPartialState.Delivered)
            whenever(telemetry.currentTraceId()).thenReturn("trace-4980")

            subject.effect.runFlowTest {
                subject.typeIntoPinField("123456")
                subject.setEvent(Event.ConfirmPin)
                coroutineRule.testScope.advanceUntilIdle()

                verify(presentationRequestInteractor).rejectPresentation()
                verify(presentationRequestInteractor).stopPresentation()
                // ConfirmPin first emits HideKeyboard; skip to the navigation effect.
                skipItems(1)
                val effect = assertIs<Effect.Navigation.SwitchScreen>(awaitItem())
                assertEquals(
                    presentationErrorRoute(BlockingErrorReason.PID_LOCKED, "trace-4980"),
                    effect.screenRoute,
                )
            }
        }

    @Test
    fun `when requested documents are sent and interactor returns error, then error dialog with correct title, bodytext and primary button text should be set in the state`() =
        coroutineRule.runTest {

            whenever(rwscaPinHandler.startPinSession(any())).thenReturn(StartPinSessionResult.Success)
            whenever(presentationRequestInteractor.processRequest()).thenReturn(
                flowOf(PresentationRequestProcessPartialState.RequestReadyToBeSent)
            )

            whenever(presentationRequestInteractor.sendRequestedDocuments()).thenReturn(
                PresentationDocumentSubmissionPartialState.Failure.ServerError(PresentationDocumentSubmissionPartialState.Failure.ServerErrorCode.UNKNOWN, "traceId")
            )

            subject.typeIntoPinField("123456")
            subject.setEvent(Event.ConfirmPin)

            verify(rwscaPinHandler).startPinSession(UserPinImpl("123456"))
            verify(presentationRequestInteractor).processRequest()

            assertEquals("UNKNOWN", subject.viewState.value.errorDialog?.errorCode)
            assertEquals("traceId", subject.viewState.value.errorDialog?.traceId)
            assertFalse(subject.viewState.value.isLoading)
            assertEquals(R.string.global_error_title, subject.viewState.value.errorDialog?.titleRes)
            assertEquals(R.string.global_error_paragraph, subject.viewState.value.errorDialog?.bodyTextRes)
            assertEquals(R.string.global_error_prim_button, subject.viewState.value.errorDialog?.primaryButtonTextRes)
        }

    @Test
    fun `when requested documents are sent and interactor returns RWSCD_ACCOUNT_UNKNOWN error, then error dialog with correct title, bodytext and primary button text should be set in the state`() =
        coroutineRule.runTest {

            whenever(rwscaPinHandler.startPinSession(any())).thenReturn(StartPinSessionResult.Success)
            whenever(presentationRequestInteractor.processRequest()).thenReturn(
                flowOf(PresentationRequestProcessPartialState.RequestReadyToBeSent)
            )

            whenever(presentationRequestInteractor.sendRequestedDocuments()).thenReturn(
                PresentationDocumentSubmissionPartialState.Failure.ServerError(PresentationDocumentSubmissionPartialState.Failure.ServerErrorCode.RWSCD_ACCOUNT_UNKNOWN, "traceId")
            )

            subject.typeIntoPinField("123456")
            subject.setEvent(Event.ConfirmPin)

            verify(rwscaPinHandler).startPinSession(UserPinImpl("123456"))
            verify(presentationRequestInteractor).processRequest()

            assertEquals("RWSCD_ACCOUNT_UNKNOWN", subject.viewState.value.errorDialog?.errorCode)
            assertEquals("traceId", subject.viewState.value.errorDialog?.traceId)
            assertFalse(subject.viewState.value.isLoading)
            assertEquals(R.string.pid_presentation_rwscd_account_unknown_title, subject.viewState.value.errorDialog?.titleRes)
            assertEquals(R.string.pid_presentation_rwscd_account_unknown_paragraph, subject.viewState.value.errorDialog?.bodyTextRes)
            assertEquals(R.string.pid_presentation_rwscd_account_unknown_prim_button, subject.viewState.value.errorDialog?.primaryButtonTextRes)
        }

    @Test
    fun `when requested documents are sent and interactor returns RWSCD_AUTH_VERIFICATION_FAILED error, then error dialog with correct title, bodytext and primary button text should be set in the state`() =
        coroutineRule.runTest {

            whenever(rwscaPinHandler.startPinSession(any())).thenReturn(StartPinSessionResult.Success)
            whenever(presentationRequestInteractor.processRequest()).thenReturn(
                flowOf(PresentationRequestProcessPartialState.RequestReadyToBeSent)
            )

            whenever(presentationRequestInteractor.sendRequestedDocuments()).thenReturn(
                PresentationDocumentSubmissionPartialState.Failure.ServerError(PresentationDocumentSubmissionPartialState.Failure.ServerErrorCode.RWSCD_AUTH_VERIFICATION_FAILED, "traceId")
            )

            subject.typeIntoPinField("123456")
            subject.setEvent(Event.ConfirmPin)

            verify(rwscaPinHandler).startPinSession(UserPinImpl("123456"))
            verify(presentationRequestInteractor).processRequest()

            assertEquals("RWSCD_AUTH_VERIFICATION_FAILED", subject.viewState.value.errorDialog?.errorCode)
            assertEquals("traceId", subject.viewState.value.errorDialog?.traceId)
            assertFalse(subject.viewState.value.isLoading)
            assertEquals(R.string.pid_presentation_rwscd_auth_verification_failed_title, subject.viewState.value.errorDialog?.titleRes)
            assertEquals(R.string.pid_presentation_rwscd_auth_verification_failed_paragraph, subject.viewState.value.errorDialog?.bodyTextRes)
            assertEquals(R.string.pid_presentation_rwscd_auth_verification_failed_prim_button, subject.viewState.value.errorDialog?.primaryButtonTextRes)
        }

    @Test
    fun `when sendRequestedDocuments returns Unknown with PresentationError, then error dialog uses the typed error code and traceId`() =
        coroutineRule.runTest {
            val typedError = PresentationError.RelyingPartySide(
                traceId = "typed-trace-id",
                cause = null,
                displayMessage = "invalid request",
                subType = PresentationError.RelyingPartySideSubType.INVALID_REQUEST,
            )

            whenever(rwscaPinHandler.startPinSession(any())).thenReturn(StartPinSessionResult.Success)
            whenever(presentationRequestInteractor.processRequest()).thenReturn(
                flowOf(PresentationRequestProcessPartialState.RequestReadyToBeSent)
            )
            whenever(presentationRequestInteractor.sendRequestedDocuments()).thenReturn(
                PresentationDocumentSubmissionPartialState.Failure.Unknown(error = typedError)
            )

            subject.typeIntoPinField("123456")
            subject.setEvent(Event.ConfirmPin)

            assertEquals("RELYING_PARTY_INVALID_REQUEST", subject.viewState.value.errorDialog?.errorCode)
            assertEquals("typed-trace-id", subject.viewState.value.errorDialog?.traceId)
            assertFalse(subject.viewState.value.isLoading)
        }

    // region WD-4267: one collector per presentation phase

    @Test
    fun `a failure after the PIN is confirmed is shown once, as the dialog, not also as the inline error`() =
        // getRequestDocuments() and processRequest() are both built on the controller's shared
        // transfer events, so one wallet-core error reaches both. Left running, the request
        // loader paints its inline error behind the dialog processRequest() shows.
        coroutineRule.runTest {
            val rejected = PresentationError.RelyingPartySide(
                traceId = "trace-4267",
                cause = null,
                displayMessage = "Verifier rejected the response",
                subType = PresentationError.RelyingPartySideSubType.RELYING_PARTY_REJECTED,
            )
            val sessionEvents = startRequest()
            val processStates = MutableSharedFlow<PresentationRequestProcessPartialState>()
            whenever(rwscaPinHandler.startPinSession(any())).thenReturn(StartPinSessionResult.Success)
            whenever(presentationRequestInteractor.processRequest()).thenReturn(processStates)

            subject.typeIntoPinField("123456")
            subject.setEvent(Event.ConfirmPin)
            coroutineRule.testScope.advanceUntilIdle()

            // The same transfer error, as each of the two flows maps it.
            sessionEvents.emit(PresentationRequestInteractorPartialState.Failure(error = rejected))
            processStates.emit(PresentationRequestProcessPartialState.Failure(error = rejected))
            coroutineRule.testScope.advanceUntilIdle()

            assertNotNull(subject.viewState.value.errorDialog)
            assertNull(subject.viewState.value.error)
        }

    @Test
    fun `re-entering the PIN after a wrong one sends the documents only once`() =
        // A wrong PIN leaves the first processRequest() collector alive; the second ConfirmPin
        // must replace it, or both react to the next RequestReadyToBeSent and send twice.
        coroutineRule.runTest {
            val processStates = MutableSharedFlow<PresentationRequestProcessPartialState>()
            whenever(rwscaPinHandler.startPinSession(any())).thenReturn(StartPinSessionResult.Success)
            whenever(presentationRequestInteractor.processRequest()).thenReturn(processStates)
            whenever(presentationRequestInteractor.sendRequestedDocuments()).thenReturn(
                PresentationDocumentSubmissionPartialState.Failure.WrongPin(
                    triesRemaining = 2,
                    iso8601utcTime = "",
                ),
                PresentationDocumentSubmissionPartialState.Success,
            )

            subject.typeIntoPinField("111111")
            subject.setEvent(Event.ConfirmPin)
            coroutineRule.testScope.advanceUntilIdle()
            processStates.emit(PresentationRequestProcessPartialState.RequestReadyToBeSent)
            coroutineRule.testScope.advanceUntilIdle()

            subject.typeIntoPinField("123456")
            subject.setEvent(Event.ConfirmPin)
            coroutineRule.testScope.advanceUntilIdle()
            processStates.emit(PresentationRequestProcessPartialState.RequestReadyToBeSent)
            coroutineRule.testScope.advanceUntilIdle()

            // One send per attempt: the wrong-PIN one and the retried one.
            verify(presentationRequestInteractor, times(2)).sendRequestedDocuments()
        }

    @Test
    fun `a wrong PIN with one try left shows the last-try warning`() =
        coroutineRule.runTest {
            val processStates = MutableSharedFlow<PresentationRequestProcessPartialState>()
            whenever(rwscaPinHandler.startPinSession(any())).thenReturn(StartPinSessionResult.Success)
            whenever(presentationRequestInteractor.processRequest()).thenReturn(processStates)
            whenever(presentationRequestInteractor.sendRequestedDocuments()).thenReturn(
                PresentationDocumentSubmissionPartialState.Failure.WrongPin(
                    triesRemaining = 1,
                    iso8601utcTime = "",
                ),
            )
            whenever(
                resourceProvider.getString(R.string.pid_presentation_wallet_pin_entry_error_wrong_pin_2nd)
            ).thenReturn("last try")

            subject.typeIntoPinField("111111")
            subject.setEvent(Event.ConfirmPin)
            coroutineRule.testScope.advanceUntilIdle()
            processStates.emit(PresentationRequestProcessPartialState.RequestReadyToBeSent)
            coroutineRule.testScope.advanceUntilIdle()

            assertEquals("last try", subject.viewState.value.pinState.supportingText)
        }

    @Test
    fun `a failed PIN verification with one try left shows the last-try warning`() =
        coroutineRule.runTest {
            whenever(resourceProvider.getString(R.string.pid_presentation_wallet_pin_entry_error_wrong_pin_2nd))
                .thenReturn("last try")
            givenPinSessionFails(
                RwscaError.FromRwsca(
                    RwscaErrorType.PIN_VERIFICATION_FAILED,
                    serverResponse = RwscaErrorResponse(
                        code = RwscaErrorType.PIN_VERIFICATION_FAILED.code,
                        tryCounter = 1,
                    ),
                )
            )

            subject.typeIntoPinField("111111")
            subject.setEvent(Event.ConfirmPin)
            coroutineRule.testScope.advanceUntilIdle()

            assertEquals("last try", subject.viewState.value.pinState.supportingText)
        }

    // region PID refresh with the refresh token

    @Test
    fun `an expired PID is re-issued with the PIN entered for consent, then its claims are shown`() =
        coroutineRule.runTest {
            whenever(resourceProvider.getString(R.string.pid_refresh_presentation_pin_entry_paragraph))
                .thenReturn("renew")
            whenever(rwscaPinHandler.startPinSession(any())).thenReturn(StartPinSessionResult.Success)
            whenever(presentationRequestInteractor.refreshPidAndRematch()).thenReturn(pidRequest())

            reachRefreshPin()
            assertEquals("renew", subject.viewState.value.headerConfig.description)

            subject.typeIntoPinField("123456")
            subject.setEvent(Event.ConfirmPin)
            coroutineRule.testScope.advanceUntilIdle()

            verify(presentationRequestInteractor).refreshPidAndRematch()
            verify(presentationRequestInteractor, never()).processRequest()
            assertEquals(RequestScreenStep.CredentialPreview, subject.viewState.value.currentStep)
            assertEquals(1, subject.viewState.value.claimItems.size)
            assertFalse(subject.viewState.value.isLoading)
        }

    @Test
    fun `after the refresh, sharing reuses the open PIN session instead of asking again`() =
        coroutineRule.runTest {
            whenever(rwscaPinHandler.startPinSession(any())).thenReturn(StartPinSessionResult.Success)
            whenever(rwscaPinHandler.hasPinSessionValidFor(any())).thenReturn(true)
            whenever(presentationRequestInteractor.refreshPidAndRematch()).thenReturn(pidRequest())
            whenever(presentationRequestInteractor.processRequest())
                .thenReturn(flowOf(PresentationRequestProcessPartialState.Success))
            reachRefreshPin()
            subject.typeIntoPinField("123456")
            subject.setEvent(Event.ConfirmPin)
            coroutineRule.testScope.advanceUntilIdle()

            subject.viewState.value.onContinueAction()
            coroutineRule.testScope.advanceUntilIdle()

            verify(rwscaPinHandler, times(1)).startPinSession(any())
            verify(presentationRequestInteractor).processRequest()
            verify(presentationRequestInteractor).reissueLowBatchDocumentsIfNeeded()
        }

    @Test
    fun `after the refresh, a PIN session about to expire is not reused`() =
        coroutineRule.runTest {
            whenever(rwscaPinHandler.startPinSession(any())).thenReturn(StartPinSessionResult.Success)
            whenever(rwscaPinHandler.hasPinSessionValidFor(any())).thenReturn(false)
            whenever(presentationRequestInteractor.refreshPidAndRematch()).thenReturn(pidRequest())
            reachRefreshPin()
            subject.typeIntoPinField("123456")
            subject.setEvent(Event.ConfirmPin)
            coroutineRule.testScope.advanceUntilIdle()

            subject.viewState.value.onContinueAction()

            assertEquals(RequestScreenStep.EnterPin, subject.viewState.value.currentStep)
            verify(presentationRequestInteractor, never()).processRequest()
        }

    @Test
    fun `a rejected refresh falls back to adding the Digital ID with the eID card`() =
        coroutineRule.runTest {
            whenever(rwscaPinHandler.startPinSession(any())).thenReturn(StartPinSessionResult.Success)
            whenever(presentationRequestInteractor.refreshPidAndRematch())
                .thenReturn(noData().copy(missingPid = true))
            whenever(presentationRequestInteractor.rejectPresentation())
                .thenReturn(PresentationRejectionPartialState.Delivered)
            whenever(telemetry.currentTraceId()).thenReturn("trace")
            reachRefreshPin()

            subject.effect.runFlowTest {
                subject.typeIntoPinField("123456")
                subject.setEvent(Event.ConfirmPin)
                coroutineRule.testScope.advanceUntilIdle()

                assertIs<Effect.HideKeyboard>(awaitItem())
                val effect = assertIs<Effect.Navigation.SwitchScreen>(awaitItem())
                assertEquals(presentationErrorRoute(BlockingErrorReason.MISSING_PID, "trace"), effect.screenRoute)
            }
            verify(presentationRequestInteractor).rejectPresentation()
            verify(rwscaPinHandler).clearPinSession()
        }

    @Test
    fun `a refresh that may succeed on another try asks for the PIN again`() =
        coroutineRule.runTest {
            whenever(rwscaPinHandler.startPinSession(any())).thenReturn(StartPinSessionResult.Success)
            whenever(presentationRequestInteractor.refreshPidAndRematch())
                .thenReturn(PresentationRequestInteractorPartialState.PidRefreshFailed("HTTP 429"))
            reachRefreshPin()

            subject.typeIntoPinField("123456")
            subject.setEvent(Event.ConfirmPin)
            coroutineRule.testScope.advanceUntilIdle()

            assertNotNull(subject.viewState.value.errorDialog)
            assertEquals(RequestScreenStep.EnterPin, subject.viewState.value.currentStep)
            assertFalse(subject.viewState.value.isLoading)
            verify(rwscaPinHandler).clearPinSession()
            verify(presentationRequestInteractor, never()).rejectPresentation()

            whenever(presentationRequestInteractor.refreshPidAndRematch()).thenReturn(pidRequest())
            subject.setEvent(Event.DismissError)
            subject.typeIntoPinField("123456")
            subject.setEvent(Event.ConfirmPin)
            coroutineRule.testScope.advanceUntilIdle()

            assertEquals(RequestScreenStep.CredentialPreview, subject.viewState.value.currentStep)
        }

    @Test
    fun `back is ignored while the refresh runs`() =
        coroutineRule.runTest {
            val refresh = CompletableDeferred<PresentationRequestInteractorPartialState>()
            whenever(rwscaPinHandler.startPinSession(any())).thenReturn(StartPinSessionResult.Success)
            wheneverBlocking { presentationRequestInteractor.refreshPidAndRematch() }
                .doSuspendableAnswer { refresh.await() }
            reachRefreshPin()
            subject.typeIntoPinField("123456")
            subject.setEvent(Event.ConfirmPin)
            assertTrue(subject.viewState.value.isLoading)

            subject.setEvent(Event.OnBackPressed)

            assertEquals(RequestScreenStep.EnterPin, subject.viewState.value.currentStep)
            refresh.complete(pidRequest())
            coroutineRule.testScope.advanceUntilIdle()
        }

    @Test
    fun `a wrong PIN keeps the refresh pending`() =
        coroutineRule.runTest {
            givenPinSessionFails(
                RwscaError.FromRwsca(
                    RwscaErrorType.PIN_VERIFICATION_FAILED,
                    serverResponse = RwscaErrorResponse(
                        code = "PIN_VERIFICATION_FAILED",
                        description = "wrong PIN",
                        timestamp = "2026-01-01T00:00:00Z",
                        traceId = "trace",
                        tryCounter = 2,
                        tryAllowedAfter = null,
                    ),
                )
            )
            reachRefreshPin()

            subject.typeIntoPinField("111111")
            subject.setEvent(Event.ConfirmPin)
            coroutineRule.testScope.advanceUntilIdle()

            verify(presentationRequestInteractor, never()).refreshPidAndRematch()
            assertEquals(RequestScreenStep.EnterPin, subject.viewState.value.currentStep)
            assertNotNull(subject.viewState.value.pinState.supportingText)
        }

    @Test
    fun `back from the PIN of a pending refresh returns to the verifier info`() =
        coroutineRule.runTest {
            reachRefreshPin()

            subject.setEvent(Event.OnBackPressed)

            assertEquals(RequestScreenStep.Initial, subject.viewState.value.currentStep)
            subject.viewState.value.onContinueAction()
            assertEquals(RequestScreenStep.EnterPin, subject.viewState.value.currentStep)
        }

    /** Receives a request only a refreshed PID can answer and continues to its PIN step. */
    private suspend fun reachRefreshPin() {
        val sessionEvents = startRequest()
        sessionEvents.emit(
            PresentationRequestInteractorPartialState.PidRefreshRequired(
                verifierName = "Verifier",
                verifierIsTrusted = true,
            )
        )
        coroutineRule.testScope.advanceUntilIdle()
        assertEquals(RequestScreenStep.Initial, subject.viewState.value.currentStep)
        assertTrue(subject.viewState.value.claimItems.isEmpty())

        subject.viewState.value.onContinueAction()
        assertEquals(RequestScreenStep.EnterPin, subject.viewState.value.currentStep)
    }

    private fun pidRequest() = PresentationRequestInteractorPartialState.Success(
        verifierName = "Verifier",
        verifierIsTrusted = true,
        requestDocuments = listOf(requestDocumentItemUi(documentType = DocumentType.PID)),
    )

    // endregion

    // endregion

    private fun startRequest(): MutableSharedFlow<PresentationRequestInteractorPartialState> {
        val sessionEvents = MutableSharedFlow<PresentationRequestInteractorPartialState>()
        givenRequestDocuments(sessionEvents)
        subject.setEvent(Event.DoWork)
        coroutineRule.testScope.advanceUntilIdle()
        return sessionEvents
    }

    private fun givenRequest(state: PresentationRequestInteractorPartialState) =
        givenRequestDocuments(flowOf(state))

    private fun givenRequestDocuments(documents: Flow<PresentationRequestInteractorPartialState>) {
        whenever(presentationRequestInteractor.getRequestDocuments()).thenReturn(documents)
        // BLE, unlike the OpenID4VP default of setUp(): a test using this helper does not reach
        // the WD-4685 checks of the request fetch, the hand-off to loading or the resend.
        whenever(
            uiSerializer.fromBase64(
                anyOrNull(),
                eq(RequestUriConfig::class.java),
                any(),
            )
        ).thenReturn(RequestUriConfig(PresentationMode.Ble(initiatorRoute = "")))
    }

    private fun noData() = PresentationRequestInteractorPartialState.NoData(
        verifierName = "Verifier",
        verifierIsTrusted = true,
    )

    private fun rejected(reason: RequestRejectionReason) =
        PresentationRequestInteractorPartialState.Rejected(verifierName = "Verifier", reason = reason)

    @Test
    fun `when a blocking error arrives, no dialog is set and navigation to the error screen is emitted`() =
        coroutineRule.runTest {
            // Trust failure resolves to the BLOCKING layout; it must not render as a
            // dialog on the request screen but route to the dedicated error screen.
            val typedError = PresentationError.RelyingPartySide(
                traceId = "blocking-trace-id",
                cause = null,
                displayMessage = "unknown relying party",
                subType = PresentationError.RelyingPartySideSubType.TRUST_FAILURE,
            )

            whenever(rwscaPinHandler.startPinSession(any())).thenReturn(StartPinSessionResult.Success)
            whenever(presentationRequestInteractor.processRequest()).thenReturn(
                flowOf(PresentationRequestProcessPartialState.RequestReadyToBeSent)
            )
            whenever(presentationRequestInteractor.sendRequestedDocuments()).thenReturn(
                PresentationDocumentSubmissionPartialState.Failure.Unknown(error = typedError)
            )

            subject.effect.runFlowTest {
                subject.typeIntoPinField("123456")
                subject.setEvent(Event.ConfirmPin)
                coroutineRule.testScope.advanceUntilIdle()

                // BLOCKING renders full-screen: no dialog config, no isLoading reset.
                assertEquals(null, subject.viewState.value.errorDialog)

                // ConfirmPin first emits HideKeyboard; skip to the navigation effect.
                skipItems(1)
                val effect = assertIs<Effect.Navigation.SwitchScreen>(awaitItem())
                // Only the blocking reason and the trace ID cross the navigation boundary.
                assertEquals(
                    presentationErrorRoute(BlockingErrorReason.TRUST_FAILURE, "blocking-trace-id"),
                    effect.screenRoute,
                )
            }
        }

    @Test
    fun `when an overasking error occurs, the route carries only the reason and the trace id`() =
        coroutineRule.runTest {
            val typedError = PresentationError.RelyingPartySide(
                traceId = "blocking-trace-id",
                cause = null,
                displayMessage = "too much data requested",
                subType = PresentationError.RelyingPartySideSubType.UNKNOWN_SCOPE,
            )

            whenever(rwscaPinHandler.startPinSession(any())).thenReturn(StartPinSessionResult.Success)
            whenever(presentationRequestInteractor.processRequest()).thenReturn(
                flowOf(PresentationRequestProcessPartialState.RequestReadyToBeSent)
            )
            whenever(presentationRequestInteractor.sendRequestedDocuments()).thenReturn(
                PresentationDocumentSubmissionPartialState.Failure.Unknown(error = typedError)
            )

            subject.typeIntoPinField("123456")
            subject.setEvent(Event.ConfirmPin)
            coroutineRule.testScope.advanceUntilIdle()

            val effect = subject.effect.awaitFirstOf<Effect.Navigation.SwitchScreen>()
            val paramKey = PresentationScreens.PresentationError.ParamKey
            assertTrue(
                effect.screenRoute.startsWith(
                    PresentationScreens.PresentationError.screenRoute.substringBefore("?")
                ),
                effect.screenRoute,
            )
            assertTrue("${paramKey.REASON}=${BlockingErrorReason.OVERASKING.name}" in effect.screenRoute)
            assertTrue("${paramKey.TRACE_ID}=blocking-trace-id" in effect.screenRoute)
        }

    @Test
    fun `when the verifier rejects the response, cancel leaves for the overview without answering again`() =
        coroutineRule.runTest {
            givenVerifierRejectsTheResponse()

            subject.typeIntoPinField("123456")
            subject.setEvent(Event.ConfirmPin)
            coroutineRule.testScope.advanceUntilIdle()

            // No support contact registered, so cancelling is the only action.
            val dialog = assertNotNull(subject.viewState.value.errorDialog)
            assertEquals(R.string.pid_presentation_service_rejection_title, dialog.titleRes)
            assertEquals(
                R.string.pid_presentation_service_rejection_sec_button,
                dialog.primaryButtonTextRes,
            )
            assertNull(dialog.secondaryButtonTextRes)

            dialog.onPrimaryButtonClick()
            coroutineRule.testScope.advanceUntilIdle()

            val exit = subject.effect.awaitFirstOf<Effect.Navigation.SwitchScreen>()
            assertEquals(DashboardScreens.Dashboard.screenRoute, exit.screenRoute)
            assertNull(subject.viewState.value.errorDialog)
            verify(presentationRequestInteractor).stopPresentation()
            verify(presentationRequestInteractor, never()).rejectPresentation()
        }

    @Test
    fun `when the verifier rejects the response, contact service confirms the registered support contact`() =
        coroutineRule.runTest {
            givenRequest(
                PresentationRequestInteractorPartialState.Success(
                    verifierName = "Verifier",
                    verifierIsTrusted = true,
                    requestDocuments = listOf(requestDocumentItemUi(DocumentType.EAA)),
                    supportUri = "https://verifier.example.invalid/support",
                )
            )
            subject.setEvent(Event.DoWork)
            coroutineRule.testScope.advanceUntilIdle()
            givenVerifierRejectsTheResponse()

            subject.typeIntoPinField("123456")
            subject.setEvent(Event.ConfirmPin)
            coroutineRule.testScope.advanceUntilIdle()

            val dialog = assertNotNull(subject.viewState.value.errorDialog)
            assertEquals(
                R.string.pid_presentation_service_rejection_prim_button,
                dialog.primaryButtonTextRes,
            )
            assertTrue(dialog.primaryButtonOpensExternalLink)
            assertEquals(
                R.string.pid_presentation_service_rejection_sec_button,
                dialog.secondaryButtonTextRes,
            )

            dialog.onPrimaryButtonClick()

            assertEquals(
                "https://verifier.example.invalid/support",
                subject.viewState.value.pendingRedirectUrl,
            )
            // The rejection stays visible behind the redirect confirmation.
            assertEquals(dialog, subject.viewState.value.errorDialog)
        }

    @Test
    fun `when the verifier rejects the response, a support contact the wallet cannot open is not offered`() =
        coroutineRule.runTest {
            givenRequest(
                PresentationRequestInteractorPartialState.Success(
                    verifierName = "Verifier",
                    verifierIsTrusted = true,
                    requestDocuments = listOf(requestDocumentItemUi(DocumentType.EAA)),
                    supportUri = "tel:+4930123456",
                )
            )
            subject.setEvent(Event.DoWork)
            coroutineRule.testScope.advanceUntilIdle()
            givenVerifierRejectsTheResponse()

            subject.typeIntoPinField("123456")
            subject.setEvent(Event.ConfirmPin)
            coroutineRule.testScope.advanceUntilIdle()

            val dialog = assertNotNull(subject.viewState.value.errorDialog)
            assertEquals(
                R.string.pid_presentation_service_rejection_sec_button,
                dialog.primaryButtonTextRes,
            )
            assertNull(dialog.secondaryButtonTextRes)
        }

    // region WD-5480: a rejection that carries a redirect_uri

    @Test
    fun `with a PIN, a rejection with a redirect reaches only processRequest, so no dialog shows before the redirect`() =
        // Both collectors observe the same transfer events. Entering the PIN stops the request
        // loader; if it kept running, it would show the rejection dialog before the redirect.
        coroutineRule.runTest {
            val sessionEvents = startRequest()
            sessionEvents.emit(pidRequest())
            coroutineRule.testScope.advanceUntilIdle()
            val processEvents = MutableSharedFlow<PresentationRequestProcessPartialState>()
            whenever(rwscaPinHandler.startPinSession(any())).thenReturn(StartPinSessionResult.Success)
            whenever(presentationRequestInteractor.processRequest()).thenReturn(processEvents)

            subject.typeIntoPinField("123456")
            subject.setEvent(Event.ConfirmPin)
            coroutineRule.testScope.advanceUntilIdle()
            val rejected = rejection(redirectUri = REJECTION_REDIRECT)
            sessionEvents.emit(PresentationRequestInteractorPartialState.Failure(rejected.error))
            coroutineRule.testScope.advanceUntilIdle()
            processEvents.emit(rejected)
            coroutineRule.testScope.advanceUntilIdle()

            assertNull(subject.viewState.value.errorDialog)
            val deepLink = subject.effect.awaitFirstOf<Effect.Navigation.DeepLink>()
            assertEquals(REJECTION_REDIRECT.toString(), deepLink.link.toString())
        }

    @Test
    fun `when the verifier rejects the response with a redirect, the URI is opened, then the Dashboard, without the dialog`() =
        coroutineRule.runTest {
            givenVerifierRejectsTheResponse(redirectUri = REJECTION_REDIRECT)

            subject.typeIntoPinField("123456")
            subject.setEvent(Event.ConfirmPin)

            val deepLink = subject.effect.awaitFirstOf<Effect.Navigation.DeepLink>()
            assertEquals(REJECTION_REDIRECT.toString(), deepLink.link.toString())
            val exit = subject.effect.awaitFirstOf<Effect.Navigation.SwitchScreen>()
            assertEquals(DashboardScreens.Dashboard.screenRoute, exit.screenRoute)
            assertEquals(ModuleRoute.PresentationModule.route, exit.popUpRoute)
            assertNull(subject.viewState.value.errorDialog)
        }

    @Test
    fun `when the verifier rejects the response with a redirect, the batch refresh finishes before the teardown`() =
        // The credentials were sent, so their batch is refreshed as after a success, and the
        // refresh signs with the PIN session that the teardown clears.
        coroutineRule.runTest {
            givenVerifierRejectsTheResponse(redirectUri = REJECTION_REDIRECT)

            subject.typeIntoPinField("123456")
            subject.setEvent(Event.ConfirmPin)

            inOrder(presentationRequestInteractor) {
                verify(presentationRequestInteractor).reissueLowBatchDocumentsIfNeeded()
                verify(presentationRequestInteractor).stopPresentation()
            }
        }

    @Test
    fun `after the hand-off to the loading screen, a rejection with a redirect is left to it`() =
        // A presentation that needs a PIN and a biometric unlock: the loading screen follows it.
        coroutineRule.runTest {
            whenever(rwscaPinHandler.startPinSession(any())).thenReturn(StartPinSessionResult.Success)
            whenever(presentationRequestInteractor.processRequest()).thenReturn(
                flowOf(
                    PresentationRequestProcessPartialState.UserAuthenticationRequired(emptyList()),
                    rejection(redirectUri = REJECTION_REDIRECT),
                )
            )

            subject.typeIntoPinField("123456")
            subject.setEvent(Event.ConfirmPin)
            coroutineRule.testScope.advanceUntilIdle()

            val handover = subject.effect.awaitFirstOf<Effect.Navigation.SwitchScreen>()
            assertEquals(PresentationScreens.PresentationLoading.screenRoute, handover.screenRoute)
            assertNull(subject.viewState.value.errorDialog)
            verify(presentationRequestInteractor, never()).reissueLowBatchDocumentsIfNeeded()
        }

    @Test
    fun `after the hand-off without a PIN, the request loader leaves a rejection with a redirect to the loading screen`() =
        // A presentation that needs only a biometric unlock never starts processRequest(): the
        // collector still running here is the one that loaded the request.
        coroutineRule.runTest {
            val sessionEvents = startRequest()
            sessionEvents.emit(eaaRequest())
            coroutineRule.testScope.advanceUntilIdle()
            subject.setEvent(Event.StickyButtonPressed)
            coroutineRule.testScope.advanceUntilIdle()

            sessionEvents.emit(PresentationRequestInteractorPartialState.Failure(rejection(redirectUri = REJECTION_REDIRECT).error))
            coroutineRule.testScope.advanceUntilIdle()

            assertNull(subject.viewState.value.errorDialog)
        }

    @Test
    fun `after the hand-off without a PIN, a rejection without a redirect still shows the dialog here`() =
        // The loading screen tears down and comes back here, so this screen shows it, as before.
        coroutineRule.runTest {
            val sessionEvents = startRequest()
            sessionEvents.emit(eaaRequest())
            coroutineRule.testScope.advanceUntilIdle()
            subject.setEvent(Event.StickyButtonPressed)
            coroutineRule.testScope.advanceUntilIdle()

            sessionEvents.emit(PresentationRequestInteractorPartialState.Failure(rejection().error))
            coroutineRule.testScope.advanceUntilIdle()

            val dialog = assertNotNull(subject.viewState.value.errorDialog)
            assertEquals(R.string.pid_presentation_service_rejection_title, dialog.titleRes)
        }

    // endregion

    private suspend fun givenVerifierRejectsTheResponse(redirectUri: URI? = null) =
        givenSendingTheResponseFails(
            PresentationError.RelyingPartySideSubType.RELYING_PARTY_REJECTED,
            redirectUri,
        )

    private suspend fun givenSendingTheResponseFails(
        subType: PresentationError.RelyingPartySideSubType,
        redirectUri: URI? = null,
    ) {
        whenever(rwscaPinHandler.startPinSession(any())).thenReturn(StartPinSessionResult.Success)
        whenever(presentationRequestInteractor.processRequest()).thenReturn(
            flowOf(rejection(subType, redirectUri))
        )
    }

    private fun eaaRequest() = PresentationRequestInteractorPartialState.Success(
        verifierName = "Verifier",
        verifierIsTrusted = true,
        requestDocuments = listOf(requestDocumentItemUi(DocumentType.EAA)),
    )

    private fun rejection(
        subType: PresentationError.RelyingPartySideSubType = PresentationError.RelyingPartySideSubType.RELYING_PARTY_REJECTED,
        redirectUri: URI? = null,
    ) = PresentationRequestProcessPartialState.Failure(
        PresentationError.RelyingPartySide(
            traceId = "rejected-trace-id",
            cause = null,
            displayMessage = "rejected",
            subType = subType,
            redirectUri = redirectUri,
        )
    )

    //region WD-5012: relying party timeout

    @Test
    fun `when the response endpoint stays unreachable, the timeout dialog goes back to the service provider`() =
        coroutineRule.runTest {
            givenRequest(
                PresentationRequestInteractorPartialState.Success(
                    verifierName = "Verifier",
                    verifierIsTrusted = true,
                    requestDocuments = listOf(requestDocumentItemUi(DocumentType.EAA)),
                    supportUri = "https://verifier.example.invalid/support",
                    serviceProviderUri = "https://verifier.example.invalid",
                )
            )
            subject.setEvent(Event.DoWork)
            coroutineRule.testScope.advanceUntilIdle()
            givenSendingTheResponseFails(PresentationError.RelyingPartySideSubType.RELYING_PARTY_TIMEOUT)

            subject.typeIntoPinField("123456")
            subject.setEvent(Event.ConfirmPin)
            coroutineRule.testScope.advanceUntilIdle()

            val dialog = assertNotNull(subject.viewState.value.errorDialog)
            assertEquals(R.string.pid_presentation_timeout_rp_title, dialog.titleRes)
            assertEquals(R.string.pid_presentation_timeout_rp_prim_button, dialog.primaryButtonTextRes)
            assertTrue(dialog.primaryButtonOpensExternalLink)
            assertEquals(R.string.pid_presentation_timeout_rp_sec_button, dialog.secondaryButtonTextRes)

            dialog.onPrimaryButtonClick()

            // The service provider's website, not its support contact.
            assertEquals("https://verifier.example.invalid", subject.viewState.value.pendingRedirectUrl)
            assertEquals(dialog, subject.viewState.value.errorDialog)

            dialog.onSecondaryButtonClick()
            coroutineRule.testScope.advanceUntilIdle()

            val exit = subject.effect.awaitFirstOf<Effect.Navigation.SwitchScreen>()
            assertEquals(DashboardScreens.Dashboard.screenRoute, exit.screenRoute)
        }

    @Test
    fun `when fetching the request times out, the timeout dialog can only cancel the verification`() =
        coroutineRule.runTest {
            // Before the request arrived there is no registration naming the service provider.
            givenRequestFetchEmitsFailure(
                PresentationError.RelyingPartySide(
                    traceId = "fetch-trace",
                    cause = null,
                    displayMessage = "timeout",
                    subType = PresentationError.RelyingPartySideSubType.RELYING_PARTY_TIMEOUT,
                )
            )
            subject.setEvent(Event.DoWork)
            coroutineRule.testScope.advanceUntilIdle()

            val dialog = assertNotNull(subject.viewState.value.errorDialog)
            assertEquals(R.string.pid_presentation_timeout_rp_title, dialog.titleRes)
            assertEquals(R.string.pid_presentation_timeout_rp_sec_button, dialog.primaryButtonTextRes)
            assertNull(dialog.secondaryButtonTextRes)

            dialog.onPrimaryButtonClick()
            coroutineRule.testScope.advanceUntilIdle()

            val exit = subject.effect.awaitFirstOf<Effect.Navigation.SwitchScreen>()
            assertEquals(DashboardScreens.Dashboard.screenRoute, exit.screenRoute)
        }

    //endregion

    //region WD-4273: retry gated by the taxonomy on the request screen

    @Test
    fun `when the request fetch fails on the relying-party side, the error dialog offers no retry`() =
        coroutineRule.runTest {
            // INVALID_REQUEST's taxonomy action is CONTACT_RELYING_PARTY: retrying
            // cannot change the outcome, so no retry affordance may be offered.
            val fetchError = PresentationError.RelyingPartySide(
                traceId = "fetch-trace",
                cause = null,
                displayMessage = "invalid request",
                subType = PresentationError.RelyingPartySideSubType.INVALID_REQUEST,
            )
            givenRequestFetchEmitsFailure(fetchError)

            subject.effect.runFlowTest {
                subject.setEvent(Event.DoWork)
                coroutineRule.testScope.advanceUntilIdle()

                // WD-4274: shown as the designed dialog, not inline.
                assertEquals(null, subject.viewState.value.error)
                val dialog = assertNotNull(subject.viewState.value.errorDialog)
                assertEquals(R.string.eaa_presentation_malformed_presentation_title, dialog.titleRes)
                assertEquals("fetch-trace", dialog.traceId)

                // No retry: the only action leaves the screen, there is nothing to return to.
                dialog.onPrimaryButtonClick()
                coroutineRule.testScope.advanceUntilIdle()
                assertEquals(null, subject.viewState.value.errorDialog)
                assertIs<Effect.Navigation.Pop>(awaitItem())
            }
        }

    @Test
    fun `when the request fetch fails intermittently, the error dialog wires retry to a re-fetch`() =
        coroutineRule.runTest {
            val fetchError = PresentationError.Intermittent(
                traceId = "fetch-trace",
                cause = null,
                displayMessage = "timeout",
                subType = PresentationError.IntermittentSubType.NETWORK,
            )
            givenRequestFetchEmitsFailure(fetchError)

            subject.setEvent(Event.DoWork)
            coroutineRule.testScope.advanceUntilIdle()

            val dialog = assertNotNull(subject.viewState.value.errorDialog)
            assertEquals(R.string.global_timeout_slow_internet_error_title, dialog.titleRes)
            val retry = dialog.onPrimaryButtonClick

            // AC2: the retry handler re-runs the fetch (Event.DoWork). When the
            // re-fetch succeeds, the error state is cleared and the flow continues
            // normally (the request screen renders the claims; navigation happens
            // later, on user consent).
            whenever(presentationRequestInteractor.getRequestDocuments()).thenReturn(
                flowOf(
                    PresentationRequestInteractorPartialState.Success(
                        verifierName = "Verifier",
                        verifierIsTrusted = true,
                        requestDocuments = listOf(
                            requestDocumentItemUi(documentType = DocumentType.EAA)
                        ),
                    )
                )
            )
            retry()
            coroutineRule.testScope.advanceUntilIdle()

            assertEquals(null, subject.viewState.value.errorDialog)
            assertEquals(true, subject.viewState.value.claimItems.isNotEmpty())
            assertEquals(false, subject.viewState.value.isLoading)
        }

    @Test
    fun `when the request fetch fails as relying party unreachable, the error dialog offers no retry`() =
        coroutineRule.runTest {
            // RETRY_LATER: the body asks the user to come back later; no immediate retry.
            givenRequestFetchEmitsFailure(
                PresentationError.RelyingPartySide(
                    traceId = "fetch-trace",
                    cause = null,
                    displayMessage = "503",
                    subType = PresentationError.RelyingPartySideSubType.RELYING_PARTY_UNREACHABLE,
                )
            )

            subject.setEvent(Event.DoWork)
            coroutineRule.testScope.advanceUntilIdle()

            val dialog = assertNotNull(subject.viewState.value.errorDialog)
            assertEquals(R.string.global_try_again_later_button, dialog.primaryButtonTextRes)
        }

    @Test
    fun `when submitting fails intermittently, retry re-sends the documents and continues to the Dashboard`() =
        coroutineRule.runTest {
            val processStates = MutableSharedFlow<PresentationRequestProcessPartialState>(replay = 1)
            processStates.emit(PresentationRequestProcessPartialState.RequestReadyToBeSent)
            whenever(rwscaPinHandler.startPinSession(any())).thenReturn(StartPinSessionResult.Success)
            whenever(presentationRequestInteractor.processRequest()).thenReturn(processStates)
            whenever(presentationRequestInteractor.sendRequestedDocuments()).thenReturn(
                PresentationDocumentSubmissionPartialState.Failure.Unknown(
                    error = PresentationError.Intermittent(
                        traceId = "submit-trace",
                        cause = null,
                        displayMessage = "timeout",
                        subType = PresentationError.IntermittentSubType.NETWORK,
                    )
                ),
                PresentationDocumentSubmissionPartialState.Success,
            )

            subject.typeIntoPinField("123456")
            subject.setEvent(Event.ConfirmPin)
            coroutineRule.testScope.advanceUntilIdle()

            val dialog = assertNotNull(subject.viewState.value.errorDialog)
            assertEquals(
                R.string.global_timeout_slow_internet_error_prim_button,
                dialog.primaryButtonTextRes,
            )

            // AC2: the retry re-sends the documents (it does not re-fetch the request);
            // the verifier's response then reaches the still-running processRequest()
            // collector, which navigates to the Dashboard.
            dialog.onPrimaryButtonClick()
            coroutineRule.testScope.advanceUntilIdle()

            verify(presentationRequestInteractor, times(2)).sendRequestedDocuments()
            verify(presentationRequestInteractor, never()).getRequestDocuments()
            verify(rwscaPinHandler, never()).clearPinSession()
            assertEquals(null, subject.viewState.value.errorDialog)

            processStates.emit(PresentationRequestProcessPartialState.Success)
            coroutineRule.testScope.advanceUntilIdle()

            val effect = subject.effect.awaitFirstOf<Effect.Navigation.SwitchScreen>()
            assertEquals(DashboardScreens.Dashboard.screenRoute, effect.screenRoute)
        }

    @Test
    fun `when dispatching to the verifier fails intermittently, the dialog offers no retry`() =
        coroutineRule.runTest {
            // The PIN session is cleared on this path and a re-collection would replay the
            // failure, so the retry action is downgraded to a "Retry later" dismiss.
            whenever(rwscaPinHandler.startPinSession(any())).thenReturn(StartPinSessionResult.Success)
            whenever(presentationRequestInteractor.processRequest()).thenReturn(
                flowOf(
                    PresentationRequestProcessPartialState.Failure(
                        error = PresentationError.Intermittent(
                            traceId = "dispatch-trace",
                            cause = null,
                            displayMessage = "timeout",
                            subType = PresentationError.IntermittentSubType.NETWORK,
                        )
                    )
                )
            )

            subject.typeIntoPinField("123456")
            subject.setEvent(Event.ConfirmPin)
            coroutineRule.testScope.advanceUntilIdle()

            val dialog = assertNotNull(subject.viewState.value.errorDialog)
            assertEquals(R.string.global_try_again_later_button, dialog.primaryButtonTextRes)
            assertEquals(null, dialog.secondaryButtonTextRes)

            dialog.onPrimaryButtonClick()
            coroutineRule.testScope.advanceUntilIdle()

            assertEquals(null, subject.viewState.value.errorDialog)
            verify(presentationRequestInteractor, never()).sendRequestedDocuments()
            verify(presentationRequestInteractor, never()).getRequestDocuments()
        }

    /**
     * Stubs the request-fetch path (`doWork()`): a real [UiSerializerImpl] round-trips
     * a default `RequestUriConfig` through the mocked [uiSerializer], and the
     * interactor's `getRequestDocuments()` flow emits the given failure.
     */
    private fun givenRequestFetchEmitsFailure(fetchError: PresentationError) {
        val requestUriConfig = RequestUriConfig(
            PresentationMode.OpenId4Vp(uri = "https://verifier.example.com/request", initiatorRoute = "")
        )
        val configRaw = UiSerializerImpl().toBase64(
            model = requestUriConfig,
            parser = RequestUriConfig.Parser,
        )
        whenever(uiSerializer.fromBase64(anyOrNull(), any<Class<RequestUriConfig>>(), any()))
            .thenAnswer { invocation ->
                UiSerializerImpl().fromBase64(
                    configRaw,
                    invocation.getArgument(1),
                    invocation.getArgument(2),
                )
            }
        whenever(presentationRequestInteractor.getRequestDocuments()).thenReturn(
            flowOf(PresentationRequestInteractorPartialState.Failure(error = fetchError))
        )
    }

    //endregion

    //region WD-4685: offline dialog before any request

    @Test
    fun `offline, the request is not fetched and the offline dialog is shown`() =
        coroutineRule.runTest {
            whenever(connectivityChecker.isOnline()).thenReturn(false)

            subject.setEvent(Event.DoWork)
            coroutineRule.testScope.advanceUntilIdle()

            assertOfflineDialog()
            verify(presentationRequestInteractor, never()).getRequestDocuments()
            verify(telemetry, never()).startSpan(any(), any())
        }

    @Test
    fun `retrying the offline request fetch once online fetches the request`() =
        coroutineRule.runTest {
            whenever(connectivityChecker.isOnline()).thenReturn(false)
            whenever(presentationRequestInteractor.getRequestDocuments()).thenReturn(
                flowOf(
                    PresentationRequestInteractorPartialState.Success(
                        verifierName = "Verifier",
                        verifierIsTrusted = true,
                        requestDocuments = listOf(requestDocumentItemUi(documentType = DocumentType.EAA)),
                    )
                )
            )
            subject.setEvent(Event.DoWork)
            coroutineRule.testScope.advanceUntilIdle()

            whenever(connectivityChecker.isOnline()).thenReturn(true)
            assertOfflineDialog().onPrimaryButtonClick()
            coroutineRule.testScope.advanceUntilIdle()

            assertNull(subject.viewState.value.errorDialog)
            assertTrue(subject.viewState.value.claimItems.isNotEmpty())
        }

    @Test
    fun `closing the offline dialog of the request fetch leaves the screen`() =
        coroutineRule.runTest {
            whenever(connectivityChecker.isOnline()).thenReturn(false)
            subject.setEvent(Event.DoWork)
            coroutineRule.testScope.advanceUntilIdle()

            assertOfflineDialog().onTertiaryButtonClick()
            coroutineRule.testScope.advanceUntilIdle()

            assertNull(subject.viewState.value.errorDialog)
            subject.effect.awaitFirstOf<Effect.Navigation.Pop>()
        }

    @Test
    fun `a BLE request is fetched offline`() =
        coroutineRule.runTest {
            whenever(connectivityChecker.isOnline()).thenReturn(false)
            givenRequest(noData())

            subject.setEvent(Event.DoWork)
            coroutineRule.testScope.advanceUntilIdle()

            verify(presentationRequestInteractor).getRequestDocuments()
        }

    @Test
    fun `offline, a confirmed PIN starts no PIN session and is not reported as wrong`() =
        coroutineRule.runTest {
            whenever(connectivityChecker.isOnline()).thenReturn(false)

            subject.typeIntoPinField("123456")
            subject.setEvent(Event.ConfirmPin)
            coroutineRule.testScope.advanceUntilIdle()

            assertOfflineDialog()
            verify(rwscaPinHandler, never()).startPinSession(any())
            assertNull(subject.viewState.value.pinState.supportingText)
            assertFalse(subject.viewState.value.pinState.buffer.isComplete)
            assertFalse(subject.viewState.value.isLoading)
        }

    @Test
    fun `retrying the offline PIN confirmation once online waits for a new PIN entry`() =
        coroutineRule.runTest {
            whenever(connectivityChecker.isOnline()).thenReturn(false)
            whenever(rwscaPinHandler.startPinSession(any())).thenReturn(StartPinSessionResult.Success)
            whenever(presentationRequestInteractor.processRequest()).thenReturn(MutableSharedFlow())
            subject.typeIntoPinField("123456")
            subject.setEvent(Event.ConfirmPin)
            coroutineRule.testScope.advanceUntilIdle()

            whenever(connectivityChecker.isOnline()).thenReturn(true)
            assertOfflineDialog().onPrimaryButtonClick()
            coroutineRule.testScope.advanceUntilIdle()

            assertNull(subject.viewState.value.errorDialog)
            verify(rwscaPinHandler, never()).startPinSession(any())

            subject.typeIntoPinField("123456")
            subject.setEvent(Event.ConfirmPin)
            coroutineRule.testScope.advanceUntilIdle()

            verify(rwscaPinHandler).startPinSession(any())
        }

    @Test
    fun `retrying the offline PIN confirmation while still offline shows the dialog again`() =
        coroutineRule.runTest {
            whenever(connectivityChecker.isOnline()).thenReturn(false)
            subject.typeIntoPinField("123456")
            subject.setEvent(Event.ConfirmPin)
            coroutineRule.testScope.advanceUntilIdle()

            assertOfflineDialog().onPrimaryButtonClick()
            coroutineRule.testScope.advanceUntilIdle()

            assertOfflineDialog()
            verify(rwscaPinHandler, never()).startPinSession(any())
        }

    @Test
    fun `offline, a request without PID does not hand off to loading`() =
        coroutineRule.runTest {
            whenever(connectivityChecker.isOnline()).thenReturn(false)
            subject.updateData(listOf(requestDocumentItemUi(documentType = DocumentType.EAA)))

            subject.setEvent(Event.CredentialDetailsView)
            subject.viewState.value.onContinueAction()
            coroutineRule.testScope.advanceUntilIdle()

            assertOfflineDialog()
            verify(presentationRequestInteractor, never()).sendRequestedDocuments()
        }

    @Test
    fun `open internet settings asks the screen to open the panel and keeps the offline dialog open`() =
        coroutineRule.runTest {
            whenever(connectivityChecker.isOnline()).thenReturn(false)
            subject.typeIntoPinField("123456")
            subject.setEvent(Event.ConfirmPin)
            coroutineRule.testScope.advanceUntilIdle()

            assertOfflineDialog().onSecondaryButtonClick()

            subject.effect.awaitFirstOf<Effect.OpenInternetSettings>()
            assertNotNull(subject.viewState.value.errorDialog)
        }

    @Test
    fun `offline, the sticky button does not hand off to loading`() =
        coroutineRule.runTest {
            whenever(connectivityChecker.isOnline()).thenReturn(false)
            subject.updateData(listOf(requestDocumentItemUi(documentType = DocumentType.EAA)))

            subject.setEvent(Event.StickyButtonPressed)
            coroutineRule.testScope.advanceUntilIdle()

            assertOfflineDialog()
            verify(presentationRequestInteractor, never()).sendRequestedDocuments()
        }

    @Test
    fun `retrying a failed send while offline shows the offline dialog without re-sending`() =
        coroutineRule.runTest {
            val failedSendDialog = givenFailedSend()

            whenever(connectivityChecker.isOnline()).thenReturn(false)
            failedSendDialog.onPrimaryButtonClick()
            coroutineRule.testScope.advanceUntilIdle()

            assertOfflineDialog()
            verify(presentationRequestInteractor, times(1)).sendRequestedDocuments()
        }

    @Test
    fun `closing the offline dialog of a failed send returns to the failure with its trace id`() =
        coroutineRule.runTest {
            val failedSendDialog = givenFailedSend()
            whenever(connectivityChecker.isOnline()).thenReturn(false)
            failedSendDialog.onPrimaryButtonClick()
            coroutineRule.testScope.advanceUntilIdle()

            assertOfflineDialog().onTertiaryButtonClick()
            coroutineRule.testScope.advanceUntilIdle()

            val restored = assertNotNull(subject.viewState.value.errorDialog)
            assertEquals(failedSendDialog.titleRes, restored.titleRes)
            assertEquals("submit-trace", restored.traceId)
            assertEquals(failedSendDialog.primaryButtonTextRes, restored.primaryButtonTextRes)
        }

    /** A send that failed intermittently; returns its error dialog, which offers Retry. */
    private suspend fun givenFailedSend(): GenericErrorDialogConfig {
        val processStates = MutableSharedFlow<PresentationRequestProcessPartialState>(replay = 1)
        processStates.emit(PresentationRequestProcessPartialState.RequestReadyToBeSent)
        whenever(rwscaPinHandler.startPinSession(any())).thenReturn(StartPinSessionResult.Success)
        whenever(presentationRequestInteractor.processRequest()).thenReturn(processStates)
        whenever(presentationRequestInteractor.sendRequestedDocuments()).thenReturn(
            PresentationDocumentSubmissionPartialState.Failure.Unknown(
                error = PresentationError.Intermittent(
                    traceId = "submit-trace",
                    cause = null,
                    displayMessage = "timeout",
                    subType = PresentationError.IntermittentSubType.NETWORK,
                )
            ),
        )
        subject.typeIntoPinField("123456")
        subject.setEvent(Event.ConfirmPin)
        coroutineRule.testScope.advanceUntilIdle()
        return assertNotNull(subject.viewState.value.errorDialog)
    }

    @Test
    fun `a PIN session that cannot reach rWSCA shows the offline dialog, not the wrong PIN error`() =
        coroutineRule.runTest {
            givenPinSessionFails(RwscaError.FromRwsca(RwscaErrorType.NO_INTERNET, serverResponse = null))

            subject.typeIntoPinField("123456")
            subject.setEvent(Event.ConfirmPin)
            coroutineRule.testScope.advanceUntilIdle()

            assertOfflineDialog()
            assertNull(subject.viewState.value.pinState.supportingText)
            assertFalse(subject.viewState.value.pinState.buffer.isComplete)
            assertFalse(subject.viewState.value.isLoading)
            verify(rwscaPinHandler).clearPinSession()
        }

    @Test
    fun `a PIN session that cannot reach MDVM shows the offline dialog`() =
        coroutineRule.runTest {
            givenPinSessionFails(
                RwscaError.FromMdvm(MdvmError(MdvmErrorType.NO_INTERNET, serverResponse = null))
            )

            subject.typeIntoPinField("123456")
            subject.setEvent(Event.ConfirmPin)
            coroutineRule.testScope.advanceUntilIdle()

            assertOfflineDialog()
        }

    @Test
    fun `retrying after a PIN session without connection waits for a new PIN entry`() =
        coroutineRule.runTest {
            givenPinSessionFails(RwscaError.FromRwsca(RwscaErrorType.NO_INTERNET, serverResponse = null))
            subject.typeIntoPinField("123456")
            subject.setEvent(Event.ConfirmPin)
            coroutineRule.testScope.advanceUntilIdle()

            whenever(connectivityChecker.isOnline()).thenReturn(false)
            assertOfflineDialog().onPrimaryButtonClick()
            coroutineRule.testScope.advanceUntilIdle()
            assertOfflineDialog()

            whenever(connectivityChecker.isOnline()).thenReturn(true)
            assertOfflineDialog().onPrimaryButtonClick()
            coroutineRule.testScope.advanceUntilIdle()

            assertNull(subject.viewState.value.errorDialog)
            verify(rwscaPinHandler, times(1)).startPinSession(any())
        }

    private suspend fun givenPinSessionFails(error: RwscaError) {
        whenever(rwscaPinHandler.startPinSession(any())).thenReturn(StartPinSessionResult.Failure(error))
    }

    private fun assertOfflineDialog(): GenericErrorDialogConfig {
        val dialog = assertNotNull(subject.viewState.value.errorDialog)
        assertEquals(R.string.global_no_internet_error_title, dialog.titleRes)
        assertEquals(R.string.global_no_internet_error_prim_button, dialog.primaryButtonTextRes)
        assertEquals(R.string.global_no_internet_error_sec_button_android, dialog.secondaryButtonTextRes)
        assertEquals(R.string.global_close_button, dialog.tertiaryButtonTextRes)
        assertNull(dialog.errorCode)
        return dialog
    }

    //endregion

    private fun requestDocumentItemUi(documentType: DocumentType): RequestDocumentItemUi {
        val domainPayload = DocumentPayloadDomain(
            docName = "Document",
            docId = "document-id",
            documentType = documentType,
            docNamespace = "namespace",
            requestedClaimsCount = 1,
            totalClaimsCount = 1,
            docClaimsDomain = listOf(
                RequestDocumentClaim(
                    requestedClaim = MdocRequestedClaim(
                        id = null,
                        docType = "",
                        namespaceName = "",
                        dataElementName = "claim",
                        intentToRetain = false,
                        values = JsonArray(emptyList()),
                    ),
                    elementIdentifier = "claim",
                    value = "value",
                    readableName = "Claim",
                    isRequired = true,
                    isAvailable = true,
                    path = listOf("claim"),
                    withoutDetailLabel = "Claim",
                    labelValue = "value",
                )
            ),
        )

        return RequestDocumentItemUi(
            domainPayload = domainPayload,
            collapsedUiItem = CollapsedUiItem(
                isExpanded = false,
                uiItem = listItemData("document-id"),
            ),
            expandedUiItems = listOf(
                ExpandedUiItem(
                    domainPayload = domainPayload,
                    uiItem = listItemData("claim-id"),
                )
            ),
            requestedClaimsCount = 1,
            totalClaimsCount = 1,
        )
    }

    private fun listItemData(itemId: String): ListItemData =
        ListItemData(
            itemId = itemId,
            mainContentData = ListItemMainContentData.Text("value"),
        )
}

private val REJECTION_REDIRECT = URI.create("https://verifier.example.com/expired")

/**
 * Types [code] into the screen's code buffer, standing in for the field the user would use. The
 * digits never travel as an event payload, so a test has to put them where the field would.
 */
private fun PresentationRequestViewModel.typeIntoPinField(code: String) {
    viewState.value.pinState.buffer.type(code)
}
