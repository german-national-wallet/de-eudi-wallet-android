package eu.europa.ec.commonfeature.ui.issuer_details

import android.annotation.SuppressLint
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import eu.europa.ec.commonfeature.model.DocumentType
import eu.europa.ec.commonfeature.ui.issuer_details.model.EidCertificateDetails
import eu.europa.ec.commonfeature.ui.issuer_details.model.IssuerInfo
import eu.europa.ec.resourceslogic.R
import eu.europa.ec.resourceslogic.theme.values.ThemeColors
import eu.europa.ec.uilogic.component.AppIcons
import eu.europa.ec.uilogic.component.ClickableArea
import eu.europa.ec.uilogic.component.IconData
import eu.europa.ec.uilogic.component.ListItem
import eu.europa.ec.uilogic.component.ListItemData
import eu.europa.ec.uilogic.component.ListItemLeadingContentData
import eu.europa.ec.uilogic.component.ListItemMainContentData
import eu.europa.ec.uilogic.component.ListItemTrailingContentData
import eu.europa.ec.uilogic.component.TextAndIcon
import eu.europa.ec.uilogic.component.content.ContentScreen
import eu.europa.ec.uilogic.component.preview.PreviewTheme
import eu.europa.ec.uilogic.component.preview.ThemeModeWithGermanAndEnglishPreviews
import eu.europa.ec.uilogic.component.utils.SPACING_LARGE
import eu.europa.ec.uilogic.component.utils.SPACING_SMALL
import eu.europa.ec.uilogic.component.wrap.ButtonConfig
import eu.europa.ec.uilogic.component.wrap.ButtonType
import eu.europa.ec.uilogic.component.wrap.TextConfig
import eu.europa.ec.uilogic.component.wrap.WrapAsyncImage
import eu.europa.ec.uilogic.component.wrap.WrapButton
import eu.europa.ec.uilogic.component.wrap.WrapImage
import eu.europa.ec.uilogic.component.wrap.WrapText
import eu.europa.ec.uilogic.extension.openUrl
import org.sprind.wallet.resourceslogic.theme.values.ThemeTextStyles
import org.sprind.wallet.uilogic.component.dialog.RedirectInfoDialog
import org.sprind.wallet.uilogic.component.dialog.RedirectInfoDialogConfig
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun IssuerDetailsContent(
    navController: NavController,
    viewModel: IssuerDetailsViewModel,
) {
    val state: State by viewModel.viewState.collectAsStateWithLifecycle()
    ContentScreen(
        onBack = { viewModel.setEvent(Event.Pop) },
        stickyBottom = { padding ->
            if (state.reportLink != null) {
                IssuerDetailsStickyButton(
                    modifier = Modifier.padding(padding),
                    textRes = state.issuerData.documentType.issuerDetailsStrings().secButton,
                    onClick = { viewModel.setEvent(Event.Report) }
                )
            }
        },
    ) { paddingValues ->
        IssuerDetailsBody(
            issuerData = state.issuerData,
            onEvent = viewModel::setEvent,
            modifier = Modifier.padding(paddingValues)
        )
        IssuerDetailsNavigationEffect(
            navController = navController,
            viewModel = viewModel
        )
    }

    state.pendingLink?.let { link ->
        RedirectInfoDialog(
            config = RedirectInfoDialogConfig(
                target = link.toUri(),
                onConfirm = { viewModel.setEvent(Event.LinkConfirmed) },
                onDismiss = { viewModel.setEvent(Event.LinkDismissed) },
            )
        )
    }
}

/** The report button at the bottom of a provider's details; also used by the relying party's (WD-5511). */
@Composable
internal fun IssuerDetailsStickyButton(
    modifier: Modifier = Modifier,
    @StringRes textRes: Int,
    onClick: () -> Unit,
) {
    WrapButton(
        buttonConfig = ButtonConfig(
            type = ButtonType.SECONDARY,
            onClick = onClick
        ),
        modifier = modifier.fillMaxWidth()
    ) {
        TextAndIcon(
            textValue = stringResource(textRes),
            textConfig = TextConfig(
                style = ThemeTextStyles.onSecondaryButton,
                color = ThemeColors.onSecondaryButton,
            ),
            rightIconData = AppIcons.OpenNew,
            iconModifier = Modifier
                .padding(start = SPACING_SMALL.dp)
                .size(18.dp),
            customTint = ThemeColors.onSecondaryButton
        )
    }
}

@Composable
private fun IssuerDetailsBody(
    issuerData: IssuerInfo,
    onEvent: (Event) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(SPACING_LARGE.dp),
        horizontalAlignment = Alignment.Start
    ) {
        WrapText(
            text = stringResource(issuerData.documentType.issuerDetailsStrings().title),
            textConfig = TextConfig(
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onBackground
            )
        )

        val eidCertificate = issuerData.eidCertificate
        if (eidCertificate != null) {
            EidCertificateItems(name = issuerData.issuerName, certificate = eidCertificate)
        } else {
            IssuerLogo(issuerData)
            IssuerDetailsItems(issuerData, onEvent)
        }
    }
}

