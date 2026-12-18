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

package org.sprind.wallet.commonfeature.ui.relyingpartydetails

import android.annotation.SuppressLint
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import eu.europa.ec.commonfeature.ui.issuer_details.IssuerDetailItem
import eu.europa.ec.commonfeature.ui.issuer_details.IssuerDetailsStickyButton
import eu.europa.ec.resourceslogic.R
import eu.europa.ec.uilogic.component.AppIcons
import eu.europa.ec.uilogic.component.content.ContentScreen
import eu.europa.ec.uilogic.component.preview.PreviewTheme
import eu.europa.ec.uilogic.component.preview.ThemeModeWithGermanAndEnglishPreviews
import eu.europa.ec.uilogic.component.utils.SPACING_LARGE
import eu.europa.ec.uilogic.component.wrap.TextConfig
import eu.europa.ec.uilogic.component.wrap.WrapText
import eu.europa.ec.uilogic.extension.openUrl
import org.sprind.wallet.uilogic.component.dialog.RedirectInfoDialog
import org.sprind.wallet.uilogic.component.dialog.RedirectInfoDialogConfig

/** The relying party's service details (WD-5511), per the `issuer_service_details` design. */
@Composable
fun RelyingPartyDetailsScreen(
    navController: NavController,
    viewModel: RelyingPartyDetailsViewModel,
) {
    val state: State by viewModel.viewState.collectAsStateWithLifecycle()
    val context = LocalContext.current

    ContentScreen(
        onBack = { viewModel.setEvent(Event.Pop) },
        stickyBottom = { padding ->
            if (state.reportLink != null) {
                IssuerDetailsStickyButton(
                    modifier = Modifier.padding(padding),
                    textRes = R.string.pid_presentation_rp_service_details_sec_button,
                    onClick = { viewModel.setEvent(Event.Report) },
                )
            }
        },
    ) { paddingValues ->
        RelyingPartyDetailsBody(
            details = state.details,
            modifier = Modifier.padding(paddingValues),
        )
    }

    state.pendingReportLink?.let { link ->
        RedirectInfoDialog(
            config = RedirectInfoDialogConfig(
                target = link.toUri(),
                onConfirm = { viewModel.setEvent(Event.ReportConfirmed) },
                onDismiss = { viewModel.setEvent(Event.ReportDismissed) },
            )
        )
    }

    LaunchedEffect(Unit) {
        viewModel.effect.collect { effect ->
            when (effect) {
                Effect.Navigation.Pop -> navController.popBackStack()
                is Effect.Navigation.OpenLink -> context.openUrl(effect.uri)
            }
        }
    }
}

@Composable
private fun RelyingPartyDetailsBody(
    details: RelyingPartyDetails,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(SPACING_LARGE.dp),
        horizontalAlignment = Alignment.Start,
    ) {
        WrapText(
            text = details.title,
            textConfig = TextConfig(
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onBackground,
            ),
        )
        // Spaced like the issuer details' rows, so both screens look alike.
        IssuerDetailItem(
            leadingIcon = AppIcons.Building,
            label = stringResource(R.string.pid_presentation_rp_service_details_label_name),
            value = details.name,
        )
        IssuerDetailItem(
            leadingIcon = AppIcons.Flag,
            label = stringResource(R.string.pid_presentation_rp_service_details_label_country),
            value = details.country,
        )
        IssuerDetailItem(
            leadingIcon = AppIcons.CharacterWholeNumber,
            label = stringResource(R.string.pid_presentation_rp_service_details_label_id),
            value = details.identifier,
        )
    }
}

@SuppressLint("ViewModelConstructorInComposable")
@ThemeModeWithGermanAndEnglishPreviews
@Composable
private fun RelyingPartyDetailsScreenPreview() {
    PreviewTheme {
        RelyingPartyDetailsScreen(
            navController = NavController(LocalContext.current),
            viewModel = RelyingPartyDetailsViewModel(
                RelyingPartyDetails(
                    title = "BVG Mobilität",
                    name = "Berliner Verkehrsbetriebe (BVG)",
                    country = "DE",
                    identifier = "LEIXG-529900T8BM49AURSDO55",
                    supervisoryAuthorityUri = "https://www.bfdi.bund.de",
                )
            ),
        )
    }
}

/** No validated certificate: only the name, and no report button. */
@SuppressLint("ViewModelConstructorInComposable")
@ThemeModeWithGermanAndEnglishPreviews
@Composable
private fun RelyingPartyDetailsScreenUnverifiedPreview() {
    PreviewTheme {
        RelyingPartyDetailsScreen(
            navController = NavController(LocalContext.current),
            viewModel = RelyingPartyDetailsViewModel(
                RelyingPartyDetails(title = "Unknown service", name = "Unknown service")
            ),
        )
    }
}
