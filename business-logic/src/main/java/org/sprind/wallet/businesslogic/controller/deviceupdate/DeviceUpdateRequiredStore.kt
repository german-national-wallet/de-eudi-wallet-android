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

package org.sprind.wallet.businesslogic.controller.deviceupdate

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.koin.core.annotation.Single

/** Why the MDVM asks for a phone update; each reason has its own screen copy. */
enum class DeviceUpdateReason {
    OUTDATED_OS_VERSION,
    OUTDATED_PATCH_LEVEL,
    DEVICE_VULNERABLE_FIXABLE,
}

/**
 * A phone-update block, with the MDVM error that raised it: the screen shows [errorCode] and
 * [traceId] so the user can quote them to support.
 *
 * @property traceId null when the MDVM answer carried none.
 */
data class DeviceUpdateBlock(
    val reason: DeviceUpdateReason,
    val errorCode: String,
    val traceId: String?,
)

/**
 * Set when the MDVM rejects the phone because its OS needs an update. In memory on purpose, like
 * `AppVersionOutdatedStore`: nothing about the block is written to disk. A restart drops it, and
 * the next registration or renewal checks the phone again (and blocks again if it still needs an
 * update). For the case where the MDVM accepts the phone again within the same process,
 * `DeviceUpdateRecheckInteractor` re-asks the MDVM on resume while blocked, at most every few
 * minutes.
 */
interface DeviceUpdateRequiredStore {

    /** The current block, or null when the phone is not blocked. */
    val blockFlow: StateFlow<DeviceUpdateBlock?>

    fun markRequired(block: DeviceUpdateBlock)

    fun clear()
}

@Single(binds = [DeviceUpdateRequiredStore::class])
class DeviceUpdateRequiredStoreImpl : DeviceUpdateRequiredStore {

    private val block = MutableStateFlow<DeviceUpdateBlock?>(null)

    override val blockFlow: StateFlow<DeviceUpdateBlock?> = block.asStateFlow()

    override fun markRequired(block: DeviceUpdateBlock) {
        this.block.value = block
    }

    override fun clear() {
        block.value = null
    }
}
