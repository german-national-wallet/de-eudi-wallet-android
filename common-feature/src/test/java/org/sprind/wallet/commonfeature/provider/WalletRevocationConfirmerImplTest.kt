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

package org.sprind.wallet.commonfeature.provider

import eu.europa.ec.businesslogic.controller.log.LogController
import eu.europa.ec.testlogic.extension.runTest
import eu.europa.ec.testlogic.rule.CoroutineTestRule
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.mockito.Mock
import org.mockito.MockitoAnnotations
import org.mockito.kotlin.any
import org.mockito.kotlin.inOrder
import org.mockito.kotlin.never
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.mockito.kotlin.verifyNoInteractions
import org.mockito.kotlin.whenever
import org.sprind.wallet.authenticationlogic.model.MdvmRegistration
import org.sprind.wallet.authenticationlogic.model.toMdvmError
import org.sprind.wallet.businesslogic.controller.revocation.WalletRevocationStore
import org.sprind.wallet.commonfeature.interactor.MdvmInteractor
import org.sprind.wallet.networklogic.common.model.ApiResult
import org.sprind.wallet.networklogic.mdvm.model.error.MdvmErrorResponse
import org.sprind.wallet.networklogic.mdvm.model.error.MdvmErrorType
import java.io.IOException

class WalletRevocationConfirmerImplTest {

    @get:Rule
    val coroutineRule = CoroutineTestRule()

    @Mock
    private lateinit var mdvmInteractor: MdvmInteractor

    @Mock
    private lateinit var walletRevocationStore: WalletRevocationStore

    @Mock
    private lateinit var logController: LogController

    private lateinit var closeable: AutoCloseable

    private val subject by lazy {
        WalletRevocationConfirmerImpl(
            mdvmInteractor = mdvmInteractor,
            walletRevocationStore = walletRevocationStore,
            logController = logController,
            ioDispatcher = coroutineRule.testDispatcher,
        )
    }

    private val transientError = MdvmErrorResponse(code = "test-mdvm-error").toMdvmError()

    private val revokedError =
        MdvmErrorResponse(code = MdvmErrorType.ACCOUNT_REVOKED.code).toMdvmError()

    private val mdvmRegistration = MdvmRegistration(
        mdvm_wi_id = "test-wi-id",
        mdvm_token = "test-mdvm-token",
        wi_mdvm_auth_keys_alias = "test-key-alias",
    )

    @Before
    fun before() {
        closeable = MockitoAnnotations.openMocks(this)
        whenever(walletRevocationStore.isRevoked()).thenReturn(false)
    }

    @After
    fun after() {
        closeable.close()
    }

    // region confirmRevocation

    @Test
    fun `confirmRevocation retries when first renewal succeeds`() = coroutineRule.runTest {
        whenever(mdvmInteractor.mdvmRegistration(forceRenewal = true))
            .thenReturn(ApiResult.Success(mdvmRegistration))
            .thenReturn(ApiResult.Success(mdvmRegistration))

        subject.confirmRevocation()

        verify(mdvmInteractor, times(2)).mdvmRegistration(forceRenewal = true)
        // Two conclusive responses: no recheck left behind.
        inOrder(walletRevocationStore) {
            verify(walletRevocationStore).markRecheckPending()
            verify(walletRevocationStore).clearRecheckPending()
        }
    }

    @Test
    fun `confirmRevocation does not retry when first renewal fails`() = coroutineRule.runTest {
        whenever(mdvmInteractor.mdvmRegistration(forceRenewal = true))
            .thenReturn(ApiResult.Failure(transientError))

        subject.confirmRevocation()

        verify(mdvmInteractor).mdvmRegistration(forceRenewal = true)
        // A transient server error says nothing about revocation: the recheck must survive it.
        verify(walletRevocationStore).markRecheckPending()
        verify(walletRevocationStore, never()).clearRecheckPending()
    }

    @Test
    fun `confirmRevocation clears the recheck when the failure is ACCOUNT_REVOKED`() =
        coroutineRule.runTest {
            whenever(mdvmInteractor.mdvmRegistration(forceRenewal = true))
                .thenReturn(ApiResult.Failure(revokedError))

            subject.confirmRevocation()

            verify(walletRevocationStore).clearRecheckPending()
        }

