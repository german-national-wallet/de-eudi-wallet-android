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

package org.sprind.wallet.presentationfeature.pidrefresh

import eu.europa.ec.authenticationlogic.controller.storage.WalletPinUnBlockTimeStorageController
import eu.europa.ec.commonfeature.interactor.RwscaPinHandler
import eu.europa.ec.commonfeature.interactor.StartPinSessionResult
import eu.europa.ec.resourceslogic.R
import eu.europa.ec.resourceslogic.provider.ResourceProvider
import eu.europa.ec.testlogic.base.TestApplication
import eu.europa.ec.testlogic.extension.runFlowTest
import eu.europa.ec.testlogic.extension.runTest
import eu.europa.ec.testlogic.rule.CoroutineTestRule
import kotlinx.coroutines.test.advanceUntilIdle
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.inOrder
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.sprind.wallet.authenticationlogic.model.RwscaError
import org.sprind.wallet.networklogic.connectivity.ConnectivityChecker
import org.sprind.wallet.networklogic.rwsca.model.error.RwscaErrorResponse
import org.sprind.wallet.networklogic.rwsca.model.error.RwscaErrorType
import org.sprind.wallet.presentationfeature.error.BlockingErrorReason
import org.sprind.wallet.presentationfeature.error.presentationErrorRoute
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = TestApplication::class)
class PidRefreshViewModelTest {

    @get:Rule
    val coroutineRule = CoroutineTestRule()

    private val pidRefreshInteractor: PidRefreshInteractor = mock()
    private val rwscaPinHandler: RwscaPinHandler = mock()
    private val connectivityChecker: ConnectivityChecker = mock { on { isOnline() } doReturn true }
    private val resourceProvider: ResourceProvider = mock { on { getString(any()) } doReturn "wrong" }
    private val pinBlockStorage: WalletPinUnBlockTimeStorageController = mock {
        on { retrievePinTime() } doReturn ""
    }

    private val subject by lazy {
        PidRefreshViewModel(
            pidRefreshInteractor, rwscaPinHandler, connectivityChecker, resourceProvider, pinBlockStorage,
        )
    }

    @Test
    fun `a refreshed PID opens the overview afresh and closes the PIN session`() =
        coroutineRule.runTest {
            whenever(rwscaPinHandler.startPinSession(any())).thenReturn(StartPinSessionResult.Success)
            whenever(pidRefreshInteractor.refreshPid()).thenReturn(PidRefreshOutcome.REFRESHED)

            subject.effect.runFlowTest {
                enterPinAndConfirm()

                assertIs<Effect.HideKeyboard>(awaitItem())
                assertIs<Effect.Navigation.ToDashboardRefreshed>(awaitItem())
            }
            inOrder(rwscaPinHandler, pidRefreshInteractor) {
                verify(rwscaPinHandler).startPinSession(any())
                verify(pidRefreshInteractor).refreshPid()
                verify(rwscaPinHandler).clearPinSession()
            }
        }

    @Test
    fun `a rejected refresh falls back to adding the Digital ID with the eID card`() =
        coroutineRule.runTest {
            whenever(rwscaPinHandler.startPinSession(any())).thenReturn(StartPinSessionResult.Success)
            whenever(pidRefreshInteractor.refreshPid()).thenReturn(PidRefreshOutcome.REJECTED)

            subject.effect.runFlowTest {
                enterPinAndConfirm()

                assertIs<Effect.HideKeyboard>(awaitItem())
                val effect = assertIs<Effect.Navigation.Replace>(awaitItem())
                assertEquals(presentationErrorRoute(BlockingErrorReason.MISSING_PID, null), effect.route)
            }
            verify(rwscaPinHandler).clearPinSession()
        }

