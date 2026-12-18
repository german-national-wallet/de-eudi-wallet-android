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

import okhttp3.Headers.Companion.toHeaders
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.ByteString.Companion.toByteString
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.KeyPair
import kotlin.time.Clock
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

private const val LABEL = "rwsca-resp-sig"
private const val CREATED = 1_234_567_890L
private const val PATH = "/v2/rwsca/startPinSession"
private const val AUTH_CHALLENGE = "challenge-123"
private const val BODY = """{"pin_session_token":"abc"}"""

class ResponseSignatureVerifierTest {

    private val backendKey = ecKeyPair()

    // "Now" for the verifier: the moment the backend signed, unless a test says otherwise.
    private var now = Instant.fromEpochSeconds(CREATED)
    private val verifier = ResponseSignatureVerifier(clock = object : Clock {
        override fun now(): Instant = now
    })

    @Test
    fun `a response signed by the backend key is accepted`() {
        val response = signedResponse(signingKey = backendKey)

        verifier.verify(response, BODY.encodeToByteArray(), LABEL, backendKey.public)
    }

    @Test
    fun `a response with an empty body, signed without content-digest, is accepted`() {
        val response = signedResponse(signingKey = backendKey, body = "")

        verifier.verify(response, ByteArray(0), LABEL, backendKey.public)
    }

    @Test
    fun `a response signed without auth-challenge is accepted when the endpoint has none`() {
        val response = signedResponse(
            signingKey = backendKey,
            components = COMPONENTS_WITH_BODY - AUTH_CHALLENGE_COMPONENT,
        )

        verifier.verify(
            response, BODY.encodeToByteArray(), LABEL, backendKey.public, useAuthChallenge = false,
        )
    }

    @Test
    fun `a body added to a response signed without content-digest is rejected`() {
        val response = signedResponse(signingKey = backendKey, body = "")

        assertThrows(ResponseSignatureException::class.java) {
            verifier.verify(response, BODY.encodeToByteArray(), LABEL, backendKey.public)
        }
    }

    @Test
    fun `a response whose status was changed after signing is rejected`() {
        val tampered = signedResponse(signingKey = backendKey).newBuilder().code(409).build()

        assertThrows(ResponseSignatureException::class.java) {
            verifier.verify(tampered, BODY.encodeToByteArray(), LABEL, backendKey.public)
        }
    }

    @Test
    fun `a response signed for another auth-challenge is rejected`() {
        val signed = signedResponse(signingKey = backendKey)
        val replayed = signed.newBuilder()
            .request(
                signed.request.newBuilder().header("Auth-Challenge", "another-challenge").build()
            )
            .build()

        assertThrows(ResponseSignatureException::class.java) {
            verifier.verify(replayed, BODY.encodeToByteArray(), LABEL, backendKey.public)
        }
    }

    @Test
    fun `a response signed by another key is rejected`() {
        val response = signedResponse(signingKey = ecKeyPair())

        assertThrows(ResponseSignatureException::class.java) {
            verifier.verify(response, BODY.encodeToByteArray(), LABEL, backendKey.public)
        }
    }

    @Test
    fun `a body that does not match the signed Content-Digest is rejected`() {
        val response = signedResponse(signingKey = backendKey)
        val swappedBody = """{"pin_session_token":"xyz"}""".encodeToByteArray()

        assertThrows(ResponseSignatureException::class.java) {
            verifier.verify(response, swappedBody, LABEL, backendKey.public)
        }
    }

    @Test
    fun `a signature that does not cover the status is rejected`() {
        val response =
            signedResponse(signingKey = backendKey, components = COMPONENTS_WITH_BODY - STATUS)

        assertThrows(ResponseSignatureException::class.java) {
            verifier.verify(response, BODY.encodeToByteArray(), LABEL, backendKey.public)
        }
    }

    @Test
    fun `a signature over the expected components in another order is rejected`() {
        val response =
            signedResponse(signingKey = backendKey, components = COMPONENTS_WITH_BODY.reversed())

        assertThrows(ResponseSignatureException::class.java) {
            verifier.verify(response, BODY.encodeToByteArray(), LABEL, backendKey.public)
        }
    }

    @Test
    fun `a signature over an extra component is rejected`() {
        val response = signedResponse(
            signingKey = backendKey,
            components = COMPONENTS_WITH_BODY + AUTHORITY_COMPONENT
        )

        assertThrows(ResponseSignatureException::class.java) {
            verifier.verify(response, BODY.encodeToByteArray(), LABEL, backendKey.public)
        }
    }

    @Test
    fun `a signature without alg is rejected`() {
        val response = signedResponse(signingKey = backendKey, alg = null)

        assertThrows(ResponseSignatureException::class.java) {
            verifier.verify(response, BODY.encodeToByteArray(), LABEL, backendKey.public)
        }
    }

    @Test
    fun `a signature with another alg is rejected`() {
        val response = signedResponse(signingKey = backendKey, alg = "ecdsa-p384-sha384")

        assertThrows(ResponseSignatureException::class.java) {
            verifier.verify(response, BODY.encodeToByteArray(), LABEL, backendKey.public)
        }
    }

    @Test
    fun `a signature under another label is rejected`() {
        val response = signedResponse(signingKey = backendKey, label = "wpb-resp-sig")

        assertThrows(ResponseSignatureException::class.java) {
            verifier.verify(response, BODY.encodeToByteArray(), LABEL, backendKey.public)
        }
    }

