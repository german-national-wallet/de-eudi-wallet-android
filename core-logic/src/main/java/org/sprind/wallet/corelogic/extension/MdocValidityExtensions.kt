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

package org.sprind.wallet.corelogic.extension

import eu.europa.ec.eudi.wallet.document.IssuedDocument
import org.multipaz.mdoc.credential.MdocCredential
import java.time.Instant
import kotlin.time.toJavaInstant

/**
 * `validityInfo.signed` and `validityInfo.validUntil` of an mdoc's MSO. `signed` is the issuer's
 * "issued on", deliberately not [IssuedDocument.getValidFrom] (`validityInfo.validFrom`).
 */
data class MdocValidityInfo(
    val signed: Instant,
    val validUntil: Instant,
)

/**
 * The validity info of the MSO of this document's credential, or null for a document without an
 * mdoc credential or whose MSO cannot be read.
 */
suspend fun IssuedDocument.mdocValidityInfo(): MdocValidityInfo? {
    val mdoc = findCredential() as? MdocCredential
        ?: getCredentials().filterIsInstance<MdocCredential>().firstOrNull()
        ?: return null
    return runCatching {
        MdocValidityInfo(
            signed = mdoc.mso.signedAt.toJavaInstant(),
            validUntil = mdoc.mso.validUntil.toJavaInstant(),
        )
    }.getOrNull()
}
