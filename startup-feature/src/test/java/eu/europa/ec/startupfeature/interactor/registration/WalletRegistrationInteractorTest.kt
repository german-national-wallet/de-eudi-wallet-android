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

package eu.europa.ec.startupfeature.interactor.registration

import app.cash.turbine.test
import eu.europa.ec.authenticationlogic.controller.appattestation.AppAttestationController
import eu.europa.ec.authenticationlogic.controller.appattestation.WalletRegistrationPartialState
import eu.europa.ec.authenticationlogic.controller.storage.WalletRegistrationStorageController
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.mockito.Mock
import org.mockito.MockitoAnnotations
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import org.mockito.kotlin.verifyNoInteractions
import org.sprind.wallet.analyticslogic.controller.Telemetry
import org.sprind.wallet.authenticationlogic.controller.storage.MdvmRegistrationStorageController
import org.sprind.wallet.businesslogic.controller.crypto.CryptoError
import org.sprind.wallet.businesslogic.controller.revocation.WalletRevocationStore
import org.sprind.wallet.commonfeature.interactor.MdvmInteractor
import org.sprind.wallet.networklogic.common.NetworkFailure
import org.sprind.wallet.networklogic.common.model.ApiResult
import org.sprind.wallet.networklogic.mdvm.model.error.MdvmErrorResponse
import org.sprind.wallet.networklogic.mdvm.model.error.MdvmErrorType
import org.sprind.wallet.authenticationlogic.model.MdvmError
import org.sprind.wallet.authenticationlogic.model.MdvmRegistration
import org.sprind.wallet.authenticationlogic.model.toMdvmError
import java.net.SocketTimeoutException
import kotlin.time.Instant

private const val TRACE_ID = "4bf92f3577b34da6a3ce929d0e0e4736"
private const val CLIENT_TRACE_ID = "0af7651916cd43dd8448eb211c80319c"

class WalletRegistrationInteractorTest {

    @Mock
    private lateinit var appAttestationController: AppAttestationController

    @Mock
    private lateinit var walletRegistrationStorageController: WalletRegistrationStorageController

    @Mock
    private lateinit var mdvmInteractor: MdvmInteractor

    @Mock
    private lateinit var mdvmRegistrationStorageController: MdvmRegistrationStorageController

    @Mock
    private lateinit var walletRevocationStore: WalletRevocationStore

    @Mock
    private lateinit var telemetry: Telemetry

    private lateinit var closeable: AutoCloseable

    /** Only presence matters here: the interactor does not read any field on success. */
    private val mdvmRegistration = MdvmRegistration(
        mdvm_wi_id = "test_wi_id",
        mdvm_token = "test_token",
        wi_mdvm_auth_keys_alias = "test_alias",
    )

    private val subject: WalletRegistrationInteractorImpl by lazy {
        WalletRegistrationInteractorImpl(
            appAttestationController = appAttestationController,
            walletRegistrationStorageController = walletRegistrationStorageController,
            mdvmInteractor = mdvmInteractor,
            mdvmRegistrationStorageController = mdvmRegistrationStorageController,
            walletRevocationStore = walletRevocationStore,
            telemetry = telemetry,
        )
    }

    @Before
    fun before() = runTest {
        closeable = MockitoAnnotations.openMocks(this@WalletRegistrationInteractorTest)
        whenever(walletRegistrationStorageController.getWalletRegistration()).thenReturn(Result.success(null))
        whenever(walletRevocationStore.isRevoked()).thenReturn(false)
        whenever(telemetry.currentTraceId()).thenReturn(CLIENT_TRACE_ID)
    }

    @After
    fun after() {
        closeable.close()
    }

    @Test
    fun `an unreadable stored registration fails instead of registering again`() = runTest {
        whenever(walletRegistrationStorageController.getWalletRegistration())
            .thenReturn(Result.failure(CryptoError.KeyNotFound()))

        subject.registerWallet().test {
            assertEquals(
                WalletInitialRegistrationPartialState.Failure(
                    errorCode = WalletInitialRegistrationPartialState.ErrorCode.UNKNOWN,
                    traceId = CLIENT_TRACE_ID,
                ),
                awaitItem()
            )
            awaitComplete()
        }
        verifyNoInteractions(mdvmInteractor)
        verifyNoInteractions(appAttestationController)
    }

    @Test
    fun `a revoked wallet emits Revoked and never reaches the backend`() = runTest {
        whenever(walletRevocationStore.isRevoked()).thenReturn(true)

        subject.registerWallet().test {
            assertEquals(WalletInitialRegistrationPartialState.Revoked, awaitItem())
            awaitComplete()
        }
        verifyNoInteractions(mdvmInteractor)
        verifyNoInteractions(appAttestationController)
    }

