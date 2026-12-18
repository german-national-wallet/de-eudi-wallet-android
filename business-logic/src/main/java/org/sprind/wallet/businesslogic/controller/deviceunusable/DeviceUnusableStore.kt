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

package org.sprind.wallet.businesslogic.controller.deviceunusable

import eu.europa.ec.businesslogic.controller.storage.EncryptedPrefsController
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.koin.core.annotation.Single

/** Why the MDVM says the wallet can never be used on this phone; each reason has its own copy. */
enum class DeviceUnusableReason {
    DEVICE_VULNERABLE_UNFIXABLE,
    INVALID_BOOTLOADER_STATE,
    SECURITY_VIOLATION,
}

/**
 * A device-unusable block, with the MDVM error that raised it: the screen shows [errorCode] and
 * [traceId] so the user can quote them to support.
 *
 * @property traceId null when the MDVM answer carried none.
 */
data class DeviceUnusableBlock(
    val reason: DeviceUnusableReason,
    val errorCode: String,
    val traceId: String?,
)

/**
 * Deletes all wallet data. Declared here so the MDVM decorator can trigger the wipe without
 * seeing the assembly module that composes the reset path.
 */
fun interface WalletDataWiper {

    /** @return false when the document wipe failed; the caller retries later. */
    suspend fun wipe(): Boolean
}

/**
 * The persisted device-unusable block. Unlike the phone-update block it survives a restart: the
 * wallet data is gone and the phone stays unusable, so the app must never fall back to onboarding
 * and register again.
 *
 * Lives in the encrypted preferences, which are not readable until the user has unlocked the
 * device recently (see [EncryptedPrefsController]). Every read and write may therefore throw;
 * [blockFlow] starts from a best-effort read and [load] refreshes it once the storage is open.
 * The wallet wipe does not clear these keys (it removes data key by key, never all preferences).
 *
 * The wipe-pending flag records that the block was set but the wipe has not completed yet, so a
 * crash or a failed wipe is retried on the next start, and a finished wipe is never repeated.
 */
interface DeviceUnusableStore {

    /** The current block, or null when the phone is not blocked (or the block was not readable). */
    val blockFlow: StateFlow<DeviceUnusableBlock?>

    /**
     * Re-reads the persisted state into [blockFlow] and returns the block; a block held only in
     * memory (its write failed) is written instead. May throw.
     */
    fun load(): DeviceUnusableBlock?

    /** Whether the wipe for the current block has not completed yet. */
    fun isWipePending(): Boolean

    /**
     * Sets the block and marks the wipe pending, in memory first so the screen shows even when
     * the write then throws.
     */
    fun markBlocked(block: DeviceUnusableBlock)

    /** Records that the wipe completed. May throw. */
    fun markWiped()
}

@Single(binds = [DeviceUnusableStore::class])
class DeviceUnusableStoreImpl(
    private val prefsController: EncryptedPrefsController,
) : DeviceUnusableStore {

    private val block = MutableStateFlow<DeviceUnusableBlock?>(null)

    // Whether [block] has been seeded from storage. Not read in the constructor: Koin may build
    // this in Application.onCreate, and the decrypt would run there.
    @Volatile
    private var blockSeeded = false

    @Volatile
    private var wipePending: Boolean? = null

    override val blockFlow: StateFlow<DeviceUnusableBlock?>
        get() {
            seedBlock()
            return block
        }

    override fun load(): DeviceUnusableBlock? {
        val stored = readBlock()
        // Read the field, not blockFlow: seeding would decrypt the block a second time.
        val inMemory = block.value
        if (stored == null && inMemory != null) {
            // Blocked while the storage was locked: a block never goes away, so write it now.
            persist(inMemory, wipePending = wipePending ?: true)
            blockSeeded = true
            return inMemory
        }
        wipePending = prefsController.getBool(WIPE_PENDING_KEY, false)
        block.value = stored
        blockSeeded = true
        return stored
    }

    override fun isWipePending(): Boolean =
        wipePending ?: prefsController.getBool(WIPE_PENDING_KEY, false).also { wipePending = it }

    override fun markBlocked(block: DeviceUnusableBlock) {
        this.block.value = block
        wipePending = true
        persist(block, wipePending = true)
    }

    override fun markWiped() {
        // Write first: if it throws, the wipe must still count as pending in this process too.
        prefsController.setBoolSync(WIPE_PENDING_KEY, false)
        wipePending = false
    }

    /** Best effort, once: a failed read leaves the block null until [load] or [markBlocked]. */
    private fun seedBlock() {
        if (blockSeeded) return
        synchronized(this) {
            if (blockSeeded) return
            // Only fills an empty flow, so a block set by markBlocked meanwhile is kept.
            runCatching { readBlock() }.getOrNull()?.let { block.compareAndSet(null, it) }
            blockSeeded = true
        }
    }

    private fun persist(block: DeviceUnusableBlock, wipePending: Boolean) {
        // Sync: the wipe follows immediately and the process may die during it.
        prefsController.setBoolSync(WIPE_PENDING_KEY, wipePending)
        prefsController.setStringSync(ERROR_CODE_KEY, block.errorCode)
        prefsController.setStringSync(TRACE_ID_KEY, block.traceId.orEmpty())
        // Last: the reason marks the block as complete, see readBlock().
        prefsController.setStringSync(REASON_KEY, block.reason.name)
    }

    private fun readBlock(): DeviceUnusableBlock? {
        val reason = prefsController.getString(REASON_KEY, "")
            .let { name -> DeviceUnusableReason.entries.firstOrNull { it.name == name } }
            ?: return null
        return DeviceUnusableBlock(
            reason = reason,
            errorCode = prefsController.getString(ERROR_CODE_KEY, "").ifEmpty { reason.name },
            traceId = prefsController.getString(TRACE_ID_KEY, "").ifEmpty { null },
        )
    }

    companion object {
        private const val REASON_KEY = "device_unusable_reason"
        private const val ERROR_CODE_KEY = "device_unusable_error_code"
        private const val TRACE_ID_KEY = "device_unusable_trace_id"
        private const val WIPE_PENDING_KEY = "device_unusable_wipe_pending"
    }
}
