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

package eu.europa.ec.commonfeature.di


import eu.europa.ec.authenticationlogic.controller.authentication.BiometricAuthenticationController
import eu.europa.ec.authenticationlogic.controller.authentication.IdentificationOnlyAuthenticationController
import eu.europa.ec.authenticationlogic.controller.storage.BiometryStorageController
import eu.europa.ec.businesslogic.controller.log.LogController
import eu.europa.ec.commonfeature.interactor.BiometricInteractor
import eu.europa.ec.commonfeature.interactor.BiometricInteractorImpl
import eu.europa.ec.commonfeature.interactor.IdentificationOnlyAuthenticationInteractor
import eu.europa.ec.commonfeature.interactor.IdentificationOnlyAuthenticationInteractorImpl
import org.koin.core.annotation.ComponentScan
import org.koin.core.annotation.Factory
import org.koin.core.annotation.Single
import org.koin.core.annotation.Module
import org.sprind.wallet.authenticationlogic.controller.mdvm.MdvmController
import org.sprind.wallet.authenticationlogic.controller.mdvm.MdvmKeyManager
import org.sprind.wallet.authenticationlogic.controller.rwsca.RwscaController
import org.sprind.wallet.authenticationlogic.controller.storage.MdvmRegistrationStorageController
import org.sprind.wallet.authenticationlogic.crypto.PinKeyFactory
import org.sprind.wallet.authenticationlogic.provider.MdvmAuthContextProvider
import org.sprind.wallet.authenticationlogic.provider.RwscaRegistrationsProvider
import org.sprind.wallet.authenticationlogic.provider.RwscaStorageController
import org.sprind.wallet.authenticationlogic.provider.WalletRevocationConfirmer
import org.sprind.wallet.commonfeature.interactor.LoggingMdvmInteractor
import org.sprind.wallet.commonfeature.interactor.LoggingRwscaInteractor
import org.sprind.wallet.businesslogic.controller.appversion.AppVersionOutdatedStore
import org.sprind.wallet.businesslogic.controller.deviceunusable.DeviceUnusableStore
import org.sprind.wallet.businesslogic.controller.deviceupdate.DeviceUpdateRequiredStore
import org.sprind.wallet.businesslogic.config.debugConfigAvailable
import org.sprind.wallet.businesslogic.controller.revocation.WalletRevocationStore
import org.sprind.wallet.commonfeature.debug.MdvmErrorSimulationStore
import org.sprind.wallet.commonfeature.debug.MdvmErrorSimulationStoreImpl
import org.sprind.wallet.commonfeature.interactor.DeviceUnusableHandler
import org.sprind.wallet.commonfeature.interactor.DeviceUnusableHandlerImpl
import org.sprind.wallet.commonfeature.interactor.DeviceUnusableHandlingMdvmInteractor
import org.sprind.wallet.commonfeature.interactor.DeviceUpdateRecheckInteractor
import org.sprind.wallet.commonfeature.interactor.DeviceUpdateRecheckInteractorImpl
import org.sprind.wallet.commonfeature.interactor.DeviceUpdateRequiredHandlingMdvmInteractor
import org.sprind.wallet.commonfeature.interactor.ErrorSimulatingMdvmInteractor
import org.sprind.wallet.commonfeature.interactor.MdvmInteractor
import org.sprind.wallet.commonfeature.interactor.MdvmInteractorImpl
import org.sprind.wallet.commonfeature.interactor.OutdatedAppVersionHandlingMdvmInteractor
import org.sprind.wallet.commonfeature.interactor.RevocationHandlingMdvmInteractor
import org.sprind.wallet.commonfeature.interactor.RwscaInteractor
import org.sprind.wallet.commonfeature.interactor.RwscaInteractorImpl
import org.sprind.wallet.commonfeature.provider.MdvmAuthContextProviderImpl
import org.sprind.wallet.commonfeature.provider.RwscaRegistrationsProviderImpl
import org.sprind.wallet.commonfeature.provider.WalletRevocationConfirmerImpl
import kotlin.time.Clock