    @Test
    fun `keeps the MDVM error code so it can be shown to the user`() = runTest {
        val mdvmError = MdvmErrorResponse(code = "ANDROID_INTEGRITY_FAILURE", traceId = TRACE_ID)
        whenever(mdvmInteractor.mdvmRegistration())
            .thenReturn(ApiResult.Failure(mdvmError.toMdvmError()))

        subject.registerWallet().test {
            val failure = awaitItem() as WalletInitialRegistrationPartialState.Failure

            assertEquals("ANDROID_INTEGRITY_FAILURE", failure.backendErrorCode)
            assertEquals(TRACE_ID, failure.traceId)
            awaitComplete()
        }
    }

    @Test
    fun `maps an unreachable MDVM backend to NO_INTERNET`() = runTest {
        val unreachable = MdvmError(
            MdvmErrorType.NO_INTERNET,
            serverResponse = null,
            clientTraceId = TRACE_ID,
        )
        whenever(mdvmInteractor.mdvmRegistration()).thenReturn(ApiResult.Failure(unreachable))

        subject.registerWallet().test {
            val failure = awaitItem() as WalletInitialRegistrationPartialState.Failure

            assertEquals(
                WalletInitialRegistrationPartialState.ErrorCode.NO_INTERNET,
                failure.errorCode
            )
            assertEquals(MdvmErrorType.NO_INTERNET.code, failure.backendErrorCode)
            assertEquals(TRACE_ID, failure.traceId)
            awaitComplete()
        }
        verifyNoInteractions(appAttestationController)
    }

    @Test
    fun `passes on the type of a failed MDVM registration`() = runTest {
        val mdvmError = MdvmErrorResponse(code = MdvmErrorType.DB_UNAVAILABLE.code, traceId = TRACE_ID)
        whenever(mdvmInteractor.mdvmRegistration())
            .thenReturn(ApiResult.Failure(mdvmError.toMdvmError()))

        subject.registerWallet().test {
            val failure = awaitItem() as WalletInitialRegistrationPartialState.Failure

            assertEquals(MdvmErrorType.DB_UNAVAILABLE, failure.mdvmErrorType)
            awaitComplete()
        }
    }

    @Test
    fun `passes on the MDVM error type of a failed renewal during wallet registration`() = runTest {
        whenever(mdvmInteractor.mdvmRegistration()).thenReturn(ApiResult.Success(mdvmRegistration))
        whenever(appAttestationController.registerWallet()).thenReturn(
            flowOf(
                WalletRegistrationPartialState.Failure(
                    errorCode = MdvmErrorType.CHALLENGE_EXPIRED.code,
                    traceId = TRACE_ID,
                    mdvmErrorType = MdvmErrorType.CHALLENGE_EXPIRED,
                )
            )
        )

        subject.registerWallet().test {
            val failure = awaitItem() as WalletInitialRegistrationPartialState.Failure

            assertEquals(MdvmErrorType.CHALLENGE_EXPIRED, failure.mdvmErrorType)
            awaitComplete()
        }
    }

    @Test
    fun `keeps a wallet backend error code this app does not recognise`() = runTest {
        whenever(mdvmInteractor.mdvmRegistration()).thenReturn(ApiResult.Success(mdvmRegistration))
        whenever(appAttestationController.registerWallet()).thenReturn(
            flowOf(
                WalletRegistrationPartialState.Failure(
                    errorCode = "WB_SOME_CODE_ADDED_AFTER_RELEASE",
                    traceId = TRACE_ID,
                )
            )
        )

        subject.registerWallet().test {
            val failure = awaitItem() as WalletInitialRegistrationPartialState.Failure

            // The recognised code falls back to UNKNOWN, which drives the message shown...
            assertEquals(
                WalletInitialRegistrationPartialState.ErrorCode.UNKNOWN,
                failure.errorCode
            )
            // ...but the code the backend actually sent is what the user gets to quote.
            assertEquals("WB_SOME_CODE_ADDED_AFTER_RELEASE", failure.backendErrorCode)
            awaitComplete()
        }
    }

    @Test
    fun `maps a recognised wallet backend error code`() = runTest {
        whenever(mdvmInteractor.mdvmRegistration()).thenReturn(ApiResult.Success(mdvmRegistration))
        whenever(appAttestationController.registerWallet()).thenReturn(
            flowOf(
                WalletRegistrationPartialState.Failure(
                    errorCode = "WB_BAD_REQUEST",
                    traceId = TRACE_ID,
                )
            )
        )

        subject.registerWallet().test {
            val failure = awaitItem() as WalletInitialRegistrationPartialState.Failure

            assertEquals(
                WalletInitialRegistrationPartialState.ErrorCode.WB_BAD_REQUEST,
                failure.errorCode
            )
            assertEquals("WB_BAD_REQUEST", failure.backendErrorCode)
            awaitComplete()
        }
    }

