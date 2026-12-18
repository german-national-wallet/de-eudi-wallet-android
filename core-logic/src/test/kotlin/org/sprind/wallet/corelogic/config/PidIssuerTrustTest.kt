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

import eu.europa.ec.eudi.etsi1196x2.consultation.AttestationIdentifier
import eu.europa.ec.eudi.etsi1196x2.consultation.CertificationChainValidation
import eu.europa.ec.eudi.etsi1196x2.consultation.IsChainTrustedForAttestation
import eu.europa.ec.eudi.etsi1196x2.consultation.VerificationContext
import eu.europa.ec.eudi.wallet.trust.TrustPolicy
import kotlinx.coroutines.test.runTest
import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.asn1.x509.BasicConstraints
import org.bouncycastle.asn1.x509.Extension
import org.bouncycastle.asn1.x509.KeyUsage
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigInteger
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.cert.X509Certificate
import java.security.spec.ECGenParameterSpec
import java.util.Date
import java.util.concurrent.atomic.AtomicInteger
import kotlin.time.Duration.Companion.days

class PidIssuerTrustTest {

    @Test
    fun `the three PID types resolve to ENFORCE`() {
        listOf(
            AttestationIdentifier.MDoc("eu.europa.ec.eudi.pid.1"),
            AttestationIdentifier.SDJwtVc("urn:eudi:pid:1"),
            AttestationIdentifier.SDJwtVc("urn:eudi:pid:de:1"),
        ).forEach { assertEquals(it.toString(), TrustPolicy.Action.ENFORCE, actionFor(it)) }
    }

    @Test
    fun `a PID type in the other format or in another case is a PID too`() {
        listOf(
            AttestationIdentifier.SDJwtVc("eu.europa.ec.eudi.pid.1"),
            AttestationIdentifier.MDoc("urn:eudi:pid:de:1"),
            AttestationIdentifier.SDJwtVc("URN:EUDI:PID:DE:1"),
        ).forEach { assertEquals(it.toString(), TrustPolicy.Action.ENFORCE, actionFor(it)) }
    }

    @Test
    fun `other credentials are stored whatever their issuer, as before`() {
        listOf(
            AttestationIdentifier.MDoc("org.iso.18013.5.1.mDL"),
            AttestationIdentifier.SDJwtVc("urn:eudi:ehic:1"),
            AttestationIdentifier.SDJwtVc("urn:eudi:pid:de:2"),
        ).forEach {
            assertNull(it.toString(), pidClassifications.classify(it))
            assertEquals(it.toString(), TrustPolicy.Action.INFORM, actionFor(it))
        }
    }

    @Test
    fun `an identifier of another kind counts as a PID, so it is checked`() {
        val other = object : AttestationIdentifier {}

        assertEquals(TrustPolicy.Action.ENFORCE, actionFor(other))
    }

    @Test
    fun `anchors that cannot be read fail PID issuance`() = runTest {
        val trust = PidProviderChainTrust(loadAnchors = { error("unreadable PEM") }, logger = null)

        val result = trust(signedBy(ca), VerificationContext.PID) as CertificationChainValidation.NotTrusted

        assertEquals("unreadable PEM", result.cause.cause?.message)
    }

    @Test
    fun `a renewed CA with the same name is told apart by its key`() = runTest {
        val old = TestCa("CN=PID Provider CA")
        val renewed = TestCa("CN=PID Provider CA")
        val trust = PidProviderChainTrust(loadAnchors = { listOf(old.certificate, renewed.certificate) }, logger = null)

        val result = trust(signedBy(renewed), VerificationContext.PID)

        assertEquals(renewed.certificate, (result as CertificationChainValidation.Trusted).trustAnchor.trustedCert)
    }

    @Test
    fun `an empty PID anchor list fails PID issuance`() = runTest {
        val trust = PidProviderChainTrust(loadAnchors = { emptyList() }, logger = null)
        val attestation = IsChainTrustedForAttestation(trust, pidClassifications)

        val result = attestation.issuance(signedBy(ca), AttestationIdentifier.MDoc("eu.europa.ec.eudi.pid.1"))

        assertTrue(result is CertificationChainValidation.NotTrusted)
    }

    @Test
    fun `a PID signed under a PID Provider anchor is trusted`() = runTest {
        val result = trustOf(ca)(signedBy(ca), VerificationContext.PID)

        assertEquals(ca.certificate, (result as CertificationChainValidation.Trusted).trustAnchor.trustedCert)
    }

