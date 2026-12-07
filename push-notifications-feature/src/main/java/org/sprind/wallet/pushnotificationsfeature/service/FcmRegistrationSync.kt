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

package org.sprind.wallet.pushnotificationsfeature.service

import eu.europa.ec.businesslogic.controller.log.LogController
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.sprind.wallet.authenticationlogic.controller.storage.MdvmRegistrationStorageController
import org.sprind.wallet.businesslogic.controller.revocation.WalletRevocationStore
import org.sprind.wallet.businesslogic.controller.storage.EncryptedPrefsUnavailableException
import org.sprind.wallet.businesslogic.controller.storage.PlainPrefsController
import org.sprind.wallet.networklogic.common.model.ApiResult
import org.sprind.wallet.pushnotificationsfeature.interactor.PushNotificationsInteractor
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours

/**
 * Keeps the push notifications backend (PNS) registration in line with the user's consent. Runs
 * at start-up and on every return to the foreground.
 *
 * Consent is the OS notification permission, which the user can change at any time. The only
 * state the wallet keeps is the time of the last successful registration
 * ([FCM_REGISTERED_AT_KEY]); the FCM token is never stored, it is fetched from the FCM SDK each
 * time. FCM auto-init is off (see the module's manifest), so the SDK contacts Google only when
 * this class asks for a token, i.e. only after consent.
 *
 * - **Consent, no time stored:** fetch the token, Create Account, store the time.
 * - **Consent, time stored:** fetch the token (a cache read within the SDK's 7-day check), and
 *   Update Account when the registration is older than [RENEWAL_INTERVAL_MS]. A new token marks
 *   a stored registration as expired (see [WalletFirebaseMessagingService.onNewToken]), so the
 *   next run updates it.
 * - **No consent, time stored:** Delete Account, delete the FCM token, clear the time. A failed
 *   deletion keeps the time, so the next run retries it.
 * - **No consent, no time stored:** nothing; the FCM SDK is not touched.
 *
 * Nothing happens while the wallet is revoked or before it is registered with the MDVM, whose
 * credentials authenticate the PNS calls.
 *
 * Runs are serialized, so a quick background/foreground cycle cannot start a second run while the
 * first awaits the network; the Koin definition must therefore stay a singleton.
 *
 * @param notificationsEnabled whether the user allows notifications (the OS permission).
 * @param tokenProvider yields the current FCM registration token (`FirebaseMessaging.token`).
 * @param tokenDeleter deletes the FCM registration token (`FirebaseMessaging.deleteToken()`).
 * @param clock the current time in epoch milliseconds.
 * @param ioDispatcher runs the work: the caller may be on the main thread, and a run reads the
 *   encrypted preferences and calls Play Services and the PNS.
 */