    @Test
    fun `keeps a timed-out MDVM registration so that its own dialog is shown`() = runTest {
        val timedOut = SocketTimeoutException("timeout").toMdvmError()
        whenever(mdvmInteractor.mdvmRegistration()).thenReturn(ApiResult.Failure(timedOut))

        subject.registerWallet().test {
            val failure = awaitItem() as WalletInitialRegistrationPartialState.Failure

            assertEquals(NetworkFailure.Timeout, failure.networkFailure)
            awaitComplete()
        }
        verifyNoInteractions(appAttestationController)
    }

    @Test
    fun `keeps a rate-limited wallet backend request so that its own dialog is shown`() = runTest {
        val rateLimited = NetworkFailure.RateLimited(Instant.parse("2026-10-24T10:05:00Z"))
        whenever(mdvmInteractor.mdvmRegistration()).thenReturn(ApiResult.Success(mdvmRegistration))
        whenever(appAttestationController.registerWallet()).thenReturn(
            flowOf(
                WalletRegistrationPartialState.Failure(
                    errorCode = "RATE_LIMITED",
                    traceId = TRACE_ID,
                    networkFailure = rateLimited,
                )
            )
        )

        subject.registerWallet().test {
            val failure = awaitItem() as WalletInitialRegistrationPartialState.Failure

            assertEquals(rateLimited, failure.networkFailure)
            assertEquals("RATE_LIMITED", failure.backendErrorCode)
            awaitComplete()
        }
    }

    @Test
    fun `drops the MDVM registration and registers again when the wallet backend key is already registered`() = runTest {
        whenever(mdvmInteractor.mdvmRegistration()).thenReturn(ApiResult.Success(mdvmRegistration))
        whenever(appAttestationController.registerWallet()).thenReturn(
            flowOf(keyAlreadyRegistered),
            flowOf(WalletRegistrationPartialState.Success),
        )

        subject.registerWallet().test {
            assertEquals(WalletInitialRegistrationPartialState.Success, awaitItem())
            awaitComplete()
        }
        verify(mdvmRegistrationStorageController).clearMdvmRegistration()
        verify(appAttestationController, times(2)).registerWallet()
    }

    @Test
    fun `fails instead of retrying again when the wallet backend key is still already registered`() = runTest {
        whenever(mdvmInteractor.mdvmRegistration()).thenReturn(ApiResult.Success(mdvmRegistration))
        whenever(appAttestationController.registerWallet()).thenReturn(flowOf(keyAlreadyRegistered))

        subject.registerWallet().test {
            val failure = awaitItem() as WalletInitialRegistrationPartialState.Failure

            assertEquals("KEY_ALREADY_REGISTERED", failure.backendErrorCode)
            awaitComplete()
        }
        verify(mdvmRegistrationStorageController).clearMdvmRegistration()
        verify(appAttestationController, times(2)).registerWallet()
    }

    @Test
    fun `drops the MDVM registration and registers again when the MDVM account is not found`() = runTest {
        whenever(mdvmInteractor.mdvmRegistration()).thenReturn(
            ApiResult.Failure(accountNotFound),
            ApiResult.Success(mdvmRegistration),
        )
        whenever(appAttestationController.registerWallet())
            .thenReturn(flowOf(WalletRegistrationPartialState.Success))

        subject.registerWallet().test {
            assertEquals(WalletInitialRegistrationPartialState.Success, awaitItem())
            awaitComplete()
        }
        verify(mdvmRegistrationStorageController).clearMdvmRegistration()
        verify(mdvmInteractor, times(2)).mdvmRegistration()
    }

    @Test
    fun `fails instead of retrying again when the MDVM account is still not found`() = runTest {
        whenever(mdvmInteractor.mdvmRegistration()).thenReturn(ApiResult.Failure(accountNotFound))

        subject.registerWallet().test {
            val failure = awaitItem() as WalletInitialRegistrationPartialState.Failure

            assertEquals("ACCOUNT_NOT_FOUND", failure.backendErrorCode)
            awaitComplete()
        }
        verify(mdvmRegistrationStorageController).clearMdvmRegistration()
        verify(mdvmInteractor, times(2)).mdvmRegistration()
        verifyNoInteractions(appAttestationController)
    }

    private val accountNotFound =
        MdvmErrorResponse(code = "ACCOUNT_NOT_FOUND", traceId = TRACE_ID).toMdvmError()

    private val keyAlreadyRegistered = WalletRegistrationPartialState.Failure(
        errorCode = "KEY_ALREADY_REGISTERED",
        traceId = TRACE_ID,
    )
}
