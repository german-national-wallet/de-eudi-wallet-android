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
package org.sprind.wallet.networklogic.common

import eu.europa.ec.businesslogic.config.EnvironmentConfig
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever
import org.sprind.wallet.businesslogic.config.FakeRateLimit
import org.sprind.wallet.businesslogic.config.FakeRateLimitController
import org.sprind.wallet.businesslogic.config.FakeRateLimitTarget
import org.sprind.wallet.businesslogic.config.PidIssuerSpec
import kotlin.time.Clock
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

private val NOW = Instant.parse("2026-10-24T10:00:00Z")

class FakeRateLimitInterceptorTest {

    private val server = MockWebServer()
    private val controller = InMemoryController()
    private lateinit var client: OkHttpClient

    @Before
    fun setUp() {
        server.start()
        // The wallet backend is the mock server; the PID provider is elsewhere.
        val pidIssuerSpec = mock<PidIssuerSpec>()
        whenever(pidIssuerSpec.url).thenReturn("https://pid.example.invalid")
        val config = mock<EnvironmentConfig>()
        whenever(config.serverHostURL).thenReturn(server.url("/").toString())
        whenever(config.pidIssuerSpec).thenReturn(pidIssuerSpec)
        whenever(config.OTEL_WALLET_URL).thenReturn("https://otel.example.invalid")
        whenever(config.featureFlagApiBaseUrl).thenReturn("https://flags.example.invalid")
        val clock = object : Clock {
            override fun now(): Instant = NOW
        }
        // As in NetworkModule: the fake sits inside HttpFailureInterceptor.
        client = OkHttpClient.Builder()
            .addInterceptor(HttpFailureInterceptor(clock))
            .addInterceptor(FakeRateLimitInterceptor(controller) { config })
            .build()
    }

    @After
    fun tearDown() {
        server.close()
    }

    @Test
    fun `nothing armed lets every request through`() {
        server.enqueue(MockResponse.Builder().code(200).build())

        assertEquals(200, execute("/v1/mdvm/challenge"))
    }

    @Test
    fun `an armed fake answers the next matching request as a gateway 429, without sending it, then goes through`() {
        controller.armed = FakeRateLimit(FakeRateLimitTarget.MDVM, retryAfter = 30.seconds)
        server.enqueue(MockResponse.Builder().code(200).build())

        val thrown = assertThrows(HttpRateLimitedException::class.java) { execute("/v1/mdvm/challenge") }

        assertEquals(NetworkFailure.RateLimited(NOW + 30.seconds), thrown.toNetworkFailure())
        assertTrue(thrown.fromGateway)
        assertEquals(0, server.requestCount)
        assertNull(controller.armed)

        assertEquals(200, execute("/v1/mdvm/challenge"))
    }

    @Test
    fun `a fake without Retry-After has no retry time`() {
        controller.armed = FakeRateLimit(FakeRateLimitTarget.WPB, retryAfter = null)

        val thrown = assertThrows(HttpRateLimitedException::class.java) { execute("/v1/wpb/challenge") }

        assertEquals(NetworkFailure.RateLimited(retryAt = null), thrown.toNetworkFailure())
    }

    @Test
    fun `a request to another backend module leaves the fake armed`() {
        val fake = FakeRateLimit(FakeRateLimitTarget.RWSCA, retryAfter = 30.seconds)
        controller.armed = fake
        server.enqueue(MockResponse.Builder().code(200).build())

        assertEquals(200, execute("/v1/mdvm/challenge"))
        assertEquals(fake, controller.armed)

        assertThrows(HttpRateLimitedException::class.java) { execute("/v2/rwsca/challenge") }
    }

    @Test
    fun `other hosts and the PID provider never match the wallet backend`() {
        listOf(FakeRateLimitTarget.OTHER_HOST, FakeRateLimitTarget.PID_ISSUER).forEach { target ->
            val fake = FakeRateLimit(target, retryAfter = 30.seconds)
            controller.armed = fake
            server.enqueue(MockResponse.Builder().code(200).build())

            assertEquals(200, execute("/v1/wpb/challenge"))
            assertEquals(fake, controller.armed)
        }
    }

    @Test
    fun `other host matches a host that is none of the known services`() {
        controller.armed = FakeRateLimit(FakeRateLimitTarget.OTHER_HOST, retryAfter = 30.seconds)
        // The same server under another name, so it is not the wallet backend host.
        val backendUrl = server.url("/request")
        val otherHost = if (backendUrl.host == "127.0.0.1") "localhost" else "127.0.0.1"
        val otherUrl = backendUrl.newBuilder().host(otherHost).build()

        assertThrows(HttpRateLimitedException::class.java) {
            client.newCall(Request.Builder().url(otherUrl).build()).execute()
        }
        assertEquals(0, server.requestCount)
    }

    private fun execute(path: String): Int =
        client.newCall(Request.Builder().url(server.url(path)).build()).execute().use { it.code }

    private class InMemoryController : FakeRateLimitController {
        override var armed: FakeRateLimit? = null
        override fun arm(fake: FakeRateLimit) { armed = fake }
        override fun disarm() { armed = null }
        override fun consume(fake: FakeRateLimit): Boolean = (armed == fake).also { if (it) armed = null }
    }
}
