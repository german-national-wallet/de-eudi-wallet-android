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

import eu.europa.ec.testlogic.extension.runTest
import eu.europa.ec.testlogic.rule.CoroutineTestRule
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.mockito.kotlin.mock
import org.sprind.wallet.businesslogic.controller.deviceunusable.DeviceUnusableBlock
import org.sprind.wallet.businesslogic.controller.deviceunusable.DeviceUnusableReason
import org.sprind.wallet.businesslogic.controller.deviceunusable.WalletDataWiper

class DeviceUnusableHandlerTest {

    @get:Rule
    val coroutineRule = CoroutineTestRule()

    private val store = InMemoryDeviceUnusableStore()
    private val wiper = CountingWiper()
    private val subject = DeviceUnusableHandlerImpl(store, { wiper }, mock())

    @Test
    fun `block persists the block and wipes once`() = coroutineRule.runTest {
        subject.block(BLOCK)

        assertEquals(BLOCK, store.persisted)
        assertEquals(1, wiper.calls)
        assertFalse(store.persistedWipePending)
    }

    @Test
    fun `a second error while blocked does not wipe again`() = coroutineRule.runTest {
        subject.block(BLOCK)
        subject.block(BLOCK.copy(reason = DeviceUnusableReason.INVALID_BOOTLOADER_STATE))

        assertEquals(1, wiper.calls)
        assertEquals(BLOCK, store.blockFlow.value)
    }

    @Test
    fun `concurrent errors wipe once`() = coroutineRule.runTest {
        List(3) { async { subject.block(BLOCK) } }.awaitAll()

        assertEquals(1, wiper.calls)
    }

    @Test
    fun `a blocked and wiped wallet is not wiped again after a restart`() = coroutineRule.runTest {
        subject.block(BLOCK)
        store.restart()

        subject.resumePendingWipe()
        subject.block(BLOCK)

        assertEquals(1, wiper.calls)
        assertEquals(BLOCK, store.blockFlow.value)
    }

    @Test
    fun `a failed wipe stays pending and is retried on resume until it succeeds`() = coroutineRule.runTest {
        wiper.succeed = false
        subject.block(BLOCK)
        assertTrue(store.persistedWipePending)

        subject.resumePendingWipe()
        assertTrue(store.persistedWipePending)

        wiper.succeed = true
        subject.resumePendingWipe()
        assertFalse(store.persistedWipePending)

        subject.resumePendingWipe()
        assertEquals(3, wiper.calls)
    }

    @Test
    fun `a wipe cut short by a restart resumes and shows the block again`() = coroutineRule.runTest {
        store.markBlocked(BLOCK) // process died before the wipe
        store.restart()

        subject.resumePendingWipe()

        assertEquals(1, wiper.calls)
        assertEquals(BLOCK, store.blockFlow.value)
        assertFalse(store.persistedWipePending)
    }

    @Test
    fun `a throwing wiper counts as a failed wipe`() = coroutineRule.runTest {
        wiper.throws = true

        subject.block(BLOCK)

        assertTrue(store.persistedWipePending)
    }

    @Test
    fun `the wipe still runs when the block cannot be persisted`() = coroutineRule.runTest {
        store.failWrites = true

        subject.block(BLOCK)

        assertEquals(1, wiper.calls)
        assertEquals(BLOCK, store.blockFlow.value)
    }

    @Test
    fun `an error while a cut-short wipe is still pending finishes the wipe once`() = coroutineRule.runTest {
        store.markBlocked(BLOCK) // process died before the wipe
        store.restart()

        subject.block(BLOCK)
        subject.block(BLOCK)

        assertEquals(1, wiper.calls)
        assertFalse(store.persistedWipePending)
    }

    @Test
    fun `an error after a failed wipe retries it`() = coroutineRule.runTest {
        wiper.succeed = false
        subject.block(BLOCK)

        wiper.succeed = true
        subject.block(BLOCK)

        assertEquals(2, wiper.calls)
        assertFalse(store.persistedWipePending)
    }

    @Test
    fun `a block that could not be persisted is written on resume and its wipe recorded`() =
        coroutineRule.runTest {
            store.failWrites = true
            subject.block(BLOCK)
            store.failWrites = false

            subject.resumePendingWipe()

            assertEquals(BLOCK, store.persisted)
            assertFalse(store.persistedWipePending)
            assertEquals(2, wiper.calls)
        }

    @Test
    fun `an unreadable store does not wipe on resume`() = coroutineRule.runTest {
        store.markBlocked(BLOCK)
        store.restart()
        store.failReads = true

        subject.resumePendingWipe()

        assertEquals(0, wiper.calls)
    }

    private class CountingWiper : WalletDataWiper {
        var calls = 0
        var succeed = true
        var throws = false

        override suspend fun wipe(): Boolean {
            calls++
            check(!throws) { "wipe threw" }
            return succeed
        }
    }

    private companion object {
        val BLOCK = DeviceUnusableBlock(
            reason = DeviceUnusableReason.DEVICE_VULNERABLE_UNFIXABLE,
            errorCode = "DEVICE_VULNERABLE_UNFIXABLE",
            traceId = "trace-1",
        )
    }
}
