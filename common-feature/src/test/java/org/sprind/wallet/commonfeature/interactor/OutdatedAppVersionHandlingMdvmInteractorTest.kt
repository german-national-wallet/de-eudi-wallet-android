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
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.mockito.Mock
import org.mockito.MockitoAnnotations
import org.mockito.kotlin.whenever
import org.sprind.wallet.authenticationlogic.model.MdvmRegistration
import org.sprind.wallet.authenticationlogic.model.toMdvmError
import org.sprind.wallet.businesslogic.controller.appversion.AppVersionOutdatedBlock
import org.sprind.wallet.businesslogic.controller.appversion.AppVersionOutdatedStoreImpl
import org.sprind.wallet.networklogic.common.model.ApiResult
import org.sprind.wallet.networklogic.mdvm.model.error.MdvmErrorResponse
import org.sprind.wallet.networklogic.mdvm.model.error.MdvmErrorType

class OutdatedAppVersionHandlingMdvmInteractorTest {

    @Mock
    private lateinit var delegate: MdvmInteractor

    @get:Rule
    val coroutineRule = CoroutineTestRule()

    private lateinit var subject: OutdatedAppVersionHandlingMdvmInteractor

    private lateinit var closeable: AutoCloseable

    private val appVersionOutdatedStore = AppVersionOutdatedStoreImpl()

    private val outdatedAppVersionError =
        MdvmErrorResponse(code = MdvmErrorType.OUTDATED_APP_VERSION.code, traceId = "trace-1").toMdvmError()

    private val otherError = MdvmErrorResponse(code = "OTHER_ERROR").toMdvmError()

    @Before
    fun before() {
        closeable = MockitoAnnotations.openMocks(this)
        subject = OutdatedAppVersionHandlingMdvmInteractor(appVersionOutdatedStore, delegate)
    }

    @After
    fun after() {
        closeable.close()
    }

    @Test
    fun `marks the app version outdated, with error code and trace ID, when delegate returns OUTDATED_APP_VERSION`() = coroutineRule.runTest {
        val result = ApiResult.Failure(outdatedAppVersionError)
        whenever(delegate.mdvmRegistration(forceRenewal = true)).thenReturn(result)

        val actual = subject.mdvmRegistration(forceRenewal = true)

        assertEquals(result, actual)
        assertEquals(
            AppVersionOutdatedBlock(errorCode = "OUTDATED_APP_VERSION", traceId = "trace-1"),
            appVersionOutdatedStore.blockFlow.value,
        )
    }

    @Test
    fun `does not mark the app version outdated when delegate returns another error`() = coroutineRule.runTest {
        val result = ApiResult.Failure(otherError)
        whenever(delegate.mdvmRegistration()).thenReturn(result)

        val actual = subject.mdvmRegistration()

        assertEquals(result, actual)
        assertNull(appVersionOutdatedStore.blockFlow.value)
    }

    @Test
    fun `does not mark the app version outdated when delegate returns Success`() = coroutineRule.runTest {
        val result = ApiResult.Success(
            MdvmRegistration(
                mdvm_wi_id = "test-wi-id",
                mdvm_token = "test-mdvm-token",
                wi_mdvm_auth_keys_alias = "test-key-alias",
            )
        )
        whenever(delegate.mdvmRegistration()).thenReturn(result)

        val actual = subject.mdvmRegistration()

        assertEquals(result, actual)
        assertNull(appVersionOutdatedStore.blockFlow.value)
    }
}
