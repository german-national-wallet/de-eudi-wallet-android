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

package org.sprind.wallet.corelogic.issuance

import android.content.ActivityNotFoundException
import android.net.Uri
import androidx.core.net.toUri
import eu.europa.ec.eudi.wallet.issue.openid4vci.AuthorizationResponse
import kotlinx.coroutines.async
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class CustomTabAuthorizationHandlerTest {

    private val launched = mutableListOf<Uri>()

    private val subject = CustomTabAuthorizationHandler { launched += it }

    @Test
    fun `authorize opens the authorization URL in the Custom Tab`() = runTest {
        val result = async { subject.authorize(AUTHORIZATION_URL) }
        runCurrent()

        assertEquals(listOf(AUTHORIZATION_URL.toUri()), launched)
        result.cancel()
    }

    @Test
    fun `the redirect answers the authorization with its code and state`() = runTest {
        val result = authorizeAndResume("$REDIRECT_URI?code=abc&state=xyz")

        assertEquals(
            Result.success(AuthorizationResponse(authorizationCode = "abc", serverState = "xyz")),
            result,
        )
    }

    @Test
    fun `a redirect without a code fails the authorization`() = runTest {
        val result = authorizeAndResume("$REDIRECT_URI?state=xyz")

        assertTrue(result.exceptionOrNull() is IllegalArgumentException)
    }

    @Test
    fun `a redirect without a state fails the authorization`() = runTest {
        val result = authorizeAndResume("$REDIRECT_URI?code=abc")

        assertTrue(result.exceptionOrNull() is IllegalArgumentException)
    }

    @Test
    fun `an OAuth error in the redirect fails the authorization with that error`() = runTest {
        val result = authorizeAndResume(
            "$REDIRECT_URI?error=invalid_request_uri&error_description=expired&state=xyz"
        )

        val error = result.exceptionOrNull() as AuthorizationRedirectException
        assertEquals("invalid_request_uri", error.error)
        assertEquals("expired", error.errorDescription)
        assertTrue(error.isExpiredAuthorization())
    }

    @Test
    fun `only a started authorization waits for a redirect`() = runTest {
        assertFalse(subject.isAwaitingRedirect)

        val result = async { subject.authorize(AUTHORIZATION_URL) }
        runCurrent()
        assertTrue(subject.isAwaitingRedirect)

        subject.resumeWithUri("$REDIRECT_URI?code=abc&state=xyz".toUri())
        result.await()
        assertFalse(subject.isAwaitingRedirect)
    }

    @Test
    fun `a redirect with no authorization waiting is refused`() {
        assertThrows(IllegalStateException::class.java) {
            subject.resumeWithUri("$REDIRECT_URI?code=abc&state=xyz".toUri())
        }
    }

    @Test
    fun `a redirect answers only one authorization`() = runTest {
        authorizeAndResume("$REDIRECT_URI?code=abc&state=xyz")

        assertThrows(IllegalStateException::class.java) {
            subject.resumeWithUri("$REDIRECT_URI?code=abc&state=xyz".toUri())
        }
    }

    @Test
    fun `a new authorization gives up the one the user left`() = runTest {
        val abandoned = async { subject.authorize(AUTHORIZATION_URL) }
        runCurrent()
        val retry = async { subject.authorize(AUTHORIZATION_URL) }
        runCurrent()

        assertTrue(abandoned.await().exceptionOrNull() is AuthorizationSupersededException)

        subject.resumeWithUri("$REDIRECT_URI?code=abc&state=xyz".toUri())
        assertEquals("abc", retry.await().getOrThrow().authorizationCode)
    }

    @Test
    fun `without a browser the authorization fails and nothing waits for a redirect`() = runTest {
        val noBrowser = CustomTabAuthorizationHandler { throw ActivityNotFoundException() }

        val result = noBrowser.authorize(AUTHORIZATION_URL)

        assertTrue(result.exceptionOrNull() is ActivityNotFoundException)
        assertThrows(IllegalStateException::class.java) {
            noBrowser.resumeWithUri("$REDIRECT_URI?code=abc&state=xyz".toUri())
        }
    }

    @Test
    fun `a cancelled issuance no longer waits for a redirect`() = runTest {
        val result = async { subject.authorize(AUTHORIZATION_URL) }
        runCurrent()
        result.cancel()
        runCurrent()

        assertThrows(IllegalStateException::class.java) {
            subject.resumeWithUri("$REDIRECT_URI?code=abc&state=xyz".toUri())
        }
    }

    private suspend fun TestScope.authorizeAndResume(redirect: String): Result<AuthorizationResponse> {
        val result = async { subject.authorize(AUTHORIZATION_URL) }
        runCurrent()
        subject.resumeWithUri(redirect.toUri())
        return result.await()
    }

    private companion object {
        const val AUTHORIZATION_URL = "https://issuer.example.com/authorize?request_uri=urn:par:1"
        const val REDIRECT_URI = "https://wallet.example.com/authorization"
    }
}