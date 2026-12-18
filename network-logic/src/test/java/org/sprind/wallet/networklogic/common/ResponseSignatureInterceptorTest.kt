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

import kotlinx.coroutines.runBlocking
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.OkHttpClient
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.doThrow
import org.mockito.kotlin.mock
import retrofit2.Response
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.POST
import java.nio.charset.Charset
import kotlin.time.Clock
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

private val NOW = Instant.parse("2040-06-01T12:00:00Z")
private const val LABEL = "rwsca-resp-sig"
private const val WPB_LABEL = "wpb-resp-sig"
private const val BODY = """{"value":"from the backend"}"""
private const val KEY_ALREADY_REGISTERED = """{"code":"KEY_ALREADY_REGISTERED"}"""

private data class TestBody(val value: String)

private interface TestApi {
    @POST("/unsigned")
    suspend fun callUnsignedEndpoint(): Response<TestBody>

    @SignedResponse(LABEL)
    @POST("/signed")
    suspend fun callSignedEndpoint(@Header("auth-challenge") authChallenge: String = "challenge-123"): Response<TestBody>

    @SignedResponse(LABEL, useAuthChallenge = false)
    @GET("/metadata")
    suspend fun callMetadataEndpoint(): Response<TestBody>

    @SignedResponse(WPB_LABEL)
    @POST("/wpb")
    suspend fun callWpbEndpoint(@Header("auth-challenge") authChallenge: String = "challenge-123"): Response<TestBody>
}

/**
 * What the fake backend answers. The defaults are a normal backend answer: a JSON body, signed for
 * the request the backend received (its method, path and `auth-challenge`) at [created].
 */
private data class BackendReply(
    val status: Int = 200,
    val body: String = BODY,
    val contentType: String = "application/json",
    val charset: Charset = Charsets.UTF_8,
    val signed: Boolean = true,
    val created: Instant = NOW,
    val label: String = LABEL,
)

class ResponseSignatureInterceptorTest {

    private val pki = TestPki(NOW)
    private val clock = object : Clock {
        override fun now(): Instant = NOW
    }
    private val server = MockWebServer()

    @Before
    fun setUp() {
        server.start()
    }

    @After
    fun tearDown() {
        server.close()
    }

    @Test
    fun `an unsigned response from an unsigned endpoint is passed on unverified`() = runBlocking {
        val api = apiReplying(BackendReply(signed = false))

        val response = api.callUnsignedEndpoint()

        assertEquals(TestBody("from the backend"), response.body())
    }

    @Test
    fun `an unsigned response from a SignedResponse endpoint fails the call`() {
        val api = apiReplying(BackendReply(signed = false))

        assertThrows(ResponseSignatureException::class.java) { runBlocking { api.callSignedEndpoint() } }
    }

    @Test
    fun `a signed response from a SignedResponse endpoint reaches the caller intact`() =
        runBlocking {
            val api = apiReplying(BackendReply())

            val response = api.callSignedEndpoint()

            assertEquals(TestBody("from the backend"), response.body())
        }

    @Test
    fun `a signed JSON error reaches the caller, who can act on its error code`() = runBlocking {
        val api = apiReplying(BackendReply(status = 409, body = KEY_ALREADY_REGISTERED))

        val response = api.callSignedEndpoint()

        assertEquals(409, response.code())
        assertEquals(KEY_ALREADY_REGISTERED, response.errorBody()?.string())
    }

    @Test
    fun `an unsigned JSON error fails the call`() {
        val api =
            apiReplying(BackendReply(status = 409, body = KEY_ALREADY_REGISTERED, signed = false))

        assertThrows(ResponseSignatureException::class.java) { runBlocking { api.callSignedEndpoint() } }
    }

    @Test
    fun `an unsigned JSON error labelled as another content type fails the call`() {
        // The error is decoded as JSON whatever its Content-Type, so the label must not skip verification.
        val api = apiReplying(
            BackendReply(
                status = 409,
                body = KEY_ALREADY_REGISTERED,
                contentType = "text/plain",
                signed = false
            ),
        )

        assertThrows(ResponseSignatureException::class.java) { runBlocking { api.callSignedEndpoint() } }
    }

    @Test
    fun `an unsigned JSON error in the charset its Content-Type names fails the call`() {
        // The error is decoded in the charset of its Content-Type, so that charset must not skip verification.
        val api = apiReplying(
            BackendReply(
                status = 409,
                body = KEY_ALREADY_REGISTERED,
                contentType = "application/json; charset=utf-16",
                charset = Charsets.UTF_16,
                signed = false,
            ),
        )

        assertThrows(ResponseSignatureException::class.java) { runBlocking { api.callSignedEndpoint() } }
    }

    @Test
    fun `an unsigned JSON error in UTF-16 with a byte order mark fails the call`() {
        // The error is decoded in the charset its byte order mark names, whatever its Content-Type says.
        val api = apiReplying(
            BackendReply(
                status = 409,
                body = KEY_ALREADY_REGISTERED,
                charset = Charsets.UTF_16,
                signed = false
            ),
        )

        assertThrows(ResponseSignatureException::class.java) { runBlocking { api.callSignedEndpoint() } }
    }

