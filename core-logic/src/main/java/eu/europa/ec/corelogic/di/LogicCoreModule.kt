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

package eu.europa.ec.corelogic.di

import android.app.Application
import android.content.Context
import com.governikus.ausweisapp.sdkwrapper.SDKWrapper
import eu.europa.ec.authenticationlogic.controller.appattestation.AppAttestationController
import eu.europa.ec.authenticationlogic.controller.storage.HardwareKeyStorageController
import eu.europa.ec.businesslogic.config.AppBuildType
import eu.europa.ec.businesslogic.config.ConfigLogic
import eu.europa.ec.businesslogic.controller.log.LogController
import eu.europa.ec.businesslogic.controller.storage.EncryptedPrefsController
import eu.europa.ec.corelogic.config.WalletCoreConfig
import eu.europa.ec.corelogic.config.WalletCoreConfigImpl
import eu.europa.ec.corelogic.controller.WalletCoreDocumentsController
import eu.europa.ec.corelogic.controller.WalletCoreDocumentsControllerImpl
import eu.europa.ec.corelogic.controller.WalletCoreLogController
import eu.europa.ec.corelogic.controller.WalletCoreLogControllerImpl
import eu.europa.ec.corelogic.handler.AusweisSdkAuthorizationHandler
import eu.europa.ec.corelogic.handler.pid.RefreshUrlInteractor
import eu.europa.ec.corelogic.handler.pid.RefreshUrlInteractorImpl
import eu.europa.ec.corelogic.interactor.walletattestation.WalletAttestationInteractor
import eu.europa.ec.corelogic.interactor.walletattestation.WalletAttestationInteractorImpl
import eu.europa.ec.corelogic.provider.WalletCoreAttestationProvider
import eu.europa.ec.corelogic.provider.WalletCoreAttestationProviderImpl
import eu.europa.ec.corelogic.securearea.SignatureProvider
import eu.europa.ec.eudi.wallet.EudiWallet
import eu.europa.ec.eudi.wallet.EudiWalletConfig
import eu.europa.ec.eudi.wallet.provider.SecureAreaWalletKeyManager
import eu.europa.ec.eudi.wallet.provider.WalletKeyManager
import eu.europa.ec.networklogic.di.DoNotFollowRedirects
import eu.europa.ec.networklogic.di.OpenId4VciVp
import eu.europa.ec.resourceslogic.provider.ResourceProvider
import io.ktor.client.HttpClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.koin.core.annotation.ComponentScan
import org.koin.core.annotation.Factory
import org.koin.core.annotation.Module
import org.koin.core.annotation.Qualifier
import org.koin.core.annotation.Scope
import org.koin.core.annotation.Single
import org.koin.core.scope.ScopeCallback
import org.koin.mp.KoinPlatform
import kotlinx.io.bytestring.ByteString
import org.multipaz.crypto.Algorithm
import org.multipaz.securearea.AndroidKeystoreCreateKeySettings
import org.multipaz.securearea.AndroidKeystoreSecureArea
import org.multipaz.securearea.SecureArea
import org.sprind.wallet.corelogic.activity.ActivityLogRepository
import org.sprind.wallet.corelogic.activity.ActivityLogRepositoryImpl
import org.sprind.wallet.authenticationlogic.controller.rwsca.RwscaController
import org.sprind.wallet.authenticationlogic.provider.RwscaPinSessionHolder
import org.sprind.wallet.authenticationlogic.provider.RwscaRegistrationsProvider
import org.sprind.wallet.businesslogic.config.UserRuntimeConfig
import org.sprind.wallet.businesslogic.controller.log.RecentLogsBuffer
import org.sprind.wallet.businesslogic.controller.crypto.EcKeyPairController
import org.sprind.wallet.corelogic.config.PidConfigurationOverridesProvider
import org.sprind.wallet.corelogic.controller.ReissuanceTracker
import org.sprind.wallet.corelogic.eid.AusweisSdkPort
import org.sprind.wallet.corelogic.eid.EidEngine
import org.sprind.wallet.corelogic.eid.EidEngineImpl
import org.sprind.wallet.corelogic.issuance.CustomTabAuthorizationHandler
import org.sprind.wallet.corelogic.issuance.CustomTabLauncher
import org.sprind.wallet.corelogic.issuance.ForegroundActivityCustomTabLauncher
import org.sprind.wallet.corelogic.platformauth.PlatformAuthInvariant
import eu.europa.ec.authenticationlogic.controller.storage.WalletPinUnBlockTimeStorageController
import org.sprind.wallet.authenticationlogic.controller.mdvm.MdvmKeyManager
import org.sprind.wallet.authenticationlogic.controller.storage.MdvmRegistrationStorageController
import org.sprind.wallet.authenticationlogic.provider.RwscaStorageController
import org.sprind.wallet.businesslogic.controller.revocation.WalletRevocationStore
import org.sprind.wallet.corelogic.revocation.RevocationNotificationManager
import org.sprind.wallet.corelogic.revocation.WalletRevocationHandler
import org.sprind.wallet.corelogic.revocation.WalletRevocationHandlerImpl
import org.sprind.wallet.corelogic.securearea.RwscaSecureArea
import org.sprind.wallet.corelogic.status.NoOpDocumentStatusResolver
import org.sprind.wallet.corelogic.storage.EncryptedStorageKeyManager
import org.sprind.wallet.corelogic.storage.EncryptedStorageKeyManagerImpl
import org.sprind.wallet.corelogic.storage.walletStorageDatabaseFile
import org.sprind.wallet.storagelogic.storage.EncryptedStorage
import java.security.SecureRandom

