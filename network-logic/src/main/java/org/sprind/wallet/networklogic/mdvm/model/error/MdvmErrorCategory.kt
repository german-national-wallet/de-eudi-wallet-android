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

package org.sprind.wallet.networklogic.mdvm.model.error
/**
 * How the app reacts to an MDVM registration or renewal error. Each category maps to one error
 * screen, so consumers switch on the category instead of on individual [MdvmErrorType]s.
 *
 * @property wipesWalletData whether the error is not recoverable and all wallet data must be
 *   deleted. Informational only: it says what the screen leads to, not how to delete.
 * @property types the errors that lead to this category's screen.
 */
enum class MdvmErrorCategory(val wipesWalletData: Boolean, vararg val types: MdvmErrorType) {
    /** The wallet app is too old: blocking screen asking to update the app. */
    APP_UPDATE_REQUIRED(
        wipesWalletData = false,
        MdvmErrorType.OUTDATED_APP_VERSION,
    ),

    /** The phone's OS needs an update: blocking screen asking to update the phone. */
    DEVICE_UPDATE_REQUIRED(
        wipesWalletData = false,
        MdvmErrorType.OUTDATED_OS_VERSION,
        MdvmErrorType.OUTDATED_PATCH_LEVEL,
        MdvmErrorType.DEVICE_VULNERABLE_FIXABLE,
    ),

    /**
     * The wallet can never be used on this phone: blocking screen, wallet data is deleted.
     * The deletion itself is WD-5497's; it is not the revocation lock.
     */
    DEVICE_UNUSABLE(
        wipesWalletData = true,
        MdvmErrorType.DEVICE_VULNERABLE_UNFIXABLE,
        MdvmErrorType.INVALID_BOOTLOADER_STATE,
        MdvmErrorType.SECURITY_VIOLATION,
    ),

    /**
     * The account was revoked: blocking screen, wallet data is deleted.
     * The deletion must go through `WalletRevocationHandler.lockWallet`, which also persists
     * the revoked flag; [wipesWalletData] is informational, not an instruction to wipe directly.
     */
    ACCOUNT_REVOKED(
        wipesWalletData = true,
        MdvmErrorType.ACCOUNT_REVOKED,
    ),

    /**
     * A temporary server-side problem: generic error sheet, the user can retry.
     * Not the set of all retryable errors: client-side ones such as [MdvmErrorType.NO_INTERNET]
     * and [MdvmErrorType.RATE_LIMITED] are retryable too but have no category, so do not read
     * `category == TRANSIENT` as "retryable".
     */
    TRANSIENT(
        wipesWalletData = false,
        MdvmErrorType.CHALLENGE_EXPIRED,
        MdvmErrorType.DB_UNAVAILABLE,
        MdvmErrorType.HSM_UNAVAILABLE,
    ),
}

private val categories: Map<MdvmErrorType, MdvmErrorCategory> =
    MdvmErrorCategory.entries.flatMap { category -> category.types.map { it to category } }.toMap()

/**
 * The [MdvmErrorCategory] of this error, or null when it has no dedicated screen and falls
 * through to the generic error handling.
 *
 * Only meaningful for the MDVM's own answer to a registration or renewal request. Do not read
 * it on an error relayed by another backend (e.g. `RwscaError.FromMdvm`): the destructive
 * categories must follow the same discipline as `RevocationConfirmingRwscaController`.
 */
val MdvmErrorType.category: MdvmErrorCategory?
    get() = categories[this]
