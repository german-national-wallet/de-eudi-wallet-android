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

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Duration.Companion.seconds

@OptIn(ExperimentalCoroutinesApi::class)
class ReissuanceTrackerTest {

    @Test
    fun `nothing to wait for when no re-issuance runs`() = runTest {
        val tracker = ReissuanceTracker(testScheduler.timeSource)

        assertTrue(tracker.awaitIdle(MAX_WAIT))
    }

    @Test
    fun `waits until the running re-issuance ends`() = runTest {
        val tracker = ReissuanceTracker(testScheduler.timeSource)
        val reissuance = tracker.begin()

        val idle = async { tracker.awaitIdle(MAX_WAIT) }
        advanceTimeBy(5.seconds)
        runCurrent()
        assertFalse(idle.isCompleted)

        tracker.end(reissuance)
        assertTrue(idle.await())
        assertEquals(5.seconds.inWholeMilliseconds, testScheduler.currentTime)
    }

    @Test
    fun `stops waiting once the re-issuance has run for the longest wait`() = runTest {
        val tracker = ReissuanceTracker(testScheduler.timeSource)
        tracker.begin()
        advanceTimeBy(20.seconds)

        assertFalse(tracker.awaitIdle(MAX_WAIT))
        assertEquals(MAX_WAIT.inWholeMilliseconds, testScheduler.currentTime)
    }

    @Test
    fun `a re-issuance older than the longest wait is dropped without waiting and reported once`() = runTest {
        val tracker = ReissuanceTracker(testScheduler.timeSource)
        tracker.begin()
        advanceTimeBy(MAX_WAIT)
        val start = testScheduler.currentTime

        assertFalse(tracker.awaitIdle(MAX_WAIT))
        assertEquals(start, testScheduler.currentTime)
        assertTrue(tracker.awaitIdle(MAX_WAIT))
    }

    @Test
    fun `a hung re-issuance does not hold back the wait for a newer one`() = runTest {
        val tracker = ReissuanceTracker(testScheduler.timeSource)
        tracker.begin()
        advanceTimeBy(MAX_WAIT)
        assertFalse(tracker.awaitIdle(MAX_WAIT))
        val newer = tracker.begin()

        val idle = async { tracker.awaitIdle(MAX_WAIT) }
        advanceTimeBy(2.seconds)
        runCurrent()
        assertFalse(idle.isCompleted)
        tracker.end(newer)

        assertTrue(idle.await())
    }

    @Test
    fun `a re-issuance that turns hung while waiting for another is reported`() = runTest {
        val tracker = ReissuanceTracker(testScheduler.timeSource)
        tracker.begin()
        advanceTimeBy(25.seconds)
        val newer = tracker.begin()

        val idle = async { tracker.awaitIdle(MAX_WAIT) }
        advanceTimeBy(10.seconds)
        tracker.end(newer)

        assertFalse(idle.await())
    }

    private companion object {
        val MAX_WAIT = 30.seconds
    }
}
