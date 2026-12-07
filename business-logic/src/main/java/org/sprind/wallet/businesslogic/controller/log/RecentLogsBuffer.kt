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

import kotlin.time.Clock
import kotlin.time.ComparableTimeMark
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant
import kotlin.time.TimeSource

/**
 * @property priority An [android.util.Log] priority, e.g. [android.util.Log.ERROR].
 */
data class RecentLogEntry(
    val timestamp: Instant,
    val priority: Int,
    val tag: String?,
    val message: String,
)

/**
 * The logs of the last [maxAge], held in memory only so a process death discards them. They
 * leave the device only when the user sends a diagnostic report, see [snapshot].
 *
 * The oldest entries go first once there are more than [maxEntries] or their messages add up to
 * more than [maxTotalLength] characters, which bounds the heap whatever the mix of messages.
 *
 * Ages are measured on [timeSource], so a change of the wall clock cannot stretch [maxAge];
 * [clock] only stamps the entries.
 */
class RecentLogsBuffer(
    private val clock: Clock,
    private val timeSource: TimeSource.WithComparableMarks = TimeSource.Monotonic,
    private val maxAge: Duration = DEFAULT_MAX_AGE,
    private val maxEntries: Int = DEFAULT_MAX_ENTRIES,
    private val maxMessageLength: Int = DEFAULT_MAX_MESSAGE_LENGTH,
    private val maxTotalLength: Int = DEFAULT_MAX_TOTAL_LENGTH,
) {

    private class Retained(val mark: ComparableTimeMark, val entry: RecentLogEntry)

    private val entries = ArrayDeque<Retained>()
    private var totalLength = 0

    fun append(priority: Int, tag: String?, message: String) {
        val text = if (message.length > maxMessageLength) {
            message.take(maxMessageLength) + TRUNCATED_SUFFIX
        } else {
            message
        }
        // Stamped under the lock, so the deque stays in time order and eviction can stop at the head.
        synchronized(entries) {
            val entry = RecentLogEntry(timestamp = clock.now(), priority = priority, tag = tag, message = text)
            entries.addLast(Retained(timeSource.markNow(), entry))
            totalLength += text.length
            evict()
        }
    }

    /**
     * Returns the retained entries, oldest first. They stay until they age out, so a report
     * that fails to export loses nothing and a later report still has the context.
     */
    fun snapshot(): List<RecentLogEntry> = synchronized(entries) {
        evict()
        entries.map { it.entry }
    }

    private fun evict() {
        while (entries.isNotEmpty() && (
                entries.first().mark.elapsedNow() > maxAge ||
                    entries.size > maxEntries ||
                    totalLength > maxTotalLength
                )
        ) {
            totalLength -= entries.removeFirst().entry.message.length
        }
    }

    companion object {
        val DEFAULT_MAX_AGE: Duration = 5.minutes
        const val DEFAULT_MAX_ENTRIES = 1000
        const val DEFAULT_MAX_MESSAGE_LENGTH = 8 * 1024
        const val DEFAULT_MAX_TOTAL_LENGTH = 512 * 1024
        const val TRUNCATED_SUFFIX = " [truncated]"
    }
}