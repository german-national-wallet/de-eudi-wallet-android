package eu.europa.ec.commonfeature.ui.request.views

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import eu.europa.ec.commonfeature.model.DocumentType
import eu.europa.ec.commonfeature.ui.request.RequestScreenStep
import eu.europa.ec.commonfeature.ui.request.State
import eu.europa.ec.commonfeature.ui.request.model.RequestDocumentClaim
import eu.europa.ec.commonfeature.ui.request.model.RequestDocumentItemUi
import eu.europa.ec.resourceslogic.R
import eu.europa.ec.resourceslogic.theme.values.ThemeColors
import eu.europa.ec.resourceslogic.theme.values.ThemeShapes
import eu.europa.ec.resourceslogic.theme.values.parseCssColor
import eu.europa.ec.uilogic.component.AppIcons
import eu.europa.ec.uilogic.component.RelyingPartyData
import eu.europa.ec.uilogic.component.content.ContentCredentialTopBarBrand
import eu.europa.ec.uilogic.component.content.ContentHeaderConfig
import eu.europa.ec.uilogic.component.content.CredentialBrandLogo
import eu.europa.ec.uilogic.component.preview.PreviewTheme
import eu.europa.ec.uilogic.component.preview.ThemeModeWithGermanAndEnglishPreviews
import eu.europa.ec.uilogic.component.utils.BORDER_STROKE_1
import eu.europa.ec.uilogic.component.utils.SPACING_EXTRA_MEDIUM
import eu.europa.ec.uilogic.component.utils.SPACING_LARGE
import eu.europa.ec.uilogic.component.utils.SPACING_LARGE_32
import eu.europa.ec.uilogic.component.utils.SPACING_MEDIUM
import eu.europa.ec.uilogic.component.utils.SPACING_SMALL
import eu.europa.ec.uilogic.component.wrap.ButtonConfig
import eu.europa.ec.uilogic.component.wrap.ButtonType
import eu.europa.ec.uilogic.component.wrap.WrapButton
import eu.europa.ec.uilogic.component.wrap.WrapIcon
import eu.europa.ec.uilogic.component.wrap.WrapModalBottomSheet
import kotlinx.serialization.json.JsonArray
import org.multipaz.request.MdocRequestedClaim
import org.sprind.wallet.uilogic.component.CredentialClaimsCard
import org.sprind.wallet.uilogic.component.CredentialClaimsHeader
import org.sprind.wallet.uilogic.component.CredentialClaimsVariant

/**
 * Credentials to present content section
 */
@Composable
fun CredentialDetailsView(
    modifier: Modifier = Modifier,
    state: State,
    initiallyExpanded: Boolean = false
) {
    Column(
        modifier = modifier.padding(bottom = SPACING_MEDIUM.dp),
        verticalArrangement = Arrangement.spacedBy(SPACING_LARGE_32.dp)
    ) {
        val requestDocuments: List<RequestDocumentItemUi?> = state.items.ifEmpty { listOf(null) }
        requestDocuments.forEach { requestDocument ->
            // Keyed by document id so each card owns its details state: opening one leaves
            // the others alone and the state cannot move to another credential when the list changes.
            key(requestDocument?.domainPayload?.docId ?: "pid-fallback") {
                // claims for the given document. Read off the document row, not its first claim
                // row: a Credential Query without `claims` (OpenID4VP §6.4.1) leaves the document
                // with no rows, and falling through to state.claimItems would then render the
                // *previous* document's claims on this card.
                val claimItems = requestDocument?.domainPayload?.docClaimsDomain
                    ?: state.claimItems

                val claimItemLabels = claimItems.map { it.readableName }.distinct()

                var showDataDetails by rememberSaveable { mutableStateOf(initiallyExpanded) }

                val isPid = requestDocument == null ||
                    requestDocument.domainPayload.documentType == DocumentType.PID
                val credentialName = requestDocument?.credentialName()
                    ?: stringResource(R.string.global_pid_credential_name)
                // As on the credential's detail screen: the PID shows the federal eagle, an EAA its
                // issuer's name and logo on the issuer's color.
                val eaa = requestDocument?.domainPayload?.eaaCardData
                val issuer = if (isPid) {
                    stringResource(R.string.pid_presentation_data_consent_credential_subline)
                } else eaa?.name.orEmpty()
                val brand = if (isPid) {
                    ContentCredentialTopBarBrand.FederalEagle
                } else {
                    ContentCredentialTopBarBrand.Issuer(
                        logoUri = eaa?.logoUri?.toString(),
                        issuerColor = parseCssColor(eaa?.backgroundColor, ThemeColors.defaultEaa),
                    )
                }

                CredentialClaimsCard(
                    name = credentialName,
                    issuer = issuer,
                    claimLabels = claimItemLabels,
                    logo = { CredentialBrandLogo(brand) },
                    aboveClaims = {
                        ValuesChip(
                            modifier = Modifier.padding(
                                start = VALUES_CHIP_START_PADDING,
                                top = SPACING_MEDIUM.dp,
                            ),
                            requested = requestDocument?.requestedClaimsCount ?: claimItems.size,
                            total = requestDocument?.totalClaimsCount ?: claimItems.size,
                        )
                    },
                    footer = {
                        ShowDetailsButton(
                            modifier = Modifier.padding(
                                start = SPACING_EXTRA_MEDIUM.dp,
                                end = SPACING_EXTRA_MEDIUM.dp,
                                bottom = SPACING_MEDIUM.dp,
                            ),
                            onClick = { showDataDetails = true },
                        )
                    },
                )

                if (showDataDetails) {
                    CredentialDetailsSheet(
                        name = credentialName,
                        issuer = issuer,
                        brand = brand,
                        claimItems = claimItems,
                        onDismiss = { showDataDetails = false },
                    )
                }
            }
        }
    }
}

