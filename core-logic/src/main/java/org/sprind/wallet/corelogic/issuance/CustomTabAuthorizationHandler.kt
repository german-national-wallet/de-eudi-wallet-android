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
import eu.europa.ec.eudi.wallet.issue.openid4vci.AuthorizationHandler
import eu.europa.ec.eudi.wallet.issue.openid4vci.AuthorizationResponse
import kotlinx.coroutines.CompletableDeferred

/**
 * Authorizes an authorization code flow in a Custom Tab, as RFC 8252 section 6 asks of native apps:
 * the address bar stays visible to the user, and the session is shared with the system browser, so
 * the issuer can reuse a login the user already has there.
 *
 * wallet-core resumes only its own browser handler, so the redirect is handed to [resumeWithUri].
 */
class CustomTabAuthorizationHandler(
    private val launcher: CustomTabLauncher,
) : AuthorizationHandler {

    private var pending: CompletableDeferred<Result<AuthorizationResponse>>? = null

    /** Whether an authorization is waiting for the issuer's redirect. */
    val isAwaitingRedirect: Boolean
        get() = synchronized(this) { pending != null }

    override suspend fun authorize(authorizationUrl: String): Result<AuthorizationResponse> {
        val deferred = CompletableDeferred<Result<AuthorizationResponse>>()
        synchronized(this) {
            // A retry after the user left the tab starts over; the earlier wait has no redirect coming.
            // Not a CancellationException: wallet-core would take that for a cancelled coroutine.
            pending?.complete(Result.failure(AuthorizationSupersededException()))
            pending = deferred
        }
        return try {
            launcher.launch(authorizationUrl.toUri())
            deferred.await()
        } catch (e: ActivityNotFoundException) {
            Result.failure(e)
        } finally {
            synchronized(this) {
                if (pending === deferred) pending = null
            }
        }
    }

    /**
     * Answers the pending authorization with the [redirectUri] the issuer sent the user back to. An
     * OAuth error in it (RFC 6749, section 4.1.2.1) fails the authorization with an
     * [AuthorizationRedirectException].
     *
     * @throws IllegalStateException when no authorization is waiting for a redirect.
     */
    fun resumeWithUri(redirectUri: Uri) {
        val deferred = synchronized(this) {
            pending.also { pending = null }
        } ?: throw IllegalStateException("No pending authorization")
        deferred.complete(
            runCatching {
                redirectUri.getQueryParameter("error")?.let { error ->
                    throw AuthorizationRedirectException(
                        error = error,
                        errorDescription = redirectUri.getQueryParameter("error_description"),
                    )
                }
                AuthorizationResponse(
                    authorizationCode = requireNotNull(redirectUri.getQueryParameter("code")) {
                        "No authorization code found"
                    },
                    serverState = requireNotNull(redirectUri.getQueryParameter("state")) {
                        "No server state found"
                    },
                )
            }
        )
    }
}

/** A new authorization started before the issuer redirected back to the earlier one. */
class AuthorizationSupersededException : IllegalStateException("Superseded by a new authorization")