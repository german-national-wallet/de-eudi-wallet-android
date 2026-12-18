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

package org.sprind.wallet.dashboardfeature.ui.settings.ratelimits

import eu.europa.ec.uilogic.mvi.MviViewModel
import eu.europa.ec.uilogic.mvi.ViewEvent
import eu.europa.ec.uilogic.mvi.ViewSideEffect
import eu.europa.ec.uilogic.mvi.ViewState
import org.koin.android.annotation.KoinViewModel
import org.sprind.wallet.businesslogic.config.FakeRateLimit
import org.sprind.wallet.businesslogic.config.FakeRateLimitController
import org.sprind.wallet.businesslogic.config.FakeRateLimitTarget
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * @property fakeRateLimit The fake HTTP 429 being set up.
 * @property armedFakeRateLimit The fake HTTP 429 waiting for its request, or `null`.
 */
data class State(
    val fakeRateLimit: FakeRateLimit = FakeRateLimit(FakeRateLimitTarget.MDVM, retryAfter = 30.seconds),
    val armedFakeRateLimit: FakeRateLimit? = null,
) : ViewState

sealed class Event : ViewEvent {
    data class OnFakeRateLimitTargetSelected(val target: FakeRateLimitTarget) : Event()

    /** `null` for a fake 429 without `Retry-After`. */
    data class OnFakeRateLimitRetryAfterSelected(val retryAfter: Duration?) : Event()
    data object OnArmFakeRateLimit : Event()
    data object OnDisarmFakeRateLimit : Event()

    /** The screen is shown again: the armed fake may have been used meanwhile. */
    data object OnResume : Event()
}

sealed class Effect : ViewSideEffect

/**
 * The rate limits screen of the debug menu (dev and sandbox only): arms a fake HTTP 429 for the
 * next request to a chosen service, so testers can see the rate-limit dialog in the real flows
 * (WD-5474).
 */
@KoinViewModel
class RateLimitsViewModel(
    private val fakeRateLimitController: FakeRateLimitController,
) : MviViewModel<Event, State, Effect>() {

    // A fake armed earlier preselects its choices, so they match the "Armed: ..." text.
    override fun setInitialState(): State = fakeRateLimitController.armed.let { armed ->
        if (armed == null) State() else State(fakeRateLimit = armed, armedFakeRateLimit = armed)
    }

    override fun handleEvents(event: Event) = when (event) {
        is Event.OnFakeRateLimitTargetSelected -> setState {
            copy(fakeRateLimit = fakeRateLimit.copy(target = event.target))
        }

        is Event.OnFakeRateLimitRetryAfterSelected -> setState {
            copy(fakeRateLimit = fakeRateLimit.copy(retryAfter = event.retryAfter))
        }

        Event.OnArmFakeRateLimit -> {
            fakeRateLimitController.arm(viewState.value.fakeRateLimit)
            refreshArmed()
        }

        Event.OnDisarmFakeRateLimit -> {
            fakeRateLimitController.disarm()
            refreshArmed()
        }

        Event.OnResume -> refreshArmed()
    }

    private fun refreshArmed() = setState {
        copy(armedFakeRateLimit = fakeRateLimitController.armed)
    }
}
