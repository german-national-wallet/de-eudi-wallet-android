package eu.europa.ec.commonfeature.ui.issuer_details.model

import eu.europa.ec.commonfeature.model.DocumentType
import kotlinx.serialization.Serializable

/**
 * Also the navigation route to the issuer screen, so its arguments are kept to types Navigation
 * carries without a custom NavType: the eID certificate travels as flat `eid*` fields, and is read
 * back through [eidCertificate].
 */
@Serializable
data class IssuerInfo(
    val issuerName: String,
    /** Which flow raised this screen; the PID and EAA flows title it and its button differently. */
    val documentType: DocumentType,
    val imageRes: Int? = null,
    val logoUri: String? = null,
    val legalName: String = "",
    val identifier: String = "",
    val country: String = "",
    val supportUri: String = "",
    /**
     * Where "Report" sends the user: the supervisory authority named by the issuer's registration
     * certificate. Without one the report button is not shown (WD-5516); there is no default authority.
     */
    val supervisoryAuthorityUri: String? = null,
    /** Set, along with the other `eid*` fields, for the eID service provider; see [eidCertificate]. */
    val eidCertificateIssuerName: String? = null,
    val eidSubjectUrl: String? = null,
    val eidIssuerUrl: String? = null,
    val eidTermsOfUsage: String = "",
    val eidValidFromEpochMillis: Long = 0,
    val eidValidUntilEpochMillis: Long = 0,
) {

    /** The eID service provider [issuerName], described by its authorization [eidCertificate]. */
    constructor(
        issuerName: String,
        documentType: DocumentType,
        eidCertificate: EidCertificateDetails,
    ) : this(
        issuerName = issuerName,
        documentType = documentType,
        eidCertificateIssuerName = eidCertificate.issuerName,
        eidSubjectUrl = eidCertificate.subjectUrl,
        eidIssuerUrl = eidCertificate.issuerUrl,
        eidTermsOfUsage = eidCertificate.termsOfUsage,
        eidValidFromEpochMillis = eidCertificate.validFromEpochMillis,
        eidValidUntilEpochMillis = eidCertificate.validUntilEpochMillis,
    )

    /**
     * The eID service provider's authorization certificate. When set, the screen shows it in place of
     * the logo, the PID rows below "Name" and the report button, as TR-03124 asks before the card is read.
     */
    val eidCertificate: EidCertificateDetails?
        get() = eidCertificateIssuerName?.let {
            EidCertificateDetails(
                subjectUrl = eidSubjectUrl,
                issuerName = it,
                issuerUrl = eidIssuerUrl,
                termsOfUsage = eidTermsOfUsage,
                validFromEpochMillis = eidValidFromEpochMillis,
                validUntilEpochMillis = eidValidUntilEpochMillis,
            )
        }
}

/** What the eID service provider's certificate says beyond its subject's name, which is the issuer name. */
data class EidCertificateDetails(
    val subjectUrl: String?,
    val issuerName: String,
    val issuerUrl: String?,
    /** Free text naming the bodies that oversee the provider's data protection. */
    val termsOfUsage: String,
    val validFromEpochMillis: Long,
    val validUntilEpochMillis: Long,
)
