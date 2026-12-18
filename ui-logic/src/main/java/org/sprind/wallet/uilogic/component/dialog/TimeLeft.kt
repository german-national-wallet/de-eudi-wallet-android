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

import java.util.Locale
import kotlin.math.ceil
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.nanoseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.DurationUnit
import kotlin.time.Instant

private const val SECONDS_PER_MINUTE = 60

/**
 * A format argument for the time left until [until], as in the rate-limit dialog's "Please try
 * again in 0:10." (Figma section "429"). It is resolved when the text is shown, as `m:ss`
 * ([formatTimeLeft]), and counts down each second while the dialog is up.
 */
data class TimeLeft(val until: Instant)

/**
 * The whole seconds left from [now] until this instant, rounded up so the user is never told the
 * wait is over before it is: 0 only once it has passed. `Retry-After` is capped at an hour, so a
 * time further away is shown as an hour.
 */
internal fun Instant.secondsLeft(now: Instant): Int {
    val left = (this - now).coerceIn(minimumValue = Duration.ZERO, maximumValue = 1.hours)
    return ceil(left.toDouble(DurationUnit.SECONDS)).toInt()
}

/** [seconds] as `m:ss`, the format of the rate-limit dialog: "0:10", "1:30", "60:00". */
internal fun formatTimeLeft(seconds: Int): String =
    String.format(Locale.ROOT, "%d:%02d", seconds / SECONDS_PER_MINUTE, seconds % SECONDS_PER_MINUTE)

/**
 * How long from [now] until [secondsLeft] next changes, that is until the next whole second left;
 * [Duration.ZERO] once the wait is over. With 4.3 s left it reads "0:05" for another 0.3 s.
 */
internal fun Instant.untilNextTick(now: Instant): Duration {
    val left = this - now
    if (left <= Duration.ZERO) return Duration.ZERO
    val intoSecond = left.inWholeNanoseconds % 1.seconds.inWholeNanoseconds
    return if (intoSecond == 0L) 1.seconds else intoSecond.nanoseconds
}