/**
 * Resolves the credential name for PID and EAAs
 * TODO resolve with docName instead, at the moment the docName is "German PID" we either need a sync with PIDP or update in our mapping
 */
@Composable
private fun RequestDocumentItemUi.credentialName(): String {
    // Off the document row, not its first claim row: a Credential Query without `claims`
    // leaves the document with no rows, and the card would then be titled with an empty name.
    return if (domainPayload.documentType == DocumentType.PID) {
        stringResource(R.string.global_pid_credential_name)
    } else {
        domainPayload.eaaCardData?.description ?: domainPayload.docName
    }
}

/** How many of the credential's values the service asks for. */
@Composable
private fun ValuesChip(
    requested: Int,
    total: Int,
    modifier: Modifier = Modifier,
) {
    Text(
        modifier = modifier
            .background(MaterialTheme.colorScheme.surfaceContainer, MaterialTheme.shapes.small)
            .padding(horizontal = SPACING_EXTRA_MEDIUM.dp, vertical = SPACING_SMALL.dp),
        text = pluralStringResource(R.plurals.request_detail_values_count, total, requested, total),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onBackground,
    )
}

@Composable
private fun ShowDetailsButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Button(
        onClick = onClick,
        modifier = modifier
            .fillMaxWidth()
            .height(SHOW_DETAILS_BUTTON_HEIGHT),
        shape = CircleShape,
        colors = ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.tertiaryContainer,
            contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
        ),
        border = BorderStroke(BORDER_STROKE_1.dp, ThemeColors.tertiaryOutline),
        contentPadding = PaddingValues(start = SPACING_MEDIUM.dp, end = SPACING_LARGE.dp),
    ) {
        WrapIcon(
            iconData = AppIcons.Visibility,
            customTint = MaterialTheme.colorScheme.onTertiaryContainer,
        )
        Spacer(modifier = Modifier.width(SPACING_SMALL.dp))
        Text(
            text = stringResource(R.string.pid_presentation_data_consent_toggle_visible_button),
            style = MaterialTheme.typography.labelLarge,
        )
    }
}

/** The credential with every requested value, opened from "Show details". */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CredentialDetailsSheet(
    name: String,
    issuer: String,
    brand: ContentCredentialTopBarBrand,
    claimItems: List<RequestDocumentClaim>,
    onDismiss: () -> Unit,
) {
    WrapModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        shape = RoundedCornerShape(topStart = ThemeShapes.EXTRA_LARGE.dp, topEnd = ThemeShapes.EXTRA_LARGE.dp),
        dragHandle = {},
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        // Header and close button stay put; only the values scroll once the sheet is full.
        Column(modifier = Modifier.navigationBarsPadding()) {
            CredentialClaimsHeader(
                name = name,
                issuer = issuer,
                logo = { CredentialBrandLogo(brand) },
                variant = CredentialClaimsVariant.SHEET,
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            ClaimValueList(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = SHEET_CLAIM_HORIZONTAL_PADDING),
                claimItems = claimItems,
            )
            WrapButton(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(
                        start = SPACING_MEDIUM.dp,
                        top = SPACING_LARGE.dp,
                        end = SPACING_MEDIUM.dp,
                        bottom = SPACING_EXTRA_MEDIUM.dp,
                    ),
                buttonConfig = ButtonConfig(type = ButtonType.SECONDARY, onClick = onDismiss),
            ) {
                Text(text = stringResource(R.string.global_close_button))
            }
        }
    }
}

/** Each requested value under its name, separated by a rule. */
@Composable
private fun ClaimValueList(
    claimItems: List<RequestDocumentClaim>,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier) {
        claimItems.forEachIndexed { index, claim ->
            if (index > 0) HorizontalDivider(color = MaterialTheme.colorScheme.tertiaryContainer)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = SPACING_SMALL.dp),
                verticalArrangement = Arrangement.spacedBy(SPACING_SMALL.dp),
            ) {
                Text(
                    text = claim.readableName,
                    style = MaterialTheme.typography.labelLarge,
                    color = ThemeColors.onBackgroundVariant,
                )
                Text(
                    text = claim.labelValue,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
        }
    }
}

