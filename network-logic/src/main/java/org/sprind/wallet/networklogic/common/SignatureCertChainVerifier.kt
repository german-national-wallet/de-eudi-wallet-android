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

import org.bouncycastle.asn1.ASN1OctetString
import org.bouncycastle.asn1.ASN1Primitive
import org.bouncycastle.asn1.x509.CertificatePolicies
import org.bouncycastle.asn1.x509.Extension
import org.greenbytes.http.sfv.ByteSequenceItem
import org.greenbytes.http.sfv.ParseException
import org.greenbytes.http.sfv.Parser
import java.security.AlgorithmParameters
import java.security.GeneralSecurityException
import java.security.PublicKey
import java.security.cert.CertPathValidator
import java.security.cert.CertificateFactory
import java.security.cert.PKIXCertPathValidatorResult
import java.security.cert.PKIXParameters
import java.security.cert.TrustAnchor
import java.security.cert.X509CRL
import java.security.cert.X509Certificate
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import java.security.spec.ECParameterSpec
import java.util.Date
import kotlin.time.Clock
import kotlin.time.toJavaInstant

/**
 * Validates the `Signature-Cert-Chain` the backend sends with a signed response.
 *
 * [policyOids] maps each signature label to the certificate-policy OID its signing certificate must
 * list: every service signs with a leaf of the same subCA, so the OID tells them apart.
 * [crlFor] gives the CRL of the signing certificate's issuer, the trust anchor it chains to (null
 * when there is none); it is called on every check, from the thread making the request.
 */
