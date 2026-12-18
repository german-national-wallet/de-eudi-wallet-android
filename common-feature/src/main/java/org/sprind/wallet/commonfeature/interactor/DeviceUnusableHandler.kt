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

package org.sprind.wallet.commonfeature.interactor

import eu.europa.ec.businesslogic.controller.log.LogController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.sprind.wallet.businesslogic.controller.deviceunusable.DeviceUnusableBlock
import org.sprind.wallet.businesslogic.controller.deviceunusable.DeviceUnusableStore
import org.sprind.wallet.businesslogic.controller.deviceunusable.WalletDataWiper
import org.sprind.wallet.businesslogic.extensions.runSuspendCatching

/**
 * Blocks the wallet for good and deletes all its data when the MDVM says the phone can never be
 * used (`MdvmErrorCategory.DEVICE_UNUSABLE`).
 *
 * The wipe runs once per block: the block is persisted with a wipe-pending flag first, the flag is
 * cleared when the wipe succeeds, and [resumePendingWipe] (on every app resume) retries a wipe
 * that failed or was cut short by the process dying, as does a second error while the wipe is
 * still pending. Once the wipe has completed, nothing wipes again.
 *
 * The block is persisted before the wipe starts, which also makes the wipe safe to re-enter: an
 * MDVM call made from inside the reset short-circuits on the block (see
 * [DeviceUnusableHandlingMdvmInteractor]) instead of re-entering this handler's non-reentrant
 * mutex, which would deadlock inside `NonCancellable`.
 */
interface DeviceUnusableHandler {

    /** Persists [block], then wipes all wallet data. Runs to the end even if the caller is cancelled. */
    suspend fun block(block: DeviceUnusableBlock)

    /** Reloads the persisted block and retries its wipe if it has not completed. */
    suspend fun resumePendingWipe()
}

internal class DeviceUnusableHandlerImpl(
    private val store: DeviceUnusableStore,
    private val wiper: () -> WalletDataWiper,
    private val logController: LogController,
) : DeviceUnusableHandler {

    private val mutex = Mutex()

    override suspend fun block(block: DeviceUnusableBlock) = withContext(Dispatchers.IO + NonCancellable) {
        mutex.withLock {
            val existing = runCatching { store.load() }.getOrNull() ?: store.blockFlow.value
            if (existing != null) {
                // A wipe cut short (process death, failure) finishes here rather than waiting
                // for the next resume; a completed one is never repeated.
                if (isWipePending()) {
                    logController.i(TAG) { "device already blocked; finishing its pending wipe" }
                    wipe()
                } else {
                    logController.d(TAG) { "Device already blocked as ${existing.reason}; not wiping again" }
                }
                return@withLock
            }
            runCatching { store.markBlocked(block) }.onFailure {
                // The block still shows for this process; without it on disk, the next start
                // reaches the MDVM again, which rejects the phone again.
                logController.e(TAG, it)
            }
            logController.i(TAG) { "device unusable (${block.errorCode}); wiping wallet data" }
            wipe()
        }
    }

    override suspend fun resumePendingWipe() = withContext(Dispatchers.IO + NonCancellable) {
        mutex.withLock {
            val pending = runCatching { store.load() }
                .onFailure { logController.e(TAG, it) }
                .isSuccess && isWipePending()
            if (pending) {
                logController.i(TAG) { "resuming the device-unusable wipe" }
                wipe()
            }
        }
    }

    private fun isWipePending(): Boolean = runCatching { store.isWipePending() }.getOrElse {
        logController.e(TAG, it)
        false
    }

    private suspend fun wipe() {
        val wiped = runSuspendCatching { wiper().wipe() }.getOrElse {
            logController.e(TAG, it)
            false
        }
        if (!wiped) {
            logController.e(TAG) { "device-unusable wipe FAILED; retrying on the next resume" }
            return
        }
        runCatching { store.markWiped() }.onFailure { logController.e(TAG, it) }
        logController.i(TAG) { "device-unusable wipe completed" }
    }

    private companion object {
        const val TAG = "DeviceUnusable"
    }
}
