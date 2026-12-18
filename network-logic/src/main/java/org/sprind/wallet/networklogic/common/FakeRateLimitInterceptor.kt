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
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.sprind.wallet.businesslogic.config.FakeRateLimit
import org.sprind.wallet.businesslogic.config.FakeRateLimitController
import org.sprind.wallet.businesslogic.config.FakeRateLimitTarget

/**
 * Answers the request a [FakeRateLimit] is armed for with an HTTP 429, as the Envoy gateway would,
 * without sending it (debug menu, dev and sandbox only, WD-5474). The fake is then cleared, so the
 * next attempt goes through.
 *
 * As the request never leaves the device, certificate pinning does not get in the way, and
 * [HttpFailureInterceptor] turns the response into the same failure as a real 429. Register it as
 * an application interceptor inside [HttpFailureInterceptor] (and the log interceptor, so the fake
 * response is logged). Never register it in production builds.
 *
 * @param environmentConfig Read only when a fake is armed, to tell the hosts apart.
 */
class FakeRateLimitInterceptor(
    private val controller: FakeRateLimitController,
    private val environmentConfig: () -> EnvironmentConfig,
) : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        // Matched outside the controller's lock, which then only compares and clears.
        val fake = controller.armed
            ?.takeIf { it.target.matches(request.url) && controller.consume(it) }
            ?: return chain.proceed(request)
        return fakeResponse(request, fake)
    }

    private fun FakeRateLimitTarget.matches(url: HttpUrl): Boolean {
        val config = environmentConfig()
        val backendHost = config.serverHostURL.host()
        val isBackend = url.host == backendHost
        return when (this) {
            FakeRateLimitTarget.MDVM -> isBackend && url.encodedPath.startsWith("/v1/mdvm/")
            FakeRateLimitTarget.WPB -> isBackend && url.encodedPath.startsWith("/v1/wpb/")
            FakeRateLimitTarget.RWSCA -> isBackend && url.encodedPath.startsWith("/v2/rwsca/")
            FakeRateLimitTarget.PID_ISSUER -> url.host == config.pidIssuerSpec.url.host()
            FakeRateLimitTarget.OTHER_HOST -> url.host !in setOf(
                backendHost,
                config.pidIssuerSpec.url.host(),
                config.OTEL_WALLET_URL.host(),
                config.featureFlagApiBaseUrl.host(),
            )
        }
    }

    private fun String.host(): String? = toHttpUrlOrNull()?.host

    private fun fakeResponse(request: Request, fake: FakeRateLimit): Response = Response.Builder()
        .request(request)
        .protocol(Protocol.HTTP_1_1)
        .code(HTTP_TOO_MANY_REQUESTS)
        .message("Too Many Requests (fake, debug menu)")
        .header("server", "envoy")
        .header("x-envoy-ratelimited", "true")
        .apply { fake.retryAfter?.let { header("Retry-After", it.inWholeSeconds.toString()) } }
        .body("".toResponseBody("text/plain".toMediaType()))
        .build()
}
