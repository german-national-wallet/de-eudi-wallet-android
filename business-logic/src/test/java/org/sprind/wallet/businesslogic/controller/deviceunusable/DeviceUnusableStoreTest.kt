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
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceUnusableStoreTest {

    private val prefs = MapPrefsController()

    @Test
    fun `starts unblocked with nothing persisted`() {
        val store = DeviceUnusableStoreImpl(prefs)

        assertNull(store.blockFlow.value)
        assertFalse(store.isWipePending())
    }

    @Test
    fun `markBlocked emits the block and marks the wipe pending`() {
        val store = DeviceUnusableStoreImpl(prefs)

        store.markBlocked(BLOCK)

        assertEquals(BLOCK, store.blockFlow.value)
        assertTrue(store.isWipePending())
    }

    @Test
    fun `the block and the pending wipe survive a restart`() {
        DeviceUnusableStoreImpl(prefs).markBlocked(BLOCK)

        val restarted = DeviceUnusableStoreImpl(prefs)

        assertEquals(BLOCK, restarted.blockFlow.value)
        assertTrue(restarted.isWipePending())
    }

    @Test
    fun `markWiped keeps the block across a restart but clears the pending wipe`() {
        DeviceUnusableStoreImpl(prefs).apply {
            markBlocked(BLOCK)
            markWiped()
        }

        val restarted = DeviceUnusableStoreImpl(prefs)

        assertEquals(BLOCK, restarted.blockFlow.value)
        assertFalse(restarted.isWipePending())
    }

    @Test
    fun `a missing trace ID is restored as null`() {
        DeviceUnusableStoreImpl(prefs).markBlocked(BLOCK.copy(traceId = null))

        assertNull(DeviceUnusableStoreImpl(prefs).blockFlow.value?.traceId)
    }

    @Test
    fun `the block is written to the encrypted prefs under its own keys only`() {
        DeviceUnusableStoreImpl(prefs).markBlocked(BLOCK)

        assertEquals(
            setOf(
                "device_unusable_reason",
                "device_unusable_error_code",
                "device_unusable_trace_id",
                "device_unusable_wipe_pending",
            ),
            prefs.values.keys,
        )
    }

    @Test
    fun `a locked storage starts unblocked and load picks the block up once unlocked`() {
        DeviceUnusableStoreImpl(prefs).markBlocked(BLOCK)
        prefs.locked = true
        val restarted = DeviceUnusableStoreImpl(prefs)

        assertNull(restarted.blockFlow.value)

        prefs.locked = false
        assertEquals(BLOCK, restarted.load())
        assertEquals(BLOCK, restarted.blockFlow.value)
    }

    @Test
    fun `markBlocked shows the block even when the write fails`() {
        val store = DeviceUnusableStoreImpl(prefs)
        prefs.locked = true

        runCatching { store.markBlocked(BLOCK) }

        assertEquals(BLOCK, store.blockFlow.value)
        assertTrue(store.isWipePending())
    }

    @Test
    fun `a block that could not be written is kept and written by load once unlocked`() {
        val store = DeviceUnusableStoreImpl(prefs)
        prefs.locked = true
        runCatching { store.markBlocked(BLOCK) }
        prefs.locked = false

        assertEquals(BLOCK, store.load())

        val restarted = DeviceUnusableStoreImpl(prefs)
        assertEquals(BLOCK, restarted.blockFlow.value)
        assertTrue(restarted.isWipePending())
    }

    @Test
    fun `a failed markWiped keeps the wipe pending in this process`() {
        val store = DeviceUnusableStoreImpl(prefs)
        store.markBlocked(BLOCK)
        prefs.locked = true

        runCatching { store.markWiped() }

        assertTrue(store.isWipePending())
    }

    @Test
    fun `load on a fresh store reads the block once`() {
        DeviceUnusableStoreImpl(prefs).markBlocked(BLOCK)
        val restarted = DeviceUnusableStoreImpl(prefs)
        prefs.reads.clear()

        restarted.load()

        assertEquals(BLOCK, restarted.blockFlow.value)
        assertEquals(1, prefs.reads.count { it == "device_unusable_reason" })
    }

    private companion object {
        val BLOCK = DeviceUnusableBlock(
            reason = DeviceUnusableReason.SECURITY_VIOLATION,
            errorCode = "SECURITY_VIOLATION",
            traceId = "trace-1",
        )
    }
}

/** Map-backed prefs that throw while [locked], like the encrypted prefs before a device unlock. */
private class MapPrefsController : EncryptedPrefsController {
    val values = mutableMapOf<String, Any>()
    val reads = mutableListOf<String>()
    var locked = false

    private fun <T> access(block: () -> T): T {
        check(!locked) { "locked" }
        return block()
    }

    override fun contains(key: String) = access { values.containsKey(key) }
    override fun clear(key: String) = access { values.remove(key); Unit }
    override fun clear() = access { values.clear() }
    override fun setString(key: String, value: String) = access { values[key] = value }
    override fun setLong(key: String, value: Long) = access { values[key] = value }
    override fun setBool(key: String, value: Boolean) = access { values[key] = value }
    override fun setInt(key: String, value: Int) = access { values[key] = value }
    override fun getString(key: String, defaultValue: String) = access {
        reads += key
        values[key] as? String ?: defaultValue
    }
    override fun getLong(key: String, defaultValue: Long) = access { values[key] as? Long ?: defaultValue }
    override fun getBool(key: String, defaultValue: Boolean) = access { values[key] as? Boolean ?: defaultValue }
    override fun getInt(key: String, defaultValue: Int) = access { values[key] as? Int ?: defaultValue }
    override fun <T> setOnKeyChangedListener(key: String, defaultValue: T, onNewValue: (T?) -> Unit) = Unit
}