    @Test
    fun `confirmRevocation keeps the recheck when the retry is a transient failure`() =
        coroutineRule.runTest {
            whenever(mdvmInteractor.mdvmRegistration(forceRenewal = true))
                .thenReturn(ApiResult.Success(mdvmRegistration))
                .thenReturn(ApiResult.Failure(transientError))

            subject.confirmRevocation()

            verify(mdvmInteractor, times(2)).mdvmRegistration(forceRenewal = true)
            verify(walletRevocationStore, never()).clearRecheckPending()
        }

    @Test
    fun `confirmRevocation retries when first succeeds and second fails with ACCOUNT_REVOKED`() =
        coroutineRule.runTest {
            whenever(mdvmInteractor.mdvmRegistration(forceRenewal = true))
                .thenReturn(ApiResult.Success(mdvmRegistration))
                .thenReturn(ApiResult.Failure(revokedError))

            subject.confirmRevocation()

            verify(mdvmInteractor, times(2)).mdvmRegistration(forceRenewal = true)
            verify(walletRevocationStore).clearRecheckPending()
        }

    @Test
    fun `confirmRevocation leaves the recheck pending when the renewal throws`() =
        coroutineRule.runTest {
            whenever(mdvmInteractor.mdvmRegistration(forceRenewal = true))
                .thenAnswer { throw IOException("device offline") }

            runCatching { subject.confirmRevocation() }

            verify(walletRevocationStore).markRecheckPending()
            verify(walletRevocationStore, never()).clearRecheckPending()
        }

    @Test
    fun `confirmRevocation is a no-op when the wallet is already locked`() = coroutineRule.runTest {
        whenever(walletRevocationStore.isRevoked()).thenReturn(true)

        subject.confirmRevocation()

        verifyNoInteractions(mdvmInteractor)
        verify(walletRevocationStore, never()).markRecheckPending()
    }

    @Test
    fun `concurrent confirmRevocation callers run one after the other`() = coroutineRule.runTest {
        whenever(mdvmInteractor.mdvmRegistration(forceRenewal = true))
            .thenReturn(ApiResult.Success(mdvmRegistration))

        // The first caller suspends in the race-window delay; the second arrives meanwhile.
        val callers = listOf(
            launch { subject.confirmRevocation() },
            launch { subject.confirmRevocation() },
        )

        // The second caller waits: only the first caller's renewal has run so far.
        verify(mdvmInteractor, times(1)).mdvmRegistration(forceRenewal = true)
        callers.joinAll()

        // Two full confirmations, each a renewal plus its single retry.
        verify(mdvmInteractor, times(4)).mdvmRegistration(forceRenewal = true)
    }

    @Test
    fun `a waiting caller does nothing once the running confirmation has locked the wallet`() =
        coroutineRule.runTest {
            whenever(mdvmInteractor.mdvmRegistration(forceRenewal = true))
                .thenReturn(ApiResult.Failure(revokedError))
            // The decorator self-locks on ACCOUNT_REVOKED: the second caller sees a locked wallet.
            whenever(walletRevocationStore.isRevoked()).thenReturn(false, true)

            listOf(
                launch { subject.confirmRevocation() },
                launch { subject.confirmRevocation() },
            ).joinAll()

            verify(mdvmInteractor, times(1)).mdvmRegistration(forceRenewal = true)
        }

    @Test
    fun `a waiting caller runs its own confirmation when the running one is cancelled`() =
        coroutineRule.runTest {
            whenever(mdvmInteractor.mdvmRegistration(forceRenewal = true))
                .thenReturn(ApiResult.Success(mdvmRegistration))

            // The first caller suspends in the race-window delay; the second waits for it.
            val first = launch { subject.confirmRevocation() }
            val second = launch { subject.confirmRevocation() }
            // e.g. the first caller's screen closes during the delay.
            first.cancel()
            second.join()

            // The cancelled first renewal, then a full confirmation by the waiting caller.
            verify(mdvmInteractor, times(3)).mdvmRegistration(forceRenewal = true)
        }

