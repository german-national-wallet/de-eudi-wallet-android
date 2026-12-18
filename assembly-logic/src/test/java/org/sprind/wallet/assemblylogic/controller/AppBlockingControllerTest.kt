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
import eu.europa.ec.businesslogic.config.EnvironmentConfig
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.sprind.wallet.businesslogic.controller.appversion.AppVersionOutdatedBlock
import org.sprind.wallet.businesslogic.controller.appversion.AppVersionOutdatedStoreImpl
import org.sprind.wallet.businesslogic.controller.deviceunusable.DeviceUnusableBlock
import org.sprind.wallet.businesslogic.controller.deviceunusable.DeviceUnusableReason
import org.sprind.wallet.businesslogic.controller.deviceunusable.DeviceUnusableStore
import org.sprind.wallet.businesslogic.controller.deviceupdate.DeviceUpdateBlock
import org.sprind.wallet.businesslogic.controller.deviceupdate.DeviceUpdateReason
import org.sprind.wallet.businesslogic.controller.deviceupdate.DeviceUpdateRequiredStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.sprind.wallet.flags.FeatureFlagManager
import org.sprind.wallet.flags.FeatureFlagUpdateService
import org.sprind.wallet.flags.models.FeatureFlag
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AppBlockingControllerTest {

    @Test
    fun `platform authentication has priority over minimum app version`() {
        val controller = controller(
            appVersion = "1.0.0",
            minimumAppVersion = "2.0.0",
            shouldShowBlockingScreen = true,
        )

        assertEquals(
            AppBlockingState.PlatformAuthentication,
            controller.blockingState(allRules),
        )
    }

    @Test
    fun `wallet revoked has priority over platform authentication and minimum app version`() {
        val controller = controller(
            appVersion = "1.0.0",
            minimumAppVersion = "2.0.0",
            shouldShowBlockingScreen = true,
            isRevoked = true,
        )

        assertEquals(
            AppBlockingState.WalletRevoked,
            controller.blockingState(allRules),
        )
    }

    @Test
    fun `default rule set evaluates the wallet revoked rule`() {
        val controller = controller(isRevoked = true)

        assertEquals(
            AppBlockingState.WalletRevoked,
            controller.blockingState(),
        )
    }

    @Test
    fun `a wallet that is not revoked falls through to the other rules`() {
        val controller = controller(
            appVersion = "1.0.0",
            minimumAppVersion = "2.0.0",
            isRevoked = false,
        )

        assertEquals(
            AppBlockingState.MinimumAppVersion,
            controller.blockingState(allRules),
        )
    }

    @Test
    fun `default rule set evaluates both platform authentication and minimum app version`() {
        val controller = controller(
            appVersion = "1.0.0",
            minimumAppVersion = "2.0.0",
            shouldShowBlockingScreen = false,
        )

        assertEquals(
            AppBlockingState.MinimumAppVersion,
            controller.blockingState(),
        )
    }

    @Test
    fun `minimum app version blocks when platform authentication is valid`() {
        val controller = controller(
            appVersion = "1.0.0",
            minimumAppVersion = "2.0.0",
            shouldShowBlockingScreen = false,
        )

        assertEquals(
            AppBlockingState.MinimumAppVersion,
            controller.blockingState(allRules),
        )
    }

    @Test
    fun `no blocker is returned when app version satisfies minimum version`() {
        val controller = controller(
            appVersion = "2.0.0",
            minimumAppVersion = "2.0.0",
            shouldShowBlockingScreen = false,
        )

        assertNull(controller.blockingState(allRules))
    }

    @Test
    fun `flavor-suffixed version equal to minimum is not blocked`() {
        val controller = controller(
            appVersion = "0.25.3-Dev",
            minimumAppVersion = "0.25.3",
            shouldShowBlockingScreen = false,
        )

        assertNull(controller.blockingState(allRules))
    }

    @Test
    fun `flavor-suffixed version below minimum is blocked`() {
        val controller = controller(
            appVersion = "0.25.2-Dev",
            minimumAppVersion = "0.25.3",
            shouldShowBlockingScreen = false,
        )

        assertEquals(
            AppBlockingState.MinimumAppVersion,
            controller.blockingState(allRules),
        )
    }

    @Test
    fun `flavor-suffixed version above minimum is not blocked`() {
        val controller = controller(
            appVersion = "0.25.4-Dev",
            minimumAppVersion = "0.25.3",
            shouldShowBlockingScreen = false,
        )

        assertNull(controller.blockingState(allRules))
    }

    @Test
    fun `app version reported outdated by MDVM is blocked even when feature flag allows it`() {
        val controller = controller(
            appVersion = "2.0.0",
            minimumAppVersion = "1.0.0",
            isAppVersionOutdated = true,
        )

        assertEquals(
            AppBlockingState.MinimumAppVersion,
            controller.blockingState(allRules),
        )
    }

    @Test
    fun `device update required blocks when nothing else does`() {
        val controller = controller(deviceUpdateReason = DeviceUpdateReason.OUTDATED_PATCH_LEVEL)

        assertEquals(AppBlockingState.DeviceUpdateRequired, controller.blockingState(allRules))
    }

    @Test
    fun `default rule set evaluates the device update rule`() {
        val controller = controller(deviceUpdateReason = DeviceUpdateReason.OUTDATED_OS_VERSION)

        assertEquals(AppBlockingState.DeviceUpdateRequired, controller.blockingState())
    }

    @Test
    fun `minimum app version has priority over device update required`() {
        val controller = controller(
            isAppVersionOutdated = true,
            deviceUpdateReason = DeviceUpdateReason.DEVICE_VULNERABLE_FIXABLE,
        )

        assertEquals(AppBlockingState.MinimumAppVersion, controller.blockingState(allRules))
    }

    @Test
    fun `wallet revoked and platform authentication have priority over device update required`() {
        val reason = DeviceUpdateReason.OUTDATED_OS_VERSION

        assertEquals(
            AppBlockingState.WalletRevoked,
            controller(isRevoked = true, deviceUpdateReason = reason).blockingState(allRules),
        )
        assertEquals(
            AppBlockingState.PlatformAuthentication,
            controller(shouldShowBlockingScreen = true, deviceUpdateReason = reason).blockingState(allRules),
        )
    }

    @Test
    fun `device unusable has priority over every other block`() {
        val controller = controller(
            minimumAppVersion = "2.0.0",
            shouldShowBlockingScreen = true,
            isRevoked = true,
            isAppVersionOutdated = true,
            deviceUpdateReason = DeviceUpdateReason.OUTDATED_OS_VERSION,
            deviceUnusableReason = DeviceUnusableReason.SECURITY_VIOLATION,
        )

        assertEquals(AppBlockingState.DeviceUnusable, controller.blockingState(allRules))
    }

    @Test
    fun `default rule set evaluates the device unusable rule`() {
        val controller = controller(deviceUnusableReason = DeviceUnusableReason.INVALID_BOOTLOADER_STATE)

        assertEquals(AppBlockingState.DeviceUnusable, controller.blockingState())
    }

    @Test
    fun `invalid minimum app version is ignored`() {
        val controller = controller(
            appVersion = "1.0.0",
            minimumAppVersion = "not-semver",
            shouldShowBlockingScreen = false,
        )

        assertNull(controller.blockingState(allRules))
    }

    @Test
    fun `refresh feature flags asks the service to refresh then reloads the flag cache`() = runTest {
        val updateService = FakeFeatureFlagUpdateService()
        val featureFlagManager = FakeFeatureFlagManager(minimumAppVersion = "0.0.0")
        val controller = controller(
            featureFlagManager = featureFlagManager,
            updateService = updateService,
        )

        controller.refreshFeatureFlagsIfNeeded()

        assertTrue(updateService.refreshCalled)
        assertTrue(featureFlagManager.reloadCalled)
    }

    private fun controller(
        appVersion: String = "1.0.0",
        minimumAppVersion: String = "0.0.0",
        shouldShowBlockingScreen: Boolean = false,
        isRevoked: Boolean = false,
        isAppVersionOutdated: Boolean = false,
        deviceUpdateReason: DeviceUpdateReason? = null,
        deviceUnusableReason: DeviceUnusableReason? = null,
        updateService: FakeFeatureFlagUpdateService = FakeFeatureFlagUpdateService(),
        featureFlagManager: FakeFeatureFlagManager = FakeFeatureFlagManager(minimumAppVersion),
    ) = AppBlockingControllerImpl(
        configLogic = FakeConfigLogic(appVersion),
        featureFlagManager = featureFlagManager,
        featureFlagUpdateService = updateService,
        platformAuthenticationProvider = FakePlatformAuthenticationProvider(shouldShowBlockingScreen),
        walletRevokedProvider = WalletRevokedProvider { isRevoked },
        appVersionOutdatedStore = AppVersionOutdatedStoreImpl().apply {
            if (isAppVersionOutdated) {
                markOutdated(AppVersionOutdatedBlock(errorCode = "OUTDATED_APP_VERSION", traceId = null))
            }
        },
        deviceUpdateRequiredStore = FakeDeviceUpdateRequiredStore(deviceUpdateReason),
        deviceUnusableStore = FakeDeviceUnusableStore(deviceUnusableReason),
    )

    private val allRules = setOf(
        AppBlockingRule.DeviceUnusable,
        AppBlockingRule.WalletRevoked,
        AppBlockingRule.PlatformAuthentication,
        AppBlockingRule.MinimumAppVersion,
        AppBlockingRule.DeviceUpdateRequired,
    )
}

