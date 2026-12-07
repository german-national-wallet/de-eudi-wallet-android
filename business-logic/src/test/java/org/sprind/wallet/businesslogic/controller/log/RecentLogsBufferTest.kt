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

package org.sprind.wallet.businesslogic.controller.log

import android.util.Log
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant
import kotlin.time.TestTimeSource

class RecentLogsBufferTest {

    private class FakeClock(var now: Instant = Instant.fromEpochSeconds(1_800_000_000)) : Clock {
        val timeSource = TestTimeSource()
        override fun now(): Instant = now
        fun advance(duration: Duration) {
            now += duration
            timeSource += duration
        }
    }

    private val clock = FakeClock()

    private fun buffer(
        maxMessageLength: Int = RecentLogsBuffer.DEFAULT_MAX_MESSAGE_LENGTH,
        maxTotalLength: Int = RecentLogsBuffer.DEFAULT_MAX_TOTAL_LENGTH,
    ) = RecentLogsBuffer(
        clock = clock,
        timeSource = clock.timeSource,
        maxMessageLength = maxMessageLength,
        maxTotalLength = maxTotalLength,
    )

    @Test
    fun `snapshot returns the last five minutes in order and keeps them`() {
        val subject = buffer()

        subject.append(Log.DEBUG, "Tag", "old")
        clock.advance(241.seconds)
        subject.append(Log.DEBUG, "Tag", "first")
        clock.advance(59.seconds)
        subject.append(Log.ERROR, "Tag", "second")
        clock.advance(1.seconds)

        assertEquals(listOf("first", "second"), subject.snapshot().map { it.message })
        assertEquals(listOf("first", "second"), subject.snapshot().map { it.message })
    }

    @Test
    fun `entries older than five minutes are evicted although the buffer is not full`() {
        val subject = buffer()
        subject.append(Log.ERROR, "Tag", "stale")

        clock.advance(RecentLogsBuffer.DEFAULT_MAX_AGE + 1.seconds)

        assertTrue(subject.snapshot().isEmpty())
    }

    @Test
    fun `append keeps at most the newest thousand entries`() {
        val subject = buffer()

        repeat(RecentLogsBuffer.DEFAULT_MAX_ENTRIES + 1) { subject.append(Log.DEBUG, "Tag", "$it") }

        val entries = subject.snapshot()
        assertEquals(RecentLogsBuffer.DEFAULT_MAX_ENTRIES, entries.size)
        assertEquals("1", entries.first().message)
    }

    @Test
    fun `append truncates a message above the length cap`() {
        val subject = buffer(maxMessageLength = 4)

        subject.append(Log.DEBUG, "Tag", "abcdefgh")

        assertEquals("abcd" + RecentLogsBuffer.TRUNCATED_SUFFIX, subject.snapshot().single().message)
    }

    @Test
    fun `the oldest entries go once the messages exceed the total length`() {
        val subject = buffer(maxTotalLength = 10)

        listOf("aaaa", "bbbb", "cccc").forEach { subject.append(Log.DEBUG, "Tag", it) }

        assertEquals(listOf("bbbb", "cccc"), subject.snapshot().map { it.message })
    }
    @Test
    fun `a wall clock change does not move the retention window`() {
        val subject = buffer()
        subject.append(Log.ERROR, "Tag", "kept")

        clock.now -= 1.hours
        subject.append(Log.ERROR, "Tag", "after the change")

        assertEquals(listOf("kept", "after the change"), subject.snapshot().map { it.message })

        clock.now -= 1.hours
        clock.timeSource += RecentLogsBuffer.DEFAULT_MAX_AGE + 1.seconds

        assertTrue(subject.snapshot().isEmpty())
    }
}