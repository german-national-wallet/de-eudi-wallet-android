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

package eu.europa.ec.corelogic.config

import android.content.Context
import com.nimbusds.jose.JWEAlgorithm
import com.nimbusds.jose.jwk.Curve
import eu.europa.ec.businesslogic.BuildConfig
import eu.europa.ec.businesslogic.config.ConfigLogic
import eu.europa.ec.eudi.iso18013.transfer.readerauth.CrlCache
import eu.europa.ec.eudi.iso18013.transfer.readerauth.RevocationPolicy
import eu.europa.ec.eudi.openid4vci.CredentialResponseEncryptionPolicy
import eu.europa.ec.eudi.openid4vci.EcConfig
import eu.europa.ec.eudi.openid4vci.EncryptionSupportConfig
import eu.europa.ec.eudi.wallet.EudiWalletConfig
import eu.europa.ec.eudi.wallet.document.KeyProtectionPolicy
import eu.europa.ec.eudi.wallet.issue.openid4vci.AuthorizationHandler
import eu.europa.ec.eudi.wallet.issue.openid4vci.OpenId4VciManager
import eu.europa.ec.eudi.wallet.issue.openid4vci.dpop.DPopConfig
import eu.europa.ec.eudi.wallet.logging.Logger
import eu.europa.ec.eudi.wallet.registration.relyingparty.WrpRegistrationPolicy
import eu.europa.ec.eudi.wallet.transfer.openId4vp.ClientIdScheme
import eu.europa.ec.eudi.wallet.transfer.openId4vp.EncryptionAlgorithm
import eu.europa.ec.eudi.wallet.transfer.openId4vp.EncryptionMethod
import eu.europa.ec.eudi.wallet.transfer.openId4vp.Format
import eu.europa.ec.eudi.wallet.transfer.openId4vp.OpenId4VpConfig.ErrorDispatchPolicy
import eu.europa.ec.eudi.wallet.trust.inCacheDirectory
import io.ktor.client.HttpClient
import kotlinx.io.bytestring.ByteString
import org.multipaz.securearea.AndroidKeystoreCreateKeySettings
import org.multipaz.securearea.AndroidKeystoreSecureArea
import org.multipaz.securearea.SecureArea
import org.multipaz.storage.Storage
import org.sprind.wallet.corelogic.config.PidProviderChainTrust
import org.sprind.wallet.corelogic.config.accessCaTrustAnchors
import org.sprind.wallet.corelogic.config.enforcePidProviderTrust
import org.sprind.wallet.corelogic.config.pidProviderTrustAnchors
import org.sprind.wallet.corelogic.config.readCertificate
import org.sprind.wallet.corelogic.config.registrationCaTrustAnchors
import org.sprind.wallet.corelogic.config.requireSignedIssuerMetadata
import org.sprind.wallet.corelogic.model.AUTHORIZATION_EXPIRES_IN_CLAIM
import org.sprind.wallet.corelogic.securearea.RwscaCreateKeySettings
import java.security.SecureRandom
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.seconds
import com.nimbusds.jose.EncryptionMethod as JweEncryptionMethod

