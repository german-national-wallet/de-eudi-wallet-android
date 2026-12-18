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
package org.sprind.wallet.corelogic.config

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
 * Pins the bundled PID Provider anchors, so a swapped or regenerated PEM fails here. Unit tests get no
 * merged resources, so the files are read from every flavor's source set.
 */
class PidProviderTrustAnchorsTest {

    @Test
    fun `every flavor bundles exactly the expected PID Provider anchors`() {
        EXPECTED_SHA256.forEach { (flavor, expected) ->
            val actual = anchorFiles(flavor).associate { it.name to it.readCertificate().sha256() }
            assertEquals("PID Provider anchors of $flavor", expected, actual)
        }
    }

    @Test
    fun `no PID Provider anchor expires within the next 60 days`() {
        val deadline = Date(System.currentTimeMillis() + RENEWAL_NOTICE.inWholeMilliseconds)
        EXPECTED_SHA256.keys.flatMap(::anchorFiles).forEach { file ->
            val notAfter = file.readCertificate().notAfter
            assertTrue(
                "$file expires on $notAfter: bundle the PID Provider's renewed CA from its trusted list",
                notAfter.after(deadline),
            )
        }
    }

    private fun anchorFiles(flavor: String): List<File> {
        val source = File("src/$flavor/java/org/sprind/wallet/corelogic/config/PidProviderTrustAnchors.kt")
        return Regex("""R\.raw\.(\w+)""").findAll(source.readText())
            .map { File("../resources-logic/src/$flavor/res/raw/${it.groupValues[1]}.pem") }
            .toList()
    }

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

        // From the PID Provider trusted lists: the sandbox list for dev, staging and sandbox.
        val TEST_ANCHORS = mapOf(
            "bundesdruckerei_pidp_preprod_ca.pem" to "3f2993310db4f155064e099ee4e5ec2f36a73673dca7f5225f54659e056bc8ac",
            "bundesdruckerei_pidp_demo_ca.pem" to "39e3d3cc8bb0686ea0dcdb6f523996b6ed0b5ce4def3e50785439709601a2e94",
            "d_trust_pid_signer_test_ca_1_26_1.pem" to "5faca6171fd9cdbadf3afed724576b523b8e76f7c22f4c786e72f8e503b7cbab",
        )

        val EXPECTED_SHA256 = mapOf(
            "dev" to TEST_ANCHORS,
            "staging" to TEST_ANCHORS,
            "sandbox" to TEST_ANCHORS,
            "production" to mapOf(
                "d_trust_pid_signer_ca_1_26_1.pem" to "722fa0139077ea74feb4c018e6706de2d3a21d4382c7193959f4f75fcc731b67",
            ),
        )
    }
}