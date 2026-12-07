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
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.sprind.wallet.authenticationlogic.model.MdvmRegistration
import org.sprind.wallet.authenticationlogic.model.MdvmResult
import org.sprind.wallet.authenticationlogic.provider.WalletRevocationConfirmer
import org.sprind.wallet.businesslogic.controller.revocation.WalletRevocationStore
import org.sprind.wallet.businesslogic.extensions.runSuspendCatching
import org.sprind.wallet.commonfeature.interactor.MdvmInteractor
import org.sprind.wallet.networklogic.common.model.ApiResult
import org.sprind.wallet.networklogic.mdvm.model.error.MdvmErrorType
import kotlin.time.Duration.Companion.milliseconds

/**
 * The self-lock itself is performed by the `RevocationHandlingMdvmInteractor` decorator wrapping
 * [MdvmInteractor]; this class only triggers the forced renewals and tracks whether a conclusive
 * answer is still missing.
 */
class WalletRevocationConfirmerImpl(
    private val mdvmInteractor: MdvmInteractor,
    private val walletRevocationStore: WalletRevocationStore,
    private val logController: LogController,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : WalletRevocationConfirmer {

    // Runs confirmations and the pending recheck one at a time, so neither can clear the recheck
    // flag while another is still waiting for a conclusive answer. A caller that waited runs its
    // own confirmation; once the wallet is locked, that is a no-op.
    private val confirmationLock = Mutex()

    override suspend fun confirmRevocation() {
        confirmationLock.withLock { withContext(ioDispatcher) { confirm() } }
    }

    private suspend fun confirm() {
        if (walletRevocationStore.isRevoked()) {
            logController.d(TAG) { "Revocation signal received but the wallet is already locked" }
            return
        }
        logController.d(TAG) { "Revocation signal received — performing authenticated MDVM renewal" }
        // Pending until a conclusive MDVM answer about revocation. A thrown transient error
        // (offline device), a transient server error (5xx — the MDVM answered but could not
        // evaluate revocation), or a process death mid-retry all leave the flag set, and the
        // next app resume performs the missing decisive renewal.
        walletRevocationStore.markRecheckPending()
        // The RevocationHandlingMdvmInteractor decorator self-locks on ACCOUNT_REVOKED.
        when (val firstResult = mdvmInteractor.mdvmRegistration(forceRenewal = true)) {
            is ApiResult.Success -> {
                // Race window: revocation may not yet have propagated to the MDVM. Retry once.
                logController.d(TAG) { "Renewal still succeeds; retrying after race-window delay" }
                delay(REVOCATION_RACE_RETRY_MS.milliseconds)
                val retryResult = mdvmInteractor.mdvmRegistration(forceRenewal = true)
                // The decorator self-locks if this retry returned ACCOUNT_REVOKED.
                if (retryResult.isRevocationConclusive()) {
                    walletRevocationStore.clearRecheckPending()
                } else {
                    logController.d(TAG) { "Retry renewal inconclusive; recheck stays pending" }
                }
            }
            is ApiResult.Failure -> {
                logController.d(TAG) { "Renewal error (${firstResult.error.code}); not retrying" }
                if (firstResult.isRevocationConclusive()) {
                    // ACCOUNT_REVOKED: the decorator already self-locked; nothing left to check.
                    walletRevocationStore.clearRecheckPending()
                } else {
                    logController.d(TAG) { "Transient MDVM error; recheck stays pending" }
                }
            }
        }
    }

    override suspend fun runPendingRecheck() {
        confirmationLock.withLock { withContext(ioDispatcher) { recheck() } }
    }

    private suspend fun recheck() {
        if (!walletRevocationStore.isRecheckPending() || walletRevocationStore.isRevoked()) return
        logController.d(TAG) { "Running pending revocation recheck" }
        val result = runSuspendCatching { mdvmInteractor.mdvmRegistration(forceRenewal = true) }
            .getOrElse {
                logController.e(TAG, it)
                return
            }
        if (result.isRevocationConclusive()) {
            walletRevocationStore.clearRecheckPending()
        } else {
            logController.d(TAG) { "Recheck inconclusive (${(result as ApiResult.Failure).error.code}); staying pending" }
        }
    }

    /**
     * Whether this MDVM outcome answers the revocation question: a successful renewal proves
     * the account is not revoked, and ACCOUNT_REVOKED proves it is. Any other failure means
     * the MDVM could not evaluate revocation, so the pending recheck must survive it.
     */
    private fun MdvmResult<MdvmRegistration>.isRevocationConclusive(): Boolean =
        this is ApiResult.Success ||
            (this is ApiResult.Failure && error.type == MdvmErrorType.ACCOUNT_REVOKED)

    companion object {
        private const val TAG = "RevocationConfirmer"

        /**
         * Delay before retrying the MDVM renewal after a first success, to cover the race
         * window where revocation has not yet propagated to the MDVM.
         */
        const val REVOCATION_RACE_RETRY_MS = 5_000L
    }
}
