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

package org.sprind.wallet.commonfeature.ui.error

import eu.europa.ec.resourceslogic.R
import eu.europa.ec.uilogic.component.dialog.GenericErrorDialogConfig
import org.sprind.wallet.networklogic.mdvm.model.error.MdvmErrorCategory
import org.sprind.wallet.networklogic.mdvm.model.error.MdvmErrorType
import org.sprind.wallet.networklogic.mdvm.model.error.category

/**
 * The generic error sheet for a [MdvmErrorCategory.TRANSIENT] MDVM error, the same in registration
 * and renewal (WD-5499, Figma 171:29091), or null for any other error.
 *
 * The body is the generic paragraph, not the per-code `app_onboarding_*_paragraph`: the sheet
 * swaps it for the variant that explains the diagnostic report when one can be sent, as the
 * design shows. Only the button ("Got it") is the per-code copy.
 *
 * It cannot be dismissed: the button is the only way out.
 *
 * @param type Only the MDVM's own error: a wallet backend code of the same name (e.g. its
 *   `HSM_UNAVAILABLE`) has a different meaning and must not be passed here.
 */
fun transientMdvmErrorDialogConfig(
    type: MdvmErrorType?,
    traceId: String?,
    onPrimaryButtonClick: () -> Unit,
): GenericErrorDialogConfig? {
    if (type?.category != MdvmErrorCategory.TRANSIENT) return null
    val primaryButtonTextRes = when (type) {
        MdvmErrorType.CHALLENGE_EXPIRED -> R.string.app_onboarding_challenge_expired_prim_button
        MdvmErrorType.DB_UNAVAILABLE -> R.string.app_onboarding_db_unavailable_prim_button
        MdvmErrorType.HSM_UNAVAILABLE -> R.string.app_onboarding_hsm_unavailable_prim_button
        // A code added to the category later still gets the sheet, with the generic button.
        else -> R.string.global_error_prim_button
    }
    return GenericErrorDialogConfig(
        titleRes = R.string.global_error_title,
        bodyTextRes = R.string.global_error_paragraph,
        errorCode = type.code,
        traceId = traceId,
        primaryButtonTextRes = primaryButtonTextRes,
        dismissable = false,
        onPrimaryButtonClick = onPrimaryButtonClick,
    )
}
