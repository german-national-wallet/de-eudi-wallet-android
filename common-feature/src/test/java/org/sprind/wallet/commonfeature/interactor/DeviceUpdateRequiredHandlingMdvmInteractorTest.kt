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
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.mockito.Mock
import org.mockito.MockitoAnnotations
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever
import org.sprind.wallet.authenticationlogic.model.MdvmRegistration
import org.sprind.wallet.authenticationlogic.model.toMdvmError
import org.sprind.wallet.businesslogic.controller.deviceupdate.DeviceUpdateBlock
import org.sprind.wallet.businesslogic.controller.deviceupdate.DeviceUpdateReason
import org.sprind.wallet.commonfeature.debug.MdvmErrorSimulationStore
import org.sprind.wallet.networklogic.common.model.ApiResult
import org.sprind.wallet.networklogic.mdvm.model.error.MdvmErrorCategory
import org.sprind.wallet.networklogic.mdvm.model.error.MdvmErrorResponse
import org.sprind.wallet.networklogic.mdvm.model.error.MdvmErrorType

class DeviceUpdateRequiredHandlingMdvmInteractorTest {

    @Mock
    private lateinit var delegate: MdvmInteractor

    @get:Rule
    val coroutineRule = CoroutineTestRule()

    private lateinit var subject: DeviceUpdateRequiredHandlingMdvmInteractor

    private lateinit var closeable: AutoCloseable

    private val store = InMemoryDeviceUpdateRequiredStore()

    private val registration = MdvmRegistration(
        mdvm_wi_id = "test-wi-id",
        mdvm_token = "test-mdvm-token",
        wi_mdvm_auth_keys_alias = "test-key-alias",
    )

    @Before
    fun before() {
        closeable = MockitoAnnotations.openMocks(this)
        subject = DeviceUpdateRequiredHandlingMdvmInteractor(store, delegate)
    }

    @After
    fun after() {
        closeable.close()
    }

    @Test
    fun `each device update error blocks with its own reason, error code and trace ID`() = coroutineRule.runTest {
        val expected = mapOf(
            MdvmErrorType.OUTDATED_OS_VERSION to DeviceUpdateReason.OUTDATED_OS_VERSION,
            MdvmErrorType.OUTDATED_PATCH_LEVEL to DeviceUpdateReason.OUTDATED_PATCH_LEVEL,
            MdvmErrorType.DEVICE_VULNERABLE_FIXABLE to DeviceUpdateReason.DEVICE_VULNERABLE_FIXABLE,
        )
        expected.forEach { (type, reason) ->
            val result = failure(type)
            whenever(delegate.mdvmRegistration(forceRenewal = false)).thenReturn(result)

            val actual = subject.mdvmRegistration()

            assertEquals(result, actual)
            assertEquals(DeviceUpdateBlock(reason, errorCode = type.code, traceId = "trace-${type.code}"), store.blockFlow.value)
        }
    }

    @Test
    fun `every device update error type has a reason`() = coroutineRule.runTest {
        MdvmErrorCategory.DEVICE_UPDATE_REQUIRED.types.forEach { type ->
            store.clear()
            whenever(delegate.mdvmRegistration(forceRenewal = false)).thenReturn(failure(type))

            subject.mdvmRegistration()

            assertNotNull("No DeviceUpdateReason for ${type.code}", store.blockFlow.value)
        }
    }

    @Test
    fun `other errors do not block`() = coroutineRule.runTest {
        listOf(
            MdvmErrorType.OUTDATED_APP_VERSION,
            MdvmErrorType.DEVICE_VULNERABLE_UNFIXABLE,
            MdvmErrorType.HSM_UNAVAILABLE,
        ).forEach { type ->
            whenever(delegate.mdvmRegistration(forceRenewal = false)).thenReturn(failure(type))

            subject.mdvmRegistration()

            assertNull(store.blockFlow.value)
        }
    }

    @Test
    fun `a forced renewal that succeeds clears the block`() = coroutineRule.runTest {
        store.markRequired(DeviceUpdateBlock(DeviceUpdateReason.OUTDATED_PATCH_LEVEL, errorCode = "OUTDATED_PATCH_LEVEL", traceId = null))
        whenever(delegate.mdvmRegistration(forceRenewal = true)).thenReturn(ApiResult.Success(registration))

        subject.mdvmRegistration(forceRenewal = true)

        assertNull(store.blockFlow.value)
    }

    @Test
    fun `a non-forced success keeps the block, as it may be the cached registration`() = coroutineRule.runTest {
        store.markRequired(DeviceUpdateBlock(DeviceUpdateReason.OUTDATED_PATCH_LEVEL, errorCode = "OUTDATED_PATCH_LEVEL", traceId = null))
        whenever(delegate.mdvmRegistration(forceRenewal = false)).thenReturn(ApiResult.Success(registration))

        subject.mdvmRegistration()

        assertEquals(DeviceUpdateReason.OUTDATED_PATCH_LEVEL, store.blockFlow.value?.reason)
    }

    @Test
    fun `a simulated device update error is handled like a real one`() = coroutineRule.runTest {
        val simulating = ErrorSimulatingMdvmInteractor(
            simulationStore = OneShotSimulationStore(MdvmErrorType.OUTDATED_OS_VERSION),
            logController = mock(),
            delegate = delegate,
        )
        val stack = DeviceUpdateRequiredHandlingMdvmInteractor(store, simulating)

        stack.mdvmRegistration()

        assertEquals(DeviceUpdateReason.OUTDATED_OS_VERSION, store.blockFlow.value?.reason)
    }

    private fun failure(type: MdvmErrorType) =
        ApiResult.Failure(MdvmErrorResponse(code = type.code, traceId = "trace-${type.code}").toMdvmError())

    private class OneShotSimulationStore(
        private var error: MdvmErrorType?,
    ) : MdvmErrorSimulationStore {
        override val armedError: MdvmErrorType? get() = error

        override fun arm(error: MdvmErrorType?) {
            this.error = error
        }

        override fun take(): MdvmErrorType? = error.also { error = null }
    }
}
