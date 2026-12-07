/*
 * Copyright (c) 2023 European Commission
 *
 * Licensed under the EUPL, Version 1.2 or - as soon they will be approved by the European
 * Commission - subsequent versions of the EUPL (the "Licence"); You may not use this work
 * except in compliance with the Licence.
 *
 * You may obtain a copy of the Licence at:
 * https://joinup.ec.europa.eu/software/page/eupl
 *
 * Unless required by applicable law or agreed to in writing, software distributed under
 * the Licence is distributed on an "AS IS" basis, WITHOUT WARRANTIES OR CONDITIONS OF
 * ANY KIND, either express or implied. See the Licence for the specific language
 * governing permissions and limitations under the Licence.
 */

package eu.europa.ec.assemblylogic.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import org.sprind.wallet.assemblylogic.controller.AppBlockingController
import org.sprind.wallet.assemblylogic.controller.AppBlockingState
import org.sprind.wallet.assemblylogic.controller.WalletRevocationResetCoordinator
import org.sprind.wallet.assemblylogic.ui.StorageLockedGate
import org.sprind.wallet.businesslogic.controller.appversion.AppVersionOutdatedStore
import org.sprind.wallet.businesslogic.controller.revocation.WalletRevocationStore
import eu.europa.ec.commonfeature.router.featureCommonGraph
import eu.europa.ec.dashboardfeature.router.featureDashboardGraph
import eu.europa.ec.issuancefeature.router.featureIssuanceGraph
import eu.europa.ec.presentationfeature.router.presentationGraph
import eu.europa.ec.resourceslogic.R
import eu.europa.ec.startupfeature.router.featureStartupGraph
import org.sprind.wallet.uilogic.component.AppBlockingScreen
import org.sprind.wallet.uilogic.navigation.helpPageGraph
import org.sprind.wallet.onboardingfeature.setup.platformauth.PlatformAuthBlockingScreen
import eu.europa.ec.uilogic.container.EudiComponentActivity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.koin.android.ext.android.inject
import eu.europa.ec.businesslogic.controller.log.LogController
import org.sprind.wallet.businesslogic.controller.storage.EncryptedPrefsUnavailableException
import org.sprind.wallet.businesslogic.controller.storage.StorageController
import org.sprind.wallet.cardreaderfeature.router.featureCardReaderGraph
import org.sprind.wallet.corelogic.platformauth.PlatformAuthInvariant
import org.sprind.wallet.revocationfeature.router.featureRevocationGraph
import org.sprind.wallet.onboardingfeature.router.featureOnboardingGraph
import org.sprind.wallet.onboardingfeature.setup.router.featureSetupGraph
import org.sprind.wallet.pushnotificationsfeature.dispatcher.FcmMessageDispatcher
import org.sprind.wallet.pushnotificationsfeature.interactor.PushNotificationsInteractor
import org.sprind.wallet.pushnotificationsfeature.service.FcmRegistrationSync
import org.sprind.wallet.pushnotificationsfeature.service.WalletFirebaseMessagingService

class MainActivity : EudiComponentActivity() {

    private val appBlockingController: AppBlockingController by inject()
    private val platformAuthInvariant: PlatformAuthInvariant by inject()
    private val storageController: StorageController by inject()
    private val fcmRegistrationSync: FcmRegistrationSync by inject()
    private val pushNotificationsInteractor: PushNotificationsInteractor by inject()
    private val walletRevocationStore: WalletRevocationStore by inject()
    private val appVersionOutdatedStore: AppVersionOutdatedStore by inject()
    private val walletRevocationResetCoordinator: WalletRevocationResetCoordinator by inject()
    private val logController: LogController by inject()
    private val fcmMessageDispatcher: FcmMessageDispatcher by inject()

    /** Guards the destructive revocation reset against double-taps. */
    @Volatile
    private var isResetting = false

    private var storageAccess by mutableStateOf(StorageAccess.Open)

    private val storageLocked get() = storageAccess != StorageAccess.Open