    @Test
    fun `a wrong PIN is reported and nothing is re-issued`() =
        coroutineRule.runTest {
            whenever(rwscaPinHandler.startPinSession(any())).thenReturn(
                StartPinSessionResult.Failure(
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
            )

            enterPinAndConfirm()

            assertEquals("wrong", subject.viewState.value.pinState.supportingText)
            assertFalse(subject.viewState.value.isLoading)
            verify(pidRefreshInteractor, never()).refreshPid()
        }

    @Test
    fun `a wrong PIN with one try left shows the last-try warning`() =
        coroutineRule.runTest {
            whenever(resourceProvider.getString(R.string.pid_presentation_wallet_pin_entry_error_wrong_pin_2nd))
                .thenReturn("last try")
            whenever(rwscaPinHandler.startPinSession(any())).thenReturn(
                StartPinSessionResult.Failure(
                    RwscaError.FromRwsca(
                        RwscaErrorType.PIN_VERIFICATION_FAILED,
                        serverResponse = RwscaErrorResponse(
                            code = "PIN_VERIFICATION_FAILED",
                            description = "wrong PIN",
                            timestamp = "2026-01-01T00:00:00Z",
                            traceId = "trace",
                            tryCounter = 1,
                            tryAllowedAfter = null,
                        ),
                    )
                )
            )

            enterPinAndConfirm()

            assertEquals("last try", subject.viewState.value.pinState.supportingText)
        }

    @Test
    fun `offline, the PIN is not submitted`() =
        coroutineRule.runTest {
            whenever(connectivityChecker.isOnline()).thenReturn(false)

            enterPinAndConfirm()

            assertNotNull(subject.viewState.value.errorDialog)
            verify(rwscaPinHandler, never()).startPinSession(any())
        }

    @Test
    fun `a refresh that may succeed on another try stays on the screen with an error`() =
        coroutineRule.runTest {
            whenever(rwscaPinHandler.startPinSession(any())).thenReturn(StartPinSessionResult.Success)
            whenever(pidRefreshInteractor.refreshPid()).thenReturn(PidRefreshOutcome.FAILED)

            enterPinAndConfirm()

            assertEquals(R.string.global_error_title, subject.viewState.value.errorDialog?.titleRes)
            assertFalse(subject.viewState.value.isLoading)
            verify(rwscaPinHandler).clearPinSession()
        }

    @Test
    fun `a temporarily blocked PIN is explained and not submitted`() =
        coroutineRule.runTest {
            whenever(pinBlockStorage.retrievePinTime()).thenReturn("2100-01-01T00:00:00Z")

            enterPinAndConfirm()

            assertEquals(
                R.string.pid_presentation_retry_counter_counter_title,
                subject.viewState.value.errorDialog?.titleRes,
            )
            verify(rwscaPinHandler, never()).startPinSession(any())
        }

    @Test
    fun `a PIN the backend blocks is explained`() =
        coroutineRule.runTest {
            whenever(rwscaPinHandler.startPinSession(any())).thenReturn(
                StartPinSessionResult.Failure(
                    RwscaError.FromRwsca(
                        RwscaErrorType.PIN_RETRY_BLOCKED,
                        serverResponse = RwscaErrorResponse(
                            code = "PIN_RETRY_BLOCKED",
                            description = "blocked",
                            timestamp = "2026-01-01T00:00:00Z",
                            traceId = "trace",
                            tryCounter = 0,
                            tryAllowedAfter = "2100-01-01T00:00:00Z",
                        ),
                    )
                )
            )

            enterPinAndConfirm()

            assertEquals(
                R.string.pid_presentation_retry_counter_counter_title,
                subject.viewState.value.errorDialog?.titleRes,
            )
            verify(pidRefreshInteractor, never()).refreshPid()
        }

    @Test
    fun `a PIN the backend blocks without a time names none`() =
        coroutineRule.runTest {
            whenever(rwscaPinHandler.startPinSession(any())).thenReturn(
                StartPinSessionResult.Failure(
                    RwscaError.FromRwsca(
                        RwscaErrorType.PIN_RETRY_BLOCKED,
                        serverResponse = RwscaErrorResponse(
                            code = "PIN_RETRY_BLOCKED",
                            description = "blocked",
                            timestamp = "2026-01-01T00:00:00Z",
                            traceId = "trace",
                            tryCounter = 0,
                            tryAllowedAfter = null,
                        ),
                    )
                )
            )

            enterPinAndConfirm()

            assertEquals(
                R.string.pid_refresh_pin_blocked_later_paragraph,
                subject.viewState.value.errorDialog?.bodyTextRes,
            )
            verify(pidRefreshInteractor, never()).refreshPid()
        }

    private fun enterPinAndConfirm() {
        subject.viewState.value.pinState.buffer.type("123456")
        subject.setEvent(Event.PinChanged)
        subject.setEvent(Event.Confirm)
        coroutineRule.testScope.advanceUntilIdle()
    }
}
