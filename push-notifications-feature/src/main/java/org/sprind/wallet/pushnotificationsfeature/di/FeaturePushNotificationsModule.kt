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

package org.sprind.wallet.pushnotificationsfeature.di

import android.content.Context
import androidx.core.app.NotificationManagerCompat
import com.google.firebase.messaging.FirebaseMessaging
import kotlinx.coroutines.Dispatchers
import eu.europa.ec.businesslogic.controller.log.LogController
import org.koin.core.annotation.ComponentScan
import org.koin.core.annotation.Factory
import org.koin.core.annotation.Module
import org.koin.core.annotation.Single
import org.sprind.wallet.authenticationlogic.controller.storage.MdvmRegistrationStorageController
import org.sprind.wallet.authenticationlogic.provider.MdvmAuthContextProvider
import org.sprind.wallet.authenticationlogic.provider.WalletRevocationConfirmer
import org.sprind.wallet.businesslogic.controller.revocation.WalletRevocationStore
import org.sprind.wallet.businesslogic.controller.storage.PlainPrefsController
import org.sprind.wallet.networklogic.pushnotifications.api.PushNotificationsApiClient
import org.sprind.wallet.pushnotificationsfeature.dispatcher.FcmMessageDispatcher
import org.sprind.wallet.pushnotificationsfeature.interactor.PushNotificationsInteractor
import org.sprind.wallet.pushnotificationsfeature.interactor.PushNotificationsInteractorImpl
import org.sprind.wallet.pushnotificationsfeature.service.FcmRegistrationSync
import org.sprind.wallet.pushnotificationsfeature.service.await

@Module
@ComponentScan("org.sprind.wallet.pushnotificationsfeature")
class FeaturePushNotificationsModule {

    // Single: FcmRegistrationSync serializes its runs with a mutex held by the instance.
    @Single
    fun provideFcmRegistrationSync(
        context: Context,
        plainPrefsController: PlainPrefsController,
        walletRevocationStore: WalletRevocationStore,
        mdvmRegistrationStorageController: MdvmRegistrationStorageController,
        pushNotificationsInteractor: PushNotificationsInteractor,
        logController: LogController,
    ): FcmRegistrationSync = FcmRegistrationSync(
        plainPrefsController = plainPrefsController,
        walletRevocationStore = walletRevocationStore,
        mdvmRegistrationStorageController = mdvmRegistrationStorageController,
        pushNotificationsInteractor = pushNotificationsInteractor,
        notificationsEnabled = { NotificationManagerCompat.from(context).areNotificationsEnabled() },
        // FirebaseMessaging.getInstance() is only reached after consent, see FcmRegistrationSync.
        tokenProvider = { FirebaseMessaging.getInstance().token.await() },
        tokenDeleter = { FirebaseMessaging.getInstance().deleteToken().await() },
        clock = System::currentTimeMillis,
        ioDispatcher = Dispatchers.IO,
        logController = logController,
    )

    @Factory
    fun providePushNotificationsInteractor(
        pushNotificationsApiClient: PushNotificationsApiClient,
        mdvmAuthContextProvider: MdvmAuthContextProvider,
        walletRevocationConfirmer: WalletRevocationConfirmer,
        logController: LogController,
    ): PushNotificationsInteractor = PushNotificationsInteractorImpl(
        pushNotificationsApiClient = pushNotificationsApiClient,
        mdvmAuthContextProvider = mdvmAuthContextProvider,
        walletRevocationConfirmer = walletRevocationConfirmer,
        logController = logController,
    )

    @Factory
    fun provideFcmMessageDispatcher(
        pushNotificationsInteractor: PushNotificationsInteractor,
        logController: LogController,
    ): FcmMessageDispatcher = FcmMessageDispatcher(
        interactor = pushNotificationsInteractor,
        logController = logController,
    )
}