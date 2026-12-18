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

import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.mockito.kotlin.mock
import org.mockito.kotlin.verify
import org.sprind.wallet.businesslogic.controller.revocation.WalletRevocation
import org.sprind.wallet.businesslogic.controller.storage.PlainPrefsController
import org.sprind.wallet.corelogic.revocation.WalletRevocationHandler
import org.sprind.wallet.onboardingfeature.provider.OnboardingStorageProvider
import org.sprind.wallet.onboardingfeature.setup.model.SetupStep
import org.sprind.wallet.onboardingfeature.setup.provider.SetupStorageProvider
import org.sprind.wallet.pushnotificationsfeature.service.FcmRegistrationSync
import org.sprind.wallet.revocationfeature.provider.RevocationStorageProvider
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class WalletRevocationResetCoordinatorTest {

    private val onboarding = FakeOnboardingStorageProvider(completed = true)
    private val setup = FakeSetupStorageProvider(SetupStep.entries.toSet())
    private val revocation = FakeRevocationStorageProvider(confirmed = true)
    private val prefs = mock<PlainPrefsController>()

    @Test
    fun `reset restarts onboarding from its first screen`() = runTest {
        assertTrue(coordinator(FakeWalletRevocationHandler()).reset())

        assertFalse(onboarding.hasUserCompletedOnboarding())
    }

    @Test
    fun `reset clears every setup step, as on a fresh install`() = runTest {
        coordinator(FakeWalletRevocationHandler()).reset()

        SetupStep.entries.forEach { assertFalse(setup.isStepCompleted(it), "$it still completed") }
    }

    @Test
    fun `reset clears the revocation code confirmation and the FCM registration`() = runTest {
        coordinator(FakeWalletRevocationHandler()).reset()

        assertFalse(revocation.hasUserConfirmedSavingCode())
        verify(prefs).clear(FcmRegistrationSync.FCM_REGISTERED_AT_KEY)
        verify(prefs).clear(FcmRegistrationSync.LEGACY_FCM_TOKEN_REGISTERED_KEY)
    }

    @Test
    fun `onboarding state is cleared before the wallet unlocks`() = runTest {
        val handler = FakeWalletRevocationHandler(
            onUnlock = {
                assertFalse(onboarding.hasUserCompletedOnboarding())
                assertEquals(emptySet(), setup.completed)
            },
        )

        assertTrue(coordinator(handler).reset())
        assertTrue(handler.unlocked)
    }

    @Test
    fun `a failed reset is reported and clears nothing`() = runTest {
        assertFalse(coordinator(FakeWalletRevocationHandler(wipeSucceeds = false)).reset())

        assertTrue(onboarding.hasUserCompletedOnboarding())
        assertEquals(SetupStep.entries.toSet(), setup.completed)
        assertTrue(revocation.hasUserConfirmedSavingCode())
    }

    private fun coordinator(handler: WalletRevocationHandler) = WalletRevocationResetCoordinator(
        walletRevocationHandler = handler,
        onboardingStorageProvider = onboarding,
        setupStorageProvider = setup,
        revocationStorageProvider = revocation,
        prefsController = prefs,
    )

    /** Runs the cleanup and then unlocks, like the real handler; fails before both when the wipe fails. */
    private class FakeWalletRevocationHandler(
        private val wipeSucceeds: Boolean = true,
        private val onUnlock: () -> Unit = {},
    ) : WalletRevocationHandler {
        var unlocked = false
            private set

        override suspend fun lockWallet(revocation: WalletRevocation) = Unit

        override suspend fun resetAfterRevocation(beforeUnlock: suspend () -> Unit): Boolean {
            if (!wipeSucceeds) return false
            beforeUnlock()
            onUnlock()
            unlocked = true
            return true
        }
    }

    private class FakeOnboardingStorageProvider(var completed: Boolean) : OnboardingStorageProvider {
        override fun hasUserCompletedOnboarding() = completed
        override fun storeUserCompletedOnboarding(value: Boolean) {
            completed = value
        }
    }

    private class FakeSetupStorageProvider(initial: Set<SetupStep>) : SetupStorageProvider {
        val completed = initial.toMutableSet()
        override fun isStepCompleted(step: SetupStep) = step in completed
        override fun storeStepCompleted(step: SetupStep, value: Boolean) {
            if (value) completed += step else completed -= step
        }
    }

    private class FakeRevocationStorageProvider(var confirmed: Boolean) : RevocationStorageProvider {
        override fun hasUserConfirmedSavingCode() = confirmed
        override fun storeUserConfirmedSavingCode(value: Boolean) {
            confirmed = value
        }
    }
}