    @Test
    fun `a PID signed under an intermediate anchor is trusted with the root in the chain`() = runTest {
        val root = TestCa("CN=PID Provider Root")
        val intermediate = root.issueCa("CN=PID Signer CA")
        val chain = signedBy(intermediate) + intermediate.certificate + root.certificate

        val result = trustOf(intermediate)(chain, VerificationContext.PID)

        assertEquals(intermediate.certificate, (result as CertificationChainValidation.Trusted).trustAnchor.trustedCert)
    }

    @Test
    fun `a PID signed outside the PID Provider anchors is not trusted`() = runTest {
        val result = trustOf(ca)(signedBy(TestCa("CN=Rogue CA")), VerificationContext.PID)

        assertTrue(result is CertificationChainValidation.NotTrusted)
    }

    @Test
    fun `a PID signed with an expired certificate is not trusted`() = runTest {
        val expired = ca.issue("CN=PID Signer", newKeyPair(), isCa = false, validUntilDaysFromNow = -1)

        val result = trustOf(ca)(listOf(expired), VerificationContext.PID)

        assertTrue(result is CertificationChainValidation.NotTrusted)
    }

    @Test
    fun `only the PID context is answered`() = runTest {
        val trust = trustOf(ca)

        listOf(
            VerificationContext.EAA("any"),
            VerificationContext.PIDStatus,
            VerificationContext.WalletRelyingPartyAccessCertificate,
        ).forEach { assertNull(it.toString(), trust(signedBy(ca), it)) }
    }

    @Test
    fun `the anchors are read on the first check, not when the trust is built`() = runTest {
        val reads = AtomicInteger()
        val trust = PidProviderChainTrust(
            loadAnchors = { reads.incrementAndGet(); listOf(ca.certificate) },
            logger = null,
        )
        assertEquals(0, reads.get())

        trust(signedBy(ca), VerificationContext.PID)
        trust(signedBy(ca), VerificationContext.PID)

        assertEquals(1, reads.get())
    }

    private val ca = TestCa("CN=PID Provider CA")

    /** The action wallet-core takes for [identifier]: its context comes from the classification. */
    private fun actionFor(identifier: AttestationIdentifier): TrustPolicy.Action =
        TrustPolicy.build(pidOnlyTrustPolicy).resolve(
            identifier,
            pidClassifications.classify(identifier)?.fold(
                ifPid = VerificationContext.PID,
                ifPubEaa = VerificationContext.PubEAA,
                ifQEaa = VerificationContext.QEAA,
                ifEaa = { VerificationContext.EAA(it) },
            ),
        )

    private fun trustOf(anchor: TestCa) = PidProviderChainTrust(
        loadAnchors = { listOf(anchor.certificate) },
        logger = null,
    )

    private fun signedBy(issuer: TestCa): List<X509Certificate> =
        listOf(issuer.issue("CN=PID Signer", newKeyPair(), isCa = false))

    private class TestCa(subject: String, issuer: TestCa? = null) {
        val keyPair = newKeyPair()
        val certificate: X509Certificate =
            (issuer ?: this).issue(subject, keyPair, isCa = true, issuerName = issuer?.name ?: subject)
        private val name get() = certificate.subjectX500Principal.name

        fun issueCa(subject: String) = TestCa(subject, this)

        fun issue(
            subject: String,
            subjectKeys: KeyPair,
            isCa: Boolean,
            issuerName: String = name,
            validUntilDaysFromNow: Int = 1,
        ): X509Certificate {
            val now = System.currentTimeMillis()
            val builder = JcaX509v3CertificateBuilder(
                X500Name(issuerName),
                BigInteger.valueOf(serials.incrementAndGet().toLong()),
                Date(now - 2.days.inWholeMilliseconds),
                Date(now + validUntilDaysFromNow.days.inWholeMilliseconds),
                X500Name(subject),
                subjectKeys.public,
            )
                .addExtension(Extension.basicConstraints, true, BasicConstraints(isCa))
                .addExtension(
                    Extension.keyUsage,
                    true,
                    KeyUsage(if (isCa) KeyUsage.keyCertSign or KeyUsage.cRLSign else KeyUsage.digitalSignature),
                )
            val signer = JcaContentSignerBuilder("SHA256withECDSA").build(keyPair.private)
            return JcaX509CertificateConverter().getCertificate(builder.build(signer))
        }
    }

    private companion object {
        val serials = AtomicInteger()

        fun newKeyPair(): KeyPair =
            KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
    }
}