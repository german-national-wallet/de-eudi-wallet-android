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
import org.bouncycastle.asn1.ASN1ObjectIdentifier
import org.bouncycastle.asn1.DERNull
import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.asn1.x509.BasicConstraints
import org.bouncycastle.asn1.x509.CRLDistPoint
import org.bouncycastle.asn1.x509.CRLReason
import org.bouncycastle.asn1.x509.CertificatePolicies
import org.bouncycastle.asn1.x509.DistributionPoint
import org.bouncycastle.asn1.x509.DistributionPointName
import org.bouncycastle.asn1.x509.Extension
import org.bouncycastle.asn1.x509.GeneralName
import org.bouncycastle.asn1.x509.GeneralNames
import org.bouncycastle.asn1.x509.KeyUsage
import org.bouncycastle.asn1.x509.PolicyInformation
import org.bouncycastle.cert.X509v2CRLBuilder
import org.bouncycastle.cert.jcajce.JcaX509CRLConverter
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.operator.ContentSigner
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import java.math.BigInteger
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.Signature
import java.security.cert.X509CRL
import java.security.cert.X509Certificate
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import java.util.Date
import kotlin.time.Duration.Companion.days
import kotlin.time.Instant
import kotlin.time.toJavaInstant

// Component identifiers as serialized in `Signature-Input` and the signature base.
internal const val STATUS = "\"@status\""
internal const val CONTENT_DIGEST = "\"content-digest\""
internal const val METHOD = "\"@method\";req"
internal const val PATH_COMPONENT = "\"@path\";req"
internal const val AUTH_CHALLENGE_COMPONENT = "\"auth-challenge\";req"
internal const val AUTHORITY_COMPONENT = "\"@authority\";req"
internal val COMPONENTS_WITH_BODY =
    listOf(STATUS, CONTENT_DIGEST, METHOD, PATH_COMPONENT, AUTH_CHALLENGE_COMPONENT)
internal val COMPONENTS_WITHOUT_BODY = COMPONENTS_WITH_BODY - CONTENT_DIGEST
internal val METADATA_COMPONENTS = COMPONENTS_WITH_BODY - AUTH_CHALLENGE_COMPONENT

// The policy OIDs of the MDVM test PKI, as the dev flavor configures them.
internal val POLICY_OIDS = mapOf(
    "mdvm-resp-sig" to "1.3.6.1.4.1.66404.2.2.0.1.1.1.2",
    "rwsca-resp-sig" to "1.3.6.1.4.1.66404.2.2.0.1.1.1.3",
    "wpb-resp-sig" to "1.3.6.1.4.1.66404.2.2.0.1.1.1.4",
)
internal val RWSCA_POLICY_OID = POLICY_OIDS.getValue("rwsca-resp-sig")

/**
 * Stands in for the backend: the `Content-Digest`, `Signature-Input` and `Signature` headers for a
 * response to the request described by [method], [path] and [authChallenge]. Builds the RFC 9421
 * signature base by hand (RFC 9421 §2.5, not with the library the verifier uses, so a shared
 * mistake can't pass on both sides) and signs it with raw r||s, as the backend's
 * `SHA256withECDSAinP1363Format` does. The defaults are what the backend sends; the other
 * parameters let a test sign something else.
 */
internal fun backendSignatureHeaders(
    signingKey: PrivateKey,
    status: Int,
    method: String,
    path: String,
    authChallenge: String?,
    body: String,
    label: String,
    created: Long?,
    components: List<String> = listOfNotNull(
        STATUS,
        CONTENT_DIGEST.takeIf { body.isNotEmpty() },
        METHOD,
        PATH_COMPONENT,
        AUTH_CHALLENGE_COMPONENT.takeIf { authChallenge != null },
    ),
    alg: String? = "ecdsa-p256-sha256",
    derSignature: Boolean = false,
): Map<String, String> {
    val digest = "sha-256=:${body.encodeToByteArray().toByteString().sha256().base64()}:"
    val values = buildMap {
        put(STATUS, "$status")
        put(CONTENT_DIGEST, digest)
        put(METHOD, method)
        put(PATH_COMPONENT, path)
        authChallenge?.let { put(AUTH_CHALLENGE_COMPONENT, it) }
        put(AUTHORITY_COMPONENT, "backend.example")
    }
    val params = "(${components.joinToString(" ")})" +
        (created?.let { ";created=$it" } ?: "") +
        (alg?.let { ";alg=\"$it\"" } ?: "")
    val base = (components.map { "$it: ${values.getValue(it)}" } + "\"@signature-params\": $params")
        .joinToString("\n")
    val algorithm = if (derSignature) "SHA256withECDSA" else "SHA256withECDSAinP1363Format"
    val signature = Signature.getInstance(algorithm).run {
        initSign(signingKey)
        update(base.encodeToByteArray())
        sign()
    }
    return buildMap {
        if (body.isNotEmpty()) put("Content-Digest", digest)
        put("Signature-Input", "$label=$params")
        put("Signature", "$label=:${signature.toByteString().base64()}:")
    }
}

