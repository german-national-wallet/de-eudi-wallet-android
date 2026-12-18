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
import eu.europa.ec.testlogic.extension.runTest
import eu.europa.ec.testlogic.rule.CoroutineTestRule
import kotlinx.coroutines.CancellationException
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.mockito.Mock
import org.mockito.MockitoAnnotations
import org.mockito.kotlin.any
import org.mockito.kotlin.eq
import org.mockito.kotlin.never
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import org.sprind.wallet.authenticationlogic.model.MdvmRegistration
import org.sprind.wallet.authenticationlogic.model.toMdvmError
import org.sprind.wallet.businesslogic.controller.deviceupdate.DeviceUpdateBlock
import org.sprind.wallet.businesslogic.controller.deviceupdate.DeviceUpdateReason
import org.sprind.wallet.networklogic.common.model.ApiResult
import org.sprind.wallet.networklogic.mdvm.model.error.MdvmErrorResponse
import org.sprind.wallet.commonfeature.testing.TestClock
import org.sprind.wallet.networklogic.mdvm.model.error.MdvmErrorType
import kotlin.test.assertFailsWith
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

/**
 * Runs the recheck against the real [DeviceUpdateRequiredHandlingMdvmInteractor], as wired in
 * DI, so the tests cover the block actually lifting or staying, not only the call being made.
 */
class DeviceUpdateRecheckInteractorTest {

    @Mock
    private lateinit var backend: MdvmInteractor

    @Mock
    private lateinit var logController: LogController

    @get:Rule
    val coroutineRule = CoroutineTestRule()

    private lateinit var closeable: AutoCloseable

    private val registration = MdvmRegistration(
        mdvm_wi_id = "test-wi-id",
        mdvm_token = "test-mdvm-token",
        wi_mdvm_auth_keys_alias = "test-key-alias",
    )

    @Before
    fun before() {
        closeable = MockitoAnnotations.openMocks(this)
    }

    @After
    fun after() {
        closeable.close()
    }

    private val clock = TestClock(Instant.fromEpochSeconds(1_800_000_000))

    private fun subject(store: InMemoryDeviceUpdateRequiredStore) = DeviceUpdateRecheckInteractorImpl(
        deviceUpdateRequiredStore = store,
        mdvmInteractor = DeviceUpdateRequiredHandlingMdvmInteractor(store, backend),
        clock = clock,
        logController = logController,
        minInterval = 5.minutes,
    )

    private val stillOutdated = ApiResult.Failure(
        MdvmErrorResponse(code = MdvmErrorType.OUTDATED_PATCH_LEVEL.code).toMdvmError()
    )

    @Test
    fun `does not call the MDVM when the phone is not blocked`() = coroutineRule.runTest {
        subject(InMemoryDeviceUpdateRequiredStore()).recheckIfBlocked()

        verify(backend, never()).mdvmRegistration(any())
    }

    @Test
    fun `lifts the block when the MDVM accepts the phone again`() = coroutineRule.runTest {
        val store = InMemoryDeviceUpdateRequiredStore(DeviceUpdateReason.OUTDATED_PATCH_LEVEL)
        whenever(backend.mdvmRegistration(forceRenewal = true)).thenReturn(ApiResult.Success(registration))

        subject(store).recheckIfBlocked()

        verify(backend).mdvmRegistration(eq(true))
        assertNull(store.blockFlow.value)
    }

    @Test
    fun `keeps the block, with the latest reason, when the MDVM still rejects the phone`() =
        coroutineRule.runTest {
            val store = InMemoryDeviceUpdateRequiredStore(DeviceUpdateReason.OUTDATED_PATCH_LEVEL)
            whenever(backend.mdvmRegistration(forceRenewal = true)).thenReturn(
                ApiResult.Failure(MdvmErrorResponse(code = MdvmErrorType.OUTDATED_OS_VERSION.code).toMdvmError())
            )

            subject(store).recheckIfBlocked()

            assertEquals(DeviceUpdateReason.OUTDATED_OS_VERSION, store.blockFlow.value?.reason)
        }

    @Test
    fun `keeps the block and logs when the call throws`() = coroutineRule.runTest {
        val store = InMemoryDeviceUpdateRequiredStore(DeviceUpdateReason.DEVICE_VULNERABLE_FIXABLE)
        val failure = IllegalStateException("network down")
        whenever(backend.mdvmRegistration(forceRenewal = true)).thenThrow(failure)

        subject(store).recheckIfBlocked()

        assertEquals(DeviceUpdateReason.DEVICE_VULNERABLE_FIXABLE, store.blockFlow.value?.reason)
        verify(logController).e(any<String>(), eq(failure))
    }

    @Test
    fun `rethrows cancellation`() = coroutineRule.runTest {
        val store = InMemoryDeviceUpdateRequiredStore(DeviceUpdateReason.OUTDATED_OS_VERSION)
        whenever(backend.mdvmRegistration(forceRenewal = true)).thenThrow(CancellationException("cancelled"))

        assertFailsWith<CancellationException> { subject(store).recheckIfBlocked() }
    }

    @Test
    fun `does not ask the MDVM again before the interval has passed`() = coroutineRule.runTest {
        val store = InMemoryDeviceUpdateRequiredStore(DeviceUpdateReason.OUTDATED_PATCH_LEVEL)
        whenever(backend.mdvmRegistration(forceRenewal = true)).thenReturn(stillOutdated)
        val subject = subject(store)

        subject.recheckIfBlocked()
        clock.now += 4.minutes
        subject.recheckIfBlocked()
        verify(backend, times(1)).mdvmRegistration(eq(true))

        clock.now += 1.minutes
        subject.recheckIfBlocked()
        verify(backend, times(2)).mdvmRegistration(eq(true))
    }

    @Test
    fun `a failed call also counts as an attempt`() = coroutineRule.runTest {
        val store = InMemoryDeviceUpdateRequiredStore(DeviceUpdateReason.OUTDATED_PATCH_LEVEL)
        whenever(backend.mdvmRegistration(forceRenewal = true)).thenThrow(IllegalStateException("network down"))
        val subject = subject(store)

        subject.recheckIfBlocked()
        clock.now += 30.seconds
        subject.recheckIfBlocked()

        verify(backend, times(1)).mdvmRegistration(eq(true))
    }

    @Test
    fun `a new block after a lifted one is rechecked without waiting`() = coroutineRule.runTest {
        val store = InMemoryDeviceUpdateRequiredStore(DeviceUpdateReason.OUTDATED_PATCH_LEVEL)
        whenever(backend.mdvmRegistration(forceRenewal = true)).thenReturn(ApiResult.Success(registration))
        val subject = subject(store)

        subject.recheckIfBlocked()
        assertNull(store.blockFlow.value)

        store.markRequired(DeviceUpdateBlock(DeviceUpdateReason.OUTDATED_OS_VERSION, errorCode = "x", traceId = null))
        clock.now += 30.seconds
        subject.recheckIfBlocked()

        verify(backend, times(2)).mdvmRegistration(eq(true))
        assertNull(store.blockFlow.value)
    }
}
