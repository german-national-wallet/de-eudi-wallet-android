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

package org.sprind.wallet.networklogic.common

import okio.ByteString.Companion.toByteString
import org.bouncycastle.asn1.x509.KeyUsage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.security.cert.X509CRL
import java.security.cert.X509Certificate
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant

// Far from the real date, so a check against the system clock instead of the injected one fails.
private val NOW = Instant.parse("2040-06-01T12:00:00Z")

// The service TestPki's leaf signs for.
private const val LABEL = "rwsca-resp-sig"

class SignatureCertChainVerifierTest {

    private val pki = TestPki(NOW)
    private val root = pki.root
    private val subCa = pki.subCa
    private val subCaKeys = pki.subCaKeys
    private val leaf = pki.leaf
    private val leafKeys = pki.leafKeys

    private val clock = object : Clock {
        override fun now(): Instant = NOW
    }
    // What the CRL download hands the verifier; null when there is none.
    private var crl: X509CRL? = pki.crl()

    // The app bundles the MDVM subCA as its trust anchor, not the root above it.
    private val verifier = SignatureCertChainVerifier(
        loadTrustAnchors = { listOf(subCa) },
        policyOids = POLICY_OIDS,
        clock = clock,
        crlFor = { _, _ -> crl },
    )

    @Test
    fun `the trust anchors are read once, on the first check`() {
        var reads = 0
        val verifier = SignatureCertChainVerifier(
            loadTrustAnchors = { reads++; listOf(subCa) },
            policyOids = POLICY_OIDS,
            clock = clock,
            crlFor = { _, _ -> crl },
        )
        assertEquals("read while building the client", 0, reads)

        verifier.signingKey(certChainHeader(leaf, subCa), LABEL)
        verifier.signingKey(certChainHeader(leaf, subCa), LABEL)

        assertEquals(1, reads)
    }

    @Test
    fun `trust anchors that cannot be read fail the check as ResponseSignatureException`() {
        val verifier = SignatureCertChainVerifier(
            loadTrustAnchors = { throw IllegalStateException("resource missing") },
            policyOids = POLICY_OIDS,
            clock = clock,
            crlFor = { _, _ -> crl },
        )

        assertThrows(ResponseSignatureException::class.java) { verifier.signingKey(certChainHeader(leaf, subCa), LABEL) }
    }

    @Test
    fun `without trust anchors every chain is rejected`() {
        val verifier = SignatureCertChainVerifier(
            loadTrustAnchors = { emptyList() },
            policyOids = POLICY_OIDS,
            clock = clock,
            crlFor = { _, _ -> crl },
        )

        assertThrows(ResponseSignatureException::class.java) { verifier.signingKey(certChainHeader(leaf, subCa), LABEL) }
    }

    @Test
    fun `a leaf followed by the subCA trust anchor yields the leaf's key`() {
        val key = verifier.signingKey(certChainHeader(leaf, subCa), LABEL)

        assertEquals(leafKeys.public, key)
    }

    @Test
    fun `a leaf from another CA is rejected`() {
        val otherCaKeys = ecKeyPair("secp384r1")
        val otherCa = pki.certificate("CN=Other CA", otherCaKeys, "CN=Other CA", otherCaKeys, ca = 1)
        val otherLeaf = pki.certificate("CN=Test Signer", ecKeyPair("secp256r1"), "CN=Other CA", otherCaKeys)

        assertThrows(ResponseSignatureException::class.java) {
            verifier.signingKey(certChainHeader(otherLeaf, otherCa), LABEL)
        }
    }

    @Test
    fun `a leaf alone yields its key, the subCA being the trust anchor`() {
        val key = verifier.signingKey(certChainHeader(leaf), LABEL)

        assertEquals(leafKeys.public, key)
    }

    @Test
    fun `a chain that goes on up to the root is accepted`() {
        val key = verifier.signingKey(certChainHeader(leaf, subCa, root), LABEL)

        assertEquals(leafKeys.public, key)
    }

    @Test
    fun `a trust anchor is not accepted as the signing certificate`() {
        // A P-256 CA, so that only this rule (not the leaf key check) can reject it.
        val caKeys = ecKeyPair("secp256r1")
        val ca = pki.certificate("CN=P-256 CA", caKeys, "CN=P-256 CA", caKeys, ca = 0)
        val verifier = SignatureCertChainVerifier(
            loadTrustAnchors = { listOf(ca) },
            policyOids = POLICY_OIDS,
            clock = clock,
            crlFor = { _, _ -> crl },
        )

        assertThrows(ResponseSignatureException::class.java) { verifier.signingKey(certChainHeader(ca), LABEL) }
    }