private class FakeConfigLogic(
    override val appVersion: String,
) : ConfigLogic {
    override val environmentConfig: EnvironmentConfig
        get() = error("Not used")
}

private class FakeFeatureFlagManager(
    private val minimumAppVersion: String,
) : FeatureFlagManager {

    var reloadCalled = false

    @Suppress("UNCHECKED_CAST")
    override fun <T> getFlagValue(flag: FeatureFlag<T>): T {
        return when (flag.key) {
            FeatureFlag.minimumAppVersion.key -> minimumAppVersion as T
            else -> flag.value
        }
    }

    override fun reloadFlags() {
        reloadCalled = true
    }
}

private class FakeFeatureFlagUpdateService : FeatureFlagUpdateService {
    var refreshCalled = false

    override suspend fun refreshFlagsIfNeeded() {
        refreshCalled = true
    }
}

private class FakePlatformAuthenticationProvider(
    private val shouldShowBlockingScreen: Boolean,
) : PlatformAuthenticationProvider {

    override fun shouldShowBlockingScreen(): Boolean = shouldShowBlockingScreen
}

private class FakeDeviceUpdateRequiredStore(reason: DeviceUpdateReason?) : DeviceUpdateRequiredStore {
    private val block = MutableStateFlow(reason?.let { DeviceUpdateBlock(it, errorCode = it.name, traceId = null) })
    override val blockFlow: StateFlow<DeviceUpdateBlock?> = block

    override fun markRequired(block: DeviceUpdateBlock) {
        this.block.value = block
    }

    override fun clear() {
        block.value = null
    }
}

private class FakeDeviceUnusableStore(reason: DeviceUnusableReason?) : DeviceUnusableStore {
    private val block = MutableStateFlow(reason?.let { DeviceUnusableBlock(it, errorCode = it.name, traceId = null) })
    override val blockFlow: StateFlow<DeviceUnusableBlock?> = block

    override fun load(): DeviceUnusableBlock? = block.value

    override fun isWipePending(): Boolean = false

    override fun markBlocked(block: DeviceUnusableBlock) {
        this.block.value = block
    }

    override fun markWiped() = Unit
}
