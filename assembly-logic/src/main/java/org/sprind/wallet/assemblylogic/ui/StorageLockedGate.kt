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

package org.sprind.wallet.assemblylogic.ui

import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import eu.europa.ec.authenticationlogic.controller.authentication.BiometricsAuthenticate
import eu.europa.ec.commonfeature.interactor.IdentificationOnlyAuthenticationInteractor
import eu.europa.ec.uilogic.component.content.ContentScreen
import org.koin.compose.koinInject

/**
 * Shown while the encrypted preferences are locked because the master key's authentication
 * window has expired. Asks for the device credential or a strong biometric, which opens the
 * window again.
 */
@Composable
internal fun StorageLockedGate(
    onAuthenticated: () -> Unit,
    onDismiss: () -> Unit,
    authenticationInteractor: IdentificationOnlyAuthenticationInteractor = koinInject(),
) {
    val activity = LocalActivity.current as? FragmentActivity
    val lifecycleOwner = LocalLifecycleOwner.current
    var prompting by remember { mutableStateOf(false) }

    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            if (prompting) return@repeatOnLifecycle
            if (activity == null) {
                onDismiss()
                return@repeatOnLifecycle
            }
            prompting = true
            // No availability check: the device credential is always enrolled here.
            authenticationInteractor.authenticateWithBiometrics(
                context = activity,
                notifyOnAuthenticationFailure = false,
            ) { result ->
                prompting = false
                when (result) {
                    BiometricsAuthenticate.Success -> onAuthenticated()
                    BiometricsAuthenticate.Cancelled,
                    is BiometricsAuthenticate.Failed -> onDismiss()
                }
            }
        }
    }

    ContentScreen(isLoading = true, hideTopBar = true) {}
}