    @Test
    fun `a leaf from another subCA under the same root is rejected`() {
        val otherSubCaKeys = ecKeyPair("secp384r1")
        val otherSubCa = pki.certificate("CN=Other SubCA", otherSubCaKeys, "CN=Test Root", pki.rootKeys, ca = 0)
        val otherLeaf = pki.certificate("CN=Test Signer", ecKeyPair("secp256r1"), "CN=Other SubCA", otherSubCaKeys)

        assertThrows(ResponseSignatureException::class.java) {
            verifier.signingKey(certChainHeader(otherLeaf, otherSubCa, root), LABEL)
        }
    }

    @Test
    fun `an expired leaf is rejected`() {
        val expiredLeaf = pki.certificate(
            "CN=Test Signer", leafKeys, "CN=Test SubCA", subCaKeys, notAfter = NOW - 1.hours,
        )

        assertThrows(ResponseSignatureException::class.java) {
            verifier.signingKey(certChainHeader(expiredLeaf, subCa), LABEL)
        }
    }

    @Test
    fun `a leaf whose key is not on P-256 is rejected`() {
        val p384Leaf = pki.certificate("CN=Test Signer", ecKeyPair("secp384r1"), "CN=Test SubCA", subCaKeys)

        assertThrows(ResponseSignatureException::class.java) {
            verifier.signingKey(certChainHeader(p384Leaf, subCa), LABEL)
        }
    }

    @Test
    fun `a leaf whose KeyUsage does not allow signing is rejected`() {
        val encipheringLeaf = pki.certificate(
            "CN=Test Signer", leafKeys, "CN=Test SubCA", subCaKeys, keyUsage = KeyUsage.keyAgreement,
        )

        assertThrows(ResponseSignatureException::class.java) {
            verifier.signingKey(certChainHeader(encipheringLeaf, subCa), LABEL)
        }
    }

    @Test
    fun `a leaf without KeyUsage is rejected`() {
        val unrestrictedLeaf = pki.certificate(
            "CN=Test Signer", leafKeys, "CN=Test SubCA", subCaKeys, keyUsage = null,
        )

        assertThrows(ResponseSignatureException::class.java) {
            verifier.signingKey(certChainHeader(unrestrictedLeaf, subCa), LABEL)
        }
    }

    @Test
    fun `a CA certificate is not accepted as the signing certificate, whatever its KeyUsage`() {
        val signingCa = pki.certificate(
            "CN=Signing CA", leafKeys, "CN=Test SubCA", subCaKeys,
            ca = 0, keyUsage = KeyUsage.digitalSignature or KeyUsage.keyCertSign,
        )

        assertThrows(ResponseSignatureException::class.java) {
            verifier.signingKey(certChainHeader(signingCa, subCa), LABEL)
        }
    }

    @Test
    fun `a leaf under an intermediate CA is rejected, although PKIX ignores the subCA's path length`() {
        // The subCA's CRL can't list this leaf: it would pass as not revoked, whatever its state.
        val intermediateKeys = ecKeyPair("secp384r1")
        val intermediate = pki.certificate("CN=Intermediate", intermediateKeys, "CN=Test SubCA", subCaKeys, ca = 0)
        val leafBelow = pki.certificate("CN=Test Signer", ecKeyPair("secp256r1"), "CN=Intermediate", intermediateKeys)

        assertRejected(leafBelow, intermediate, subCa)
    }

    @Test
    fun `a leaf with the policy OID of one service signs for that service only`() {
        assertEquals(leafKeys.public, verifier.signingKey(certChainHeader(leaf, subCa), "rwsca-resp-sig"))

        listOf("wpb-resp-sig", "mdvm-resp-sig").forEach { label ->
            assertThrows(label, ResponseSignatureException::class.java) {
                verifier.signingKey(certChainHeader(leaf, subCa), label)
            }
        }
    }

    @Test
    fun `a leaf listing other policies besides its service's is accepted`() {
        val leaf = pki.certificate(
            "CN=Test Signer", leafKeys, "CN=Test SubCA", subCaKeys,
            policies = listOf(POLICY_OIDS.getValue("wpb-resp-sig"), RWSCA_POLICY_OID),
        )

        assertEquals(leafKeys.public, verifier.signingKey(certChainHeader(leaf, subCa), LABEL))
    }

    @Test
    fun `a leaf without certificatePolicies is rejected`() {
        val leaf = pki.certificate("CN=Test Signer", leafKeys, "CN=Test SubCA", subCaKeys, policies = emptyList())

        assertRejected(leaf, subCa)
    }

