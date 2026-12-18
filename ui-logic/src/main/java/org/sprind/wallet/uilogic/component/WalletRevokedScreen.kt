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

package org.sprind.wallet.uilogic.component

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import eu.europa.ec.resourceslogic.R
import eu.europa.ec.uilogic.component.AppIcons
import eu.europa.ec.uilogic.component.preview.PreviewTheme
import eu.europa.ec.uilogic.component.preview.ThemeModeWithGermanAndEnglishPreviews
import eu.europa.ec.uilogic.component.wrap.ButtonConfig
import eu.europa.ec.uilogic.component.wrap.ButtonType
import eu.europa.ec.uilogic.component.wrap.WrapButton
import org.sprind.wallet.uilogic.component.dialog.ErrorSupportReferences

object WalletRevokedTestTags {
    const val SET_UP_AGAIN = "wallet_revoked_set_up_again"
}

/**
 * The Figma "d-you data has been deleted" blocking screen (Error messages and requests, MDVM
 * errors, ACCOUNT_REVOKED), shown while the wallet is locked after the MDVM revoked it. The MDVM
 * gives no reason, so a revocation by the user's deletion key and one for a security risk share
 * this screen.
 *
 * There is no close button: the only way on is [onSetUpAgain]; system back runs [onBack].
 *
 * @param errorCode the MDVM error code shown for support; omitted when null.
 * @param traceId the MDVM trace ID shown for support; omitted when null.
 * @param isLoading disables the button while the reset runs; the copy stays on screen.
 * @param modifier applied to the title and body, e.g. for a test tag.
 */
@Composable
fun WalletRevokedScreen(
    onSetUpAgain: () -> Unit,
    modifier: Modifier = Modifier,
    errorCode: String? = null,
    traceId: String? = null,
    onBack: () -> Unit = {},
    isLoading: Boolean = false,
) {
    ArtworkBlockingScreen(
        artwork = AppIcons.PhoneSecurityShield,
        titleRes = R.string.app_onboarding_account_revoked_title,
        bodyRes = R.string.app_onboarding_account_revoked_paragraph,
        onClose = onBack,
        modifier = modifier,
        onBack = onBack,
        showClose = false,
        details = { ErrorSupportReferences(errorCode = errorCode, traceId = traceId) },
    ) {
        WrapButton(
            modifier = Modifier
                .fillMaxWidth()
                .testTag(WalletRevokedTestTags.SET_UP_AGAIN),
            buttonConfig = ButtonConfig(
                type = ButtonType.PRIMARY,
                enabled = !isLoading,
                onClick = onSetUpAgain,
            ),
        ) {
            Text(stringResource(R.string.app_onboarding_account_revoked_prim_button))
        }
    }
}

@ThemeModeWithGermanAndEnglishPreviews
@Composable
private fun WalletRevokedScreenPreview() {
    PreviewTheme {
        WalletRevokedScreen(
            onSetUpAgain = {},
            errorCode = "ACCOUNT_REVOKED",
            traceId = "12344ds1234ff12sd312445235fs234545d",
        )
    }
}
