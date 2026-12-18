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

package org.sprind.wallet.commonfeature.debug

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.sprind.wallet.networklogic.mdvm.model.error.MdvmErrorType
import org.sprind.wallet.networklogic.mdvm.model.error.category

class MdvmErrorSimulationStoreImplTest {

    private val subject = MdvmErrorSimulationStoreImpl()

    @Test
    fun `nothing is armed at first`() {
        assertNull(subject.armedError)
        assertNull(subject.take())
    }

    @Test
    fun `an armed error is kept until taken, and taking it switches the simulation off`() {
        subject.arm(MdvmErrorType.DEVICE_VULNERABLE_UNFIXABLE)

        assertEquals(MdvmErrorType.DEVICE_VULNERABLE_UNFIXABLE, subject.armedError)
        assertEquals(MdvmErrorType.DEVICE_VULNERABLE_UNFIXABLE, subject.take())
        assertNull(subject.armedError)
        assertNull(subject.take())
    }

    @Test
    fun `arming null switches the simulation off`() {
        subject.arm(MdvmErrorType.CHALLENGE_EXPIRED)

        subject.arm(null)

        assertNull(subject.armedError)
    }

    @Test
    fun `every WD-2536 error can be armed and has a category`() {
        assertEquals(11, simulatableMdvmErrors.toSet().size)
        simulatableMdvmErrors.forEach { error ->
            subject.arm(error)
            assertEquals(error, subject.take())
            assertNotNull(error.code, error.category)
        }
    }
}
