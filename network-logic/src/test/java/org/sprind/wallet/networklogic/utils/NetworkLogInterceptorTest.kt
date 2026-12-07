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

package org.sprind.wallet.networklogic.utils

import eu.europa.ec.businesslogic.BuildConfig
import eu.europa.ec.businesslogic.controller.log.LogController
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.verify
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.sprind.wallet.businesslogic.util.RedactedKeys
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class NetworkLogInterceptorTest {

    private val server = MockWebServer().apply { start() }
    private val logController: LogController = mock()

    @After
    fun tearDown() {
        server.close()
    }

    @Test
    fun `dev hides a secret object whole and keeps other nested values`() {
        val log = loggedResponse(BuildConfig.FLAVOR_NAME_DEV, NESTED_BODY)

        assertTrue(log.contains("\"apiKey\": \"REDACTED\""))
        assertFalse(log.contains("nested-secret"))
        assertFalse(log.contains("token-in-array"))
        assertTrue(log.contains("Erika"))
        assertTrue(log.contains("pp_meta_data-value"))
    }

    @Test
    fun `production shows only allowed leaves at any depth`() {
        val log = loggedResponse(BuildConfig.FLAVOR_NAME_PRODUCTION, NESTED_BODY)

        assertFalse(log.contains("nested-secret"))
        assertFalse(log.contains("token-in-array"))
        assertFalse(log.contains("Erika"))
        assertTrue(log.contains("pp_meta_data-value"))
    }

    @Test
    fun `a body that is not valid JSON is not logged`() {
        val truncated = NESTED_BODY.substringBefore("\"data\"")

        val log = loggedResponse(BuildConfig.FLAVOR_NAME_PRODUCTION, "$truncated\"a=b")

        assertTrue(log.startsWith(" [body not logged,"))
        assertFalse(log.contains("nested-secret"))
    }

    @Test
    fun `a form body shows only allowed values in production`() {
        val log = loggedResponse(
            BuildConfig.FLAVOR_NAME_PRODUCTION,
            "pp_meta_data=kept&access_token=hidden",
            contentType = "application/x-www-form-urlencoded",
        )

        assertTrue(log.contains("pp_meta_data=kept"))
        assertTrue(log.contains("access_token=REDACTED"))
        assertFalse(log.contains("hidden"))
    }

    @Test
    fun `production redacts a request body like a response body`() {
        server.enqueue(MockResponse.Builder().build())
        val interceptor = NetworkLogInterceptor(logController) {
            RedactedKeys.isRedacted(it, BuildConfig.FLAVOR_NAME_PRODUCTION)
        }
        val body = NESTED_BODY.toRequestBody("application/json".toMediaType())
        OkHttpClient.Builder().addInterceptor(interceptor).build()
            .newCall(Request.Builder().url(server.url("/")).post(body).build())
            .execute()
            .close()

        val message = argumentCaptor<() -> String>()
        verify(logController).d(eq("NetworkLogInterceptor"), message.capture())
        val log = message.firstValue().substringAfter("Body:").substringBefore("Headers:")
        assertFalse(log.contains("nested-secret"))
        assertFalse(log.contains("Erika"))
        assertTrue(log.contains("pp_meta_data-value"))
    }

    private fun loggedResponse(flavor: String, body: String, contentType: String = "application/json"): String {
        server.enqueue(MockResponse.Builder().body(body).setHeader("Content-Type", contentType).build())
        val interceptor = NetworkLogInterceptor(logController) { RedactedKeys.isRedacted(it, flavor) }
        OkHttpClient.Builder().addInterceptor(interceptor).build()
            .newCall(Request.Builder().url(server.url("/")).build())
            .execute()
            .close()

        val message = argumentCaptor<() -> String>()
        verify(logController).d(eq("NetworkLogInterceptor"), message.capture())
        return message.firstValue().substringAfter("Response Body:")
    }

    private companion object {
        val NESTED_BODY = """
            {
              "apiKey": { "value": "nested-secret" },
              "access_token": ["token-in-array"],
              "data": {
                "family_name": "Erika",
                "pp_meta_data": "pp_meta_data-value"
              }
            }
        """.trimIndent()
    }
}