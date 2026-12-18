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

package org.sprind.wallet.networklogic.di

import eu.europa.ec.businesslogic.config.ConfigLogic
import eu.europa.ec.businesslogic.config.EnvironmentConfig
import eu.europa.ec.networklogic.di.provideBaseOkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Test
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever
import org.sprind.wallet.analyticslogic.controller.Telemetry
import org.sprind.wallet.analyticslogic.interceptor.HttpTelemetryInterceptor
import org.sprind.wallet.networklogic.common.FakeRateLimitInterceptor
import org.sprind.wallet.networklogic.common.HttpFailureInterceptor
import org.sprind.wallet.networklogic.trace.TraceContextInterceptor
import org.sprind.wallet.networklogic.utils.NetworkLogInterceptor
import kotlin.time.Clock

private const val CONNECT_TIMEOUT_SECONDS = 11L
private const val READ_TIMEOUT_SECONDS = 12L
private const val WRITE_TIMEOUT_SECONDS = 13L
private const val MILLIS_PER_SECOND = 1_000

/** WD-5524: the app's own HTTP clients derive from the base client, so its timeouts apply to all of them. */
class BaseOkHttpClientTimeoutsTest {

    @Test
    fun `base client applies the configured connect, read and write timeouts`() {
        val environmentConfig: EnvironmentConfig = mock()
        whenever(environmentConfig.connectTimeoutSeconds).thenReturn(CONNECT_TIMEOUT_SECONDS)
        whenever(environmentConfig.readTimeoutSeconds).thenReturn(READ_TIMEOUT_SECONDS)
        whenever(environmentConfig.writeTimeoutSeconds).thenReturn(WRITE_TIMEOUT_SECONDS)
        whenever(environmentConfig.certificatePinnerSpecs).thenReturn(emptyList())
        val configLogic: ConfigLogic = mock()
        whenever(configLogic.environmentConfig).thenReturn(environmentConfig)
        val telemetry: Telemetry = mock()

        val client = provideBaseOkHttpClient(
            configLogic = configLogic,
            httpTelemetryInterceptor = HttpTelemetryInterceptor(telemetry),
            networkLogInterceptor = NetworkLogInterceptor(logController = mock()),
            traceContextInterceptor = TraceContextInterceptor(telemetry = telemetry),
            httpFailureInterceptor = HttpFailureInterceptor(clock = Clock.System),
            fakeRateLimitInterceptor = FakeRateLimitInterceptor(controller = mock()) { environmentConfig },
        )

        assertEquals(CONNECT_TIMEOUT_SECONDS * MILLIS_PER_SECOND, client.connectTimeoutMillis.toLong())
        assertEquals(READ_TIMEOUT_SECONDS * MILLIS_PER_SECOND, client.readTimeoutMillis.toLong())
        assertEquals(WRITE_TIMEOUT_SECONDS * MILLIS_PER_SECOND, client.writeTimeoutMillis.toLong())
    }
}
