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

package eu.europa.ec.corelogic.controller

import android.net.Uri
import android.util.Log
import eu.europa.ec.businesslogic.BuildConfig
import eu.europa.ec.businesslogic.controller.log.LogController
import eu.europa.ec.eudi.wallet.logging.Logger
import org.junit.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.verify
import org.sprind.wallet.businesslogic.controller.log.RecentLogsBuffer
import org.sprind.wallet.businesslogic.controller.log.RecentLogsTree
import timber.log.Timber
import kotlin.test.assertEquals
import kotlin.time.Clock

class WalletCoreLogControllerTest {

    private val logController: LogController = mock()

    @Test
    fun `dev and sandbox add info and errors to the report unredacted`() {
        listOf(BuildConfig.FLAVOR_NAME_DEV, BuildConfig.FLAVOR_NAME_SANDBOX).forEach { flavor ->
            val buffer = RecentLogsBuffer(Clock.System)
            val subject = WalletCoreLogControllerImpl(logController, buffer, flavor)

            subject.log(record(Logger.LEVEL_DEBUG, "debug"))
            subject.log(record(Logger.LEVEL_INFO, "data: $CREDENTIAL at $URL"))

            val entry = buffer.snapshot().single()
            assertEquals(Log.INFO, entry.priority)
            assertEquals("OpenId4VciManager", entry.tag)
            assertEquals("data: $CREDENTIAL at $URL", entry.message)
        }
    }

    @Test
    fun `staging and production add only redacted errors to the report`() {
        listOf(BuildConfig.FLAVOR_NAME_STAGING, BuildConfig.FLAVOR_NAME_PRODUCTION).forEach { flavor ->
            val buffer = RecentLogsBuffer(Clock.System)
            val subject = WalletCoreLogControllerImpl(logController, buffer, flavor)

            subject.log(record(Logger.LEVEL_INFO, "Issued credential data: $CREDENTIAL"))
            subject.log(record(Logger.LEVEL_ERROR, "Claim not found: age_over_18, data: $CREDENTIAL at $URL"))

            assertEquals(
                listOf("Claim not found: age_over_18, data: REDACTED at https://verifier.example/REDACTED"),
                buffer.snapshot().map { it.message },
            )
        }
    }

    @Test
    fun `records still reach the app logger when the report keeps no logs`() {
        val subject = WalletCoreLogControllerImpl(logController, recentLogsBuffer = null)

        subject.log(record(Logger.LEVEL_INFO, "info"))

        verify(logController).i(eq("OpenId4VciManager"), any())
    }

    @Test
    fun `a record reaches the report once, not also through the app log`() {
        val buffer = RecentLogsBuffer(Clock.System)
        Timber.plant(RecentLogsTree(buffer))
        try {
            val subject = WalletCoreLogControllerImpl(TimberLogController(), buffer, BuildConfig.FLAVOR_NAME_DEV)

            subject.log(record(Logger.LEVEL_INFO, "info"))

            assertEquals(listOf("info"), buffer.snapshot().map { it.message })
        } finally {
            Timber.uprootAll()
        }
    }

    /** Logs through Timber, as the app's LogController does, without its file and logcat setup. */
    private class TimberLogController : LogController {
        override fun d(tag: String, message: () -> String) = Timber.tag(tag).d(message())
        override fun e(tag: String, message: () -> String) = Timber.tag(tag).e(message())
        override fun e(tag: String, exception: Throwable) = Timber.tag(tag).e(exception)
        override fun w(tag: String, message: () -> String) = Timber.tag(tag).w(message())
        override fun i(tag: String, message: () -> String) = Timber.tag(tag).i(message())
        override fun retrieveLogFileUris(): List<Uri> = emptyList()
    }

    private fun record(level: Int, message: String) =
        Logger.Record(level = level, message = message, sourceClassName = "OpenId4VciManager")

    private companion object {
        const val CREDENTIAL = "eyJ4NWMiOlsiTUlJRG9qQ0NBd09nQXdJQkFnSVFXZHd0UE5EVG5aM2VhNytQSjBPaE5qQUtC"
        const val URL = "https://verifier.example/presentations/2a03271c-d9e1-46d6-990e-564938911255/oid4vp"
    }
}