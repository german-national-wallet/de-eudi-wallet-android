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

import eu.europa.ec.uilogic.mvi.MviViewModel
import eu.europa.ec.uilogic.mvi.ViewEvent
import eu.europa.ec.uilogic.mvi.ViewSideEffect
import eu.europa.ec.uilogic.mvi.ViewState
import org.koin.android.annotation.KoinViewModel
import org.sprind.wallet.businesslogic.config.debugConfigAvailable
import org.sprind.wallet.commonfeature.debug.MdvmErrorSimulationStore
import org.sprind.wallet.commonfeature.debug.simulatableMdvmErrors
import org.sprind.wallet.networklogic.mdvm.model.error.MdvmErrorType

/**
 * @property errors the errors that can be armed, in the order they are shown.
 * @property armedError the error the next MDVM request fails with, or null when the simulation
 *   is off.
 */
data class State(
    val errors: List<MdvmErrorType>,
    val armedError: MdvmErrorType?,
) : ViewState

sealed class Event : ViewEvent {
    /** Arms [error] for the next MDVM request, or switches the simulation off when null. */
    data class OnArm(val error: MdvmErrorType?) : Event()

    /** Re-reads the armed error, which an MDVM request may have taken in the meantime. */
    data object OnResume : Event()
}

sealed class Effect : ViewSideEffect

/**
 * The MDVM errors screen of the debug menu (dev and sandbox only): arms an MDVM error so the
 * next MDVM request fails with it, so testers can review each error screen (WD-5500).
 */
@KoinViewModel
class MdvmErrorsViewModel(
    private val simulationStore: MdvmErrorSimulationStore,
) : MviViewModel<Event, State, Effect>() {

    init {
        // The menu entry is hidden outside dev and sandbox; fail closed if the screen is reached anyway.
        @Suppress("SimplifyBooleanWithConstants", "KotlinConstantConditions")
        check(debugConfigAvailable) { "Never simulate MDVM errors in production!" }
    }

    override fun setInitialState(): State =
        State(errors = simulatableMdvmErrors, armedError = simulationStore.armedError)

    override fun handleEvents(event: Event) = when (event) {
        is Event.OnArm -> {
            simulationStore.arm(event.error)
            setState { copy(armedError = event.error) }
        }

        is Event.OnResume -> setState { copy(armedError = simulationStore.armedError) }
    }
}
