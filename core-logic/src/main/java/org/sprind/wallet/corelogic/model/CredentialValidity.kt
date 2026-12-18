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

import eu.europa.ec.corelogic.model.isPid
import eu.europa.ec.corelogic.model.toDocumentIdentifier
import eu.europa.ec.eudi.wallet.document.IssuedDocument
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Instant

/** After a presentation, a PID expiring within this time is re-issued (spec 22, step 043). */
val PID_REISSUE_BEFORE_EXPIRY: Duration = 10.days

/**
 * Whether none of the document's credentials is valid at [instant], as wallet-core's matching
 * sees it: they have all expired or are not valid yet, or all been used up (one-time-use
 * credentials are deleted once presented).
 */
suspend fun IssuedDocument.hasNoCredentialValidAt(instant: Instant = Clock.System.now()): Boolean =
    getCredentials().none { instant >= it.validFrom && instant <= it.validUntil }

/** Whether every credential of the document expires before [instant]. */
suspend fun IssuedDocument.expiresBefore(instant: Instant): Boolean =
    getCredentials().all { it.validUntil < instant }

/** Whether the PID can be re-issued with the refresh token instead of the eID card. */
val IssuedDocument.isReissuablePid: Boolean
    get() = toDocumentIdentifier().let { it.isPid && it.eligibleForReissue }
