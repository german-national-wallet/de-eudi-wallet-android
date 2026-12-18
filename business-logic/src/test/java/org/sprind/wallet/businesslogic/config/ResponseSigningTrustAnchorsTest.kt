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

package org.sprind.wallet.businesslogic.config

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.security.MessageDigest
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.util.Date
import kotlin.time.Duration.Companion.days

/**
 * Pins the bundled MDVM subCAs that backend response signatures chain up to, so a swapped or
 * regenerated PEM fails here. Unit tests get no merged resources, so the files are read from every
 * flavor's source set.
 */
class ResponseSigningTrustAnchorsTest {

    @Test
    fun `every flavor bundles exactly the expected MDVM subCA`() {
        EXPECTED_SHA256.forEach { (flavor, expected) ->
            val actual = anchorFiles(flavor).associate { it.name to it.readCertificate().sha256() }
            assertEquals("Response signing anchors of $flavor", expected, actual)
        }
    }

    @Test
    fun `no response signing anchor expires within the next 60 days`() {
        val deadline = Date(System.currentTimeMillis() + RENEWAL_NOTICE.inWholeMilliseconds)
        EXPECTED_SHA256.keys.flatMap(::anchorFiles).forEach { file ->
            val notAfter = file.readCertificate().notAfter
            assertTrue("$file expires on $notAfter: bundle the renewed MDVM subCA", notAfter.after(deadline))
        }
    }

    @Test
    fun `every flavor requires its PKI's policy OID of each signing service`() {
        EXPECTED_POLICY_OIDS.forEach { (flavor, expected) ->
            val actual = Regex(""""([a-z]+-resp-sig)"\s+to\s+"([^"]*)"""").findAll(source(flavor).readText())
                .map { it.groupValues[1] to it.groupValues[2] }
                .toList()
            assertEquals("Response signing policy OIDs of $flavor", expected, actual)
        }
    }

    private fun source(flavor: String): File {
        val source = File("src/$flavor/java/org/sprind/wallet/businesslogic/config/ResponseSigningTrustAnchors.kt")
        assertTrue("$source is missing", source.exists())
        return source
    }

    private fun anchorFiles(flavor: String): List<File> =
        Regex("""R\.raw\.(\w+)""").findAll(source(flavor).readText())
            .map { File("../resources-logic/src/$flavor/res/raw/${it.groupValues[1]}.pem") }
            .toList()

    private fun File.readCertificate(): X509Certificate {
        assertTrue("$this is missing", exists())
        return inputStream().use {
            CertificateFactory.getInstance("X.509").generateCertificate(it) as X509Certificate
        }
    }

    private fun X509Certificate.sha256(): String =
        MessageDigest.getInstance("SHA-256").digest(encoded).joinToString("") { "%02x".format(it) }

    private companion object {
        val RENEWAL_NOTICE = 60.days

        // The MDVM subCAs, as confirmed in WD-5531.
        val TEST_SUBCA = mapOf(
            "german_national_wallet_internal_mdvm_test_01.pem" to
                "45e86b24c63cf788ed6a345d086f0bb762356d8ec47bc56fd40befc2c088e365",
        )

        val PROD_SUBCA = mapOf(
            "german_national_wallet_internal_mdvm_01.pem" to
                    "fd8d4e8ea84d97b19c115cc314a9c928954e4a6d7f684bd48c88a8e0b5a1ce2f",
        )

        val EXPECTED_SHA256 = mapOf(
            "dev" to TEST_SUBCA,
            "staging" to TEST_SUBCA,
            "sandbox" to TEST_SUBCA,
            "production" to PROD_SUBCA
        )

        // The certificate-policy OID of each service's signing certificate, per MDVM PKI (WD-5563).
        val TEST_POLICY_OIDS = listOf(
            "mdvm-resp-sig" to "1.3.6.1.4.1.66404.2.2.0.1.1.1.2",
            "rwsca-resp-sig" to "1.3.6.1.4.1.66404.2.2.0.1.1.1.3",
            "wpb-resp-sig" to "1.3.6.1.4.1.66404.2.2.0.1.1.1.4",
        )
        val PROD_POLICY_OIDS = listOf(
            "mdvm-resp-sig" to "1.3.6.1.4.1.66404.2.2.1.1.1.1.2",
            "rwsca-resp-sig" to "1.3.6.1.4.1.66404.2.2.1.1.1.1.3",
            "wpb-resp-sig" to "1.3.6.1.4.1.66404.2.2.1.1.1.1.4",
        )

        val EXPECTED_POLICY_OIDS = mapOf(
            "dev" to TEST_POLICY_OIDS,
            "staging" to TEST_POLICY_OIDS,
            "sandbox" to TEST_POLICY_OIDS,
            "production" to PROD_POLICY_OIDS,
        )
    }
}
