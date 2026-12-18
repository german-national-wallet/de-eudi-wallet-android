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

package org.sprind.wallet.commonfeature.ui.error

import eu.europa.ec.resourceslogic.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.sprind.wallet.networklogic.common.NetworkFailure
import org.sprind.wallet.uilogic.component.dialog.TimeLeft
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

private val NOW = Instant.parse("2026-10-24T10:00:00Z")

class NetworkFailureDialogTest {

    private val calls = mutableListOf<String>()

    @Test
    fun `a timeout shows the slow internet dialog, whose button retries`() {
        val config = NetworkFailure.Timeout.toConfig()

        assertEquals(R.string.global_timeout_slow_internet_error_title, config.titleRes)
        assertEquals(R.string.global_timeout_slow_internet_error_paragraph, config.bodyTextRes)
        assertTrue(config.bodyTextArgs.isEmpty())
        assertEquals(R.string.global_timeout_slow_internet_error_prim_button, config.primaryButtonTextRes)
        assertNull(config.primaryButtonEnabledAt)
        assertNull(config.secondaryButtonTextRes)
        assertNull(config.errorCode)
        assertNull(config.traceId)

        config.onPrimaryButtonClick()
        config.onDismiss()
        assertEquals(listOf("retry", "dismiss"), calls)
    }

    @Test
    fun `a rate limit counts down to retrying in the body, and can be cancelled`() {
        val config = NetworkFailure.RateLimited(NOW + 5.minutes).toConfig()

        assertEquals(R.string.global_server_busy_title, config.titleRes)
        assertEquals(R.string.global_timeout_too_many_requests_paragraph_dev, config.bodyTextRes)
        assertEquals(listOf(TimeLeft(until = NOW + 5.minutes)), config.bodyTextArgs)
        assertEquals(NOW + 5.minutes, config.primaryButtonEnabledAt)
        assertEquals(R.string.global_timeout_slow_internet_error_prim_button, config.primaryButtonTextRes)
        assertEquals(R.string.global_cancel_button, config.secondaryButtonTextRes)
        assertNull(config.errorCode)
        assertNull(config.traceId)

        config.onPrimaryButtonClick()
        config.onSecondaryButtonClick()
        config.onDismiss()
        assertEquals(listOf("retry", "dismiss", "dismiss"), calls)
    }

    @Test
    fun `a rate limit without a retry time falls back to the generic error, whose button retries`() {
        val config = NetworkFailure.RateLimited(retryAt = null).toConfig()

        assertEquals(R.string.global_error_title, config.titleRes)
        assertEquals(R.string.global_error_paragraph, config.bodyTextRes)
        assertTrue(config.bodyTextArgs.isEmpty())
        assertNull(config.primaryButtonEnabledAt)

        config.onPrimaryButtonClick()
        assertEquals(listOf("retry"), calls)
    }

    private fun NetworkFailure.toConfig() = toErrorDialogConfig(
        onRetry = { calls += "retry" },
        onDismiss = { calls += "dismiss" },
    )
}
