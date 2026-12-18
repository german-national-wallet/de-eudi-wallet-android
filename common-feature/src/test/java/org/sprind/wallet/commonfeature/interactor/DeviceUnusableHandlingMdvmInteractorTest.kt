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
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import org.sprind.wallet.authenticationlogic.model.MdvmRegistration
import org.sprind.wallet.authenticationlogic.model.toMdvmError
import org.sprind.wallet.businesslogic.controller.deviceunusable.DeviceUnusableBlock
import org.sprind.wallet.businesslogic.controller.deviceunusable.DeviceUnusableReason
import org.sprind.wallet.businesslogic.controller.deviceunusable.WalletDataWiper
import org.sprind.wallet.networklogic.common.model.ApiResult
import org.sprind.wallet.networklogic.mdvm.model.error.MdvmErrorCategory
import org.sprind.wallet.networklogic.mdvm.model.error.MdvmErrorResponse
import org.sprind.wallet.networklogic.mdvm.model.error.MdvmErrorType

class DeviceUnusableHandlingMdvmInteractorTest {

    @get:Rule
    val coroutineRule = CoroutineTestRule()

    private val delegate: MdvmInteractor = mock()
    private val store = InMemoryDeviceUnusableStore()
    private var wipes = 0
    private val handler = DeviceUnusableHandlerImpl(store, { WalletDataWiper { wipes++; true } }, mock())
    private val subject = DeviceUnusableHandlingMdvmInteractor(store, handler, delegate)

    private val registration = MdvmRegistration(
        mdvm_wi_id = "test-wi-id",
        mdvm_token = "test-mdvm-token",
        wi_mdvm_auth_keys_alias = "test-key-alias",
    )

    @Test
    fun `each device unusable error blocks with its reason, error code and trace ID, and wipes once`() =
        coroutineRule.runTest {
            mapOf(
                MdvmErrorType.DEVICE_VULNERABLE_UNFIXABLE to DeviceUnusableReason.DEVICE_VULNERABLE_UNFIXABLE,
                MdvmErrorType.INVALID_BOOTLOADER_STATE to DeviceUnusableReason.INVALID_BOOTLOADER_STATE,
                MdvmErrorType.SECURITY_VIOLATION to DeviceUnusableReason.SECURITY_VIOLATION,
            ).forEach { (type, reason) ->
                resetStore()
                val result = failure(type)
                whenever(delegate.mdvmRegistration(forceRenewal = false)).thenReturn(result)

                val actual = subject.mdvmRegistration()

                assertEquals(result, actual)
                assertEquals(DeviceUnusableBlock(reason, type.code, "trace-${type.code}"), store.persisted)
                assertEquals(1, wipes)
            }
        }

    @Test
    fun `every device unusable error type has a reason`() = coroutineRule.runTest {
        MdvmErrorCategory.DEVICE_UNUSABLE.types.forEach { type ->
            resetStore()
            whenever(delegate.mdvmRegistration(forceRenewal = false)).thenReturn(failure(type))

            subject.mdvmRegistration()

            assertEquals("No DeviceUnusableReason for ${type.code}", type.code, store.persisted?.errorCode)
        }
    }

    @Test
    fun `other errors and successes neither block nor wipe`() = coroutineRule.runTest {
        listOf(
            MdvmErrorType.DEVICE_VULNERABLE_FIXABLE,
            MdvmErrorType.ACCOUNT_REVOKED,
            MdvmErrorType.HSM_UNAVAILABLE,
        ).forEach { type ->
            whenever(delegate.mdvmRegistration(forceRenewal = false)).thenReturn(failure(type))
            subject.mdvmRegistration()
        }
        whenever(delegate.mdvmRegistration(forceRenewal = false)).thenReturn(ApiResult.Success(registration))
        subject.mdvmRegistration()

        assertNull(store.blockFlow.value)
        assertEquals(0, wipes)
    }

    @Test
    fun `once blocked no call reaches the MDVM, each fails with the stored error`() = coroutineRule.runTest {
        store.markBlocked(BLOCK)

        val result = subject.mdvmRegistration(forceRenewal = true)

        verify(delegate, never()).mdvmRegistration(any())
        assertTrue(result is ApiResult.Failure)
        val error = (result as ApiResult.Failure).error
        assertEquals(MdvmErrorType.SECURITY_VIOLATION, error.type)
        assertEquals("trace-1", error.traceId)
    }

    @Test
    fun `a block persisted but not yet loaded into memory still short-circuits`() = coroutineRule.runTest {
        store.persisted = BLOCK // e.g. the in-memory read ran while the storage was locked
        store.persistedWipePending = false

        val result = subject.mdvmRegistration()

        verify(delegate, never()).mdvmRegistration(any())
        assertEquals(MdvmErrorType.SECURITY_VIOLATION, (result as ApiResult.Failure).error.type)
        assertEquals(0, wipes)
    }

    @Test
    fun `an unreadable store falls back to the in-memory block`() = coroutineRule.runTest {
        store.markBlocked(BLOCK)
        store.failReads = true

        subject.mdvmRegistration()

        verify(delegate, never()).mdvmRegistration(any())
    }

    @Test
    fun `a simulated device unusable error is handled like a real one`() = coroutineRule.runTest {
        val simulating = ErrorSimulatingMdvmInteractor(
            simulationStore = OneShotSimulationStore(MdvmErrorType.INVALID_BOOTLOADER_STATE),
            logController = mock(),
            delegate = delegate,
        )
        val stack = DeviceUnusableHandlingMdvmInteractor(store, handler, simulating)

        stack.mdvmRegistration()

        assertEquals(DeviceUnusableReason.INVALID_BOOTLOADER_STATE, store.blockFlow.value?.reason)
        assertEquals(1, wipes)
    }

    private fun resetStore() {
        store.persisted = null
        store.persistedWipePending = false
        store.restart()
        wipes = 0
    }

    private fun failure(type: MdvmErrorType) =
        ApiResult.Failure(MdvmErrorResponse(code = type.code, traceId = "trace-${type.code}").toMdvmError())

    private class OneShotSimulationStore(
        private var error: MdvmErrorType?,
    ) : org.sprind.wallet.commonfeature.debug.MdvmErrorSimulationStore {
        override val armedError: MdvmErrorType? get() = error

        override fun arm(error: MdvmErrorType?) {
            this.error = error
        }

        override fun take(): MdvmErrorType? = error.also { error = null }
    }

    private companion object {
        val BLOCK = DeviceUnusableBlock(
            reason = DeviceUnusableReason.SECURITY_VIOLATION,
            errorCode = "SECURITY_VIOLATION",
            traceId = "trace-1",
        )
    }
}