    @Test
    fun `a later confirmRevocation runs a fresh confirmation`() = coroutineRule.runTest {
        whenever(mdvmInteractor.mdvmRegistration(forceRenewal = true))
            .thenReturn(ApiResult.Success(mdvmRegistration))

        subject.confirmRevocation()
        subject.confirmRevocation()

        verify(mdvmInteractor, times(4)).mdvmRegistration(forceRenewal = true)
    }

    // endregion

    // region runPendingRecheck

    @Test
    fun `runPendingRecheck is a no-op without a pending recheck`() = coroutineRule.runTest {
        whenever(walletRevocationStore.isRecheckPending()).thenReturn(false)

        subject.runPendingRecheck()

        verifyNoInteractions(mdvmInteractor)
    }

    @Test
    fun `runPendingRecheck is a no-op when the wallet is already locked`() = coroutineRule.runTest {
        whenever(walletRevocationStore.isRecheckPending()).thenReturn(true)
        whenever(walletRevocationStore.isRevoked()).thenReturn(true)

        subject.runPendingRecheck()

        verifyNoInteractions(mdvmInteractor)
    }

    @Test
    fun `runPendingRecheck clears the flag on a conclusive response`() = coroutineRule.runTest {
        whenever(walletRevocationStore.isRecheckPending()).thenReturn(true)
        whenever(mdvmInteractor.mdvmRegistration(forceRenewal = true))
            .thenReturn(ApiResult.Success(mdvmRegistration))

        subject.runPendingRecheck()

        verify(mdvmInteractor).mdvmRegistration(forceRenewal = true)
        verify(walletRevocationStore).clearRecheckPending()
    }

    @Test
    fun `runPendingRecheck keeps the flag on a transient failure`() = coroutineRule.runTest {
        whenever(walletRevocationStore.isRecheckPending()).thenReturn(true)
        whenever(mdvmInteractor.mdvmRegistration(forceRenewal = true))
            .thenReturn(ApiResult.Failure(transientError))

        subject.runPendingRecheck()

        verify(walletRevocationStore, never()).clearRecheckPending()
    }

    @Test
    fun `runPendingRecheck keeps the flag when the renewal throws`() = coroutineRule.runTest {
        whenever(walletRevocationStore.isRecheckPending()).thenReturn(true)
        whenever(mdvmInteractor.mdvmRegistration(forceRenewal = true))
            .thenAnswer { throw IOException("device offline") }

        subject.runPendingRecheck()

        verify(walletRevocationStore, never()).clearRecheckPending()
    }

    @Test
    fun `runPendingRecheck rethrows cancellation`() = coroutineRule.runTest {
        whenever(walletRevocationStore.isRecheckPending()).thenReturn(true)
        whenever(mdvmInteractor.mdvmRegistration(forceRenewal = true))
            .thenAnswer { throw CancellationException("scope cancelled") }

        val result = runCatching { subject.runPendingRecheck() }

        assertTrue(result.exceptionOrNull() is CancellationException)
        verify(logController, never()).e(any(), any<Throwable>())
        verify(walletRevocationStore, never()).clearRecheckPending()
    }

    @Test
    fun `runPendingRecheck waits for a running confirmation`() = coroutineRule.runTest {
        whenever(walletRevocationStore.isRecheckPending()).thenReturn(true)
        whenever(mdvmInteractor.mdvmRegistration(forceRenewal = true))
            .thenReturn(ApiResult.Success(mdvmRegistration))

        // The confirmation suspends in the race-window delay; the recheck arrives meanwhile.
        val confirmation = launch { subject.confirmRevocation() }
        val recheck = launch { subject.runPendingRecheck() }

        // Without the shared lock, the recheck would renew (and could clear the flag) here.
        verify(mdvmInteractor, times(1)).mdvmRegistration(forceRenewal = true)
        verify(walletRevocationStore, never()).clearRecheckPending()

        listOf(confirmation, recheck).joinAll()

        // Confirmation's renewal + retry, then the recheck's own renewal.
        verify(mdvmInteractor, times(3)).mdvmRegistration(forceRenewal = true)
    }

    // endregion
}
