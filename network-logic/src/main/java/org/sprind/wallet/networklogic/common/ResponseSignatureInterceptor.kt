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

import okhttp3.Interceptor
import okhttp3.MediaType
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import retrofit2.Invocation

/**
 * Marks a Retrofit method whose responses the backend signs with RFC 9421 under [label];
 * [ResponseSignatureInterceptor] verifies them.
 */
@Target(AnnotationTarget.FUNCTION)
@Retention(AnnotationRetention.RUNTIME)
annotation class SignedResponse(
    val label: String,
    val useAuthChallenge: Boolean = true,
)

/** Verifies the signature of responses to Retrofit methods marked with [SignedResponse]. */
internal class ResponseSignatureInterceptor(
    private val chainVerifier: SignatureCertChainVerifier,
    private val signatureVerifier: ResponseSignatureVerifier,
) : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        // Retrofit tags each request with the interface method that made it.
        val signedResponse = request.tag(Invocation::class.java)?.method()
            ?.getAnnotation(SignedResponse::class.java)
        val response = chain.proceed(request)
        if (signedResponse == null) return response

        // The body can be read once: keep its bytes to digest, and hand on a copy of them.
        val contentType = response.body.contentType()
        val body = response.body.bytes()
        val buffered = response.newBuilder().body(body.toResponseBody(contentType)).build()

        try {
            // The gateway's own errors (502, WAF, rate limiting) are unsigned and keep their handling
            // by HTTP status. Everything the backend answers is signed.
            if (!response.isSuccessful && !body.couldBeServiceError(contentType)) return buffered

            signatureVerifier.verify(
                response = buffered,
                body = body,
                label = signedResponse.label,
                signingKey = chainVerifier.signingKey(
                    response.header(HEADER_SIGNATURE_CERT_CHAIN),
                    signedResponse.label,
                ),
                useAuthChallenge = signedResponse.useAuthChallenge,
            )
        } catch (e: RuntimeException) {
            // Anything unforeseen fails the request too. Only an IOException reaches the caller:
            // OkHttp rethrows anything else on its dispatcher thread, crashing the app.
            throw ResponseSignatureException(
                "Could not verify the ${signedResponse.label} signature",
                e
            )
        }
        return buffered
    }

    /**
     * Whether `toApiResult` could read an error code from this error body. It decodes the body into
     * a JSON object whatever its media type, so any body that starts like one counts. Not parsed: a
     * JSON tree overflows the stack on deep nesting that the error decoder skips. The text comes
     * from [okhttp3.ResponseBody.string], as there, so the charset (from `Content-Type` or a byte
     * order mark) is the same too.
     */
    private fun ByteArray.couldBeServiceError(contentType: MediaType?): Boolean =
        toResponseBody(contentType).string().trimStart().startsWith('{')

    private companion object {
        const val HEADER_SIGNATURE_CERT_CHAIN = "Signature-Cert-Chain"
    }
}
