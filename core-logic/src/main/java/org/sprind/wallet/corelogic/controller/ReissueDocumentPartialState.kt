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

package org.sprind.wallet.corelogic.controller

import eu.europa.ec.authenticationlogic.controller.authentication.DeviceAuthenticationResult
import eu.europa.ec.authenticationlogic.model.BiometricCrypto
import eu.europa.ec.eudi.wallet.document.DocumentId


sealed class ReissueDocumentPartialState {
    data object InProgress : ReissueDocumentPartialState()
    data class Success(val documentIds: List<DocumentId>) : ReissueDocumentPartialState()
    data class UserAuthRequired(
        val crypto: BiometricCrypto,
        val resultHandler: DeviceAuthenticationResult,
    ) : ReissueDocumentPartialState()

    /** @property refreshRejected the issuer refused the refresh token, so only a new issuance helps */
    data class Failure(
        val errorMessage: String,
        val refreshRejected: Boolean = false,
    ) : ReissueDocumentPartialState()
}