const val PRESENTATION_SCOPE_ID = "presentation_scope_id"

@Module
@ComponentScan("eu.europa.ec.corelogic")
class LogicCoreModule

@Single
fun provideEidEngine(
    context: Context,
    sdkWrapper: SDKWrapper,
    configLogic: ConfigLogic,
    logController: LogController,
    appCoroutineScope: AppCoroutineScope,
): EidEngine = EidEngineImpl(
    port = AusweisSdkPort(
        context = context,
        workflowController = sdkWrapper.workflowController,
        isDeveloperMode = configLogic.appBuildType == AppBuildType.DEBUG,
        logController = logController,
    ),
    scope = appCoroutineScope,
    logController = logController,
)

/**
 * Application-lifetime coroutine scope for fire-and-forget background work that must outlive a
 * screen's ViewModel — e.g. the post-presentation credential batch refresh, which is launched as
 * the presentation redirects away and would otherwise be cancelled with the ViewModel's scope.
 */
class AppCoroutineScope(scope: CoroutineScope) : CoroutineScope by scope

@Single
fun provideAppCoroutineScope(): AppCoroutineScope =
    AppCoroutineScope(CoroutineScope(SupervisorJob() + Dispatchers.IO))

@Single
fun provideSDKController() = SDKWrapper

@Single
fun provideAusweisAuthorizationHandler(
    eidEngine: EidEngine,
    userRuntimeConfig: UserRuntimeConfig,
    refreshUrlInteractor: RefreshUrlInteractor,
): AusweisSdkAuthorizationHandler =
    AusweisSdkAuthorizationHandler(eidEngine, userRuntimeConfig, refreshUrlInteractor)

// At start: the launcher learns the resumed activity from lifecycle callbacks it registers.
@Single(createdAtStart = true)
fun provideCustomTabLauncher(application: Application): CustomTabLauncher =
    ForegroundActivityCustomTabLauncher(application)

@Single
fun provideCustomTabAuthorizationHandler(launcher: CustomTabLauncher): CustomTabAuthorizationHandler =
    CustomTabAuthorizationHandler(launcher)

@Factory
fun provideRefreshUrlInteractor(
    logController: LogController,
    resourceProvider: ResourceProvider,
    @DoNotFollowRedirects
    okHttpClient: OkHttpClient,
): RefreshUrlInteractor =
    RefreshUrlInteractorImpl(logController, resourceProvider, okHttpClient)

@Single // needs to be single because the jwtBuilder
fun provideWalletAttestationInteractor(
    appAttestationController: AppAttestationController,
): WalletAttestationInteractor =
    WalletAttestationInteractorImpl(appAttestationController)

@Single
fun provideRevocationNotificationManager(
    resourceProvider: ResourceProvider,
    logController: LogController,
): RevocationNotificationManager = RevocationNotificationManager(resourceProvider, logController)

@Single
fun provideWalletRevocationHandler(
    walletRevocationStore: WalletRevocationStore,
    revocationNotificationManager: RevocationNotificationManager,
    walletCoreDocumentsController: WalletCoreDocumentsController,
    hardwareKeyStorageController: HardwareKeyStorageController,
    mdvmKeyManager: MdvmKeyManager,
    mdvmRegistrationStorageController: MdvmRegistrationStorageController,
    rwscaStorageController: RwscaStorageController,
    walletPinUnBlockTimeStorageController: WalletPinUnBlockTimeStorageController,
    activityLogRepository: ActivityLogRepository,
    logController: LogController,
): WalletRevocationHandler = WalletRevocationHandlerImpl(
    store = walletRevocationStore,
    notificationManager = revocationNotificationManager,
    documentsController = walletCoreDocumentsController,
    hardwareKeyStorageController = hardwareKeyStorageController,
    mdvmKeyManager = mdvmKeyManager,
    mdvmRegistrationStorageController = mdvmRegistrationStorageController,
    rwscaStorageController = rwscaStorageController,
    walletPinUnBlockTimeStorageController = walletPinUnBlockTimeStorageController,
    activityLogRepository = activityLogRepository,
    logController = logController,
)

