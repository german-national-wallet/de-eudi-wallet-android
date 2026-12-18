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

package org.sprind.wallet.networklogic.mdvm.model.error

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MdvmErrorCategoryTest {

    private fun parse(code: String) = MdvmErrorResponse(code = code).toMdvmErrorType()

    @Test
    fun `the plausibility codes parse to their constants`() {
        mapOf(
            "OUTDATED_OS_VERSION" to MdvmErrorType.OUTDATED_OS_VERSION,
            "OUTDATED_PATCH_LEVEL" to MdvmErrorType.OUTDATED_PATCH_LEVEL,
            "DEVICE_VULNERABLE_FIXABLE" to MdvmErrorType.DEVICE_VULNERABLE_FIXABLE,
            "DEVICE_VULNERABLE_UNFIXABLE" to MdvmErrorType.DEVICE_VULNERABLE_UNFIXABLE,
            "INVALID_BOOTLOADER_STATE" to MdvmErrorType.INVALID_BOOTLOADER_STATE,
            "SECURITY_VIOLATION" to MdvmErrorType.SECURITY_VIOLATION,
            "CHALLENGE_EXPIRED" to MdvmErrorType.CHALLENGE_EXPIRED,
        ).forEach { (code, expected) -> assertEquals(code, expected, parse(code)) }
    }

    @Test
    fun `the plausibility codes are registered on register and renewal`() {
        val codes = listOf(
            MdvmErrorType.OUTDATED_OS_VERSION,
            MdvmErrorType.OUTDATED_PATCH_LEVEL,
            MdvmErrorType.DEVICE_VULNERABLE_FIXABLE,
            MdvmErrorType.DEVICE_VULNERABLE_UNFIXABLE,
            MdvmErrorType.INVALID_BOOTLOADER_STATE,
            MdvmErrorType.SECURITY_VIOLATION,
            MdvmErrorType.CHALLENGE_EXPIRED,
        )
        listOf(MdvmEndpoint.REGISTER, MdvmEndpoint.RENEWAL).forEach { endpoint ->
            assertTrue(endpoint.name, endpoint.errorCodes.toList().containsAll(codes))
        }
    }

    @Test
    fun `each MDVM error maps to the category of its screen`() {
        mapOf(
            MdvmErrorType.OUTDATED_APP_VERSION to MdvmErrorCategory.APP_UPDATE_REQUIRED,
            MdvmErrorType.OUTDATED_PATCH_LEVEL to MdvmErrorCategory.DEVICE_UPDATE_REQUIRED,
            MdvmErrorType.OUTDATED_OS_VERSION to MdvmErrorCategory.DEVICE_UPDATE_REQUIRED,
            MdvmErrorType.DEVICE_VULNERABLE_FIXABLE to MdvmErrorCategory.DEVICE_UPDATE_REQUIRED,
            MdvmErrorType.CHALLENGE_EXPIRED to MdvmErrorCategory.TRANSIENT,
            MdvmErrorType.DB_UNAVAILABLE to MdvmErrorCategory.TRANSIENT,
            MdvmErrorType.HSM_UNAVAILABLE to MdvmErrorCategory.TRANSIENT,
            MdvmErrorType.DEVICE_VULNERABLE_UNFIXABLE to MdvmErrorCategory.DEVICE_UNUSABLE,
            MdvmErrorType.INVALID_BOOTLOADER_STATE to MdvmErrorCategory.DEVICE_UNUSABLE,
            MdvmErrorType.SECURITY_VIOLATION to MdvmErrorCategory.DEVICE_UNUSABLE,
            MdvmErrorType.ACCOUNT_REVOKED to MdvmErrorCategory.ACCOUNT_REVOKED,
        ).forEach { (type, expected) -> assertEquals(type.code, expected, type.category) }
    }

    @Test
    fun `a server-sent code categorises like its constant`() {
        assertEquals(MdvmErrorCategory.DEVICE_UNUSABLE, parse("SECURITY_VIOLATION").category)
    }

    @Test
    fun `codes without a dedicated screen have no category`() {
        listOf(
            MdvmErrorType.INTERNAL_SERVER_ERROR,
            MdvmErrorType.BAD_REQUEST,
            MdvmErrorType.CHALLENGE_VERIFICATION_FAILURE,
            MdvmErrorType.NO_INTERNET,
            MdvmErrorType.UNKNOWN,
            parse("SOME_FUTURE_CODE"),
        ).forEach { assertNull(it.code, it.category) }
    }

    @Test
    fun `only device unusable and account revoked wipe wallet data`() {
        val wiping = MdvmErrorCategory.entries.filter { it.wipesWalletData }.toSet()

        assertEquals(setOf(MdvmErrorCategory.DEVICE_UNUSABLE, MdvmErrorCategory.ACCOUNT_REVOKED), wiping)
        assertFalse(MdvmErrorCategory.TRANSIENT.wipesWalletData)
    }
}
