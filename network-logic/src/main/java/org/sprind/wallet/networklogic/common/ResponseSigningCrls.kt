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

import okhttp3.OkHttpClient
import org.bouncycastle.asn1.ASN1OctetString
import org.bouncycastle.asn1.ASN1Primitive
import org.bouncycastle.asn1.DERIA5String
import org.bouncycastle.asn1.x509.CRLDistPoint
import org.bouncycastle.asn1.x509.DistributionPointName
import org.bouncycastle.asn1.x509.Extension
import org.bouncycastle.asn1.x509.GeneralName
import org.bouncycastle.asn1.x509.GeneralNames
import java.net.URI
import java.security.cert.X509CRL
import java.security.cert.X509Certificate
import java.util.Date
import kotlin.time.Clock
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant
import kotlin.time.toJavaInstant
import kotlin.time.toKotlinInstant

/**
 * The CRL of a response signing certificate's issuer, or null when there is none to be had. Only
 * [allowedUrl] is downloaded, with [client], and only for a certificate that names it as a CRL
 * distribution point.
 *
 * One CRL is kept in memory: it is reused for an hour, and one that can't be downloaded again is
 * still used until its nextUpdate.
 *
 * It comes over plain http, so a download is kept only if it is a current CRL of the issuer and not
 * older than the kept one: a replayed older CRL, still signed and current, cannot hide a revocation.
 * Anything else fails like a download that didn't arrive: the kept CRL stays in use.
 */
internal fun responseSigningCrls(
    client: OkHttpClient,
    allowedUrl: URI,
    clock: Clock,
): (leaf: X509Certificate, issuer: X509Certificate) -> X509CRL? =
    ResponseSigningCrls(CrlDownload(client, allowedUrl), allowedUrl, clock)::crlFor

private class ResponseSigningCrls(
    private val download: CrlDownload,
    private val url: URI,
    private val clock: Clock,
) {
    private class Kept(val crl: X509CRL, val at: Instant)

    private var kept: Kept? = null

    fun crlFor(leaf: X509Certificate, issuer: X509Certificate): X509CRL? =
        if (url in leaf.crlDistributionPoints()) current(issuer) else null

    // One caller at a time, so calls that start together share one download instead of each making
    // their own. The others wait as long as they would for their own download.
    @Synchronized
    private fun current(issuer: X509Certificate): X509CRL? {
        val now = clock.now()
        val usable = kept?.takeIf { now < it.crl.nextUpdate.toInstant().toKotlinInstant() }
        if (usable != null && now < usable.at + REFRESH_INTERVAL) return usable.crl
        return runCatching { downloadChecked(issuer, now) }
            .onSuccess { kept = Kept(it, now) }
            .getOrElse { usable?.crl }
    }

    private fun downloadChecked(issuer: X509Certificate, now: Instant): X509CRL = download.fetch(url).also { crl ->
        crl.checkIssuedBy(issuer, Date.from(now.toJavaInstant()))
        val keptSince = kept?.crl?.thisUpdate
        if (keptSince != null && crl.thisUpdate < keptSince) {
            throw ResponseSignatureException("CRL of ${crl.thisUpdate} is older than the kept one of $keptSince")
        }
    }

    private companion object {
        val REFRESH_INTERVAL = 1.hours
    }
}

/** The URIs this certificate names as full-name CRL distribution points; none if any is malformed. */
private fun X509Certificate.crlDistributionPoints(): List<URI> {
    val extension = getExtensionValue(Extension.cRLDistributionPoints.id) ?: return emptyList()
    return runCatching {
        CRLDistPoint.getInstance(ASN1Primitive.fromByteArray(ASN1OctetString.getInstance(extension).octets))
            .distributionPoints
            .mapNotNull { it.distributionPoint?.takeIf { name -> name.type == DistributionPointName.FULL_NAME } }
            .flatMap { GeneralNames.getInstance(it.name).names.asList() }
            .filter { it.tagNo == GeneralName.uniformResourceIdentifier }
            .map { URI(DERIA5String.getInstance(it.name).string) }
    }.getOrDefault(emptyList())
}