    @Test
    fun `a DER-encoded signature is rejected, the backend sends raw r and s`() {
        val response = signedResponse(signingKey = backendKey, derSignature = true)

        assertThrows(ResponseSignatureException::class.java) {
            verifier.verify(response, BODY.encodeToByteArray(), LABEL, backendKey.public)
        }
    }

    @Test
    fun `an all-zero signature is rejected`() {
        // r = s = 0 verifies against any key on an ECDSA implementation without range checks.
        val zeros = ByteArray(64).toByteString().base64()
        val response = signedResponse(signingKey = backendKey).newBuilder()
            .header("Signature", "$LABEL=:$zeros:")
            .build()

        assertThrows(ResponseSignatureException::class.java) {
            verifier.verify(response, BODY.encodeToByteArray(), LABEL, backendKey.public)
        }
    }

    @Test
    fun `missing or malformed signature headers are rejected as ResponseSignatureException`() {
        val signed = signedResponse(signingKey = backendKey)
        val broken = listOf(
            signed.newBuilder().removeHeader("Signature").build(),
            signed.newBuilder().removeHeader("Signature-Input").build(),
            signed.newBuilder().removeHeader("Content-Digest").build(),
            signed.newBuilder().header("Signature", "garbage").build(),
            signed.newBuilder().header("Signature", "$LABEL=:AAAA:").build(),
            signed.newBuilder().header("Signature", "$LABEL=\"not a byte sequence\"").build(),
            signed.newBuilder().header("Signature-Input", "garbage(").build(),
            signed.newBuilder().header("Signature-Input", "$LABEL=\"not an inner list\"").build(),
            signed.newBuilder().header("Signature-Input", "$LABEL=();created=1;alg=5").build(),
        )

        broken.forEach { response ->
            val e = runCatching {
                verifier.verify(response, BODY.encodeToByteArray(), LABEL, backendKey.public)
            }.exceptionOrNull()
            assertTrue("${response.headers} -> $e", e is ResponseSignatureException)
        }
    }

    @Test
    fun `a response created more than 5 minutes ago is rejected`() {
        val response = signedResponse(signingKey = backendKey)
        now = Instant.fromEpochSeconds(CREATED) + 5.minutes + 1.seconds

        assertThrows(ResponseSignatureException::class.java) {
            verifier.verify(response, BODY.encodeToByteArray(), LABEL, backendKey.public)
        }
    }

    @Test
    fun `a response created more than 5 minutes in the future is rejected`() {
        val response = signedResponse(signingKey = backendKey)
        now = Instant.fromEpochSeconds(CREATED) - 5.minutes - 1.seconds

        assertThrows(ResponseSignatureException::class.java) {
            verifier.verify(response, BODY.encodeToByteArray(), LABEL, backendKey.public)
        }
    }

    @Test
    fun `a response exactly 5 minutes old or ahead is accepted`() {
        val response = signedResponse(signingKey = backendKey)

        now = Instant.fromEpochSeconds(CREATED) + 5.minutes
        verifier.verify(response, BODY.encodeToByteArray(), LABEL, backendKey.public)
        now = Instant.fromEpochSeconds(CREATED) - 5.minutes
        verifier.verify(response, BODY.encodeToByteArray(), LABEL, backendKey.public)
    }

    @Test
    fun `a response without created is rejected`() {
        val response = signedResponse(signingKey = backendKey, created = null)

        assertThrows(ResponseSignatureException::class.java) {
            verifier.verify(response, BODY.encodeToByteArray(), LABEL, backendKey.public)
        }
    }

    @Test
    fun `a metadata response created more than 5 minutes ago is rejected`() {
        val response = signedResponse(signingKey = backendKey, components = METADATA_COMPONENTS)
        now = Instant.fromEpochSeconds(CREATED) + 5.minutes + 1.seconds

        assertThrows(ResponseSignatureException::class.java) { verifyMetadata(response) }
    }

    private fun verifyMetadata(response: Response) = verifier.verify(
        response, BODY.encodeToByteArray(), LABEL, backendKey.public, useAuthChallenge = false,
    )

    /** A response from the fake backend ([backendSignatureHeaders]) to a POST on [PATH]. */
    private fun signedResponse(
        signingKey: KeyPair,
        body: String = BODY,
        components: List<String> =
            if (body.isEmpty()) COMPONENTS_WITHOUT_BODY else COMPONENTS_WITH_BODY,
        alg: String? = "ecdsa-p256-sha256",
        label: String = LABEL,
        derSignature: Boolean = false,
        created: Long? = CREATED,
    ): Response {
        val status = 200
        val headers = backendSignatureHeaders(
            signingKey = signingKey.private,
            status = status,
            method = "POST",
            path = PATH,
            authChallenge = AUTH_CHALLENGE,
            body = body,
            label = label,
            created = created,
            components = components,
            alg = alg,
            derSignature = derSignature,
        )

        val request = Request.Builder()
            .url("https://backend.example$PATH")
            .header("Auth-Challenge", AUTH_CHALLENGE)
            .post(ByteArray(0).toRequestBody())
            .build()
        return Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(status)
            .message("")
            .headers(headers.toHeaders())
            .body(body.toResponseBody())
            .build()
    }
}
