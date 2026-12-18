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

package org.sprind.wallet.commonfeature.debug

import org.sprind.wallet.networklogic.mdvm.model.error.MdvmErrorType

/**
 * The MDVM errors the debug menu can simulate: the WD-2536 errors, in the order of that ticket,
 * so QA and design can review each error screen without a backend that returns it.
 *
 * Server-sent errors only: the simulation returns them as backend responses, so a client-side
 * error (e.g. [MdvmErrorType.NO_INTERNET]) would come out mislabelled.
 */
val simulatableMdvmErrors: List<MdvmErrorType> = listOf(
    MdvmErrorType.OUTDATED_APP_VERSION,
    MdvmErrorType.OUTDATED_PATCH_LEVEL,
    MdvmErrorType.OUTDATED_OS_VERSION,
    MdvmErrorType.DEVICE_VULNERABLE_FIXABLE,
    MdvmErrorType.CHALLENGE_EXPIRED,
    MdvmErrorType.DB_UNAVAILABLE,
    MdvmErrorType.HSM_UNAVAILABLE,
    MdvmErrorType.DEVICE_VULNERABLE_UNFIXABLE,
    MdvmErrorType.INVALID_BOOTLOADER_STATE,
    MdvmErrorType.SECURITY_VIOLATION,
    MdvmErrorType.ACCOUNT_REVOKED,
).also { errors ->
    require(errors.all { it.errorSource.isServer }) { "Only server-sent MDVM errors can be simulated" }
}

/**
 * The MDVM error armed from the debug menu (dev and sandbox only). The next MDVM registration
 * fails with it, and taking it switches the simulation off, so a wallet-wiping error fires once
 * instead of on every request. "Next" means any MDVM registration, including background ones
 * with no error screen (see `ErrorSimulatingMdvmInteractor`).
 */
interface MdvmErrorSimulationStore {
    /** The armed error, or null when the simulation is off. */
    val armedError: MdvmErrorType?

    /** Arms [error] for the next MDVM registration, or switches the simulation off when null. */
    fun arm(error: MdvmErrorType?)

    /** Returns the armed error and switches the simulation off, or returns null when it is off. */
    fun take(): MdvmErrorType?
}

/**
 * In memory only: nothing is written to disk, and a restart switches the simulation off. Arm the
 * error, then trigger the MDVM call in the same app session.
 */
class MdvmErrorSimulationStoreImpl : MdvmErrorSimulationStore {

    @Volatile
    private var armed: MdvmErrorType? = null

    override val armedError: MdvmErrorType?
        get() = armed

    @Synchronized
    override fun arm(error: MdvmErrorType?) {
        armed = error
    }

    // Synchronized so two concurrent MDVM requests cannot both take the same armed error.
    @Synchronized
    override fun take(): MdvmErrorType? = armed.also { armed = null }
}