class FcmRegistrationSync(
    private val plainPrefsController: PlainPrefsController,
    private val walletRevocationStore: WalletRevocationStore,
    private val mdvmRegistrationStorageController: MdvmRegistrationStorageController,
    private val pushNotificationsInteractor: PushNotificationsInteractor,
    private val notificationsEnabled: () -> Boolean,
    private val tokenProvider: suspend () -> String,
    private val tokenDeleter: suspend () -> Unit,
    private val clock: () -> Long,
    private val ioDispatcher: CoroutineDispatcher,
    private val logController: LogController,
) {

    private val mutex = Mutex()

    suspend fun sync() {
        mutex.withLock {
            withContext(ioDispatcher) { syncLocked() }
        }
    }

    private suspend fun syncLocked() {
        if (walletRevocationStore.isRevoked()) {
            logController.d(TAG) { "Skipped: wallet revoked" }
            return
        }
        if (!isWalletRegistered()) {
            logController.d(TAG) { "Skipped: wallet not registered with the MDVM" }
            return
        }

        val registeredAt = registeredAt()
        val enabled = notificationsEnabled()
        logController.d(TAG) {
            "Permission ${if (enabled) "granted" else "not granted"}, ${describe(registeredAt)}"
        }
        if (enabled) {
            registerIfDue(registeredAt)
        } else if (registeredAt != null) {
            unregister()
        } else {
            logController.d(TAG) { "Nothing to do; FCM SDK not touched" }
        }
    }

    private suspend fun registerIfDue(registeredAt: Long?) {
        // Fetched on every run even when no registration is due: this is what lets the SDK run
        // its 7-day check with the FCM server and report a new token through onNewToken.
        val token = firebaseCall("FCM token fetch") { tokenProvider() } ?: return
        val now = clock()
        if (registeredAt != null && now - registeredAt in 0 until RENEWAL_INTERVAL_MS) {
            logController.d(TAG) { "FCM token fetched; registration not due yet" }
            return
        }
        logController.d(TAG) {
            "FCM token fetched; ${if (registeredAt == null) "creating" else "renewing"} PNS account"
        }

        when (val result = pushNotificationsInteractor.registerFcmToken(token)) {
            is ApiResult.Success -> {
                plainPrefsController.setLong(FCM_REGISTERED_AT_KEY, now)
                logController.d(TAG) {
                    if (registeredAt == null) "PNS account created" else "PNS account renewed"
                }
            }

            is ApiResult.Failure ->
                logController.e(TAG) { "PNS registration failed: ${result.error.errorCode}" }
        }
    }

    private suspend fun unregister() {
        logController.d(TAG) { "Permission withdrawn; deleting PNS account" }
        when (val result = pushNotificationsInteractor.deleteRegistration()) {
            is ApiResult.Success -> {
                // Best effort: the PNS no longer knows the token, so a failure here only leaves
                // the SDK's cached copy behind until the next opt-in replaces it.
                firebaseCall("FCM token deletion") { tokenDeleter() }
                plainPrefsController.clear(FCM_REGISTERED_AT_KEY)
                logController.d(TAG) { "PNS account deleted, FCM token deleted, time cleared" }
            }

            is ApiResult.Failure ->
                logController.e(TAG) { "PNS deletion failed: ${result.error.errorCode}" }
        }
    }

    /**
     * The time of the last registration, or null when there is none. Installs from before the
     * time was stored only carry [LEGACY_FCM_TOKEN_REGISTERED_KEY]; a registration recorded there
     * counts as expired, so it is renewed or, without consent, deleted on the first run.
     */
    private fun registeredAt(): Long? {
        plainPrefsController.getLong(FCM_REGISTERED_AT_KEY)?.let { return it }
        if (!plainPrefsController.getBool(LEGACY_FCM_TOKEN_REGISTERED_KEY, false)) return null
        plainPrefsController.setLong(FCM_REGISTERED_AT_KEY, EXPIRED_REGISTRATION)
        plainPrefsController.clear(LEGACY_FCM_TOKEN_REGISTERED_KEY)
        logController.d(TAG) { "Migrated legacy registered flag as an expired registration" }
        return EXPIRED_REGISTRATION
    }

    /** The registration state for the debug log. Never includes the token. */
    private fun describe(registeredAt: Long?): String = when (registeredAt) {
        null -> "no registration stored"
        EXPIRED_REGISTRATION -> "registration expired (new token or legacy flag)"
        else -> "registered ${(clock() - registeredAt) / MS_PER_HOUR}h ago"
    }

    /** Runs a Firebase call; a failure is logged and yields null so the next run retries. */
    private suspend fun <T> firebaseCall(what: String, block: suspend () -> T): T? =
        try {
            block()
        } catch (e: CancellationException) {
            // A cancelled Task cancels the coroutine; that is not a failure to log.
            throw e
        } catch (e: Exception) {
            logController.e(TAG) { "$what failed" }
            logController.e(TAG, e)
            null
        }

    /**
     * Whether the MDVM registration exists. Reads the encrypted preferences; a failure to read
     * them is logged and counts as "not registered", so the run is simply postponed to the next
     * resume instead of failing the caller.
     */
    private fun isWalletRegistered(): Boolean =
        try {
            mdvmRegistrationStorageController.getMdvmRegistration() != null
        } catch (e: EncryptedPrefsUnavailableException) {
            logController.e(TAG, e)
            false
        }

    companion object {
        private const val TAG = "FcmRegistrationSync"

        /**
         * [PlainPrefsController] key holding the time of the last successful PNS registration
         * (Create or Update Account), in epoch milliseconds. Unset means not registered;
         * [EXPIRED_REGISTRATION] means registered but due for an update (or, without consent,
         * a deletion).
         */
        const val FCM_REGISTERED_AT_KEY = "FCM_REGISTERED_AT"

        /** Stored time of a registration that must be updated or deleted on the next run. */
        const val EXPIRED_REGISTRATION = 0L

        /** Boolean flag written by earlier versions instead of [FCM_REGISTERED_AT_KEY]. */
        const val LEGACY_FCM_TOKEN_REGISTERED_KEY = "FCM_TOKEN_REGISTERED"

        /** How long a registration is valid before Update Account renews it. */
        val RENEWAL_INTERVAL_MS = 30.days.inWholeMilliseconds

        private val MS_PER_HOUR = 1.hours.inWholeMilliseconds
    }
}
