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

package org.sprind.wallet.commonfeature.ui.error

import eu.europa.ec.resourceslogic.R
import org.junit.Test
import org.sprind.wallet.networklogic.mdvm.model.error.MdvmErrorCategory
import org.sprind.wallet.networklogic.mdvm.model.error.MdvmErrorType
import org.sprind.wallet.networklogic.mdvm.model.error.category
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TransientMdvmErrorDialogTest {

    @Test
    fun `a transient error gets the generic sheet with its code and trace ID`() {
        var clicked = false

        val config = assertNotNull(
            transientMdvmErrorDialogConfig(MdvmErrorType.DB_UNAVAILABLE, TRACE_ID) { clicked = true }
        )

        assertEquals(R.string.global_error_title, config.titleRes)
        assertEquals(R.string.global_error_paragraph, config.bodyTextRes)
        assertEquals(R.string.app_onboarding_db_unavailable_prim_button, config.primaryButtonTextRes)
        assertEquals(MdvmErrorType.DB_UNAVAILABLE.code, config.errorCode)
        assertEquals(TRACE_ID, config.traceId)
        assertFalse(config.dismissable)
        config.onPrimaryButtonClick()
        assertTrue(clicked)
    }

    // Guards the `else` branch: a code added to the category must come with its own copy.
    @Test
    fun `every transient code has its own button copy`() {
        MdvmErrorCategory.TRANSIENT.types.forEach { type ->
            val config = assertNotNull(transientMdvmErrorDialogConfig(type, TRACE_ID) {}, type.code)
            assertNotEquals(R.string.global_error_prim_button, config.primaryButtonTextRes, type.code)
        }
    }

    @Test
    fun `a non-transient error gets no sheet`() {
        listOf(
            MdvmErrorType.OUTDATED_APP_VERSION,
            MdvmErrorType.OUTDATED_OS_VERSION,
            MdvmErrorType.SECURITY_VIOLATION,
            MdvmErrorType.ACCOUNT_REVOKED,
            MdvmErrorType.INTERNAL_SERVER_ERROR,
            MdvmErrorType.NO_INTERNET,
            MdvmErrorType.RATE_LIMITED,
            MdvmErrorType.UNKNOWN,
        ).forEach { type ->
            assertNotEquals(MdvmErrorCategory.TRANSIENT, type.category, type.code)
            assertNull(transientMdvmErrorDialogConfig(type, TRACE_ID) {}, type.code)
        }
    }

    @Test
    fun `no error type gets no sheet`() {
        assertNull(transientMdvmErrorDialogConfig(null, TRACE_ID) {})
    }

    private companion object {
        const val TRACE_ID = "trace-id"
    }
}
