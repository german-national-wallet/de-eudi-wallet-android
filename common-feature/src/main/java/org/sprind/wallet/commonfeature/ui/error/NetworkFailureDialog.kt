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
import org.sprind.wallet.networklogic.common.NetworkFailure
import org.sprind.wallet.uilogic.component.dialog.TimeLeft
import kotlin.time.Instant

/**
 * The dialog for a [NetworkFailure], the same in every flow (WD-4529, Figma section 254:14649):
 * - [NetworkFailure.Timeout]: "That took too long"; the button calls [onRetry].
 * - [NetworkFailure.RateLimited]: "The server is busy right now" (Figma section "429",
 *   node 2999:6670). The body counts down the time the response asked to wait for ("Please try
 *   again in 0:10."), and until then the "Try again" button stays disabled, as retrying earlier
 *   would be rejected again; it then calls [onRetry]. "Cancel" calls [onDismiss]. When the
 *   response did not say how long to wait (no `Retry-After`), it falls back to the generic error
 *   dialog, whose button calls [onRetry].
 *
 * Neither shows an error code or trace ID, as in the design: the request may never have reached
 * the backend.
 *
 * @param onDismiss Also invoked when the dialog is dismissed without pressing a button.
 */
fun NetworkFailure.toErrorDialogConfig(
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
): GenericErrorDialogConfig = when (this) {
    NetworkFailure.Timeout -> GenericErrorDialogConfig(
        titleRes = R.string.global_timeout_slow_internet_error_title,
        bodyTextRes = R.string.global_timeout_slow_internet_error_paragraph,
        primaryButtonTextRes = R.string.global_timeout_slow_internet_error_prim_button,
        onPrimaryButtonClick = onRetry,
        onDismiss = onDismiss,
    )

    // Retry-After is optional on a 429: without it there is no time to wait for, so the generic
    // error lets the user retry right away.
    is NetworkFailure.RateLimited -> when (val retryAt = retryAt) {
        null -> GenericErrorDialogConfig(
            titleRes = R.string.global_error_title,
            bodyTextRes = R.string.global_error_paragraph,
            primaryButtonTextRes = R.string.global_error_prim_button,
            onPrimaryButtonClick = onRetry,
            onDismiss = onDismiss,
        )

        else -> rateLimitDialogConfig(retryAt = retryAt, onRetry = onRetry, onCancel = onDismiss)
    }
}

/**
 * The rate-limit dialog (Figma section "429", node 2999:6670) for a response that asked to wait
 * until [retryAt]: see [toErrorDialogConfig].
 *
 * @param onCancel Called by "Cancel", and when the dialog is dismissed.
 */
fun rateLimitDialogConfig(
    retryAt: Instant,
    onRetry: () -> Unit,
    onCancel: () -> Unit,
): GenericErrorDialogConfig = GenericErrorDialogConfig(
    titleRes = R.string.global_server_busy_title,
    bodyTextRes = R.string.global_timeout_too_many_requests_paragraph_dev,
    bodyTextArgs = listOf(TimeLeft(until = retryAt)),
    primaryButtonTextRes = R.string.global_timeout_slow_internet_error_prim_button,
    primaryButtonEnabledAt = retryAt,
    onPrimaryButtonClick = onRetry,
    secondaryButtonTextRes = R.string.global_cancel_button,
    onSecondaryButtonClick = onCancel,
    onDismiss = onCancel,
)