/**
 * A throwaway PKI shaped like the MDVM one: P-384 [root] (pathlen 1), [subCa] (pathlen 0) and a
 * P-256 signing [leaf] of the RWSCA, valid around [now].
 */
internal class TestPki(private val now: Instant) {
    val rootKeys = ecKeyPair("secp384r1")
    val root = certificate("CN=Test Root", rootKeys, "CN=Test Root", rootKeys, ca = 1)
    val subCaKeys = ecKeyPair("secp384r1")
    val subCa = certificate("CN=Test SubCA", subCaKeys, "CN=Test Root", rootKeys, ca = 0)
    val leafKeys = ecKeyPair("secp256r1")
    val leaf = certificate("CN=Test Signer", leafKeys, "CN=Test SubCA", subCaKeys)

    /**
     * [ca] is the CA's path length; null makes an end-entity (signing) certificate. [keyUsage]
     * holds the KeyUsage bits (null: no KeyUsage extension). [crlUrl] is the CRL distribution point,
     * if any. [policies] are the certificatePolicies (none: no extension); an end entity's default
     * to the RWSCA's.
     */
    fun certificate(
        subject: String,
        subjectKeys: KeyPair,
        issuer: String,
        issuerKeys: KeyPair,
        ca: Int? = null,
        notAfter: Instant = now + 365.days,
        keyUsage: Int? = if (ca != null) KeyUsage.keyCertSign or KeyUsage.cRLSign else KeyUsage.digitalSignature,
        crlUrl: String? = null,
        policies: List<String> = if (ca == null) listOf(RWSCA_POLICY_OID) else emptyList(),
    ): X509Certificate {
        val builder = JcaX509v3CertificateBuilder(
            X500Name(issuer),
            BigInteger.valueOf(System.nanoTime()),
            Date.from((now - 1.days).toJavaInstant()),
            Date.from(notAfter.toJavaInstant()),
            X500Name(subject),
            subjectKeys.public,
        )
        if (ca != null) builder.addExtension(Extension.basicConstraints, true, BasicConstraints(ca))
        if (keyUsage != null) builder.addExtension(Extension.keyUsage, true, KeyUsage(keyUsage))
        if (crlUrl != null) {
            val name = GeneralNames(GeneralName(GeneralName.uniformResourceIdentifier, crlUrl))
            val point = DistributionPoint(DistributionPointName(name), null, null)
            builder.addExtension(Extension.cRLDistributionPoints, false, CRLDistPoint(arrayOf(point)))
        }
        if (policies.isNotEmpty()) {
            val information = policies.map { PolicyInformation(ASN1ObjectIdentifier(it)) }.toTypedArray()
            builder.addExtension(Extension.certificatePolicies, false, CertificatePolicies(information))
        }
        return JcaX509CertificateConverter().getCertificate(builder.build(signer(issuerKeys)))
    }

    /**
     * A CRL of [issuer], signed with [issuerKeys] (by default the [subCa]'s), current from
     * [thisUpdate] to [nextUpdate] (null: none) and listing [revoked]. [criticalExtension] adds a
     * critical extension no verifier knows.
     */
    fun crl(
        revoked: List<X509Certificate> = emptyList(),
        issuer: String = "CN=Test SubCA",
        issuerKeys: KeyPair = subCaKeys,
        thisUpdate: Instant = now - 1.days,
        nextUpdate: Instant? = now + 4.days,
        criticalExtension: Boolean = false,
    ): X509CRL {
        val builder = X509v2CRLBuilder(X500Name(issuer), Date.from(thisUpdate.toJavaInstant()))
        nextUpdate?.let { builder.setNextUpdate(Date.from(it.toJavaInstant())) }
        revoked.forEach {
            builder.addCRLEntry(it.serialNumber, Date.from(thisUpdate.toJavaInstant()), CRLReason.keyCompromise)
        }
        if (criticalExtension) builder.addExtension(UNKNOWN_EXTENSION, true, DERNull.INSTANCE)
        return JcaX509CRLConverter().getCRL(builder.build(signer(issuerKeys)))
    }

    private fun signer(issuerKeys: KeyPair): ContentSigner {
        val issuerCurveBits = (issuerKeys.public as ECPublicKey).params.order.bitLength()
        return JcaContentSignerBuilder(if (issuerCurveBits > 256) "SHA384withECDSA" else "SHA256withECDSA")
            .build(issuerKeys.private)
    }

    private companion object {
        // Under id-TEST, the arc RFC 7229 sets aside for testing.
        val UNKNOWN_EXTENSION = ASN1ObjectIdentifier("1.3.6.1.5.5.7.13.1")
    }
}

/** The `Signature-Cert-Chain` header: an RFC 8941 list of byte sequences, leaf first. */
internal fun certChainHeader(vararg chain: X509Certificate): String =
    chain.joinToString(", ") { ":${it.encoded.toByteString().base64()}:" }

internal fun ecKeyPair(curve: String = "secp256r1"): KeyPair =
    KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec(curve)) }.generateKeyPair()