@Single
fun provideEncryptedStorageKeyManager(prefsController: EncryptedPrefsController): EncryptedStorageKeyManager =
    EncryptedStorageKeyManagerImpl(prefsController)

@Single
fun provideMultipazStorage(context: Context, encryptedStorageKeyManager: EncryptedStorageKeyManager): org.multipaz.storage.Storage =
    EncryptedStorage(
        databasePath = walletStorageDatabaseFile(context).path,
        passphrase = encryptedStorageKeyManager.getOrGenerateEncryptedStorageKey(),
    )

@Single
fun provideActivityLogRepository(
    multipazStorage: org.multipaz.storage.Storage,
    logController: LogController,
): ActivityLogRepository = ActivityLogRepositoryImpl(multipazStorage, logController)

@Single
fun provideAndroidKeystoreSecureArea(
    multipazStorage: org.multipaz.storage.Storage,
): AndroidKeystoreSecureArea = runBlocking { AndroidKeystoreSecureArea.create(multipazStorage) }

@Single
fun provideWalletKeyManager(
    androidKeystoreSecureArea: AndroidKeystoreSecureArea,
): WalletKeyManager = SecureAreaWalletKeyManager(
    secureArea = androidKeystoreSecureArea,
    createKeySettingsProvider = { algorithm ->
        val challenge = ByteArray(32).also { SecureRandom().nextBytes(it) }
        AndroidKeystoreCreateKeySettings.Builder(ByteString(challenge))
            .setAlgorithm(algorithm)
            .build()
    },
)

@Single
fun provideWalletCoreConfig(
    context: Context,
    configLogic: ConfigLogic,
    authorizationHandler: AusweisSdkAuthorizationHandler,
    @Rwsc rwscSecureArea: SecureArea,
    androidKeystoreSecureArea: AndroidKeystoreSecureArea,
    multipazStorage: org.multipaz.storage.Storage,
    @OpenId4VciVp openId4VciVpKtorHttpClient: HttpClient,
    walletCoreLogController: WalletCoreLogController,
): WalletCoreConfig = WalletCoreConfigImpl(
    context,
    configLogic,
    authorizationHandler,
    rwscSecureArea,
    androidKeystoreSecureArea,
    multipazStorage,
    openId4VciVpKtorHttpClient,
    walletCoreLogController,
)

@Single
fun provideWalletCoreLogController(
    logController: LogController,
    configLogic: ConfigLogic,
    recentLogsBuffer: RecentLogsBuffer,
): WalletCoreLogController = WalletCoreLogControllerImpl(
    logController = logController,
    recentLogsBuffer = recentLogsBuffer.takeIf {
        configLogic.environmentConfig.logConfig.isRecentLogsBufferEnabled
    },
)

@Single
fun provideWalletCoreDocumentsController(
    resourceProvider: ResourceProvider,
    eudiWallet: EudiWallet,
    walletCoreConfig: WalletCoreConfig,
    configLogic: ConfigLogic,
    authorizationHandler: AusweisSdkAuthorizationHandler,
    customTabAuthorizationHandler: CustomTabAuthorizationHandler,
    hardwareKeyStorageController: HardwareKeyStorageController,
    appAttestationController: AppAttestationController,
    logController: LogController,
    @OpenId4VciVp openId4VciVpKtorHttpClient: HttpClient,
    telemetry: org.sprind.wallet.analyticslogic.controller.Telemetry,
    pidConfigurationOverridesProvider: PidConfigurationOverridesProvider,
    activityLogRepository: ActivityLogRepository,
    reissuanceTracker: ReissuanceTracker,
): WalletCoreDocumentsController {
    return WalletCoreDocumentsControllerImpl(
        resourceProvider,
        eudiWallet,
        walletCoreConfig,
        { configLogic.environmentConfig.pidIssuerURL },
        authorizationHandler,
        customTabAuthorizationHandler,
        hardwareKeyStorageController,
        appAttestationController = appAttestationController,
        logController = logController,
        ktorHttpClientFactory = { openId4VciVpKtorHttpClient },
        telemetry = telemetry,
        pidConfigurationOverridesProvider = pidConfigurationOverridesProvider,
        activityLog = activityLogRepository,
        reissuanceTracker = reissuanceTracker,
    )
}

@Single
fun provideReissuanceTracker(): ReissuanceTracker = ReissuanceTracker()

@Single
fun provideSignatureProvider() = SignatureProvider()

@Single
fun providePlatformAuthInvariant(
    context: Context,
): PlatformAuthInvariant = PlatformAuthInvariant(
    keyguardManager = context.getSystemService(Context.KEYGUARD_SERVICE) as android.app.KeyguardManager,
    walletStorageDatabaseFile = walletStorageDatabaseFile(context),
)

