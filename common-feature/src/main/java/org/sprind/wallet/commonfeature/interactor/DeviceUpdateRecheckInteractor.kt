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
import org.sprind.wallet.businesslogic.controller.deviceupdate.DeviceUpdateRequiredStore
import org.sprind.wallet.businesslogic.extensions.runSuspendCatching
import java.util.concurrent.atomic.AtomicReference
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

/**
 * Asks the MDVM again whether the phone is acceptable while the phone-update block is shown.
 *
 * A blocked app makes no other MDVM call, so without this the block would only lift after an OS
 * update, never when the MDVM accepts the phone again (or after a simulated error). The call is
 * a forced renewal, which always reaches the MDVM; its outcome updates the block through
 * [DeviceUpdateRequiredHandlingMdvmInteractor], so [mdvmInteractor] must be the decorated one.
 *
 * Asks at most once per [DeviceUpdateRecheckInteractorImpl.minInterval], whatever the outcome:
 * it runs on every resume, and a phone with no vendor patch stays blocked indefinitely, so each
 * foreground would otherwise cost a full renewal (or, for a block raised during onboarding, a
 * fresh registration). An OS update needs a reboot, which restarts the process and so the
 * interval, so the user returning from a system update is never delayed by it.
 */
interface DeviceUpdateRecheckInteractor {

    /** Does nothing when the phone is not blocked. Never throws, except for cancellation. */
    suspend fun recheckIfBlocked()
}

internal class DeviceUpdateRecheckInteractorImpl(
    private val deviceUpdateRequiredStore: DeviceUpdateRequiredStore,
    private val mdvmInteractor: MdvmInteractor,
    private val clock: Clock,
    private val logController: LogController,
    private val minInterval: Duration = MIN_RECHECK_INTERVAL,
) : DeviceUpdateRecheckInteractor {

    /** When the MDVM was last asked; in memory, like the block itself. */
    private val lastAttempt = AtomicReference<Instant?>(null)

    override suspend fun recheckIfBlocked() {
        if (deviceUpdateRequiredStore.blockFlow.value == null) return
        if (!claimAttempt()) return
        runSuspendCatching { mdvmInteractor.mdvmRegistration(forceRenewal = true) }
            .onFailure { logController.e(TAG, it) }
        // Lifted: a later block is a new one and gets its first recheck without waiting.
        if (deviceUpdateRequiredStore.blockFlow.value == null) lastAttempt.set(null)
    }

    /** True when the interval has passed; then records this attempt so concurrent callers skip. */
    private fun claimAttempt(): Boolean {
        val now = clock.now()
        val last = lastAttempt.get()
        if (last != null && now - last < minInterval) return false
        return lastAttempt.compareAndSet(last, now)
    }

    private companion object {
        const val TAG = "DeviceUpdateRecheckInteractor"
        val MIN_RECHECK_INTERVAL = 5.minutes
    }
}
