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

import timber.log.Timber

/**
 * Feeds every log record, at every priority, into the [RecentLogsBuffer], except those logged
 * inside [excluding].
 */
class RecentLogsTree(private val buffer: RecentLogsBuffer) : Timber.Tree() {

    // No need for t: Timber has already appended its stack trace to message.
    override fun log(priority: Int, tag: String?, message: String, t: Throwable?) {
        if (excluded.get() == true) return
        buffer.append(priority = priority, tag = tag, message = message)
    }

    companion object {
        private val excluded = ThreadLocal<Boolean>()

        /**
         * Runs [block] with its log records kept out of the buffer, for logs that are not
         * redacted, such as wallet-core's. Timber hands a record to the trees on the logging
         * thread, so a thread-local flag is enough.
         */
        fun <T> excluding(block: () -> T): T {
            val previous = excluded.get()
            excluded.set(true)
            try {
                return block()
            } finally {
                if (previous == null) excluded.remove() else excluded.set(previous)
            }
        }
    }
}