private val VALUES_CHIP_START_PADDING = 12.dp
private val SHOW_DETAILS_BUTTON_HEIGHT = 40.dp
private val SHEET_CLAIM_HORIZONTAL_PADDING = 20.dp

/** Placeholder request entry for the previews below; real rows carry the request's own. */
private val previewRequestedClaim = MdocRequestedClaim(
    id = null,
    docType = "",
    namespaceName = "",
    dataElementName = "",
    intentToRetain = false,
    values = JsonArray(emptyList()),
)

@ThemeModeWithGermanAndEnglishPreviews
@Composable
private fun CredentialDetailsPreviewWithoutDetail() {
    val claimItems = listOf(
        RequestDocumentClaim(
            requestedClaim = previewRequestedClaim,
            elementIdentifier = "",
            value = "MUSTERMANN",
            readableName = stringResource(R.string.pid_issuance_data_consent_label_name),
            isRequired = true,
            isAvailable = true,
            withoutDetailLabel = stringResource(R.string.pid_issuance_data_consent_label_name),
            labelValue = "MUSTERMANN",
            path = listOf(),
        ),
        RequestDocumentClaim(
            requestedClaim = previewRequestedClaim,
            elementIdentifier = "",
            value = "ERIKA",
            readableName = stringResource(R.string.pid_issuance_data_consent_label_first_names),
            isRequired = true,
            isAvailable = true,
            withoutDetailLabel = stringResource(R.string.pid_issuance_data_consent_label_first_names),
            labelValue = "ERIKA",
            path = listOf(),
        ),
        RequestDocumentClaim(
            requestedClaim = previewRequestedClaim,
            elementIdentifier = "",
            value = "23.05.1983",
            readableName = stringResource(R.string.pid_issuance_data_consent_label_birth_date),
            isRequired = true,
            isAvailable = true,
            withoutDetailLabel = stringResource(R.string.pid_issuance_data_consent_label_birth_date),
            labelValue = "23.05.1983",
            path = listOf(),
        ),
    )

    val labels = claimItems.map {
        it.withoutDetailLabel
    }.distinct()


    PreviewTheme {
        CredentialDetailsView(
            state = State(
                claimItems = claimItems,
                claimItemLabels = labels,
                currentStep = RequestScreenStep.CredentialPreview,
                headerConfig = ContentHeaderConfig(
                    description = stringResource(R.string.pid_presentation_rp_info_paragraph_1)+"\n\n" +stringResource(R.string.pid_presentation_rp_info_paragraph_2) ,
                    purposeText = stringResource(R.string.request_header_main_text),
                    relyingPartyData = RelyingPartyData(
                        isVerified = true,
                        name = stringResource(R.string.request_relying_party_default_name),
                        description = stringResource(R.string.request_relying_party_description)
                    )
                ),
            ),
        )
    }
}

@ThemeModeWithGermanAndEnglishPreviews
@Composable
private fun CredentialDetailsPreviewWithDetail() {
    PreviewTheme {
        val claimItems = listOf(
            RequestDocumentClaim(
                requestedClaim = previewRequestedClaim,
                elementIdentifier = "",
                value = "MUSTERMANN",
                readableName = stringResource(R.string.pid_issuance_data_consent_label_name),
                isRequired = true,
                isAvailable = true,
                withoutDetailLabel = stringResource(R.string.pid_issuance_data_consent_label_name),
                labelValue = "MUSTERMANN",
                path = listOf(),
            ),
            RequestDocumentClaim(
                requestedClaim = previewRequestedClaim,
                elementIdentifier = "",
                value = "ERIKA",
                readableName = stringResource(R.string.pid_issuance_data_consent_label_first_names),
                isRequired = true,
                isAvailable = true,
                withoutDetailLabel = stringResource(R.string.pid_issuance_data_consent_label_first_names),
                labelValue = "ERIKA",
                path = listOf(),
            ),
            RequestDocumentClaim(
                requestedClaim = previewRequestedClaim,
                elementIdentifier = "",
                value = "23.05.1983",
                readableName = stringResource(R.string.pid_issuance_data_consent_label_birth_date),
                isRequired = true,
                isAvailable = true,
                withoutDetailLabel = stringResource(R.string.pid_issuance_data_consent_label_birth_date),
                labelValue = "23.05.1983",
                path = listOf(),
            ),
        )


        CredentialDetailsView(
            state = State(
                claimItems = claimItems,
                currentStep = RequestScreenStep.CredentialPreview,
                headerConfig = ContentHeaderConfig(
                    description = stringResource(R.string.pid_presentation_rp_info_paragraph_1)+"\n\n" +stringResource(R.string.pid_presentation_rp_info_paragraph_2) ,
                    purposeText = stringResource(R.string.request_header_main_text),
                    relyingPartyData = RelyingPartyData(
                        isVerified = true,
                        name = stringResource(R.string.request_relying_party_default_name),
                        description = stringResource(R.string.request_relying_party_description)
                    )
                ),
            ),
            initiallyExpanded = true
        )
    }
}
