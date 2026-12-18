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

import eu.europa.ec.eudi.etsi1196x2.consultation.AttestationClassifications
import eu.europa.ec.eudi.etsi1196x2.consultation.AttestationIdentifier
import eu.europa.ec.eudi.etsi1196x2.consultation.AttestationIdentifierPredicate
import eu.europa.ec.eudi.etsi1196x2.consultation.CertificationChainValidation
import eu.europa.ec.eudi.etsi1196x2.consultation.IsChainTrustedForContextF
import eu.europa.ec.eudi.etsi1196x2.consultation.VerificationContext
import eu.europa.ec.eudi.iso18013.transfer.readerauth.RevocationPolicy
import eu.europa.ec.eudi.wallet.logging.Logger
import eu.europa.ec.eudi.wallet.trust.IssuerTrustConfigBuilder
import eu.europa.ec.eudi.wallet.trust.TrustPolicy
import eu.europa.ec.eudi.wallet.trust.X509CertificateChainTrust
import java.security.cert.CertPathValidatorException
import java.security.cert.TrustAnchor
import java.security.cert.X509Certificate

/**
 * The PID types, matched like `toDocumentIdentifier` matches them: by the type string in either
 * format, ignoring case. A narrower match would let a credential the app shows as a PID skip the
 * check. `urn:eudi:pid:1` is deliberately included although `toDocumentIdentifier` does not know it:
 * a superset only checks more.
 */
private val pidTypes = setOf("eu.europa.ec.eudi.pid.1", "urn:eudi:pid:1", "urn:eudi:pid:de:1")

/** An identifier of a kind other than mdoc or SD-JWT VC counts as a PID, so it is checked rather than let through. */
internal val pidClassifications = AttestationClassifications(
    pids = AttestationIdentifierPredicate { identifier ->
        identifier.typeName()?.let { it.lowercase() in pidTypes } ?: true
    },
)

/** A PID from an issuer outside the PID Provider anchors is rejected; any other credential is stored as before. */
internal val pidOnlyTrustPolicy: TrustPolicy.Builder.() -> Unit = {
    default(TrustPolicy.Action.INFORM)
    forContext(VerificationContext.PID, TrustPolicy.Action.ENFORCE)
}

/**
 * Checks issued PIDs against the PID Provider anchors (`pidProviderTrustAnchors`), leaving every
 * other credential as it is.
 *
 * Signed issuer metadata is not affected: each `OpenId4VciManager.Config` keeps requiring it through
 * its own policy, which takes precedence over this configuration's. This trust source answers for
 * PIDs only, so it could not check metadata anyway.
 */
internal fun IssuerTrustConfigBuilder.enforcePidProviderTrust(source: PidProviderChainTrust) {
    trustSource(source)
    classifications(pidClassifications)
    policy(pidOnlyTrustPolicy)
    ignoreSignedMetadata()
}

/**
 * Validates the signing chain of a PID with PKIX against the PID Provider anchors, which are CA
 * certificates: it proves the PID was signed under our PID Provider, nothing more. Revocation is
 * not checked, as the PID status check is out of scope (WD-5139); expiry still is.
 *
 * It answers only for [VerificationContext.PID]. Without anchors every PID is untrusted, so a
 * flavor that bundles none fails PID issuance rather than skipping the check.
 *
 * @param loadAnchors reads the anchors; called on the first check, not while the wallet is built
 */
internal class PidProviderChainTrust(
    loadAnchors: () -> List<X509Certificate>,
    logger: Logger?,
) : IsChainTrustedForContextF<List<X509Certificate>, VerificationContext, TrustAnchor> {

    // Anchors that cannot be read leave none, which rejects every PID like a flavor without anchors;
    // the read error becomes the rejection's cause, so it is logged with it.
    private val loadedAnchors by lazy { runCatching(loadAnchors) }

    private val anchors: List<X509Certificate>
        get() = loadedAnchors.getOrDefault(emptyList())

    private val chainTrust by lazy {
        anchors.takeIf { it.isNotEmpty() }?.let {
            X509CertificateChainTrust(
                trustAnchors = it,
                revocationPolicy = RevocationPolicy.NoCheck,
                logger = logger,
            )
        }
    }

    override suspend fun invoke(
        chain: List<X509Certificate>,
        verificationContext: VerificationContext,
    ): CertificationChainValidation<TrustAnchor>? {
        if (verificationContext != VerificationContext.PID) return null
        val trust = chainTrust ?: return CertificationChainValidation.NotTrusted(
            CertPathValidatorException("No PID Provider trust anchors", loadedAnchors.exceptionOrNull())
        )
        if (!trust.isTrusted(chain)) {
            return CertificationChainValidation.NotTrusted(
                CertPathValidatorException("The PID signing chain does not lead to a PID Provider trust anchor")
            )
        }
        val anchor = anchorOf(chain)
            ?: return CertificationChainValidation.NotTrusted(
                CertPathValidatorException("The PID signing chain was validated but no bundled anchor signs it")
            )
        return CertificationChainValidation.Trusted(TrustAnchor(anchor, null))
    }

    /**
     * The anchor that validated [chain]. [X509CertificateChainTrust] answers only with a Boolean, so it
     * is found again here: an anchor that is part of the chain, else the one whose key verifies a
     * certificate of the chain. The key check tells apart a renewed CA that keeps its name.
     */
    private fun anchorOf(chain: List<X509Certificate>): X509Certificate? =
        anchors.firstOrNull { it in chain }
            ?: anchors.firstOrNull { anchor -> chain.any { it.isSignedBy(anchor) } }
}

private fun X509Certificate.isSignedBy(issuer: X509Certificate): Boolean =
    issuerX500Principal == issuer.subjectX500Principal &&
        runCatching { verify(issuer.publicKey) }.isSuccess

// Only mdoc and SD-JWT VC identifiers exist today; any other kind has no type to compare.
private fun AttestationIdentifier.typeName(): String? = when (this) {
    is AttestationIdentifier.MDoc -> docType
    is AttestationIdentifier.SDJwtVc -> vct
    else -> null
}