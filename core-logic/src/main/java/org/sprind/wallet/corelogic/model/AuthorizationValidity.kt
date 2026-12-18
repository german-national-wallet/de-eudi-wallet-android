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

package org.sprind.wallet.corelogic.model

import eu.europa.ec.corelogic.extension.MAX_PLAUSIBLE_VALIDITY
import eu.europa.ec.eudi.wallet.issue.openid4vci.AuthorizationInfo
import java.time.Instant

/** The issuer-specific token response claim with the authorization's lifetime in seconds. */
const val AUTHORIZATION_EXPIRES_IN_CLAIM = "authorization_expires_in"

/**
 * When the authorization behind a document's refresh token was first obtained and, if the issuer said
 * so, when it ends. Neither changes when the tokens are refreshed.
 */
data class AuthorizationValidity(
    val issuedAt: Instant,
    val expiresAt: Instant?,
)

/** An unreadable, overflowing or implausibly long lifetime counts as not sent. */
fun AuthorizationInfo.toAuthorizationValidity(): AuthorizationValidity =
    AuthorizationValidity(
        issuedAt = issuedAt,
        expiresAt = runCatching { claim<Long>(AUTHORIZATION_EXPIRES_IN_CLAIM) }
            .mapCatching { it?.let(issuedAt::plusSeconds) }
            .getOrNull()
            ?.takeIf { it.isBefore(MAX_PLAUSIBLE_VALIDITY) },
    )