    @Test
    fun `an unsigned error the lenient error decoder can read fails the call`() {
        val api = apiReplying(
            BackendReply(
                status = 409,
                body = "{code: KEY_ALREADY_REGISTERED}",
                signed = false
            )
        )

        assertThrows(ResponseSignatureException::class.java) { runBlocking { api.callSignedEndpoint() } }
    }

    @Test
    fun `an unsigned JSON error with a deeply nested value fails the call`() {
        // Too deep for a JSON tree, yet the error decoder skips the nested value and reads the code.
        val nested = "[".repeat(200_000) + "]".repeat(200_000)
        val api = apiReplying(
            BackendReply(
                status = 409,
                body = """{"code":"KEY_ALREADY_REGISTERED","x":$nested}""",
                signed = false
            ),
        )

        assertThrows(ResponseSignatureException::class.java) { runBlocking { api.callSignedEndpoint() } }
    }

    @Test
    fun `an unsigned success is verified whatever its body`() {
        val api = apiReplying(BackendReply(body = "OK", contentType = "text/plain", signed = false))

        assertThrows(ResponseSignatureException::class.java) { runBlocking { api.callSignedEndpoint() } }
    }

    @Test
    fun `an unsigned gateway error with an empty body is passed on unverified`() = runBlocking {
        val api = apiReplying(
            BackendReply(
                status = 502,
                body = "",
                contentType = "text/plain",
                signed = false
            )
        )

        assertEquals(502, api.callSignedEndpoint().code())
    }

    @Test
    fun `an unsigned gateway error without a JSON body is passed on unverified`() = runBlocking {
        val gatewayPage = "<html>Bad Gateway</html>"
        val api = apiReplying(
            BackendReply(
                status = 502,
                body = gatewayPage,
                contentType = "text/html",
                signed = false
            )
        )

        val response = api.callSignedEndpoint()

        assertEquals(502, response.code())
        assertEquals(gatewayPage, response.errorBody()?.string())
    }

    @Test
    fun `a fresh signature on an endpoint without auth-challenge is accepted`() = runBlocking {
        val api = apiReplying(BackendReply())

        val response = api.callMetadataEndpoint()

        assertEquals(TestBody("from the backend"), response.body())
    }

    @Test
    fun `a signature more than 5 minutes old fails the call`() {
        val api = apiReplying(BackendReply(created = NOW - 5.minutes - 1.seconds))

        assertThrows(ResponseSignatureException::class.java) { runBlocking { api.callSignedEndpoint() } }
    }

    @Test
    fun `a signature on an endpoint without auth-challenge ahead of the accepted clock skew fails the call`() {
        val api = apiReplying(BackendReply(created = NOW + 5.minutes + 1.seconds))

        assertThrows(ResponseSignatureException::class.java) { runBlocking { api.callMetadataEndpoint() } }
    }

    @Test
    fun `an unexpected failure while verifying fails the call as ResponseSignatureException`() {
        // No known input does this; a mock stands in for a library throwing something unforeseen,
        // which OkHttp would rethrow on its own thread instead of handing it to the caller.
        val verifier = mock<ResponseSignatureVerifier> {
            on {
                verify(
                    any(),
                    any(),
                    any(),
                    any(),
                    any()
                )
            } doThrow IllegalStateException("unforeseen")
        }
        val api = apiReplying(BackendReply(), signatureVerifier = verifier)

        assertThrows(ResponseSignatureException::class.java) { runBlocking { api.callSignedEndpoint() } }
    }

    @Test
    fun `the signing certificate must be the one of the endpoint's service`() {
        // Signed correctly under the WPB label, but with the RWSCA's certificate.
        val api = apiReplying(BackendReply(label = WPB_LABEL))

        assertThrows(ResponseSignatureException::class.java) { runBlocking { api.callWpbEndpoint() } }
    }

    /** A [TestApi] whose requests the fake backend answers with [reply], through the interceptor. */
    private fun apiReplying(
        reply: BackendReply,
        signatureVerifier: ResponseSignatureVerifier = ResponseSignatureVerifier(clock),
    ): TestApi {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse =
                reply.toMockResponse(request)
        }
        val client = OkHttpClient.Builder()
            .addInterceptor(
                ResponseSignatureInterceptor(
                    chainVerifier = SignatureCertChainVerifier(
                        loadTrustAnchors = { listOf(pki.subCa) },
                        policyOids = POLICY_OIDS,
                        clock = clock,
                        crlFor = { _, _ -> pki.crl() },
                    ),
                    signatureVerifier = signatureVerifier,
                )
            )
            .build()
        return Retrofit.Builder()
            .baseUrl(server.url("/"))
            .client(client)
            .addConverterFactory(GsonConverterFactory.create())
            .build()
            .create(TestApi::class.java)
    }

    private fun BackendReply.toMockResponse(request: RecordedRequest): MockResponse {
        val builder = MockResponse.Builder()
            .code(status)
            .setHeader("Content-Type", contentType)
            .body(Buffer().writeString(body, charset))
        if (signed) {
            backendSignatureHeaders(
                signingKey = pki.leafKeys.private,
                status = status,
                method = request.method,
                path = request.url.encodedPath,
                authChallenge = request.headers["auth-challenge"],
                body = body,
                label = label,
                created = created.epochSeconds,
            ).forEach { (name, value) -> builder.setHeader(name, value) }
            builder.setHeader("Signature-Cert-Chain", certChainHeader(pki.leaf, pki.subCa))
        }
        return builder.build()
    }
}
