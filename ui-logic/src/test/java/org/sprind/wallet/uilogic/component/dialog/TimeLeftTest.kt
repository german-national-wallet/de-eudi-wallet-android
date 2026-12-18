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

package org.sprind.wallet.uilogic.component.dialog

import org.junit.Test
import kotlin.test.assertEquals
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.nanoseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

private val NOW = Instant.parse("2026-10-24T10:00:00Z")

class TimeLeftTest {

    @Test
    fun `the seconds left round up`() {
        assertEquals(1, secondsLeftAfter(1.milliseconds))
        assertEquals(1, secondsLeftAfter(1.seconds))
        assertEquals(30, secondsLeftAfter(29.5.seconds))
        assertEquals(90, secondsLeftAfter(90.seconds))
        assertEquals(3600, secondsLeftAfter(60.minutes))
    }

    @Test
    fun `no seconds are left once the wait is over`() {
        assertEquals(0, secondsLeftAfter(Duration.ZERO))
        assertEquals(0, secondsLeftAfter((-1).minutes))
    }

    @Test
    fun `a wait longer than an hour reads as an hour`() {
        assertEquals(3600, secondsLeftAfter(61.minutes))
        assertEquals(3600, secondsLeftAfter(1.days))
    }

    @Test
    fun `the time left is shown as minutes and seconds`() {
        assertEquals("0:00", formatTimeLeft(0))
        assertEquals("0:10", formatTimeLeft(10))
        assertEquals("0:59", formatTimeLeft(59))
        assertEquals("1:00", formatTimeLeft(60))
        assertEquals("1:30", formatTimeLeft(90))
        assertEquals("60:00", formatTimeLeft(3600))
    }

    @Test
    fun `the next tick is when the seconds left next change`() {
        assertEquals(300.milliseconds, (NOW + 4.3.seconds).untilNextTick(NOW))
        assertEquals(1.seconds, (NOW + 4.seconds).untilNextTick(NOW))
        assertEquals(1.milliseconds, (NOW + 1.milliseconds).untilNextTick(NOW))
        assertEquals(1.seconds, (NOW + 2.minutes).untilNextTick(NOW))
    }

    @Test
    fun `each tick lands where the time left changes, down to zero`() {
        var now = NOW
        val until = NOW + 1.minutes + 1.5.seconds
        val shown = mutableListOf<Int>()
        while (true) {
            shown += until.secondsLeft(now)
            val next = until.untilNextTick(now)
            if (next == Duration.ZERO) break
            now += next
        }
        assertEquals((62 downTo 0).toList(), shown)
    }

    @Test
    fun `there is no next tick once the wait is over`() {
        assertEquals(Duration.ZERO, NOW.untilNextTick(NOW))
        assertEquals(Duration.ZERO, (NOW - 1.seconds).untilNextTick(NOW))
    }

    @Test
    fun `under a millisecond left still ticks once more, so the wait ends`() {
        val until = NOW + 500.nanoseconds
        assertEquals(1, until.secondsLeft(NOW))
        assertEquals(500.nanoseconds, until.untilNextTick(NOW))
        assertEquals(0, until.secondsLeft(until))
    }

    private fun secondsLeftAfter(wait: Duration) = (NOW + wait).secondsLeft(NOW)
}
