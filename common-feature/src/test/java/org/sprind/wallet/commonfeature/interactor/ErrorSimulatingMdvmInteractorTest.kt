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
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.mockito.Mock
import org.mockito.MockitoAnnotations
import org.mockito.kotlin.any
import org.mockito.kotlin.never
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import org.sprind.wallet.authenticationlogic.model.MdvmRegistration
import org.sprind.wallet.businesslogic.controller.appversion.AppVersionOutdatedStoreImpl
import org.sprind.wallet.commonfeature.debug.MdvmErrorSimulationStore
import org.sprind.wallet.networklogic.common.model.ApiResult
import org.sprind.wallet.networklogic.mdvm.model.error.MdvmErrorType

class ErrorSimulatingMdvmInteractorTest {

    @Mock
    private lateinit var delegate: MdvmInteractor

    @Mock
    private lateinit var logController: LogController

    @get:Rule
    val coroutineRule = CoroutineTestRule()

    private lateinit var closeable: AutoCloseable

    private val simulationStore = InMemorySimulationStore()

    private val subject by lazy { ErrorSimulatingMdvmInteractor(simulationStore, logController, delegate) }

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

    @Test
    fun `passes through to the delegate when nothing is armed`() = coroutineRule.runTest {
        whenever(delegate.mdvmRegistration(forceRenewal = true)).thenReturn(ApiResult.Success(registration))

        val actual = subject.mdvmRegistration(forceRenewal = true)

        assertEquals(ApiResult.Success(registration), actual)
    }

    @Test
    fun `fails with the armed error as a server error without calling the delegate`() = coroutineRule.runTest {
        simulationStore.arm(MdvmErrorType.SECURITY_VIOLATION)

        val actual = subject.mdvmRegistration()

        assertTrue(actual is ApiResult.Failure)
        val error = (actual as ApiResult.Failure).error
        assertEquals(MdvmErrorType.SECURITY_VIOLATION, error.type)
        assertEquals(MdvmErrorType.SECURITY_VIOLATION.code, error.serverResponse?.code)
        verify(delegate, never()).mdvmRegistration(any())
    }

    @Test
    fun `the simulated error carries the trace ID from the factory`() = coroutineRule.runTest {
        val subject = ErrorSimulatingMdvmInteractor(simulationStore, logController, delegate) { "simulated-trace" }
        simulationStore.arm(MdvmErrorType.OUTDATED_PATCH_LEVEL)

        val error = (subject.mdvmRegistration() as ApiResult.Failure).error

        assertEquals("simulated-trace", error.traceId)
    }

    @Test
    fun `by default the simulated trace ID is a fresh W3C trace ID`() = coroutineRule.runTest {
        simulationStore.arm(MdvmErrorType.OUTDATED_PATCH_LEVEL)
        val first = (subject.mdvmRegistration() as ApiResult.Failure).error.traceId
        simulationStore.arm(MdvmErrorType.OUTDATED_PATCH_LEVEL)
        val second = (subject.mdvmRegistration() as ApiResult.Failure).error.traceId

        assertTrue(first.orEmpty().matches(Regex("[0-9a-f]{32}")))
        assertTrue(first != second)
    }

    @Test
    fun `fires once, then passes through again`() = coroutineRule.runTest {
        simulationStore.arm(MdvmErrorType.HSM_UNAVAILABLE)
        whenever(delegate.mdvmRegistration(forceRenewal = false)).thenReturn(ApiResult.Success(registration))

        subject.mdvmRegistration()
        val second = subject.mdvmRegistration()

        assertNull(simulationStore.armedError)
        assertEquals(ApiResult.Success(registration), second)
    }

    @Test
    fun `a simulated OUTDATED_APP_VERSION is handled like a real one by the decorator above`() =
        coroutineRule.runTest {
            val appVersionOutdatedStore = AppVersionOutdatedStoreImpl()
            val stack = OutdatedAppVersionHandlingMdvmInteractor(appVersionOutdatedStore, subject)
            simulationStore.arm(MdvmErrorType.OUTDATED_APP_VERSION)

            stack.mdvmRegistration()

            assertEquals("OUTDATED_APP_VERSION", appVersionOutdatedStore.blockFlow.value?.errorCode)
        }

    private class InMemorySimulationStore : MdvmErrorSimulationStore {
        override var armedError: MdvmErrorType? = null
            private set

        override fun arm(error: MdvmErrorType?) {
            armedError = error
        }

        override fun take(): MdvmErrorType? = armedError.also { armedError = null }
    }
}
