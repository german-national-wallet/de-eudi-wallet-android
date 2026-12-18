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

package org.sprind.wallet.dashboardfeature.ui.settings.mdvmerrors

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import eu.europa.ec.resourceslogic.R
import eu.europa.ec.uilogic.component.content.ContentScreen
import eu.europa.ec.uilogic.component.preview.PreviewTheme
import eu.europa.ec.uilogic.component.preview.ThemeModeWithGermanAndEnglishPreviews
import eu.europa.ec.uilogic.component.utils.LifecycleEffect
import eu.europa.ec.uilogic.component.utils.SPACING_LARGE
import eu.europa.ec.uilogic.component.utils.SPACING_SMALL
import eu.europa.ec.uilogic.component.wrap.Banner
import org.sprind.wallet.commonfeature.debug.simulatableMdvmErrors
import org.sprind.wallet.networklogic.mdvm.model.error.MdvmErrorType
import org.sprind.wallet.networklogic.mdvm.model.error.category
import org.sprind.wallet.uilogic.component.ContentTemplateBody
import org.sprind.wallet.uilogic.component.ContentTemplateConfig

@Composable
fun MdvmErrorsScreen(
    viewModel: MdvmErrorsViewModel,
    navController: NavController,
) {
    val state by viewModel.viewState.collectAsStateWithLifecycle()
    // The armed error is one-shot: an MDVM request on resume (e.g. the PIN entry) may have taken it.
    LifecycleEffect(
        lifecycleOwner = LocalLifecycleOwner.current,
        lifecycleEvent = Lifecycle.Event.ON_RESUME,
    ) {
        viewModel.setEvent(Event.OnResume)
    }
    Content(
        errors = state.errors,
        armedError = state.armedError,
        onArm = { viewModel.setEvent(Event.OnArm(it)) },
        onBack = { navController.popBackStack() },
    )
}

@Composable
private fun Content(
    errors: List<MdvmErrorType>,
    armedError: MdvmErrorType?,
    onArm: (MdvmErrorType?) -> Unit,
    onBack: () -> Unit,
) {
    ContentScreen(onBack = onBack) { paddingValues ->
        ContentTemplateBody(
            modifier = Modifier.padding(paddingValues),
            templateConfig = ContentTemplateConfig(verticalSpacing = SPACING_LARGE.dp),
            title = {
                Text(
                    text = stringResource(R.string.settings_mdvm_errors_title),
                    style = MaterialTheme.typography.titleMedium,
                )
            },
            body = {
                Banner(body = stringResource(R.string.settings_mdvm_errors_banner))
            },
            extraContent = {
                Column(
                    modifier = Modifier.selectableGroup(),
                    verticalArrangement = Arrangement.spacedBy(SPACING_SMALL.dp),
                ) {
                    ErrorOption(
                        label = stringResource(R.string.settings_mdvm_errors_off),
                        supportingText = null,
                        selected = armedError == null,
                        onClick = { onArm(null) },
                    )
                    errors.forEach { error ->
                        ErrorOption(
                            // Error codes are technical names and are not translated.
                            label = error.code,
                            supportingText = if (error.category?.wipesWalletData == true) {
                                stringResource(R.string.settings_mdvm_errors_wipes_data)
                            } else {
                                null
                            },
                            selected = armedError == error,
                            onClick = { onArm(error) },
                        )
                    }
                }
            },
        )
    }
}

@Composable
private fun ErrorOption(
    label: String,
    supportingText: String?,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // The row handles the click, so the radio button stays out of the accessibility tree.
        RadioButton(selected = selected, onClick = null)
        Column(modifier = Modifier.padding(start = SPACING_SMALL.dp)) {
            Text(text = label, style = MaterialTheme.typography.bodyLarge)
            supportingText?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
}

@Composable
@ThemeModeWithGermanAndEnglishPreviews
private fun MdvmErrorsScreenPreview() {
    PreviewTheme {
        Content(
            errors = simulatableMdvmErrors,
            armedError = MdvmErrorType.SECURITY_VIOLATION,
            onArm = { },
            onBack = { },
        )
    }
}
