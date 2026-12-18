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

import com.authlete.hms.ComponentValueProvider
import com.authlete.hms.SignatureBaseBuilder
import com.authlete.hms.SignatureField
import com.authlete.hms.SignatureInputField
import com.nimbusds.jose.JOSEException
import com.nimbusds.jose.JWSAlgorithm
import com.nimbusds.jose.JWSHeader
import com.nimbusds.jose.crypto.ECDSAVerifier
import com.nimbusds.jose.util.Base64URL
import okhttp3.Response
import okio.ByteString.Companion.toByteString
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.PublicKey
import java.security.interfaces.ECPublicKey
import kotlin.time.Clock
import kotlin.time.Duration.Companion.minutes
import kotlin.time.toKotlinInstant

/**
 * A backend response's RFC 9421 signature is missing or invalid. It is an [IOException] for the
 * same reason as [RequestSigningException]: OkHttp only hands those to the caller.
 */
class ResponseSignatureException(message: String, cause: Throwable? = null) :
    IOException(message, cause)

/** Verifies the RFC 9421 signature the backend puts on a response (`ecdsa-p256-sha256`). */
internal class ResponseSignatureVerifier(private val clock: Clock) {

    /**
     * Throws [ResponseSignatureException] unless [response] carries a valid [label] signature by
     * [signingKey] over the received [body]. [useAuthChallenge] is false for an endpoint whose
     * request has no `auth-challenge` (the RWSCA metadata).
     */
    fun verify(
        response: Response,
        body: ByteArray,
        label: String,
        signingKey: PublicKey,
        useAuthChallenge: Boolean = true,
    ) {
        try {
            val metadata =
                SignatureInputField.parse(response.requireHeader(HEADER_SIGNATURE_INPUT))[label]
                    ?: throw ResponseSignatureException("No $HEADER_SIGNATURE_INPUT for $label")
            val signature = SignatureField.parse(response.requireHeader(HEADER_SIGNATURE))[label]
                ?: throw ResponseSignatureException("No $HEADER_SIGNATURE for $label")

            // Exactly what the backend signs, in its order: a shorter list would leave parts of
            // the response or its binding to the request open to change. It leaves out
            // content-digest for an empty body.
            val hasBody = body.isNotEmpty()
            val expectedComponents = buildList {
                add(STATUS)
                if (hasBody) add(CONTENT_DIGEST)
                addAll(listOf(METHOD, PATH))
                if (useAuthChallenge) add(AUTH_CHALLENGE)
            }
            val components = metadata.map { it.serialize() }
            if (components != expectedComponents) {
                throw ResponseSignatureException("Unexpected $label components: $components")
            }
            // getAlg() throws IllegalStateException when alg isn't a string.
            val alg = runCatching { metadata.parameters.alg }.getOrNull()
            if (alg != ALG) throw ResponseSignatureException("Unexpected $label alg: $alg")

            // Every response must be fresh, whatever the request: for one without an
            // auth-challenge (the RWSCA metadata) this is the only protection against replay.
            // getCreated() throws IllegalStateException when created isn't a number.
            val created = runCatching { metadata.parameters.created }.getOrNull()?.toKotlinInstant()
                ?: throw ResponseSignatureException("No created in $label")
            if ((clock.now() - created).absoluteValue > MAX_CLOCK_SKEW) {
                throw ResponseSignatureException("$label created outside the allowed window: $created")
            }

            // The response's own components (`@status`, its headers) and, for the `;req`
            // components, the request it answers.
            val request = response.request
            val values = ComponentValueProvider()
                .setStatus(response.code)
                .setHeaders(response.headers.toMultimap())
                .setMethod(request.method)
                .setTargetUri(request.url.toUri())
                .setHeadersInRequest(request.headers.toMultimap())
            val base = SignatureBaseBuilder(values).build(metadata).serialize()

            // The backend sends raw r||s, as a JWS ES256 signature is: Nimbus checks its length and
            // range, then hands it to the JCA (which takes DER on Android).
            val ecKey = signingKey as? ECPublicKey
                ?: throw ResponseSignatureException("$label signing key is not an EC key")
            val valid = ECDSAVerifier(ecKey).verify(
                JWSHeader(JWSAlgorithm.ES256),
                base.encodeToByteArray(),
                Base64URL.encode(signature),
            )
            if (!valid) throw ResponseSignatureException("Invalid $label signature")

            // The signature covers the Content-Digest header, not the body: tie the two together.
            val bodyDigest = "sha-256=:${body.toByteString().sha256().base64()}:"
            if (hasBody && response.header(HEADER_CONTENT_DIGEST) != bodyDigest) {
                throw ResponseSignatureException("Body does not match $HEADER_CONTENT_DIGEST")
            }
        } catch (e: GeneralSecurityException) {
            throw ResponseSignatureException("Invalid $label signature", e)
        } catch (e: JOSEException) {
            throw ResponseSignatureException("Invalid $label signature", e)
        }
    }

    private fun Response.requireHeader(name: String): String =
        header(name) ?: throw ResponseSignatureException("Missing $name header")

    private companion object {
        const val HEADER_SIGNATURE_INPUT = "Signature-Input"
        const val HEADER_SIGNATURE = "Signature"
        const val HEADER_CONTENT_DIGEST = "Content-Digest"
        const val ALG = "ecdsa-p256-sha256"

        // How far `created` may be from the phone's clock, either way: the clock skew tolerated
        // between the phone and the backend.
        val MAX_CLOCK_SKEW = 5.minutes

        // Component identifiers as serialized in Signature-Input.
        const val STATUS = "\"@status\""
        const val CONTENT_DIGEST = "\"content-digest\""
        const val METHOD = "\"@method\";req"
        const val PATH = "\"@path\";req"
        const val AUTH_CHALLENGE = "\"auth-challenge\";req"
    }
}