@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class Rwsc

@Rwsc
@Single
fun provideRwscSecureArea(
    multipazStorage: org.multipaz.storage.Storage,
    logController: LogController,
    rwscaController: RwscaController,
    registrationsProvider: RwscaRegistrationsProvider,
    rwscaPinSessionHolder: RwscaPinSessionHolder,
): SecureArea = RwscaSecureArea(
    rwscaController = rwscaController,
    registrationsProvider = registrationsProvider,
    pinSessionHolder = rwscaPinSessionHolder,
    logController = logController,
    storage = multipazStorage,
    supportedAlgorithms = listOf(Algorithm.ESP256),
)

@Single
fun provideEudiWallet(
    context: Context,
    walletCoreConfig: WalletCoreConfig,
    walletCoreLogController: WalletCoreLogController,
    @Rwsc rwscSecureArea: SecureArea,
    androidKeystoreSecureArea: AndroidKeystoreSecureArea,
    walletKeyManager: WalletKeyManager,
    walletCoreAttestationProvider: WalletCoreAttestationProvider,
    @OpenId4VciVp openId4VciVpKtorHttpClient: HttpClient,
): EudiWallet = EudiWallet(context, walletCoreConfig.config, walletProvider = walletCoreAttestationProvider) {
    withLogger(walletCoreLogController)
    withSecureAreas(
        listOf(
            rwscSecureArea,
            androidKeystoreSecureArea,
        )
    )
    withStorage(walletCoreConfig.storageToBeUsed)
    withWalletKeyManager(walletKeyManager)
    withKtorHttpClientFactory { openId4VciVpKtorHttpClient }
    // The wallet never validates the status list of its own PID/EAA credentials (WD-4839).
    withDocumentStatusResolver(NoOpDocumentStatusResolver)
}

@Single
fun provideWalletCoreAttestationProvider(
    appAttestationController: AppAttestationController,
    ecKeyPairController: EcKeyPairController,
): WalletCoreAttestationProvider =
    WalletCoreAttestationProviderImpl(
        appAttestationController = appAttestationController,
        ecKeyPairController = ecKeyPairController,
    )

/**
 * Koin scope that lives for all the document presentation flow. It is manually handled from the
 * ViewModels that start and participate on the presentation process
 * */
@Scope
class WalletPresentationScope

/**
 * Clears the [RwscaPinSessionHolder] when the presentation scope closes.
 *
 * This is the authoritative mechanism for clearing the rWSCA PIN session token at the end of a
 * presentation transaction (see WD-2861). The holder remains a process-wide `@Single` so that
 * [org.sprind.wallet.corelogic.securearea.RwscaSecureArea] can keep constructor-injecting it;
 * clearing is tied to the transaction boundary by this scope-close callback instead of by
 * per-branch `clearPinSession()` calls in feature code.
 *
 * Re-registering the same callback instance is a no-op because `Scope` dedups callbacks by
 * identity (`LinkedHashSet`), so calling [getOrCreatePresentationScope] repeatedly is safe.
 */
private val pinSessionClearCallback = object : ScopeCallback {
    override fun onScopeClose(scope: org.koin.core.scope.Scope) {
        KoinPlatform.getKoin().get<RwscaPinSessionHolder>().clear()
    }
}

/**
 * Get Koin scope that lives during document presentation flow
 * */
fun getOrCreatePresentationScope(): org.koin.core.scope.Scope =
    KoinPlatform.getKoin().getOrCreateScope<WalletPresentationScope>(PRESENTATION_SCOPE_ID)
        .also { it.registerCallback(pinSessionClearCallback) }

/** Opens a fresh presentation scope; one still open belongs to a presentation not yet torn down. */
fun openNewPresentationScope(): org.koin.core.scope.Scope {
    closePresentationScope(currentPresentationScope())
    return getOrCreatePresentationScope()
}

/**
 * The presentation scope open right now, if any. A presentation captures it when it starts, so it
 * can later close that scope and never a newer presentation's scope that took over the same id.
 */
fun currentPresentationScope(): org.koin.core.scope.Scope? =
    runCatching { KoinPlatform.getKoin().getScopeOrNull(PRESENTATION_SCOPE_ID) }.getOrNull()

/**
 * Closes [scope], unless it is already closed.
 *
 * Closing a scope twice is not harmless: Koin's `Scope.close()` unregisters the scope by id, so a
 * second close would unregister a newer presentation's scope without closing it.
 */
fun closePresentationScope(scope: org.koin.core.scope.Scope?) {
    if (scope == null) return
    // Callers run on different threads, so the check and the close must not interleave.
    synchronized(scope) {
        if (!scope.closed) {
            runCatching { scope.close() }
        }
    }
}
