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

package org.sprind.wallet.dashboardfeature.ui.settings.mdvmerrors

import eu.europa.ec.testlogic.rule.CoroutineTestRule
import org.junit.Rule
import org.junit.Test
import org.sprind.wallet.commonfeature.debug.MdvmErrorSimulationStore
import org.sprind.wallet.commonfeature.debug.simulatableMdvmErrors
import org.sprind.wallet.networklogic.mdvm.model.error.MdvmErrorType
import kotlin.test.assertEquals
import kotlin.test.assertNull

class MdvmErrorsViewModelTest {

    @get:Rule
    val coroutineRule = CoroutineTestRule()

    private val simulationStore = InMemorySimulationStore()

    private val subject by lazy { MdvmErrorsViewModel(simulationStore) }

    @Test
    fun `lists the WD-2536 errors with the simulation off at first`() {
        assertEquals(simulatableMdvmErrors, subject.viewState.value.errors)
        assertNull(subject.viewState.value.armedError)
    }

    @Test
    fun `shows the error that is already armed`() {
        simulationStore.arm(MdvmErrorType.ACCOUNT_REVOKED)

        assertEquals(MdvmErrorType.ACCOUNT_REVOKED, subject.viewState.value.armedError)
    }

    @Test
    fun `arming an error stores it, and choosing off clears it`() {
        subject.setEvent(Event.OnArm(MdvmErrorType.OUTDATED_OS_VERSION))

        assertEquals(MdvmErrorType.OUTDATED_OS_VERSION, simulationStore.armedError)
        assertEquals(MdvmErrorType.OUTDATED_OS_VERSION, subject.viewState.value.armedError)

        subject.setEvent(Event.OnArm(null))

        assertNull(simulationStore.armedError)
        assertNull(subject.viewState.value.armedError)
    }

    @Test
    fun `resuming re-reads an error an MDVM request has taken in the meantime`() {
        subject.setEvent(Event.OnArm(MdvmErrorType.DB_UNAVAILABLE))
        simulationStore.take()

        subject.setEvent(Event.OnResume)

        assertNull(subject.viewState.value.armedError)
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