/** The eID service provider, the certificate issuer vouching for it, and the bodies overseeing it. */
@Composable
private fun EidCertificateItems(name: String, certificate: EidCertificateDetails) {
    IssuerDetailItem(
        leadingIcon = AppIcons.Building,
        label = stringResource(R.string.pid_issuance_data_consent_issuer_label_name),
        value = name,
    )
    certificate.subjectUrl?.let {
        IssuerDetailItem(
            leadingIcon = AppIcons.Globe,
            label = stringResource(R.string.pid_issuance_data_consent_issuer_label_website),
            value = it,
        )
    }
    IssuerDetailItem(
        leadingIcon = AppIcons.Event,
        label = stringResource(R.string.pid_issuance_data_consent_issuer_label_certifacte_valid),
        value = certificate.validity(),
    )

    SectionTitle(stringResource(R.string.pid_issuance_data_consent_issuer_title_2))
    IssuerDetailItem(
        leadingIcon = AppIcons.Balance,
        label = stringResource(R.string.pid_issuance_data_consent_issuer_label_name_2),
        value = certificate.issuerName,
    )
    certificate.issuerUrl?.let {
        IssuerDetailItem(
            leadingIcon = AppIcons.Globe,
            label = stringResource(R.string.pid_issuance_data_consent_issuer_label_website),
            value = it,
        )
    }

    if (certificate.termsOfUsage.isNotBlank()) {
        SectionTitle(stringResource(R.string.pid_issuance_data_consent_issuer_headline_3))
        WrapText(
            text = certificate.termsOfUsage,
            textConfig = TextConfig(
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = Int.MAX_VALUE,
            ),
        )
    }
}

@Composable
private fun SectionTitle(text: String) {
    WrapText(
        text = text,
        textConfig = TextConfig(
            style = MaterialTheme.typography.labelLarge,
            color = ThemeColors.onBackgroundVariant,
        ),
    )
}

/** The span the provider's authorization holds, as dates in the user's locale. */
@Composable
private fun EidCertificateDetails.validity(): String {
    val locale = LocalConfiguration.current.locales[0]
    val formatter = remember(locale) { DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG).withLocale(locale) }
    fun format(epochMillis: Long) =
        formatter.format(Instant.ofEpochMilli(epochMillis).atZone(ZoneId.systemDefault()))
    return "${format(validFromEpochMillis)} – ${format(validUntilEpochMillis)}"
}

@Composable
private fun IssuerLogo(issuerData: IssuerInfo) {
    val logoModifier = Modifier
        .size(56.dp)
        .clip(CircleShape)

    when {
        issuerData.logoUri != null -> {
            WrapAsyncImage(
                contentDescription = issuerData.issuerName,
                modifier = logoModifier,
                source = issuerData.logoUri
            )
        }

        issuerData.imageRes != null -> {
            WrapImage(
                contentDescription = issuerData.issuerName,
                modifier = logoModifier,
                painter = painterResource(issuerData.imageRes)
            )
        }
    }
}

@Composable
private fun IssuerDetailsItems(issuerData: IssuerInfo, onEvent: (Event) -> Unit) {
    issuerData.detailItems().forEach { item ->
        IssuerDetailItem(
            leadingIcon = item.leadingIcon,
            label = stringResource(item.labelRes),
            value = item.value,
            trailingIcon = item.trailingIcon,
            onClick = item.clickEvent
                ?.takeIf { item.value.isNotBlank() }
                ?.let { event -> { onEvent(event) } },
        )
    }
}

@Composable
private fun IssuerDetailsNavigationEffect(
    navController: NavController,
    viewModel: IssuerDetailsViewModel,
) {
    val context = LocalContext.current
    LaunchedEffect(Unit) {
        viewModel.effect.collect { effect ->
            when (effect) {
                Effect.Navigation.Pop -> navController.popBackStack()
                is Effect.Navigation.SwitchScreen -> Unit
                is Effect.Navigation.OpenLink -> context.openUrl(effect.uri)
            }
        }
    }
}

/** One labelled row of a provider's details; also used by the relying party's (WD-5511). */
@Composable
internal fun IssuerDetailItem(
    leadingIcon: IconData,
    label: String,
    value: String,
    trailingIcon: IconData? = null,
    onClick: (() -> Unit)? = null,
) {

    ListItem(
        item = ListItemData(
            itemId = "",
            leadingContentData = ListItemLeadingContentData.Icon(
                size = 20,
                iconData = leadingIcon,
                tint = MaterialTheme.colorScheme.onSurface
            ),
            overlineText = label,
            mainContentData = ListItemMainContentData.Text(value.ifBlank { "-" }),
            trailingContentData = trailingIcon?.takeIf { value.isNotBlank() }?.let {
                ListItemTrailingContentData.Icon(
                    size = 20,
                    iconData = it,
                )
            },
        ),
        overlineTextStyle = MaterialTheme.typography.labelLarge.copy(
            color = ThemeColors.onBackgroundVariant
        ),
        onItemClick = onClick?.let { { _ -> it() } },
        clickableAreas = listOf(ClickableArea.ENTIRE_ROW, ClickableArea.TRAILING_CONTENT),
    )
}

