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

package org.sprind.wallet.cardreaderfeature.ui.document.consent

import androidx.annotation.StringRes
import com.governikus.ausweisapp.sdkwrapper.card.core.AccessRight
import eu.europa.ec.commonfeature.model.DocumentType
import eu.europa.ec.commonfeature.ui.issuer_details.model.EidCertificateDetails
import eu.europa.ec.commonfeature.ui.issuer_details.model.IssuerInfo
import eu.europa.ec.resourceslogic.R
import org.sprind.wallet.corelogic.eid.EidCertificate
import org.sprind.wallet.corelogic.eid.EidRequest

/**
 * What the eID service provider asks to read from the card, and who it is, as the SDK reported them:
 * TR-03124 has both shown to the user before the card is read.
 */
data class EidConsent(
    @param:StringRes val attributeLabels: List<Int>,
    val certificate: EidCertificate,
) {
    /** The provider's details, for the issuer screen. */
    fun issuerInfo(): IssuerInfo = IssuerInfo(
        issuerName = certificate.subjectName,
        documentType = DocumentType.PID,
        eidCertificate = EidCertificateDetails(
            subjectUrl = certificate.subjectUrl,
            issuerName = certificate.issuerName,
            issuerUrl = certificate.issuerUrl,
            termsOfUsage = certificate.termsOfUsage,
            validFromEpochMillis = certificate.validFrom.toEpochMilli(),
            validUntilEpochMillis = certificate.validUntil.toEpochMilli(),
        ),
    )
}

/** Lists what accepting reads, which the engine has narrowed down to the required rights. */
fun EidRequest.AccessRights.toConsent(): EidConsent = EidConsent(
    attributeLabels = effective.mapNotNull { it.labelRes() },
    certificate = certificate,
)

/**
 * The label of a right that reads a data group or verifies against one. The rights that write to the
 * card or manage it read nothing the user is asked about, and have none.
 */
@StringRes
internal fun AccessRight.labelRes(): Int? = when (this) {
    AccessRight.DOCUMENT_TYPE -> R.string.pid_issuance_data_consent_label_document_type
    AccessRight.ISSUING_COUNTRY -> R.string.pid_presentation_data_consent_label_issuing_country
    AccessRight.VALID_UNTIL -> R.string.pid_issuance_data_consent_label_expire_date
    AccessRight.GIVEN_NAMES -> R.string.pid_issuance_data_consent_label_first_names
    AccessRight.FAMILY_NAME -> R.string.pid_issuance_data_consent_label_name
    AccessRight.ARTISTIC_NAME -> R.string.pid_issuance_data_consent_label_artist_name
    AccessRight.DOCTORAL_DEGREE -> R.string.pid_issuance_data_consent_label_title
    AccessRight.DATE_OF_BIRTH -> R.string.pid_issuance_data_consent_label_birth_date
    AccessRight.PLACE_OF_BIRTH -> R.string.pid_issuance_data_consent_label_place_of_birth
    AccessRight.NATIONALITY -> R.string.pid_issuance_data_consent_label_nationality
    AccessRight.BIRTH_NAME -> R.string.pid_issuance_data_consent_label_birth_name
    AccessRight.ADDRESS -> R.string.pid_issuance_data_consent_label_address
    AccessRight.COMMUNITY_ID -> R.string.pid_issuance_data_consent_label_community_id
    AccessRight.RESIDENCE_PERMIT_I -> R.string.pid_issuance_data_consent_label_residence_permit_1
    AccessRight.RESIDENCE_PERMIT_II -> R.string.pid_issuance_data_consent_label_residence_permit_2
    AccessRight.ADDRESS_VERIFICATION -> R.string.pid_issuance_data_consent_label_address_verification
    AccessRight.AGE_VERIFICATION -> R.string.pid_issuance_data_consent_label_age_verification
    AccessRight.PSEUDONYM -> R.string.pid_issuance_data_consent_label_pseudonym
    AccessRight.WRITE_ADDRESS,
    AccessRight.WRITE_COMMUNITY_ID,
    AccessRight.WRITE_RESIDENCE_PERMIT_I,
    AccessRight.WRITE_RESIDENCE_PERMIT_II,
    AccessRight.CAN_ALLOWED,
    AccessRight.PIN_MANAGEMENT,
        -> null
}