internal class WalletCoreConfigImpl(
    private val context: Context,
    // EUDI-added hardware key to sign the pop with the same key we used when issued  for the first time
    // private val hardwareKeyStorageController: HardwareKeyStorageController,
    private val configLogic: ConfigLogic,
    private val ausweisSdkAuthorizationHandler: AuthorizationHandler,
    private val rwscSecureArea: SecureArea,
    private val androidKeystoreSecureArea: SecureArea,
    private val storage: Storage,
    private val ktorHttpClient: HttpClient,
    private val logger: Logger,
) : WalletCoreConfig {

    private var _config: EudiWalletConfig? = null

    private val sharedCrlCache by lazy { CrlCache.inCacheDirectory(context, CRL_REFRESH_INTERVAL) { ktorHttpClient } }

    private val signedIssuerMetadataPolicy by lazy { requireSignedIssuerMetadata(context, sharedCrlCache) }

    private val pidProviderChainTrust by lazy {
        PidProviderChainTrust(
            loadAnchors = { pidProviderTrustAnchors.map { context.readCertificate(it) } },
            logger = logger,
        )
    }

    private val flavorErrorDispatchPolicy: ErrorDispatchPolicy
        get() = when (configLogic.appFlavor) {
            BuildConfig.FLAVOR_NAME_DEV,
            BuildConfig.FLAVOR_NAME_SANDBOX -> ErrorDispatchPolicy.AllClients

            else -> ErrorDispatchPolicy.OnlyAuthenticatedClients
        }

    internal val defaultVciConfig: OpenId4VciManager.Config
        get() = OpenId4VciManager.Config {
            withClientAuthenticationType(OpenId4VciManager.ClientAuthenticationType.None(BuildConfig.VCI_ISSUER_CLIENT_ID))
            withAuthFlowRedirectionURI(BuildConfig.ISSUE_AUTHORIZATION_DEEPLINK)
            withParUsage(OpenId4VciManager.Config.ParUsage.REQUIRED)
            withResponseEncryptionConfig(RESPONSE_ENCRYPTION_CONFIG)
            withDPopConfig(keyAttestedDPopConfig())
            withIssuanceMetadataStorage(storage)
            withIssuerMetadataPolicy(signedIssuerMetadataPolicy)
            withTokenResponseClaimsToKeep(AUTHORIZATION_EXPIRES_IN_CLAIM)
            // EUDI added
            withAuthorizationHandler(ausweisSdkAuthorizationHandler)
        }

    override val config: EudiWalletConfig
        get() {
            if (_config == null) {
                _config = EudiWalletConfig {
                    configureDocumentKeyCreation(
                        userAuthentication = KeyProtectionPolicy.Disabled,
                        strongBox = KeyProtectionPolicy.IfSupported,
                        userAuthenticationTimeout = DOCUMENT_USER_AUTHENTICATION_TIMEOUT,
                    )
                    configureOpenId4Vp {
                        withEncryptionAlgorithms(listOf(EncryptionAlgorithm.ECDH_ES))
                        withEncryptionMethods(
                            listOf(
                                EncryptionMethod.A128CBC_HS256,
                                EncryptionMethod.A256GCM
                            )
                        )
                        withErrorDispatchPolicy(flavorErrorDispatchPolicy)

                        withClientIdSchemes(
                            listOf(
                                ClientIdScheme.X509SanDns,
                                ClientIdScheme.X509Hash)
                        )
                        withSchemes(
                            listOf(
                                BuildConfig.OPENID4VP_SCHEME,
                                BuildConfig.EUDI_OPENID4VP_SCHEME,
                                BuildConfig.MDOC_OPENID4VP_SCHEME,
                                BuildConfig.HAIP_OPENID4VP_SCHEME
                            )
                        )
                        withFormats(
                            Format.MsoMdoc.ES256, Format.SdJwtVc.ES256
                        )
                    }

                    configureOpenId4Vci(defaultVciConfig)

                    configureReaderAuthentication {
                        trustedCertificates(context, *accessCaTrustAnchors)
                        revocationPolicy(RevocationPolicy.HardFail)
                    }
                    configureWrpRegistrationTrust(
                        registrationCaTrustAnchors.map { context.readCertificate(it) },
                        revocationPolicy = RevocationPolicy.HardFail,
                    )
                    configureIssuerRegistrationTrust(
                        registrationCaTrustAnchors.map { context.readCertificate(it) },
                        revocationPolicy = RevocationPolicy.HardFail,
                    )
                    configureIssuerTrust { enforcePidProviderTrust(pidProviderChainTrust) }
                    configureCrlCache(sharedCrlCache)
                    configureWrpRegistrationPolicy(WrpRegistrationPolicy.Enabled)
                }
            }
            return _config!!
        }

    override val vciConfig: Map<String, OpenId4VciManager.Config>
        get() = mapOf(
            configLogic.environmentConfig.pidIssuerURL to OpenId4VciManager.Config.Builder()
                .withClientAuthenticationType(OpenId4VciManager.ClientAuthenticationType.None(BuildConfig.VCI_ISSUER_CLIENT_ID))
                .withAuthFlowRedirectionURI(DEFAULT_AUTH_FLOW_REDIRECTION_URI)
                .withParUsage(OpenId4VciManager.Config.ParUsage.REQUIRED)
                .withResponseEncryptionConfig(RESPONSE_ENCRYPTION_CONFIG)
                .withDPopConfig(keyAttestedDPopConfig())
                .withIssuanceMetadataStorage(storage)
                .withIssuerMetadataPolicy(signedIssuerMetadataPolicy)
                .withTokenResponseClaimsToKeep(AUTHORIZATION_EXPIRES_IN_CLAIM)
                .withAuthorizationHandler(authorizationHandler = ausweisSdkAuthorizationHandler)
                .build(),
            EUDIW_ISSUER_URL to OpenId4VciManager.Config.Builder()
                // ClientAuthenticationType.AttestationBased now requires an explicit client id;
                // until v0.29.0 openid4vci derived it from the wallet attestation's `sub`. Per
                // OAuth attestation-based client authentication the request `client_id` must equal
                // that `sub`, so the value passed here is not what authenticates the authorization
                // request: the core fork derives that from the attestation itself, on both the
                // normal and the out-of-band attested path ("derive `client_id` from the
                // attestation subject" in wiki/forks.md - the rebased stack rewrites hashes, so
                // the wiki is the stable reference). What is left of this value is offer
                // resolution: OfferResolver needs some client id to resolve issuer metadata and
                // credential offers before an attestation is fetched.
                .withClientAuthenticationType(
                    OpenId4VciManager.ClientAuthenticationType.AttestationBased(
                        BuildConfig.VCI_ISSUER_CLIENT_ID
                    )
                )
                .withAuthFlowRedirectionURI(BuildConfig.ISSUE_AUTHORIZATION_DEEPLINK)
                .withParUsage(OpenId4VciManager.Config.ParUsage.IF_SUPPORTED)
                .withResponseEncryptionConfig(RESPONSE_ENCRYPTION_CONFIG)
                .withDPopConfig(defaultDPopConfig)
                .withIssuanceMetadataStorage(storage)
                .withIssuerMetadataPolicy(signedIssuerMetadataPolicy)
                .withTokenResponseClaimsToKeep(AUTHORIZATION_EXPIRES_IN_CLAIM)
                .build(),
        )

    override val storageToBeUsed: Storage get() = storage

    override val defaultDPopConfig: DPopConfig.Custom = DPopConfig.Custom(
        secureArea = androidKeystoreSecureArea,
        createKeySettingsBuilder = { algorithms ->
            val algorithm = algorithms.firstOrNull { it.isSigning }
                ?: throw IllegalStateException("No suitable signing algorithm found for DPoP")
            val challenge = ByteArray(16).also { SecureRandom().nextBytes(it) }
            AndroidKeystoreCreateKeySettings.Builder(ByteString(challenge))
                .setAlgorithm(algorithm)
                .setUseStrongBox(AndroidKeystoreSecureArea.Capabilities().strongBoxSupported)
                .build()
        },
    )

    private fun keyAttestedDPopConfig() = DPopConfig.KeyAttested(
        secureArea = rwscSecureArea,
        attestedCreateKeySettingsBuilder = { algorithms, dpopNonce ->
            val algorithm = algorithms.firstOrNull { it.isSigning }
                ?: throw IllegalStateException("No suitable signing algorithm found for DPoP")
            // PID issuance uses the token endpoint DPoP nonce to bind the RWSCA WTE to the refresh-token key.
            RwscaCreateKeySettings(
                ppCNonce = dpopNonce.value,
                algorithm = algorithm,
            )
        },
        provisionalConfig = defaultDPopConfig,
    )

    companion object {
        const val DEFAULT_AUTH_FLOW_REDIRECTION_URI = "https://uri.example.com"

        const val EUDIW_ISSUER_URL = "https://issuer.eudiw.dev"

        val DOCUMENT_USER_AUTHENTICATION_TIMEOUT = 5.seconds

        private val CRL_REFRESH_INTERVAL = 1.hours

        // HAIP: ECDH-ES on P-256 for alg, A256GCM (preferred) or A128GCM for enc.
        val RESPONSE_ENCRYPTION_ALGORITHMS: List<JWEAlgorithm> = listOf(JWEAlgorithm.ECDH_ES)
        val RESPONSE_ENCRYPTION_METHODS: List<JweEncryptionMethod> =
            listOf(JweEncryptionMethod.A256GCM, JweEncryptionMethod.A128GCM)

        val RESPONSE_ENCRYPTION_CONFIG = EncryptionSupportConfig(
            credentialResponseEncryptionPolicy = CredentialResponseEncryptionPolicy.SUPPORTED,
            ecConfig = EcConfig(
                ecKeyCurve = Curve.P_256,
                supportedJWEAlgorithms = RESPONSE_ENCRYPTION_ALGORITHMS,
            ),
            rsaConfig = null,
            supportedEncryptionMethods = RESPONSE_ENCRYPTION_METHODS,
        )

    }
}
