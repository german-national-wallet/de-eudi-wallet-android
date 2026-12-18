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

package org.sprind.wallet.authenticationlogic.jwt

import com.nimbusds.jose.EncryptionMethod
import com.nimbusds.jose.JOSEObjectType
import com.nimbusds.jose.JWEAlgorithm
import com.nimbusds.jose.JWEObject
import com.nimbusds.jose.jwk.Curve
import com.nimbusds.jose.jwk.ECKey
import com.nimbusds.jose.jwk.JWKSet
import com.nimbusds.jose.jwk.gen.ECKeyGenerator
import com.nimbusds.jose.jwk.source.ImmutableJWKSet
import com.nimbusds.jose.proc.DefaultJOSEObjectTypeVerifier
import com.nimbusds.jose.proc.DefaultJOSEProcessor
import com.nimbusds.jose.proc.JWEDecryptionKeySelector
import com.nimbusds.jose.proc.SecurityContext

/**
 * Generates a P-256 key pair in app memory (not Android Keystore) for receiving one JWE.
 * Callers keep it only for the duration of a single request.
 */
internal fun generateEphemeralEncryptionKey(): ECKey = ECKeyGenerator(Curve.P_256).generate()

/**
 * Decrypts a JWE in Compact Serialization that was encrypted with ECDH-ES and A256GCM to
 * [recipientKey], and whose `typ` header is [expectedType].
 *
 * Fails instead of throwing, so that callers which only catch `IOException` (for example
 * `RwscaControllerImpl.startPinSession`, once it decrypts the PIN session token under
 * WD-5270/WD-5532) must handle it: the failure holds a
 * [com.nimbusds.jose.proc.BadJOSEException] if the header does not match, a
 * [com.nimbusds.jose.JOSEException] if decryption fails, or a [java.text.ParseException] if
 * [compactJwe] is not a JWE.
 */
internal fun decryptJwe(
    compactJwe: String,
    recipientKey: ECKey,
    expectedType: String
): Result<String> = runCatching {
    val jwe = JWEObject.parse(compactJwe)
    val unexpectedParams = jwe.header.includedParams - ALLOWED_HEADER_PARAMS
    require(unexpectedParams.isEmpty()) { "Unexpected JWE header parameters: $unexpectedParams" }
    // Direct ECDH-ES has no encrypted key; Nimbus would silently ignore one.
    require(jwe.encryptedKey == null) { "Unexpected JWE encrypted key" }
    DefaultJOSEProcessor<SecurityContext>().apply {
        jweTypeVerifier = DefaultJOSEObjectTypeVerifier(JOSEObjectType(expectedType))
        jweKeySelector = JWEDecryptionKeySelector(
            JWEAlgorithm.ECDH_ES,
            EncryptionMethod.A256GCM,
            ImmutableJWKSet(JWKSet(recipientKey)),
        )
    }.process(jwe, null).toString()
}

/**
 * The only protected header parameters of an ECDH-ES JWE from our backends. Anything else (`zip`,
 * `kid`, `cty`, `jku`, `x5u`, `apu`, `apv`, …) is rejected rather than interpreted.
 */
private val ALLOWED_HEADER_PARAMS = setOf("alg", "enc", "typ", "epk")
