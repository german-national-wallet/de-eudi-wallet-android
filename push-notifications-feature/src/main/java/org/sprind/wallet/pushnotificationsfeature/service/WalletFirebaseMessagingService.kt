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

import android.content.Intent
import android.os.Bundle
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import eu.europa.ec.businesslogic.controller.log.LogController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.koin.android.ext.android.inject
import org.sprind.wallet.businesslogic.controller.storage.PlainPrefsController
import org.sprind.wallet.pushnotificationsfeature.dispatcher.FcmMessageDispatcher
import org.sprind.wallet.pushnotificationsfeature.service.FcmRegistrationSync.Companion.EXPIRED_REGISTRATION
import org.sprind.wallet.pushnotificationsfeature.service.FcmRegistrationSync.Companion.FCM_REGISTERED_AT_KEY

/**
 * FCM service that handles token refresh and incoming FCM data messages. Message dispatch (the
 * single `RENEW_MDVM_TOKEN` action that drives the authenticated-pull-then-self-lock revocation
 * flow) is delegated to [FcmMessageDispatcher].
 *
 * The service does not talk to the push notifications backend: a new token only marks a stored
 * registration as expired, and [FcmRegistrationSync] updates or deletes the PNS account at the
 * next start-up. The
 * service runs with no user present, so it only touches [PlainPrefsController], see
 * [eu.europa.ec.businesslogic.controller.storage.EncryptedPrefsController].
 */
class WalletFirebaseMessagingService : FirebaseMessagingService() {

    private val plainPrefsController: PlainPrefsController by inject()
    private val logController: LogController by inject()
    private val fcmMessageDispatcher: FcmMessageDispatcher by inject()

    private val serviceScope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    override fun handleIntent(intent: Intent) {
        val extras = intent.extras ?: Bundle()
        val intercept = FcmNotificationIntercept.shouldIntercept(
            action = intent.action,
            messageType = extras.getString(FcmNotificationIntercept.KEY_MESSAGE_TYPE),
            extraKeys = extras.keySet(),
        )
        if (intercept) {
            logController.d(TAG) { "Intercepting FCM notification message for in-app handling" }
            onMessageReceived(RemoteMessage(extras))
        } else {
            super.handleIntent(intent)
        }
    }

    override fun onNewToken(token: String) {
        logController.d(TAG) { "FCM registration token refreshed" }
        // Marked expired rather than cleared: the stored time also means "the PNS holds an
        // account", which a run without consent still has to delete (and may be retrying after
        // a failed deletion). With consent, the next run updates the account with this token.
        // Nothing stored means nothing registered, so there is nothing to mark.
        if (plainPrefsController.getLong(FCM_REGISTERED_AT_KEY) == null) return
        // On disk before returning, so the process may die right afterwards.
        plainPrefsController.setLongSync(FCM_REGISTERED_AT_KEY, EXPIRED_REGISTRATION)
    }

    override fun onMessageReceived(remoteMessage: RemoteMessage) {
        logController.d(TAG) { "FCM message received from: ${remoteMessage.from}" }

        fcmMessageDispatcher.dispatch(
            action = remoteMessage.data[KEY_ACTION],
            scope = serviceScope,
        )
    }

    companion object {
        private const val TAG = "WalletFCM"

        const val KEY_ACTION = "action"
    }
}
