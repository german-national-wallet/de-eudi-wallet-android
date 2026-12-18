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

package org.sprind.wallet.corelogic.model

import eu.europa.ec.eudi.wallet.registration.RegistrationCertificate
import eu.europa.ec.eudi.wallet.registration.RegistrationCertificateResult
import eu.europa.ec.eudi.wallet.registration.RegistrationFailureReason

/** A PID or EAA provider as its validated registration certificate describes it. */
data class ProviderInfo(
    val name: String,
    val legalName: String?,
    val identifier: String?,
    val country: String?,
    val privacyPolicyUri: String?,
    val supportUri: String?,
    /** The data protection supervisory authority the certificate names (WRPRC `supervisory_authority`). */
    val supervisoryAuthorityUri: String? = null,
)

/** The provider of an authenticated certificate in good standing; see [authenticRegistration]. */
fun RegistrationCertificateResult?.toProviderInfo(): ProviderInfo? {
    val registration = authenticRegistration() ?: return null
    val personName = listOfNotNull(registration.givenName, registration.familyName)
        .filter { it.isNotBlank() }
        .joinToString(" ")
    val name = listOfNotNull(registration.name, registration.legalName, personName)
        .firstOrNull { it.isNotBlank() }
        ?: return null
    return ProviderInfo(
        name = name,
        legalName = registration.legalName?.takeIf { it.isNotBlank() },
        identifier = registration.identifiers.firstOrNull()?.value?.takeIf { it.isNotBlank() },
        country = registration.country?.takeIf { it.isNotBlank() },
        privacyPolicyUri = registration.privacyPolicyUri?.takeIf { it.isNotBlank() },
        supportUri = registration.supportUri?.takeIf { it.isNotBlank() },
        supervisoryAuthorityUri = registration.supervisoryAuthority?.uri?.takeIf { it.isNotBlank() },
    )
}

/**
 * The issuer's registration when its certificate is authentic and in good standing. wallet-core
 * reports a missing entitlement only after every other check passed: `IssuerRegistrationResolver`
 * returns no registration for an untrusted signer chain, and `DefaultIssuerRegistrationEvaluator.evaluate`
 * returns the signature, binding, expiry and status failures before it checks entitlements (core
 * 37c437a). So a certificate that lacks only the entitlement still names its provider, as on iOS.
 */
fun RegistrationCertificateResult?.authenticRegistration(): RegistrationCertificate? = when (this) {
    is RegistrationCertificateResult.Verified -> registration
    is RegistrationCertificateResult.Failed ->
        registration.takeIf { reason == RegistrationFailureReason.ENTITLEMENT_MISSING }
    null -> null
}
