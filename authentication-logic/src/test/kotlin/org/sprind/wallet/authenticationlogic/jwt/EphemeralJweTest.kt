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

import com.nimbusds.jose.CompressionAlgorithm
import com.nimbusds.jose.EncryptionMethod
import com.nimbusds.jose.util.Base64URL
import com.nimbusds.jose.JOSEObjectType
import com.nimbusds.jose.JWEAlgorithm
import com.nimbusds.jose.JWEHeader
import com.nimbusds.jose.JWEObject
import com.nimbusds.jose.Payload
import com.nimbusds.jose.crypto.ECDHEncrypter
import com.nimbusds.jose.jwk.ECKey
import org.junit.Test
import java.security.KeyFactory
import java.security.interfaces.ECPublicKey
import java.security.spec.X509EncodedKeySpec
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class EphemeralJweTest {

    private companion object {
        const val TYPE = "wpb-wi-revocation-code+jwe"
        // Sample value from the revocation-feature preview, spaces removed.
        const val REVOCATION_CODE = "rev1dl5rvzak5x726vhtdgyfra797n4xuzraw3pst927ytdp"
    }

    @Test
    fun `generated key is a P-256 key pair whose public key encodes as DER SubjectPublicKeyInfo`() {
        val key = generateEphemeralEncryptionKey()

        assertTrue(key.isPrivate)
        val spki = key.toECPublicKey().encoded
        val parsed = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(spki)) as ECPublicKey
        // NIST P-256 field size and order, from FIPS 186-4 D.1.2.3.
        assertEquals(256, parsed.params.curve.field.fieldSize)
        assertEquals(
            "ffffffff00000000ffffffffffffffffbce6faada7179e84f3b9cac2fc632551",
            parsed.params.order.toString(16),
        )
    }

    @Test
    fun `decryptJwe returns the plaintext of a JWE encrypted to the public key`() {
        val key = generateEphemeralEncryptionKey()
        val jwe = encrypt(to = key.toPublicJWK(), plaintext = REVOCATION_CODE)

        assertEquals(REVOCATION_CODE, decryptJwe(jwe, recipientKey = key, expectedType = TYPE).getOrThrow())
    }

    @Test
    fun `decryptJwe returns a failure instead of throwing for a JWE encrypted to another key`() {
        val key = generateEphemeralEncryptionKey()
        val jwe = encrypt(to = generateEphemeralEncryptionKey().toPublicJWK(), plaintext = REVOCATION_CODE)

        assertTrue(decryptJwe(jwe, recipientKey = key, expectedType = TYPE).isFailure)
    }

    @Test
    fun `decryptJwe rejects a JWE with another typ`() {
        val key = generateEphemeralEncryptionKey()
        val jwe = encrypt(to = key.toPublicJWK(), plaintext = REVOCATION_CODE, type = "rwsca-pin-session-token-response+jwe")

        assertTrue(decryptJwe(jwe, recipientKey = key, expectedType = TYPE).isFailure)
    }

    @Test
    fun `decryptJwe rejects a JWE without typ`() {
        val key = generateEphemeralEncryptionKey()
        val jwe = encrypt(
            to = key.toPublicJWK(),
            plaintext = REVOCATION_CODE,
            header = JWEHeader.Builder(JWEAlgorithm.ECDH_ES, EncryptionMethod.A256GCM).build(),
        )

        assertTrue(decryptJwe(jwe, recipientKey = key, expectedType = TYPE).isFailure)
    }

    @Test
    fun `decryptJwe rejects ECDH-ES with key wrapping`() {
        val key = generateEphemeralEncryptionKey()
        val jwe = encrypt(to = key.toPublicJWK(), plaintext = REVOCATION_CODE, alg = JWEAlgorithm.ECDH_ES_A256KW)

        assertTrue(decryptJwe(jwe, recipientKey = key, expectedType = TYPE).isFailure)
    }

    @Test
    fun `decryptJwe rejects content encryption other than A256GCM`() {
        val key = generateEphemeralEncryptionKey()
        val jwe = encrypt(to = key.toPublicJWK(), plaintext = REVOCATION_CODE, enc = EncryptionMethod.A128GCM)

        assertTrue(decryptJwe(jwe, recipientKey = key, expectedType = TYPE).isFailure)
    }

    @Test
    fun `decryptJwe rejects a tampered ciphertext`() {
        val key = generateEphemeralEncryptionKey()
        val parts = encrypt(to = key.toPublicJWK(), plaintext = REVOCATION_CODE).split(".").toMutableList()
        // Change the first ciphertext character to another base64url character.
        parts[3] = (if (parts[3][0] == 'A') "B" else "A") + parts[3].drop(1)

        assertTrue(decryptJwe(parts.joinToString("."), recipientKey = key, expectedType = TYPE).isFailure)
    }

    @Test
    fun `decryptJwe rejects header parameters other than alg, enc, typ and epk`() {
        val key = generateEphemeralEncryptionKey()
        val extraParameters: List<JWEHeader.Builder.() -> JWEHeader.Builder> = listOf(
            { keyID("kid-1") },
            { compressionAlgorithm(CompressionAlgorithm.DEF) },
            { contentType("JWT") },
            { agreementPartyUInfo(Base64URL.encode("wallet")) },
            { customParam("extra", "value") },
        )

        extraParameters.forEach { addParameter ->
            val header = JWEHeader.Builder(JWEAlgorithm.ECDH_ES, EncryptionMethod.A256GCM)
                .type(JOSEObjectType(TYPE))
                .addParameter()
                .build()
            val jwe = encrypt(to = key.toPublicJWK(), plaintext = REVOCATION_CODE, header = header)

            assertTrue(
                decryptJwe(jwe, recipientKey = key, expectedType = TYPE).isFailure,
                "accepted header ${header.includedParams}",
            )
        }
    }

    @Test
    fun `decryptJwe rejects a non-empty encrypted key`() {
        val key = generateEphemeralEncryptionKey()
        val parts = encrypt(to = key.toPublicJWK(), plaintext = REVOCATION_CODE).split(".").toMutableList()
        // Direct key agreement leaves this part empty; it isn't covered by the authentication tag.
        parts[1] = Base64URL.encode(ByteArray(32)).toString()

        assertTrue(decryptJwe(parts.joinToString("."), recipientKey = key, expectedType = TYPE).isFailure)
    }

    private fun encrypt(
        to: ECKey,
        plaintext: String,
        alg: JWEAlgorithm = JWEAlgorithm.ECDH_ES,
        enc: EncryptionMethod = EncryptionMethod.A256GCM,
        type: String = TYPE,
        header: JWEHeader = JWEHeader.Builder(alg, enc).type(JOSEObjectType(type)).build(),
    ): String = JWEObject(header, Payload(plaintext)).apply { encrypt(ECDHEncrypter(to)) }.serialize()

}
