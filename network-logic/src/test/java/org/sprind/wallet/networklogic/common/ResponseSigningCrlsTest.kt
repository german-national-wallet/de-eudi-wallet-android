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
import okhttp3.OkHttpClient
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import java.security.cert.X509CRL
import java.security.cert.X509Certificate
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

// Far from the real date, so a cache running on the system clock instead of the injected one fails.
private val START = Instant.parse("2040-06-01T12:00:00Z")

class ResponseSigningCrlsTest {

    private val server = MockWebServer()
    private val pki = TestPki(START)
    private val crl = pki.crl()

    private var now = START
    private val clock = object : Clock {
        override fun now(): Instant = now
    }

    private lateinit var crlUrl: String
    private lateinit var crlFor: (X509Certificate) -> X509CRL?

    @Before
    fun setUp() {
        server.start()
        crlUrl = server.url(CRL_PATH).toString()
        crlFor = crlsFrom(server)
    }

    @After
    fun tearDown() {
        server.close()
    }

    @Test
    fun `the leaf's CRL is downloaded from its distribution point`() {
        server.enqueue(crlResponse())

        assertEquals(crl, crlFor(leaf(crlUrl)))
        assertEquals(1, server.requestCount)
    }

    @Test
    fun `a leaf without a distribution point has no CRL`() {
        assertNull(crlFor(leaf(crlUrl = null)))
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `a distribution point other than the allowed URL is not downloaded`() {
        val others = listOf(
            server.url("/crl/other.crl").toString(),
            "http://issuer.example/crl/ca_wp_nw_01.crl",
            crlUrl.replaceFirst("http:", "https:"),
            "file:///crl/ca_wp_nw_01.crl",
        )

        others.forEach { assertNull(it, crlFor(leaf(it))) }
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `the CRL is reused for an hour, then downloaded again`() {
        repeat(2) { server.enqueue(crlResponse()) }

        crlFor(leaf(crlUrl))
        now += 59.minutes
        crlFor(leaf(crlUrl))
        assertEquals(1, server.requestCount)

        now += 2.minutes
        crlFor(leaf(crlUrl))
        assertEquals(2, server.requestCount)
    }

    @Test
    fun `a CRL that cannot be downloaded again is used until its nextUpdate`() {
        server.enqueue(crlResponse())
        crlFor(leaf(crlUrl))
        repeat(4) { server.enqueue(MockResponse(code = 503)) }

        now += 2.hours
        assertEquals(crl, crlFor(leaf(crlUrl)))

        now = START + 4.days // the CRL's nextUpdate
        assertNull(crlFor(leaf(crlUrl)))
    }

    @Test
    fun `a downloaded CRL that fails its checks does not replace the kept one`() {
        val failing = mapOf(
            "signed by another key" to pki.crl(issuerKeys = ecKeyPair("secp384r1")),
            "of another issuer" to pki.crl(issuer = "CN=Other SubCA"),
            "older than the kept one" to pki.crl(thisUpdate = START - 2.days),
            "with a critical extension" to pki.crl(criticalExtension = true),
        )

        failing.forEach { (name, bad) ->
            MockWebServer().use { pkiHost ->
                pkiHost.start()
                now = START
                val crlFor = crlsFrom(pkiHost)
                val leaf = leaf(pkiHost.url(CRL_PATH).toString())
                pkiHost.enqueue(crlResponse())
                crlFor(leaf)

                now += 61.minutes
                pkiHost.enqueue(crlResponse(bad))
                assertEquals(name, crl, crlFor(leaf))
                assertEquals(name, 2, pkiHost.requestCount)
            }
        }
    }

    @Test
    fun `an older CRL replayed after a revocation leaves the revoking one in use`() {
        val revoking = pki.crl(revoked = listOf(pki.leaf))
        server.enqueue(crlResponse(revoking))
        crlFor(leaf(crlUrl))

        now += 61.minutes
        server.enqueue(crlResponse(pki.crl(thisUpdate = START - 2.days)))

        assertEquals(revoking, crlFor(leaf(crlUrl)))
    }

    @Test
    fun `a newer CRL replaces the kept one`() {
        server.enqueue(crlResponse())
        crlFor(leaf(crlUrl))

        now += 61.minutes
        val newer = pki.crl(thisUpdate = START + 1.hours)
        server.enqueue(crlResponse(newer))

        assertEquals(newer, crlFor(leaf(crlUrl)))
    }

    @Test
    fun `a first CRL that fails its checks is not kept, the next check downloads again`() {
        server.enqueue(crlResponse(pki.crl(issuerKeys = ecKeyPair("secp384r1"))))
        assertNull(crlFor(leaf(crlUrl)))

        server.enqueue(crlResponse())
        assertEquals(crl, crlFor(leaf(crlUrl)))
        assertEquals(2, server.requestCount)
    }

    @Test
    fun `checks that start together share one download`() {
        server.enqueue(crlResponse().newBuilder().headersDelay(500, TimeUnit.MILLISECONDS).build())
        server.enqueue(crlResponse())
        val results = arrayOfNulls<X509CRL>(2)

        val threads = results.indices.map { i -> thread { results[i] = crlFor(leaf(crlUrl)) } }
        threads.forEach { it.join() }

        assertEquals(listOf(crl, crl), results.toList())
        assertEquals(1, server.requestCount)
    }

    private fun crlsFrom(server: MockWebServer): (X509Certificate) -> X509CRL? {
        val crlFor = responseSigningCrls(OkHttpClient(), allowedUrl = server.url(CRL_PATH).toUri(), clock = clock)
        return { leaf -> crlFor(leaf, pki.subCa) }
    }

    private fun leaf(crlUrl: String?): X509Certificate =
        pki.certificate("CN=Test Signer", pki.leafKeys, "CN=Test SubCA", pki.subCaKeys, crlUrl = crlUrl)

    private fun crlResponse(crl: X509CRL = this.crl) = MockResponse.Builder().body(Buffer().write(crl.encoded)).build()

    private companion object {
        const val CRL_PATH = "/crl/ca_wp_nw_01.crl"
    }
}
