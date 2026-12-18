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

package org.sprind.wallet.dashboardfeature.ui.settings.ratelimits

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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import eu.europa.ec.resourceslogic.R
import eu.europa.ec.uilogic.component.content.ContentScreen
import eu.europa.ec.uilogic.component.preview.PreviewTheme
import eu.europa.ec.uilogic.component.preview.ThemeModeWithGermanAndEnglishPreviews
import eu.europa.ec.uilogic.component.utils.SPACING_LARGE
import eu.europa.ec.uilogic.component.utils.SPACING_MEDIUM
import eu.europa.ec.uilogic.component.wrap.ButtonConfig
import eu.europa.ec.uilogic.component.wrap.ButtonType
import eu.europa.ec.uilogic.component.wrap.WrapButton
import org.sprind.wallet.businesslogic.config.FakeRateLimit
import org.sprind.wallet.businesslogic.config.FakeRateLimitTarget
import org.sprind.wallet.uilogic.component.ContentTemplateBody
import org.sprind.wallet.uilogic.component.ContentTemplateConfig
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

@Composable
fun RateLimitsScreen(
    viewModel: RateLimitsViewModel,
    navController: NavController,
) {
    val state by viewModel.viewState.collectAsStateWithLifecycle()
    LifecycleResumeEffect(Unit) {
        viewModel.setEvent(Event.OnResume)
        onPauseOrDispose { }
    }
    Content(
        fakeRateLimit = state.fakeRateLimit,
        armedFakeRateLimit = state.armedFakeRateLimit,
        onFakeRateLimitEvent = viewModel::setEvent,
        onBack = { navController.popBackStack() },
    )
}

@Composable
private fun Content(
    fakeRateLimit: FakeRateLimit,
    armedFakeRateLimit: FakeRateLimit?,
    onFakeRateLimitEvent: (Event) -> Unit,
    onBack: () -> Unit,
) {
    ContentScreen(onBack = onBack) { paddingValues ->
        ContentTemplateBody(
            modifier = Modifier.padding(paddingValues),
            templateConfig = ContentTemplateConfig(verticalSpacing = SPACING_LARGE.dp),
            title = {
                Text(
                    text = stringResource(R.string.settings_rate_limits_title),
                    style = MaterialTheme.typography.titleMedium,
                )
            },
            extraContent = {
                Column(verticalArrangement = Arrangement.spacedBy(SPACING_MEDIUM.dp)) {
                    FakeRateLimitSection(
                        fakeRateLimit = fakeRateLimit,
                        armedFakeRateLimit = armedFakeRateLimit,
                        onEvent = onFakeRateLimitEvent,
                    )
                }
            },
        )
    }
}

/** The `Retry-After` choices, with their labels; `null` for none. */
private val RETRY_AFTER_OPTIONS: List<Pair<Int, Duration?>> = listOf(
    R.string.settings_rate_limits_retry_after_seconds to 30.seconds,
    R.string.settings_rate_limits_retry_after_minutes to 90.seconds,
    R.string.settings_rate_limits_retry_after_unknown to null,
)

private val FakeRateLimitTarget.labelRes: Int
    get() = when (this) {
        FakeRateLimitTarget.MDVM -> R.string.settings_rate_limits_fake_429_target_mdvm
        FakeRateLimitTarget.WPB -> R.string.settings_rate_limits_fake_429_target_wpb
        FakeRateLimitTarget.RWSCA -> R.string.settings_rate_limits_fake_429_target_rwsca
        FakeRateLimitTarget.PID_ISSUER -> R.string.settings_rate_limits_fake_429_target_pid_issuer
        FakeRateLimitTarget.OTHER_HOST -> R.string.settings_rate_limits_fake_429_target_other_host
    }

private fun retryAfterLabelRes(retryAfter: Duration?): Int =
    RETRY_AFTER_OPTIONS.firstOrNull { it.second == retryAfter }?.first
        ?: R.string.settings_rate_limits_retry_after_unknown

/**
 * Arms a fake HTTP 429 for the next request to a chosen service, to see the rate-limit dialog in
 * the real flows (WD-5474), and shows whether one is still waiting for its request.
 */
@Composable
private fun FakeRateLimitSection(
    fakeRateLimit: FakeRateLimit,
    armedFakeRateLimit: FakeRateLimit?,
    onEvent: (Event) -> Unit,
) {
    Text(
        text = stringResource(R.string.settings_rate_limits_fake_429_section),
        style = MaterialTheme.typography.titleSmall,
    )
    Text(
        text = stringResource(R.string.settings_rate_limits_fake_429_description),
        style = MaterialTheme.typography.bodyMedium,
    )
    RadioGroup(
        options = FakeRateLimitTarget.entries.map { it.labelRes to it },
        selected = fakeRateLimit.target,
        onSelect = { onEvent(Event.OnFakeRateLimitTargetSelected(it)) },
    )
    RadioGroup(
        options = RETRY_AFTER_OPTIONS,
        selected = fakeRateLimit.retryAfter,
        onSelect = { onEvent(Event.OnFakeRateLimitRetryAfterSelected(it)) },
    )
    WrapButton(
        modifier = Modifier.fillMaxWidth(),
        buttonConfig = ButtonConfig(
            type = ButtonType.PRIMARY,
            onClick = { onEvent(Event.OnArmFakeRateLimit) },
        ),
    ) {
        Text(
            text = stringResource(R.string.settings_rate_limits_fake_429_arm),
            style = MaterialTheme.typography.labelLarge,
        )
    }
    Text(
        text = armedFakeRateLimit?.let {
            stringResource(
                R.string.settings_rate_limits_fake_429_armed,
                stringResource(it.target.labelRes),
                stringResource(retryAfterLabelRes(it.retryAfter)),
            )
        } ?: stringResource(R.string.settings_rate_limits_fake_429_not_armed),
        style = MaterialTheme.typography.bodyMedium,
    )
    if (armedFakeRateLimit != null) {
        WrapButton(
            modifier = Modifier.fillMaxWidth(),
            buttonConfig = ButtonConfig(
                type = ButtonType.SECONDARY,
                onClick = { onEvent(Event.OnDisarmFakeRateLimit) },
            ),
        ) {
            Text(
                text = stringResource(R.string.settings_rate_limits_fake_429_disarm),
                style = MaterialTheme.typography.labelLarge,
            )
        }
    }
}

@Composable
private fun <T> RadioGroup(
    options: List<Pair<Int, T>>,
    selected: T,
    onSelect: (T) -> Unit,
) {
    Column(modifier = Modifier.selectableGroup()) {
        options.forEach { (labelRes, value) ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .selectable(
                        selected = value == selected,
                        onClick = { onSelect(value) },
                        role = Role.RadioButton,
                    ),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(selected = value == selected, onClick = null)
                Text(
                    modifier = Modifier.padding(start = SPACING_MEDIUM.dp),
                    text = stringResource(labelRes),
                    style = MaterialTheme.typography.bodyLarge,
                )
            }
        }
    }
}

@Composable
@ThemeModeWithGermanAndEnglishPreviews
private fun RateLimitsScreenPreview() {
    PreviewTheme {
        Content(
            fakeRateLimit = FakeRateLimit(FakeRateLimitTarget.MDVM, retryAfter = 30.seconds),
            armedFakeRateLimit = FakeRateLimit(FakeRateLimitTarget.MDVM, retryAfter = 30.seconds),
            onFakeRateLimitEvent = { },
            onBack = { },
        )
    }
}
