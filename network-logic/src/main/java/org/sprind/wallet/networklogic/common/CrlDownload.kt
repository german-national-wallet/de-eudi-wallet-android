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

import okhttp3.ConnectionSpec
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.net.URI
import java.security.cert.CRLException
import java.security.cert.CertificateFactory
import java.security.cert.X509CRL
import java.util.concurrent.TimeUnit

/**
 * Downloads the CRL at [allowedUrl] with [client], making up to [attempts] tries. Any other URL
 * fails before a request is made, so a certificate cannot send the app to a host of its choosing.
 * Every failure is an [IOException].
 */
internal class CrlDownload(
    private val client: OkHttpClient,
    private val allowedUrl: URI,
    private val attempts: Int = 2,
) {
    fun fetch(uri: URI): X509CRL {
        if (uri != allowedUrl) throw IOException("CRL $uri is not the allowed $allowedUrl")
        var failure: IOException? = null
        repeat(attempts) {
            try {
                return download(uri)
            } catch (e: IOException) {
                failure = e
            }
        }
        throw checkNotNull(failure)
    }

    private fun download(uri: URI): X509CRL =
        client.newCall(Request.Builder().url(uri.toString()).build()).execute().use { response ->
            if (!response.isSuccessful) throw IOException("HTTP ${response.code} from $uri")
            // Anyone on the way can answer a plain http request: read no more than a CRL could be.
            val body = response.body.source()
            if (body.request(MAX_CRL_BYTES + 1)) throw IOException("CRL from $uri is over $MAX_CRL_BYTES bytes")
            try {
                CertificateFactory.getInstance("X.509").generateCRL(body.inputStream()) as X509CRL
            } catch (e: CRLException) {
                throw IOException("Unreadable CRL from $uri", e)
            }
        }
}

/**
 * A client for [CrlDownload], derived from this one: it also speaks plain http, as the MDVM PKI
 * serves its CRLs over http only (the CRL is signed, so it needs no TLS). Which hosts it may reach
 * that way is up to the network security config. It follows no redirect, which could lead away from
 * the allowed URL, and gives each attempt [CRL_DOWNLOAD_TIMEOUT_SECONDS]: the CRL is about 300 bytes.
 * The trace context the base client adds stays local: over plain http, `traceparent` would show
 * anyone on the way which backend calls the download belongs to.
 */
internal fun OkHttpClient.forCrlDownloads(): OkHttpClient = newBuilder()
    .connectionSpecs(connectionSpecs + ConnectionSpec.CLEARTEXT)
    .followRedirects(false)
    .callTimeout(CRL_DOWNLOAD_TIMEOUT_SECONDS, TimeUnit.SECONDS)
    // Added after the base client's network interceptors, so it is the last to touch the request.
    .addNetworkInterceptor { it.proceed(it.request().newBuilder().removeHeader(TRACEPARENT_HEADER).build()) }
    .build()

private const val CRL_DOWNLOAD_TIMEOUT_SECONDS = 10L

// About 25,000 revoked certificates; the CRL is about 300 bytes today.
private const val MAX_CRL_BYTES = 1024L * 1024
private const val TRACEPARENT_HEADER = "traceparent"
