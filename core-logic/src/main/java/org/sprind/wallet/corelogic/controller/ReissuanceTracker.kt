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

package org.sprind.wallet.corelogic.controller

import androidx.annotation.VisibleForTesting
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.ComparableTimeMark
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

/**
 * Re-issuances still running. wallet-core finishes one even after its collector has gone, and then
 * deletes the document it replaces, so a presentation must not pick documents meanwhile.
 */
class ReissuanceTracker(
    private val timeSource: TimeSource.WithComparableMarks = TimeSource.Monotonic,
) {
    class Token internal constructor()

    private val inFlight = MutableStateFlow<Map<Token, ComparableTimeMark>>(emptyMap())

    @get:VisibleForTesting
    internal val waiters: StateFlow<Int> get() = inFlight.subscriptionCount

    fun begin(): Token {
        val token = Token()
        inFlight.update { it + (token to timeSource.markNow()) }
        return token
    }

    fun end(token: Token) {
        inFlight.update { it - token }
    }

    /**
     * Suspends until no re-issuance runs. One older than [maxWait] counts as hung and is dropped.
     *
     * @return false if it gave up on a re-issuance, including one it dropped as hung.
     */
    suspend fun awaitIdle(maxWait: Duration = MAX_WAIT): Boolean {
        var dropped = dropOlderThan(maxWait)
        val youngest = inFlight.value.values.maxOrNull() ?: return !dropped
        withTimeoutOrNull(maxWait - youngest.elapsedNow()) {
            inFlight.first { running -> running.values.all { it.elapsedNow() >= maxWait } }
        }
        dropped = dropOlderThan(maxWait) || dropped
        return !dropped && inFlight.value.isEmpty()
    }

    /** @return true if it dropped any re-issuance. */
    private fun dropOlderThan(maxWait: Duration): Boolean {
        var dropped = false
        inFlight.update { running ->
            running.filterValues { it.elapsedNow() < maxWait }.also { dropped = it.size < running.size }
        }
        return dropped
    }

    private companion object {
        val MAX_WAIT = 30.seconds
    }
}
