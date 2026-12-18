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

package org.sprind.wallet.businesslogic.controller.revocation

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.koin.core.annotation.Single
import org.sprind.wallet.businesslogic.controller.storage.PlainPrefsController

/**
 * The MDVM answer that confirmed the revocation: the blocking screen shows [errorCode] and
 * [traceId] so the user can quote them to support.
 *
 * @property errorCode null only for a wallet locked before the error was recorded.
 * @property traceId null when the MDVM answer carried none.
 */
data class WalletRevocation(
    val errorCode: String?,
    val traceId: String?,
)

/**
 * Persists the wallet self-lock state.
 *
 * The MDVM confirms a revocation with an `ACCOUNT_REVOKED` renewal response; the wallet then
 * locks itself: the revoked flag is set, wallet data is selectively wiped, and the app shows a
 * blocking screen until the user acknowledges and resets. The flag deliberately survives the
 * selective wipe (the wipe enumerates its deletions and never clears all preferences) so a
 * revoked wallet cannot silently re-register as a fresh instance.
 *
 * The recheck-pending flag records that a revocation signal arrived but its authenticated renewal
 * did not reach a conclusive MDVM response (e.g. the device was offline, or the encrypted
 * preferences were locked because the user had not unlocked the device recently). It is only
 * ever set by the revocation confirmation, which runs after a revocation push or an
 * `ACCOUNT_REVOKED` refusal from the rWSCA or the WPB — the wallet performs no unconditional
 * revocation checks.
 *
 * Both flags, and the [WalletRevocation] details, live in [PlainPrefsController]: the push handler runs with no user present and
 * must be able to read and write them without the encrypted preferences master key.
 */
interface WalletRevocationStore {

    /**
     * Emits the current revocation, or null when the wallet is not revoked; seeded from
     * preferences at construction. In-process observers (the blocking-screen host) use this rather
     * than a preference change listener.
     */
    val revocationFlow: StateFlow<WalletRevocation?>

    fun isRevoked(): Boolean

    /**
     * Marks the wallet revoked with commit semantics: the writer may die right afterwards. The
     * [revocation] details are written before the flag, so a revoked wallet never misses them.
     */
    fun markRevoked(revocation: WalletRevocation)

    fun clearRevoked()

    fun isRecheckPending(): Boolean

    fun markRecheckPending()

    fun clearRecheckPending()
}

@Single(binds = [WalletRevocationStore::class])
class WalletRevocationStoreImpl(
    private val prefsController: PlainPrefsController,
) : WalletRevocationStore {

    private val revocationState = MutableStateFlow(readRevocation())

    override val revocationFlow: StateFlow<WalletRevocation?> = revocationState.asStateFlow()

    override fun isRevoked(): Boolean = readRevoked()

    override fun markRevoked(revocation: WalletRevocation) {
        // Cleared first: a previous revocation must not lend this one its trace ID. clear() is an
        // async apply(), but SharedPreferences writes to disk in call order and the commit()s
        // below wait for it, so the details still land before the flag.
        prefsController.clear(ERROR_CODE_KEY)
        prefsController.clear(TRACE_ID_KEY)
        revocation.errorCode?.let { prefsController.setStringSync(ERROR_CODE_KEY, it) }
        revocation.traceId?.let { prefsController.setStringSync(TRACE_ID_KEY, it) }
        prefsController.setBoolSync(WALLET_REVOKED_KEY, true)
        revocationState.value = revocation
    }

    override fun clearRevoked() {
        // The reverse of markRevoked: details first, then the flag. A crash in between leaves a
        // revoked wallet without support references (a state readRevocation handles), never
        // orphaned details without the flag.
        prefsController.clear(ERROR_CODE_KEY)
        prefsController.clear(TRACE_ID_KEY)
        prefsController.clear(WALLET_REVOKED_KEY)
        revocationState.value = null
    }

    override fun isRecheckPending(): Boolean =
        prefsController.getBool(RECHECK_PENDING_KEY, false)

    override fun markRecheckPending() {
        prefsController.setBoolSync(RECHECK_PENDING_KEY, true)
    }

    override fun clearRecheckPending() {
        prefsController.clear(RECHECK_PENDING_KEY)
    }

    private fun readRevoked(): Boolean =
        prefsController.getBool(WALLET_REVOKED_KEY, false)

    private fun readRevocation(): WalletRevocation? =
        if (readRevoked()) {
            WalletRevocation(
                errorCode = prefsController.getString(ERROR_CODE_KEY),
                traceId = prefsController.getString(TRACE_ID_KEY),
            )
        } else {
            null
        }

    companion object {
        /** Same key name as the iOS wallet uses for its self-lock flag. */
        private const val WALLET_REVOKED_KEY = "wallet_revoked"
        private const val RECHECK_PENDING_KEY = "wallet_revocation_recheck_pending"
        private const val ERROR_CODE_KEY = "wallet_revocation_error_code"
        private const val TRACE_ID_KEY = "wallet_revocation_trace_id"
    }
}
