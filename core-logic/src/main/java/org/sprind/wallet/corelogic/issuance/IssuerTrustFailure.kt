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

import eu.europa.ec.eudi.wallet.trust.IssuerNotTrustedException

private const val MAX_CAUSE_DEPTH = 10

/** Whether the issued credential was rejected because its signer is not a trusted issuer for its type. */
fun Throwable.isIssuerNotTrusted(): Boolean =
    generateSequence(this) { error -> error.cause?.takeIf { it !== error } }
        .take(MAX_CAUSE_DEPTH)
        .any { it is IssuerNotTrustedException }

/** Whether the issuer could not be verified, from its signed metadata or from the credential's signer. */
fun Throwable.isIssuerNotVerified(): Boolean =
    isIssuerMetadataVerificationFailure() || isIssuerNotTrusted()

/** The reason an issuer was not trusted, for the log: exception messages only, never credential content. */
fun Throwable.issuerTrustFailureReason(): String =
    generateSequence(this) { error -> error.cause?.takeIf { it !== error } }
        .take(MAX_CAUSE_DEPTH)
        .joinToString(separator = " <- ") { "${it::class.simpleName}: ${it.message}" }