private data class IssuerDetailUiItem(
    val leadingIcon: IconData,
    val labelRes: Int,
    val value: String,
    val trailingIcon: IconData? = null,
    /** Sent when the row is tapped; `null` for rows that are not actionable. */
    val clickEvent: Event? = null,
)

/** The always-present strings that differ between the PID and EAA flows. */
private data class IssuerDetailsStrings(
    val title: Int,
    val secButton: Int,
)

private fun DocumentType.issuerDetailsStrings(): IssuerDetailsStrings = when (this) {
    DocumentType.PID -> IssuerDetailsStrings(
        title = R.string.pid_issuance_data_consent_issuer_title,
        secButton = R.string.pid_issuance_data_consent_issuer_sec_button,
    )

    DocumentType.EAA -> IssuerDetailsStrings(
        title = R.string.eaa_issuance_eaa_info_issuer_title,
        secButton = R.string.eaa_issuance_eaa_info_issuer_sec_button,
    )
}

/** The provider as its registration certificate states it; the same rows for PID and EAA, as on iOS. */
private fun IssuerInfo.detailItems(): List<IssuerDetailUiItem> = listOf(
    IssuerDetailUiItem(
        leadingIcon = AppIcons.Store,
        labelRes = R.string.pid_issuance_data_consent_label_trade_name,
        value = issuerName,
    ),
    IssuerDetailUiItem(
        leadingIcon = AppIcons.Balance,
        labelRes = R.string.pid_issuance_data_consent_label_legal_name,
        value = legalName,
    ),
    IssuerDetailUiItem(
        leadingIcon = AppIcons.CharacterWholeNumber,
        labelRes = R.string.pid_issuance_data_consent_label_identifier,
        value = identifier,
    ),
    IssuerDetailUiItem(
        leadingIcon = AppIcons.Globe,
        labelRes = R.string.pid_issuance_data_consent_label_country,
        value = country,
    ),
    IssuerDetailUiItem(
        leadingIcon = AppIcons.Help,
        labelRes = R.string.pid_issuance_data_consent_label_support_uri,
        value = supportUri,
        trailingIcon = AppIcons.OpenNew,
        clickEvent = Event.SupportPressed,
    ),
)

@SuppressLint("ViewModelConstructorInComposable")
@ThemeModeWithGermanAndEnglishPreviews
@Composable
private fun IssuerDetailScreenPidPreview() {
    val vm = IssuerDetailsViewModel(
        issuerInfo = IssuerInfo(
            issuerName = "Bundesdruckerei GmbH",
            legalName = "Bundesdruckerei GmbH",
            identifier = "DP:DE-du-f553fd5845a0ee9c936c1ac60af8cad8479627a3",
            country = "DE",
            supportUri = "https://www.bundesdruckerei.de/de/support",
            supervisoryAuthorityUri = "https://www.bfdi.bund.de",
            imageRes = R.drawable.bundesdruckerei_logo_squared,
            documentType = DocumentType.PID,
        )
    )
    PreviewTheme {
        IssuerDetailsContent(
            navController = NavController(LocalContext.current),
            viewModel = vm,
        )
    }
}

@SuppressLint("ViewModelConstructorInComposable")
@ThemeModeWithGermanAndEnglishPreviews
@Composable
private fun IssuerDetailScreenEidCertificatePreview() {
    val vm = IssuerDetailsViewModel(
        issuerInfo = IssuerInfo(
            issuerName = "Bundesdruckerei GmbH",
            documentType = DocumentType.PID,
            eidCertificate = EidCertificateDetails(
                subjectUrl = "https://www.bundesdruckerei.de",
                issuerName = "D-Trust GmbH",
                issuerUrl = "https://www.d-trust.net",
                termsOfUsage = "Der Landesbeauftragte für Datenschutz und Informationsfreiheit\nGeorgstraße 122-124\n27570 Bremerhaven",
                validFromEpochMillis = 1_767_225_600_000,
                validUntilEpochMillis = 1_798_675_200_000,
            ),
        )
    )
    PreviewTheme {
        IssuerDetailsContent(
            navController = NavController(LocalContext.current),
            viewModel = vm,
        )
    }
}

/** No authority in the certificate, so no report button. */
@SuppressLint("ViewModelConstructorInComposable")
@ThemeModeWithGermanAndEnglishPreviews
@Composable
private fun IssuerDetailScreenEaaPreview() {
    val vm = IssuerDetailsViewModel(
        issuerInfo = IssuerInfo(
            issuerName = "University XY",
            legalName = "University XY e.V.",
            identifier = "NTRDE-1234675690878",
            country = "DE",
            supportUri = "https://university-xy.de/contact",
            documentType = DocumentType.EAA,
        )
    )
    PreviewTheme {
        IssuerDetailsContent(
            navController = NavController(LocalContext.current),
            viewModel = vm,
        )
    }
}
