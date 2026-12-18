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

package org.sprind.wallet.assemblylogic.controller

import org.sprind.wallet.businesslogic.controller.storage.PlainPrefsController
import org.sprind.wallet.corelogic.revocation.WalletRevocationHandler
import org.sprind.wallet.onboardingfeature.provider.OnboardingStorageProvider
import org.sprind.wallet.onboardingfeature.setup.model.SetupStep
import org.sprind.wallet.onboardingfeature.setup.provider.SetupStorageProvider
import org.sprind.wallet.pushnotificationsfeature.service.FcmRegistrationSync
import org.sprind.wallet.revocationfeature.provider.RevocationStorageProvider

/**
 * Performs the user-acknowledged reset from the wallet-revoked blocking screen.
 *
 * Lives in assembly-logic because it composes core-logic (the revocation handler) with
 * onboarding-feature (the onboarding and setup progress), revocation-feature (the
 * revocation-code-seen confirmation) and push-notifications-feature (the time of the FCM
 * registration), which no logic module can see.
 *
 * All cleanups run inside the handler's before-unlock hook, i.e. strictly before the revoked
 * flag is cleared, so an interrupted reset leaves the wallet locked rather than half reset:
 * - clearing the onboarding and every setup step sends the user through onboarding from its
 *   first screen, so the new wallet instance is set up like a fresh install: the platform
 *   authentication step, the terms of use, the notification consent and the setup success screen
 *   are all shown again;
 * - clearing the code confirmation makes re-onboarding show the revocation-code flow again
 *   (the new wallet instance gets its own one-shot code);
 * - clearing the time of the FCM registration makes the next resume re-register the push token
 *   under the new MDVM identity — without it, revocation pushes for the new instance are never
 *   delivered.
 */
class WalletRevocationResetCoordinator(
    private val walletRevocationHandler: WalletRevocationHandler,
    private val onboardingStorageProvider: OnboardingStorageProvider,
    private val setupStorageProvider: SetupStorageProvider,
    private val revocationStorageProvider: RevocationStorageProvider,
    private val prefsController: PlainPrefsController,
) {

    /** @return false when the reset failed and the wallet stays locked (caller may retry). */
    suspend fun reset(): Boolean =
        walletRevocationHandler.resetAfterRevocation {
            onboardingStorageProvider.storeUserCompletedOnboarding(false)
            SetupStep.entries.forEach { setupStorageProvider.storeStepCompleted(it, false) }
            revocationStorageProvider.storeUserConfirmedSavingCode(false)
            prefsController.clear(FcmRegistrationSync.FCM_REGISTERED_AT_KEY)
            prefsController.clear(FcmRegistrationSync.LEGACY_FCM_TOKEN_REGISTERED_KEY)
        }
}
