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

package org.sprind.wallet.authenticationlogic.controller.rwsca

import eu.europa.ec.businesslogic.controller.log.LogController
import org.sprind.wallet.authenticationlogic.model.MdvmRegistration
import org.sprind.wallet.authenticationlogic.model.RwscaCreatedKeys
import org.sprind.wallet.authenticationlogic.model.RwscaError
import org.sprind.wallet.authenticationlogic.model.RwscaPinSession
import org.sprind.wallet.authenticationlogic.model.RwscaRegistration
import org.sprind.wallet.authenticationlogic.model.RwscaResult
import org.sprind.wallet.authenticationlogic.model.RwscaSignature
import org.sprind.wallet.authenticationlogic.provider.WalletRevocationConfirmer
import org.sprind.wallet.businesslogic.extensions.runSuspendCatching
import org.sprind.wallet.networklogic.common.model.ApiResult
import org.sprind.wallet.networklogic.rwsca.model.error.RwscaErrorType

/**
 * Decorator on [RwscaController] that asks the MDVM to confirm a revocation when the rWSCA
 * refuses a PIN session, key creation, signature or account deletion with `ACCOUNT_REVOKED`.
 *
 * Backends learn about a revocation independently, so the rWSCA may refuse while the cached
 * MDVM token is still valid and no revocation push arrived. The rWSCA refusal alone never locks
 * the wallet: [WalletRevocationConfirmer] does, and only on the MDVM's own `ACCOUNT_REVOKED`.
 * The caller always gets the original failure back, after the confirmation; if it locked the
 * wallet, the blocking screen is already up.
 *
 * `register` passes through: a new account can't be revoked.
 */
internal class RevocationConfirmingRwscaController(
    private val revocationConfirmer: WalletRevocationConfirmer,
    private val logController: LogController,
    private val delegate: RwscaController,
) : RwscaController by delegate {

    override suspend fun createKeys(
        mdvmRegistration: MdvmRegistration,
        rwscaRegistration: RwscaRegistration,
        numberOfKeys: Int,
        ppCNonce: String,
    ): RwscaResult<RwscaCreatedKeys> =
        delegate.createKeys(mdvmRegistration, rwscaRegistration, numberOfKeys, ppCNonce)
            .confirmingRevocation()

    override suspend fun deleteAccount(
        mdvmRegistration: MdvmRegistration,
        rwscaRegistration: RwscaRegistration,
    ): RwscaResult<Unit> =
        delegate.deleteAccount(mdvmRegistration, rwscaRegistration)
            .confirmingRevocation()

    override suspend fun signData(
        mdvmRegistration: MdvmRegistration,
        rwscaRegistration: RwscaRegistration,
        pinSession: RwscaPinSession,
        wrappedPrivateKey: String,
        keyBindingDataHash: String,
    ): RwscaResult<RwscaSignature> =
        delegate.signData(mdvmRegistration, rwscaRegistration, pinSession, wrappedPrivateKey, keyBindingDataHash)
            .confirmingRevocation()

    override suspend fun startPinSession(
        mdvmRegistration: MdvmRegistration,
        rwscaRegistration: RwscaRegistration,
        withPinKeys: RwscaController.WithPinKeys,
        mode: RwscaController.StartPinSessionMode,
    ): RwscaResult<RwscaPinSession> =
        delegate.startPinSession(mdvmRegistration, rwscaRegistration, withPinKeys, mode)
            .confirmingRevocation()

    private suspend fun <T> RwscaResult<T>.confirmingRevocation(): RwscaResult<T> = also { result ->
        val error = (result as? ApiResult.Failure)?.error
        // Match the rWSCA's own refusal only: an MDVM ACCOUNT_REVOKED (RwscaError.FromMdvm) has
        // already locked the wallet in the MDVM decorator.
        if (error is RwscaError.FromRwsca && error.type == RwscaErrorType.ACCOUNT_REVOKED) {
            logController.d(TAG) { "rWSCA refused with ACCOUNT_REVOKED; confirming with the MDVM" }
            runSuspendCatching { revocationConfirmer.confirmRevocation() }
                .onFailure { logController.e(TAG, it) }
        }
    }

    private companion object {
        const val TAG = "RevocationConfirmingRwsca"
    }
}