    /** An FCM launch action that arrived while [storageLocked]; dispatched after unlocking. */
    private var pendingFcmIntent: Intent? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setHideOverlayWindows(true)
        if (platformAuthInvariant.isDeviceSecure()) {
            initializeStorage(beforeNavigation = true)
        }
        handleFcmLaunchAction(intent)
        setContent {
            WalletContent()
        }
    }

    override fun onNewIntent(intent: Intent) {
        // Before super: it reads acceptsDeepLinks().
        if (platformAuthInvariant.isDeviceSecure()) initializeStorage()
        super.onNewIntent(intent)
        handleFcmLaunchAction(intent)
    }

    override fun acceptsDeepLinks(): Boolean = !storageLocked

    private fun initializeStorage(beforeNavigation: Boolean = false) {
        val wasLocked = storageLocked
        storageAccess = try {
            storageController.onInitializeStorage(onBeforeWipe = ::showClearAppDataToast)
            storageController.requireAccessible()
            StorageAccess.Open
        } catch (e: EncryptedPrefsUnavailableException) {
            if (e !is EncryptedPrefsUnavailableException.Locked &&
                e !is EncryptedPrefsUnavailableException.Transient
            ) throw e
            logController.w(TAG) { "Encrypted storage unavailable, asking the user to authenticate: ${e.message}" }
            if (beforeNavigation || storageAccess == StorageAccess.LockedAtStart) {
                StorageAccess.LockedAtStart
            } else {
                StorageAccess.Relocked
            }
        }
        if (wasLocked && !storageLocked) onStorageUnlocked()
    }

    private fun onStorageUnlocked() {
        pendingFcmIntent?.let {
            pendingFcmIntent = null
            handleFcmLaunchAction(it)
        }
        resumeDeferredDeepLink()
    }

    private fun onStorageAuthenticated() {
        initializeStorage()
        if (storageLocked) {
            logController.e(TAG) { "Encrypted storage still locked after authentication" }
            finish()
        }
    }

    private fun handleFcmLaunchAction(intent: Intent?) {
        if (storageLocked) {
            if (intent?.hasExtra(WalletFirebaseMessagingService.KEY_ACTION) == true) pendingFcmIntent = intent
            return
        }
        val action = intent?.getStringExtra(WalletFirebaseMessagingService.KEY_ACTION) ?: return
        intent.removeExtra(WalletFirebaseMessagingService.KEY_ACTION)
        fcmMessageDispatcher.dispatch(action = action, scope = lifecycleScope)
    }

    @Composable
    private fun WalletContent() {
        var deviceSecure by remember { mutableStateOf(platformAuthInvariant.isDeviceSecure()) }
        var secureResumeCount by remember { mutableIntStateOf(0) }
        val lifecycleOwner = LocalLifecycleOwner.current
        val context = LocalContext.current

        DisposableEffect(lifecycleOwner) {
            val observer = LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME) {
                    deviceSecure = checkDeviceSecure()
                    if (deviceSecure) secureResumeCount++
                }
            }
            lifecycleOwner.lifecycle.addObserver(observer)
            onDispose {
                lifecycleOwner.lifecycle.removeObserver(observer)
            }
        }

        if (deviceSecure) {
            SecuredWalletContent(secureResumeCount)
        } else {
            PlatformAuthBlockingScreen(
                onOpenSettings = { openSecuritySettings(context) },
                onBack = { finish() },
            )
        }
    }

    @Composable
    private fun SecuredWalletContent(secureResumeCount: Int) {
        var blockingState by remember { mutableStateOf<AppBlockingState?>(null) }
        val isAppVersionOutdated by appVersionOutdatedStore.outdatedFlow.collectAsStateWithLifecycle()
        val isWalletRevoked by walletRevocationStore.revokedFlow.collectAsStateWithLifecycle()
        val coroutineScope = rememberCoroutineScope()
        val context = LocalContext.current

        LaunchedEffect(isAppVersionOutdated) {
            if (isAppVersionOutdated) blockingState = appBlockingController.blockingState()
        }

        // Also keyed on storageLocked: a biometric unlock does not pause the activity.
        LaunchedEffect(secureResumeCount, storageLocked) {
            if (secureResumeCount == 0) return@LaunchedEffect
            // Repeated from onCreate, which skips it without a secure lock screen.
            initializeStorage()
            if (storageLocked) return@LaunchedEffect
            blockingState = appBlockingController.blockingState()
            refreshFeatureFlagsInBackground(coroutineScope) { blockingState = it }
            syncPushNotificationRegistration(coroutineScope)
            runPendingRevocationRecheckIfNeeded(coroutineScope) { blockingState = it }
        }

        Box(modifier = Modifier.fillMaxSize()) {
            if (!isAppVersionOutdated &&
                !isWalletRevoked &&
                storageAccess != StorageAccess.LockedAtStart
            ) {
                Content(intent) {
                    featureStartupGraph(it)
                    featureOnboardingGraph(it)
                    featureSetupGraph(it)
                    featureRevocationGraph(it)
                    featureCommonGraph(it)
                    featureDashboardGraph(it)
                    presentationGraph(it)
                    featureIssuanceGraph(it)
                    featureCardReaderGraph(it)
                    helpPageGraph(it)
                }
            }

            // Revocation is read from the same state as the gate above, so both change together.
            when (if (isWalletRevoked) AppBlockingState.WalletRevoked else blockingState) {
                AppBlockingState.MinimumAppVersion -> {
                    AppBlockingScreen(
                        title = stringResource(R.string.app_update_required_title),
                        description = stringResource(R.string.app_update_required_description),
                        buttonTitle = stringResource(R.string.app_update_required_button),
                        onButtonClick = { openAppUpdate(context) }
                    )
                }

                AppBlockingState.WalletRevoked -> {
                    AppBlockingScreen(
                        title = stringResource(R.string.app_revoked_title),
                        description = stringResource(R.string.app_revoked_description),
                        buttonTitle = stringResource(R.string.app_revoked_button),
                        onButtonClick = { acknowledgeRevocationAndReset() }
                    )
                }

                AppBlockingState.PlatformAuthentication, null -> Unit
            }

            if (storageLocked) {
                StorageLockedGate(
                    onAuthenticated = ::onStorageAuthenticated,
                    onDismiss = ::finish,
                )
            }
        }
    }

    private fun openSecuritySettings(context: Context) {
        context.startActivity(Intent(Settings.ACTION_SECURITY_SETTINGS).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        })
    }

    private fun openAppUpdate(context: Context) {
        val packageName = context.packageName
        val playStoreIntent = Intent(
            Intent.ACTION_VIEW,
            "market://details?id=$packageName".toUri()
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val browserIntent = Intent(
            Intent.ACTION_VIEW,
            "https://play.google.com/store/apps/details?id=$packageName".toUri()
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

        try {
            context.startActivity(playStoreIntent)
        } catch (_: ActivityNotFoundException) {
            context.startActivity(browserIntent)
        }
    }

    private fun checkDeviceSecure(): Boolean {
        if (platformAuthInvariant.shouldWipe()) {
            showClearAppDataToast()
            storageController.wipeAppData()
        }
        return platformAuthInvariant.isDeviceSecure()
    }

    private fun showClearAppDataToast() {
        Toast.makeText(this, R.string.clear_app_data_success, Toast.LENGTH_LONG).show()
    }

    private fun refreshFeatureFlagsInBackground(
        scope: CoroutineScope,
        onState: (AppBlockingState?) -> Unit,
    ) {
        scope.launch {
            appBlockingController.refreshFeatureFlagsIfNeeded()
            onState(appBlockingController.blockingState())
        }
    }

    private fun acknowledgeRevocationAndReset() {
        if (isResetting) return
        isResetting = true
        lifecycleScope.launch {
            try {
                val unlocked = walletRevocationResetCoordinator.reset()
                if (unlocked) {
                    startActivity(Intent.makeRestartActivityTask(componentName))
                } else {
                    isResetting = false
                }
            } catch (e: Exception) {
                logController.e(TAG, e)
                isResetting = false
            }
        }
    }

    private fun runPendingRevocationRecheckIfNeeded(
        scope: CoroutineScope,
        onState: (AppBlockingState?) -> Unit,
    ) {
        if (!walletRevocationStore.isRecheckPending() || walletRevocationStore.isRevoked()) return
        scope.launch {
            pushNotificationsInteractor.runPendingRevocationRecheck()
            onState(appBlockingController.blockingState())
        }
    }

    /** Creates, renews or deletes the PNS registration to match the notification permission. */
    private fun syncPushNotificationRegistration(scope: CoroutineScope) {
        scope.launch {
            try {
                fcmRegistrationSync.sync()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logController.e(TAG, e)
            }
        }
    }

    /** Whether the encrypted preferences can be read, and whether the navigation runs. */
    private enum class StorageAccess {
        Open,

        /** Locked before the navigation started: only the gate is shown. */
        LockedAtStart,

        /** Locked after the navigation started: the gate covers it and its back stack stays. */
        Relocked,
    }

    companion object {
        private const val TAG = "MainActivity"
    }
}
