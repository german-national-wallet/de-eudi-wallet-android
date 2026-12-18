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

import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.ConnectionSpec
import okhttp3.Headers.Companion.headersOf
import okhttp3.OkHttpClient
import okhttp3.Request
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import java.io.IOException
import java.net.UnknownServiceException
import kotlin.time.Clock

class CrlDownloadTest {

    private val server = MockWebServer()
    private val crl = TestPki(Clock.System.now()).crl()

    private lateinit var download: CrlDownload

    @Before
    fun setUp() {
        server.start()
        download = CrlDownload(OkHttpClient(), allowedUrl = server.url(CRL_PATH).toUri())
    }

    @After
    fun tearDown() {
        server.close()
    }

    @Test
    fun `the allowed URL is downloaded as a CRL`() {
        server.enqueue(crlResponse())

        assertEquals(crl, download.fetch(server.url(CRL_PATH).toUri()))
    }

    @Test
    fun `any other URL fails without a request`() {
        val others = listOf(server.url("/crl/other.crl"), server.url("$CRL_PATH?x=1"))

        others.forEach { url ->
            assertThrows(IOException::class.java) { download.fetch(url.toUri()) }
        }
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `a failed download is tried once more`() {
        server.enqueue(MockResponse(code = 503))
        server.enqueue(crlResponse())

        assertEquals(crl, download.fetch(server.url(CRL_PATH).toUri()))
        assertEquals(2, server.requestCount)
    }

    @Test
    fun `after two failed attempts the download fails`() {
        server.enqueue(MockResponse(code = 500))
        server.enqueue(MockResponse(code = 500))
        server.enqueue(crlResponse())

        assertThrows(IOException::class.java) { download.fetch(server.url(CRL_PATH).toUri()) }
        assertEquals(2, server.requestCount)
    }

    @Test
    fun `a body that is not a CRL fails as IOException`() {
        repeat(2) { server.enqueue(MockResponse(body = "<html>captive portal</html>")) }

        assertThrows(IOException::class.java) { download.fetch(server.url(CRL_PATH).toUri()) }
    }

    @Test
    fun `a body over 1 MiB fails, even when it starts with a valid CRL`() {
        // The parser would read the CRL and ignore the rest: only the limit rejects it.
        val oversized = Buffer().write(crl.encoded).write(ByteArray(1024 * 1024 + 1 - crl.encoded.size))
        repeat(2) { server.enqueue(MockResponse.Builder().body(oversized.copy()).build()) }

        assertThrows(IOException::class.java) { download.fetch(server.url(CRL_PATH).toUri()) }
        assertEquals(2, server.requestCount)
    }

    @Test
    fun `the CRL client downloads over http, although the client it derives from allows TLS only`() {
        val tlsOnly = OkHttpClient.Builder().connectionSpecs(listOf(ConnectionSpec.RESTRICTED_TLS)).build()
        assertThrows(UnknownServiceException::class.java) {
            tlsOnly.newCall(Request.Builder().url(server.url(CRL_PATH)).build()).execute()
        }
        server.enqueue(crlResponse())
        val download = CrlDownload(tlsOnly.forCrlDownloads(), allowedUrl = server.url(CRL_PATH).toUri())

        assertEquals(crl, download.fetch(server.url(CRL_PATH).toUri()))
    }

    @Test
    fun `the CRL client does not follow redirects`() {
        repeat(2) { server.enqueue(MockResponse(code = 302, headers = headersOf("Location", CRL_PATH))) }
        server.enqueue(crlResponse())
        val download = CrlDownload(OkHttpClient().forCrlDownloads(), allowedUrl = server.url(CRL_PATH).toUri())

        assertThrows(IOException::class.java) { download.fetch(server.url(CRL_PATH).toUri()) }
        assertEquals("two attempts, no redirect followed", 2, server.requestCount)
    }

    @Test
    fun `the CRL client sends no trace context, although the client it derives from adds one`() {
        val traced = OkHttpClient.Builder()
            // As the base client's TraceContextInterceptor and HttpTelemetryInterceptor do.
            .addInterceptor { it.proceed(it.request().newBuilder().header("traceparent", "00-app-01").build()) }
            .addNetworkInterceptor { it.proceed(it.request().newBuilder().header("traceparent", "00-net-01").build()) }
            .build()
        server.enqueue(crlResponse())

        CrlDownload(traced.forCrlDownloads(), allowedUrl = server.url(CRL_PATH).toUri()).fetch(server.url(CRL_PATH).toUri())

        assertNull(server.takeRequest().headers["traceparent"])
    }

    @Test
    fun `the CRL client gives each attempt 10 seconds`() {
        assertEquals(10_000, OkHttpClient().forCrlDownloads().callTimeoutMillis)
    }

    private fun crlResponse() = MockResponse.Builder().body(Buffer().write(crl.encoded)).build()

    private companion object {
        const val CRL_PATH = "/crl/ca_wp_nw_01.crl"
    }
}
