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

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.sprind.wallet.businesslogic.controller.deviceunusable.DeviceUnusableBlock
import org.sprind.wallet.businesslogic.controller.deviceunusable.DeviceUnusableStore

/**
 * Stands in for the persisted store; [persisted] and [persistedWipePending] are what survives a
 * restart. Mirrors DeviceUnusableStoreImpl: the wipe-pending flag is cached in memory, and [load]
 * writes a block held only in memory (its write failed) back to storage.
 */
internal class InMemoryDeviceUnusableStore : DeviceUnusableStore {
    var persisted: DeviceUnusableBlock? = null
    var persistedWipePending = false
    var failWrites = false
    var failReads = false

    private val block = MutableStateFlow<DeviceUnusableBlock?>(null)
    override val blockFlow: StateFlow<DeviceUnusableBlock?> = block

    private var wipePending: Boolean? = null

    override fun load(): DeviceUnusableBlock? {
        check(!failReads) { "read failed" }
        val inMemory = block.value
        if (persisted == null && inMemory != null) {
            persist(inMemory, wipePending ?: true)
            return inMemory
        }
        wipePending = persistedWipePending
        block.value = persisted
        return persisted
    }

    override fun isWipePending(): Boolean = wipePending ?: persistedWipePending.also { wipePending = it }

    override fun markBlocked(block: DeviceUnusableBlock) {
        this.block.value = block
        wipePending = true
        persist(block, wipePending = true)
    }

    override fun markWiped() {
        check(!failWrites) { "write failed" }
        persistedWipePending = false
        wipePending = false
    }

    /** A new process: memory is gone, the persisted state stays. */
    fun restart() {
        block.value = null
        wipePending = null
    }

    private fun persist(block: DeviceUnusableBlock, wipePending: Boolean) {
        check(!failWrites) { "write failed" }
        persisted = block
        persistedWipePending = wipePending
    }
}
