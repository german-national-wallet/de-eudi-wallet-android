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

import eu.europa.ec.businesslogic.config.ConfigLogic
import org.sprind.wallet.businesslogic.controller.appversion.AppVersionOutdatedStore
import org.sprind.wallet.businesslogic.controller.deviceunusable.DeviceUnusableStore
import org.sprind.wallet.businesslogic.controller.deviceupdate.DeviceUpdateRequiredStore
import org.sprind.wallet.businesslogic.controller.revocation.WalletRevocationStore
import org.sprind.wallet.businesslogic.model.SemanticVersion
import org.sprind.wallet.corelogic.platformauth.PlatformAuthInvariant
import org.sprind.wallet.flags.FeatureFlagManager
import org.sprind.wallet.flags.FeatureFlagUpdateService
import org.sprind.wallet.flags.models.FeatureFlag

interface AppBlockingController {
    fun blockingState(
        rules: Set<AppBlockingRule> = setOf(
            AppBlockingRule.DeviceUnusable,
            AppBlockingRule.WalletRevoked,
            AppBlockingRule.PlatformAuthentication,
            AppBlockingRule.MinimumAppVersion,
            AppBlockingRule.DeviceUpdateRequired,
        ),
    ): AppBlockingState?
    suspend fun refreshFeatureFlagsIfNeeded()
}

enum class AppBlockingState {
    DeviceUnusable,
    WalletRevoked,
    PlatformAuthentication,
    MinimumAppVersion,
    DeviceUpdateRequired,
}

enum class AppBlockingRule {
    DeviceUnusable,
    WalletRevoked,
    PlatformAuthentication,
    MinimumAppVersion,
    DeviceUpdateRequired,
}

fun interface PlatformAuthenticationProvider {
    fun shouldShowBlockingScreen(): Boolean
}

fun interface WalletRevokedProvider {
    fun isRevoked(): Boolean
}

class AppBlockingControllerImpl(
    private val configLogic: ConfigLogic,
    private val featureFlagManager: FeatureFlagManager,
    private val featureFlagUpdateService: FeatureFlagUpdateService,
    private val platformAuthenticationProvider: PlatformAuthenticationProvider,
    private val walletRevokedProvider: WalletRevokedProvider,
    private val appVersionOutdatedStore: AppVersionOutdatedStore,
    private val deviceUpdateRequiredStore: DeviceUpdateRequiredStore,
    private val deviceUnusableStore: DeviceUnusableStore,
) : AppBlockingController {

    override fun blockingState(rules: Set<AppBlockingRule>): AppBlockingState? {
        // First: the wallet data is gone for good, so nothing the other screens offer can help.
        if (rules.contains(AppBlockingRule.DeviceUnusable) && deviceUnusableStore.blockFlow.value != null) {
            return AppBlockingState.DeviceUnusable
        }
        if (rules.contains(AppBlockingRule.WalletRevoked) && walletRevokedProvider.isRevoked()) {
            return AppBlockingState.WalletRevoked
        }
        if (
            rules.contains(AppBlockingRule.PlatformAuthentication) &&
            platformAuthenticationProvider.shouldShowBlockingScreen()
        ) {
            return AppBlockingState.PlatformAuthentication
        }
        if (rules.contains(AppBlockingRule.MinimumAppVersion) && isMinimumAppVersionBlocked()) {
            return AppBlockingState.MinimumAppVersion
        }
        // After the app version: an app update comes first, it may itself be needed to pass the MDVM.
        if (
            rules.contains(AppBlockingRule.DeviceUpdateRequired) &&
            deviceUpdateRequiredStore.blockFlow.value != null
        ) {
            return AppBlockingState.DeviceUpdateRequired
        }
        return null
    }

    override suspend fun refreshFeatureFlagsIfNeeded() {
        featureFlagUpdateService.refreshFlagsIfNeeded()
        // The storage change listener is unreliable (a new EncryptedSharedPreferences
        // instance is created per access, so writes never notify it), so reload the
        // in-memory cache explicitly to reflect the freshly fetched flags this resume.
        featureFlagManager.reloadFlags()
    }

    private fun isMinimumAppVersionBlocked(): Boolean {
        // MDVM rejected this version; the flag check below stays, as not every flow reaches MDVM
        if (appVersionOutdatedStore.blockFlow.value != null) return true
        val currentVersion = SemanticVersion.parse(configLogic.appVersion) ?: return false
        val minimumVersion = SemanticVersion.parse(
            featureFlagManager.getFlagValue(FeatureFlag.minimumAppVersion)
        ) ?: return false
        // Compare release cores only: APP_VERSION always carries a "-<flavor>" suffix
        // (a semver prerelease) that must not rank the build below the minimum.
        return compareValuesBy(
            currentVersion,
            minimumVersion,
            SemanticVersion::major,
            SemanticVersion::minor,
            SemanticVersion::patch,
        ) < 0
    }
}

class PlatformAuthenticationProviderImpl(
    private val platformAuthInvariant: PlatformAuthInvariant,
) : PlatformAuthenticationProvider {

    override fun shouldShowBlockingScreen(): Boolean =
        platformAuthInvariant.shouldWarn()
}

class WalletRevokedProviderImpl(
    private val walletRevocationStore: WalletRevocationStore,
) : WalletRevokedProvider {

    override fun isRevoked(): Boolean = walletRevocationStore.isRevoked()
}