    @Test
    fun `a leaf with the prod PKI's OID of the same service is rejected`() {
        val prodLeaf = pki.certificate(
            "CN=Test Signer", leafKeys, "CN=Test SubCA", subCaKeys,
            policies = listOf("1.3.6.1.4.1.66404.2.2.1.1.1.1.3"),
        )

        assertRejected(prodLeaf, subCa)
    }

    @Test
    fun `a label without a policy OID is rejected`() {
        listOf("pns-resp-sig", "").forEach { label ->
            assertThrows(label, ResponseSignatureException::class.java) {
                verifier.signingKey(certChainHeader(leaf, subCa), label)
            }
        }
    }

    @Test
    fun `a leaf of another service is rejected without asking for its CRL`() {
        var asked = 0
        val verifier = SignatureCertChainVerifier(
            loadTrustAnchors = { listOf(subCa) },
            policyOids = POLICY_OIDS,
            clock = clock,
            crlFor = { _, _ -> asked++; crl },
        )

        assertThrows(ResponseSignatureException::class.java) {
            verifier.signingKey(certChainHeader(leaf, subCa), "wpb-resp-sig")
        }
        assertEquals(0, asked)
    }

    @Test
    fun `the leaf is checked against the CRL of the trust anchor it chains to`() {
        val asked = mutableListOf<Pair<X509Certificate, X509Certificate>>()
        val verifier = SignatureCertChainVerifier(
            loadTrustAnchors = { listOf(subCa) },
            policyOids = POLICY_OIDS,
            clock = clock,
            crlFor = { signer, issuer -> asked += signer to issuer; crl },
        )

        verifier.signingKey(certChainHeader(leaf, subCa), LABEL)

        assertEquals("only the leaf, as on iOS", listOf(leaf to subCa), asked)
    }

    @Test
    fun `a revoked leaf is rejected`() {
        crl = pki.crl(revoked = listOf(leaf))

        assertRejected(leaf, subCa)
    }

    @Test
    fun `a CRL that revokes other certificates only does not reject the leaf`() {
        val otherLeaf = pki.certificate("CN=Other Signer", ecKeyPair("secp256r1"), "CN=Test SubCA", subCaKeys)
        crl = pki.crl(revoked = listOf(otherLeaf))

        assertEquals(leafKeys.public, verifier.signingKey(certChainHeader(leaf, subCa), LABEL))
    }

    @Test
    fun `without a CRL the leaf is rejected`() {
        crl = null

        assertRejected(leaf, subCa)
    }

    @Test
    fun `a CRL that fails to load fails the check as ResponseSignatureException`() {
        val verifier = SignatureCertChainVerifier(
            loadTrustAnchors = { listOf(subCa) },
            policyOids = POLICY_OIDS,
            clock = clock,
            crlFor = { _, _ -> throw IOException("offline") },
        )

        assertThrows(ResponseSignatureException::class.java) { verifier.signingKey(certChainHeader(leaf, subCa), LABEL) }
    }

    @Test
    fun `a CRL not signed by the trust anchor is rejected`() {
        crl = pki.crl(issuerKeys = ecKeyPair("secp384r1"))

        assertRejected(leaf, subCa)
    }

    @Test
    fun `a CRL naming another issuer is rejected, even when the trust anchor signed it`() {
        crl = pki.crl(issuer = "CN=Other SubCA")

        assertRejected(leaf, subCa)
    }

    @Test
    fun `a CRL past its nextUpdate is rejected`() {
        crl = pki.crl(thisUpdate = NOW - 5.days, nextUpdate = NOW)

        assertRejected(leaf, subCa)
    }

    @Test
    fun `a CRL whose thisUpdate is still to come is rejected`() {
        crl = pki.crl(thisUpdate = NOW + 1.hours)

        assertRejected(leaf, subCa)
    }

    @Test
    fun `a CRL without nextUpdate is rejected`() {
        crl = pki.crl(nextUpdate = null)

        assertRejected(leaf, subCa)
    }

    @Test
    fun `a CRL with an unknown critical extension is rejected`() {
        crl = pki.crl(criticalExtension = true)

        assertRejected(leaf, subCa)
    }

    @Test
    fun `missing or malformed headers are rejected as ResponseSignatureException`() {
        val broken = listOf(
            null,
            "",
            "garbage(",
            ":AAAA:",
            "\"not a byte sequence\"",
            "(:${leaf.encoded.toByteString().base64()}:)",
        )

        broken.forEach { header ->
            val e = runCatching { verifier.signingKey(header, LABEL) }.exceptionOrNull()
            assertTrue("$header -> $e", e is ResponseSignatureException)
        }
    }

    private fun assertRejected(vararg chain: X509Certificate) {
        assertThrows(ResponseSignatureException::class.java) { verifier.signingKey(certChainHeader(*chain), LABEL) }
    }
}