@Module
@ComponentScan("eu.europa.ec.commonfeature", "org.sprind.wallet.commonfeature")
class FeatureCommonModule {
    // Single so that concurrent callers, the startup registration and the push notification
    // registration, share one instance and serialise on its lock
    @Single
    fun provideMdvmInteractor(
        logController: LogController,
        walletRevocationStore: WalletRevocationStore,
        appVersionOutdatedStore: AppVersionOutdatedStore,
        deviceUpdateRequiredStore: DeviceUpdateRequiredStore,
        deviceUnusableStore: DeviceUnusableStore,
        deviceUnusableHandler: DeviceUnusableHandler,
        mdvmController: MdvmController,
        mdvmRegistrationStorageController: MdvmRegistrationStorageController,
        clock: Clock,
        mdvmErrorSimulationStore: MdvmErrorSimulationStore,
    ): MdvmInteractor {
        val mdvmInteractor = MdvmInteractorImpl(
            mdvmController,
            mdvmRegistrationStorageController,
            clock,
        )
        // Dev and sandbox only: staging builds never simulate MDVM errors.
        @Suppress("SimplifyBooleanWithConstants", "KotlinConstantConditions")
        val simulatingOrPlain = if (debugConfigAvailable) {
            ErrorSimulatingMdvmInteractor(
                simulationStore = mdvmErrorSimulationStore,
                logController = logController,
                delegate = mdvmInteractor,
            )
        } else {
            mdvmInteractor
        }
        // We deliberately don't expose a DI binding for the non-logging delegate because
        // cross-cutting decisions should be centralized in this module. This allows us to
        // stack decorators (logging, revocation self-lock, device unusable, outdated app version,
        // phone update required) without introducing separate bindings for each layer. The debug
        // error simulation sits innermost, so the other decorators handle a simulated error as
        // they would a real one. The device-unusable short-circuit sits right inside the
        // revocation one, so neither a revoked nor an unusable wallet reaches the MDVM.
        return LoggingMdvmInteractor(
            logController = logController,
            delegate = RevocationHandlingMdvmInteractor(
                revocationStore = walletRevocationStore,
                revocationHandler = { org.koin.mp.KoinPlatform.getKoin().get() },
                delegate = DeviceUnusableHandlingMdvmInteractor(
                    store = deviceUnusableStore,
                    handler = deviceUnusableHandler,
                    delegate = OutdatedAppVersionHandlingMdvmInteractor(
                        appVersionOutdatedStore = appVersionOutdatedStore,
                        delegate = DeviceUpdateRequiredHandlingMdvmInteractor(
                            deviceUpdateRequiredStore = deviceUpdateRequiredStore,
                            delegate = simulatingOrPlain,
                        ),
                    ),
                ),
            ),
        )
    }

    /**
     * Single: its lock is what keeps concurrent MDVM failures from wiping twice. The wiper is
     * bound in the assembly module, which composes the reset path; looked up lazily, like the
     * revocation handler above.
     */
    @Single
    fun provideDeviceUnusableHandler(
        deviceUnusableStore: DeviceUnusableStore,
        logController: LogController,
    ): DeviceUnusableHandler = DeviceUnusableHandlerImpl(
        store = deviceUnusableStore,
        wiper = { org.koin.mp.KoinPlatform.getKoin().get() },
        logController = logController,
    )

    @Single
    fun provideMdvmErrorSimulationStore(): MdvmErrorSimulationStore = MdvmErrorSimulationStoreImpl()

    @Factory
    fun provideRwscaInteractor(
        mdvmInteractor: MdvmInteractor,
        rwscaController: RwscaController,
        rwscaStorageController: RwscaStorageController,
        pinKeyFactory: PinKeyFactory,
        logController: LogController,
    ): RwscaInteractor = LoggingRwscaInteractor(
        logController = logController,
        delegate = RwscaInteractorImpl(
            mdvmInteractor,
            rwscaController,
            rwscaStorageController,
            pinKeyFactory,
        )
    )

    @Factory
    fun provideRwscaRegistrationsProvider(
        rwscaInteractor: RwscaInteractor,
    ): RwscaRegistrationsProvider = RwscaRegistrationsProviderImpl(rwscaInteractor)

    @Factory
    fun provideMdvmAuthContextProvider(
        mdvmInteractor: MdvmInteractor,
        mdvmKeyManager: MdvmKeyManager,
    ): MdvmAuthContextProvider = MdvmAuthContextProviderImpl(mdvmInteractor, mdvmKeyManager)

    // Single: the instance's lock is what runs concurrent confirmations one at a time.
    @Single
    fun provideWalletRevocationConfirmer(
        mdvmInteractor: MdvmInteractor,
        walletRevocationStore: WalletRevocationStore,
        logController: LogController,
    ): WalletRevocationConfirmer = WalletRevocationConfirmerImpl(
        mdvmInteractor = mdvmInteractor,
        walletRevocationStore = walletRevocationStore,
        logController = logController,
    )

    /** Single: it remembers when it last asked the MDVM, see [DeviceUpdateRecheckInteractor]. */
    @Single
    fun provideDeviceUpdateRecheckInteractor(
        deviceUpdateRequiredStore: DeviceUpdateRequiredStore,
        mdvmInteractor: MdvmInteractor,
        clock: Clock,
        logController: LogController,
    ): DeviceUpdateRecheckInteractor = DeviceUpdateRecheckInteractorImpl(
        deviceUpdateRequiredStore = deviceUpdateRequiredStore,
        mdvmInteractor = mdvmInteractor,
        clock = clock,
        logController = logController,
    )

    @Factory
    fun provideBiometricInteractor(
        biometryStorageController: BiometryStorageController,
        biometricAuthenticationController: BiometricAuthenticationController,
    ): BiometricInteractor {
        return BiometricInteractorImpl(
            biometryStorageController,
            biometricAuthenticationController,
        )
    }

    @Factory
    fun provideIdentificationOnlyAuthenticationInteractor(
        identificationOnlyAuthenticationController: IdentificationOnlyAuthenticationController,
    ): IdentificationOnlyAuthenticationInteractor {
        return IdentificationOnlyAuthenticationInteractorImpl(
            identificationOnlyAuthenticationController,
        )
    }

}

