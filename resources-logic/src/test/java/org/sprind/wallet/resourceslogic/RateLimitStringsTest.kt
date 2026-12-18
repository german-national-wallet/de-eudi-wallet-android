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

package org.sprind.wallet.resourceslogic

import android.content.Context
import android.content.res.Configuration
import androidx.test.core.app.ApplicationProvider
import eu.europa.ec.resourceslogic.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Locale

/**
 * Guards the rate-limit dialog body against a Figma re-export (WD-5474).
 *
 * `global_timeout_too_many_requests_paragraph_dev` lives in the generated `string_figma.xml`. The
 * app fills its placeholder with already formatted text (the time left, `m:ss`), so it must be `%1$s`: the
 * `%1$d` of the WD-5229 export throws `IllegalFormatConversionException` when the dialog is shown,
 * crashing the app on any 429 with a `Retry-After`. If a re-export brings it back, fix the text in
 * Figma rather than only here.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class RateLimitStringsTest {

    private val locales = listOf(Locale.ENGLISH, Locale.GERMAN)

    @Test
    fun `rate limit paragraph takes the wait time as a string`() {
        locales.forEach { locale ->
            val text = contextFor(locale).getString(R.string.global_timeout_too_many_requests_paragraph_dev)

            assertTrue(
                "$locale rate limit paragraph must use a single %1\$s placeholder, was: $text",
                PLACEHOLDER.findAll(text).map { it.value }.toList() == listOf("%1\$s"),
            )
        }
    }

    @Test
    fun `rate limit paragraph shows the formatted wait time`() {
        locales.forEach { locale ->
            val text = contextFor(locale)
                .getString(R.string.global_timeout_too_many_requests_paragraph_dev, WAIT_TIME)

            assertTrue("$locale rate limit paragraph lost the wait time: $text", WAIT_TIME in text)
        }
    }

    @Test
    fun `rate limit paragraph reads naturally with the time left`() {
        val expected = mapOf(
            Locale.ENGLISH to "Please try again in **0:10**.",
            Locale.GERMAN to "Versuche es bitte in **0:10** erneut.",
        )
        expected.forEach { (locale, text) ->
            assertEquals(
                text,
                contextFor(locale).getString(R.string.global_timeout_too_many_requests_paragraph_dev, WAIT_TIME),
            )
        }
    }

    private fun contextFor(locale: Locale): Context {
        val base = ApplicationProvider.getApplicationContext<Context>()
        val configuration = Configuration(base.resources.configuration).apply { setLocale(locale) }
        return base.createConfigurationContext(configuration)
    }

    private companion object {
        const val WAIT_TIME = "0:10"

        /** Any format specifier, as in [java.util.Formatter], other than `%%` and `%n`. */
        val PLACEHOLDER = Regex("""%(\d+\$)?[-#+ 0,(<]*\d*(\.\d+)?[a-mo-zA-Z]""")
    }
}
