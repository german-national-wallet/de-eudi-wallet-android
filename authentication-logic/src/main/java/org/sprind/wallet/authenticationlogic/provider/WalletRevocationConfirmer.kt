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

package org.sprind.wallet.authenticationlogic.provider

/**
 * Asks the MDVM whether this Wallet Instance has been revoked, after a signal that it might be:
 * a revocation push, or an `ACCOUNT_REVOKED` refusal from another backend (RWSCA, WPB).
 *
 * The signal alone never locks the wallet. The answer comes from an authenticated MDVM renewal
 * that bypasses the cached token: the MDVM decorator self-locks on an explicit `ACCOUNT_REVOKED`
 * and transient failures change nothing. See `docs/.../03-data-flows/13-wallet-revocation.md`
 * (Wallet Instance Self-locking) and AD-16 / AD-17.
 */
interface WalletRevocationConfirmer {

    /**
     * Runs the confirmation unless the wallet is already locked. Confirmations run one at a time:
     * a caller that arrives while one is running waits for it, then runs its own.
     *
     * May throw if the renewal stack throws (e.g. an offline device); callers that must not fail
     * have to catch.
     */
    suspend fun confirmRevocation()

    /**
     * Runs the one-shot recheck left behind by [confirmRevocation] when its renewal did not
     * reach a conclusive MDVM response (e.g. the device was offline). No-op unless such a
     * confirmation actually ran. Waits for a running [confirmRevocation] first, so it never
     * overlaps one. Never throws, except for cancellation.
     */
    suspend fun runPendingRecheck()
}