internal class SignatureCertChainVerifier(
    loadTrustAnchors: () -> List<X509Certificate>,
    private val policyOids: Map<String, String>,
    private val clock: Clock,
    private val crlFor: (leaf: X509Certificate, issuer: X509Certificate) -> X509CRL?,
) {
    // Read on the first check, not while the client is built (possibly on the main thread). Anchors
    // that cannot be read fail every check, as having no anchors would.
    private val trustAnchors by lazy { runCatching(loadTrustAnchors) }

    /**
     * Throws [ResponseSignatureException] unless [certChainHeader] (an RFC 8941 list of DER
     * certificates, leaf first) chains up to one of the trust anchors with a leaf of the service
     * signing under [label]; returns the leaf's key.
     */
    fun signingKey(certChainHeader: String?, label: String): PublicKey {
        val header = certChainHeader ?: throw ResponseSignatureException("Missing Signature-Cert-Chain header")
        try {
            val factory = CertificateFactory.getInstance("X.509")
            val chain = Parser.parseList(header).get().map { element ->
                val der = (element as? ByteSequenceItem)?.get()
                    ?: throw ResponseSignatureException("Signature-Cert-Chain entry is not a byte sequence")
                factory.generateCertificate(ByteArray(der.remaining()).also { der.get(it) }.inputStream())
                    as X509Certificate
            }
            // PKIX accepts an empty path: there is nothing in it that fails to chain.
            if (chain.isEmpty()) throw ResponseSignatureException("Empty Signature-Cert-Chain")

            val anchors = trustAnchors.getOrElse { throw ResponseSignatureException("Trust anchors unavailable", it) }
            val parameters = PKIXParameters(anchors.map { TrustAnchor(it, null) }.toSet()).apply {
                // PKIX revocation checking downloads CRLs it lacks itself, outside our HTTP client and
                // without a timeout; the leaf's CRL is checked after the path instead.
                isRevocationEnabled = false
                date = Date.from(clock.now().toJavaInstant())
            }
            // PKIX checks each certificate of the path against the next and the last against an
            // anchor, so the path ends below the first anchor in the header: the subCA we bundle
            // would otherwise be checked against its own key.
            val path = chain.takeWhile { it !in anchors }
            if (path.isEmpty()) throw ResponseSignatureException("The signing certificate is a trust anchor")
            val result = CertPathValidator.getInstance("PKIX")
                .validate(factory.generateCertPath(path), parameters) as PKIXCertPathValidatorResult

            // PKIX accepts a CA as the last certificate of a path, and checks KeyUsage on the CAs of
            // the path only. Like the backend, which refuses to sign with any other leaf, require an
            // end entity asserting digitalSignature (absent KeyUsage included).
            val leaf = chain.first()
            if (leaf.basicConstraints != NOT_A_CA) {
                throw ResponseSignatureException("Signing certificate is a CA, not an end entity")
            }
            if (leaf.keyUsage?.getOrNull(DIGITAL_SIGNATURE) != true) {
                throw ResponseSignatureException("Signing certificate does not allow digitalSignature")
            }
            // The anchor's CRL lists only certificates it issued: one under an intermediate would pass
            // as not revoked. PKIX ignores the anchor's own path length, so check it here.
            val issuer = result.trustAnchor.trustedCert
            if (leaf.issuerX500Principal != issuer.subjectX500Principal) {
                throw ResponseSignatureException("Signing certificate not issued by ${issuer.subjectX500Principal}")
            }

            // The signature says ecdsa-p256-sha256: only a P-256 leaf may sign.
            val key = leaf.publicKey
            if (!key.isP256()) throw ResponseSignatureException("Signing key is not a P-256 key")

            // Before the CRL: a certificate of another service fails without a download.
            checkPolicy(leaf, label)
            checkNotRevoked(leaf, issuer, now = parameters.date)
            return key
        } catch (e: ParseException) {
            throw ResponseSignatureException("Malformed Signature-Cert-Chain", e)
        } catch (e: GeneralSecurityException) {
            throw ResponseSignatureException("Invalid Signature-Cert-Chain", e)
        }
    }

    /**
     * Throws unless [leaf]'s certificatePolicies contain the OID of [label]. Read from the extension:
     * PKIX policy processing (initial policies) would require the CAs to assert the OID as well.
     */
    private fun checkPolicy(leaf: X509Certificate, label: String) {
        val expected = policyOids[label] ?: throw ResponseSignatureException("No policy OID for $label")
        val extension = leaf.getExtensionValue(Extension.certificatePolicies.id)
            ?: throw ResponseSignatureException("Signing certificate without certificatePolicies")
        val policies = runCatching {
            CertificatePolicies.getInstance(ASN1Primitive.fromByteArray(ASN1OctetString.getInstance(extension).octets))
                .policyInformation.map { it.policyIdentifier.id }
        }.getOrElse { throw ResponseSignatureException("Malformed certificatePolicies", it) }
        if (expected !in policies) {
            throw ResponseSignatureException("Signing certificate with policies $policies, not the $label one")
        }
    }

    /**
     * Throws unless [issuer]'s current CRL for [leaf] does not list it. Only the leaf is checked:
     * [signingKey] accepts only a leaf the trust anchor (the subCA we bundle) issued itself.
     */
    private fun checkNotRevoked(leaf: X509Certificate, issuer: X509Certificate, now: Date) {
        val crl = runCatching { crlFor(leaf, issuer) }
            .getOrElse { throw ResponseSignatureException("CRL of the signing certificate unavailable", it) }
            ?: throw ResponseSignatureException("No CRL for the signing certificate")
        crl.checkIssuedBy(issuer, now)
        if (crl.isRevoked(leaf)) throw ResponseSignatureException("Signing certificate is revoked")
    }

    private fun PublicKey.isP256(): Boolean {
        if (this !is ECPublicKey) return false
        val p256 = AlgorithmParameters.getInstance("EC")
            .apply { init(ECGenParameterSpec("secp256r1")) }
            .getParameterSpec(ECParameterSpec::class.java)
        return params.curve == p256.curve && params.generator == p256.generator && params.order == p256.order
    }

    private companion object {
        // X509Certificate.getBasicConstraints() of a certificate that is not a CA.
        const val NOT_A_CA = -1

        // Index of digitalSignature in X509Certificate.getKeyUsage() (RFC 5280, 4.2.1.3).
        const val DIGITAL_SIGNATURE = 0
    }
}

/**
 * Throws [ResponseSignatureException] unless this CRL is [issuer]'s, signed by it, current at [now]
 * and without critical extensions.
 */
internal fun X509CRL.checkIssuedBy(issuer: X509Certificate, now: Date) {
    if (issuerX500Principal != issuer.subjectX500Principal) {
        throw ResponseSignatureException("CRL issued by $issuerX500Principal, not the signing CA")
    }
    try {
        verify(issuer.publicKey)
    } catch (e: GeneralSecurityException) {
        throw ResponseSignatureException("CRL not signed by ${issuer.subjectX500Principal}", e)
    }
    val nextUpdate = nextUpdate ?: throw ResponseSignatureException("CRL without nextUpdate")
    if (now.before(thisUpdate) || !now.before(nextUpdate)) {
        throw ResponseSignatureException("CRL not current: $thisUpdate to $nextUpdate")
    }
    // Critical CRL extensions (an issuing distribution point, a delta CRL indicator) change what
    // the CRL covers; none is expected from the MDVM CA, so none is understood.
    if (!criticalExtensionOIDs.isNullOrEmpty()) {
        throw ResponseSignatureException("CRL with critical extensions $criticalExtensionOIDs")
    }
}
