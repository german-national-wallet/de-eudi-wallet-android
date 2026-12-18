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

package eu.europa.ec.networklogic.di

import android.content.Context
import androidx.annotation.RawRes
import android.net.ConnectivityManager
import org.sprind.wallet.businesslogic.config.FakeRateLimitController
import org.sprind.wallet.businesslogic.config.debugConfigAvailable
import org.sprind.wallet.analyticslogic.controller.Telemetry
import org.sprind.wallet.analyticslogic.interceptor.HttpTelemetryInterceptor
import eu.europa.ec.businesslogic.config.ConfigLogic
import eu.europa.ec.businesslogic.controller.log.LogController
import org.sprind.wallet.businesslogic.config.responseSigningPolicyOids
import org.sprind.wallet.businesslogic.config.responseSigningTrustAnchors
import org.sprind.wallet.networklogic.common.HeaderInterceptor
import org.sprind.wallet.networklogic.common.FakeRateLimitInterceptor
import org.sprind.wallet.networklogic.common.HttpFailureInterceptor
import org.sprind.wallet.networklogic.common.HttpMessageSigningApiFactory
import org.sprind.wallet.networklogic.common.ResponseSignatureInterceptor
import org.sprind.wallet.networklogic.common.ResponseSignatureVerifier
import org.sprind.wallet.networklogic.common.SignatureCertChainVerifier
import org.sprind.wallet.networklogic.common.forCrlDownloads
import org.sprind.wallet.networklogic.common.responseSigningCrls
import org.sprind.wallet.networklogic.common.retryConnectionFailures
import org.sprind.wallet.networklogic.connectivity.AndroidConnectivityChecker
import org.sprind.wallet.networklogic.connectivity.ConnectivityChecker
import org.sprind.wallet.networklogic.walletbackend.api.WalletApi
import org.sprind.wallet.networklogic.walletbackend.api.WalletApiClient
import org.sprind.wallet.networklogic.walletbackend.api.WalletApiClientImpl
import org.sprind.wallet.networklogic.utils.NetworkLogInterceptor
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.logging.LogLevel
import io.ktor.client.plugins.logging.Logger
import io.ktor.client.plugins.logging.Logging
import io.ktor.http.ContentType
import io.ktor.serialization.kotlinx.json.json
import kotlinx.serialization.json.Json
import okhttp3.CipherSuite
import okhttp3.ConnectionSpec
import okhttp3.OkHttpClient
import okhttp3.TlsVersion
import org.koin.core.annotation.ComponentScan
import org.koin.core.annotation.Factory
import org.koin.core.annotation.Module
import org.koin.core.annotation.Qualifier
import org.koin.core.annotation.Single
import org.sprind.wallet.networklogic.mdvm.api.MdvmApi
import org.sprind.wallet.networklogic.mdvm.api.MdvmApiClient
import org.sprind.wallet.networklogic.mdvm.api.MdvmApiClientImpl
import org.sprind.wallet.networklogic.pushnotifications.api.PushNotificationsApi
import org.sprind.wallet.networklogic.pushnotifications.api.PushNotificationsApiClient
import org.sprind.wallet.networklogic.pushnotifications.api.PushNotificationsApiClientImpl
import org.sprind.wallet.networklogic.rwsca.api.RwscaApi
import org.sprind.wallet.networklogic.rwsca.api.RwscaApiClient
import org.sprind.wallet.networklogic.rwsca.api.RwscaApiClientImpl
import org.sprind.wallet.networklogic.trace.TraceContextInterceptor
import org.sprind.wallet.networklogic.utils.toCertificatePinner
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import java.net.URI
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.util.concurrent.TimeUnit
import kotlin.time.Clock

@Module
@ComponentScan("eu.europa.ec.networklogic", "org.sprind.wallet.networklogic")
class LogicNetworkModule

@Single
internal fun provideConnectivityChecker(context: Context): ConnectivityChecker =
    AndroidConnectivityChecker(context.getSystemService(ConnectivityManager::class.java))

@Single
fun provideWalletApi(retrofit: Retrofit): WalletApi = retrofit.create(WalletApi::class.java)


@Factory
fun provideConverterFactory(): GsonConverterFactory = GsonConverterFactory.create()

@Single
internal fun provideWalletApiClient(
    walletApi: WalletApi,
    signingApiFactory: HttpMessageSigningApiFactory,
): WalletApiClient = WalletApiClientImpl(
    walletApiService = walletApi,
    signingApiFactory = signingApiFactory,
)

@Factory
internal fun provideHttpMessageSigningApiFactory(
    @WalletBackend walletBackendOkHttpClient: OkHttpClient,
    baseRetrofit: Retrofit,
    clock: Clock,
): HttpMessageSigningApiFactory = HttpMessageSigningApiFactory(
    baseClient = walletBackendOkHttpClient,
    baseRetrofit = baseRetrofit,
    clock = clock,
)

@Single
fun provideNetworkLogInterceptor(logController: LogController): NetworkLogInterceptor =
    NetworkLogInterceptor(logController = logController)

@Single
internal fun provideTraceContextInterceptor(telemetry: Telemetry): TraceContextInterceptor =
    TraceContextInterceptor(telemetry = telemetry)

@Single
internal fun provideHttpFailureInterceptor(clock: Clock): HttpFailureInterceptor =
    HttpFailureInterceptor(clock = clock)

@Single
internal fun provideResponseSignatureInterceptor(
    context: Context,
    configLogic: ConfigLogic,
    clock: Clock,
    baseClient: OkHttpClient,
): ResponseSignatureInterceptor = ResponseSignatureInterceptor(
    chainVerifier = SignatureCertChainVerifier(
        loadTrustAnchors = { responseSigningTrustAnchors.map(context::readCertificate) },
        policyOids = responseSigningPolicyOids,
        clock = clock,
        crlFor = responseSigningCrls(
            client = baseClient.forCrlDownloads(),
            allowedUrl = URI(configLogic.environmentConfig.responseSigningCrlUrl),
            clock = clock,
        ),
    ),
    signatureVerifier = ResponseSignatureVerifier(clock = clock),
)

private fun Context.readCertificate(@RawRes resId: Int): X509Certificate =
    resources.openRawResource(resId).use {
        CertificateFactory.getInstance("X.509").generateCertificate(it) as X509Certificate
    }

@Single
internal fun provideFakeRateLimitInterceptor(
    controller: FakeRateLimitController,
    configLogic: ConfigLogic,
): FakeRateLimitInterceptor = FakeRateLimitInterceptor(
    controller = controller,
    environmentConfig = { configLogic.environmentConfig },
)

private val secureSpec: ConnectionSpec
    get() = ConnectionSpec.Builder(ConnectionSpec.RESTRICTED_TLS)
        .tlsVersions(TlsVersion.TLS_1_3, TlsVersion.TLS_1_2)
        .cipherSuites(
            // TLS 1.3
            CipherSuite.TLS_AES_256_GCM_SHA384,
            CipherSuite.TLS_AES_128_GCM_SHA256,

            // TLS 1.2
            CipherSuite.TLS_ECDHE_ECDSA_WITH_AES_256_GCM_SHA384,
            CipherSuite.TLS_ECDHE_ECDSA_WITH_AES_128_GCM_SHA256,
            CipherSuite.TLS_ECDHE_RSA_WITH_AES_256_GCM_SHA384,
            CipherSuite.TLS_ECDHE_RSA_WITH_AES_128_GCM_SHA256
        )
        .build()

/**
 * A base OkHttpClient instance from which other instances can derive to
 * share the same connection pool, cache, and any global interceptors, as
 * appropriate.
 */
@Single
internal fun provideBaseOkHttpClient(
    configLogic: ConfigLogic,
    httpTelemetryInterceptor: HttpTelemetryInterceptor,
    networkLogInterceptor: NetworkLogInterceptor,
    traceContextInterceptor: TraceContextInterceptor,
    httpFailureInterceptor: HttpFailureInterceptor,
    fakeRateLimitInterceptor: FakeRateLimitInterceptor,
): OkHttpClient = OkHttpClient.Builder()
    .connectionSpecs(listOf(secureSpec))
    .readTimeout(configLogic.environmentConfig.readTimeoutSeconds, TimeUnit.SECONDS)
    .connectTimeout(configLogic.environmentConfig.connectTimeoutSeconds, TimeUnit.SECONDS)
    .writeTimeout(configLogic.environmentConfig.writeTimeoutSeconds, TimeUnit.SECONDS)
    // Added first so it stays outermost and observes failures thrown by the interceptors below,
    // including connection failures that never reach a network interceptor.
    .addInterceptor(traceContextInterceptor)
    // Inside the trace interceptor so its exceptions carry the trace id, and outside the log
    // interceptor so the 408/429 response itself is still logged.
    .addInterceptor(httpFailureInterceptor)
    .addInterceptor(networkLogInterceptor)
    // Debug menu only (WD-5474): innermost, so a fake 429 is logged and handled like a real one.
    .apply { if (debugConfigAvailable) addInterceptor(fakeRateLimitInterceptor) }
    .addNetworkInterceptor(httpTelemetryInterceptor)
    .certificatePinner(configLogic.environmentConfig.certificatePinnerSpecs.toCertificatePinner())
    .build()

@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class OpenId4VciVp

@Single
@OpenId4VciVp
internal fun provideOpenid4VciVpOkHttpClient(
    baseOkHttpClient: OkHttpClient,
): OkHttpClient = baseOkHttpClient

@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class DoNotFollowRedirects

@Single
@DoNotFollowRedirects
internal fun provideDoNotFollowRedirectsOkHttpClient(baseClient: OkHttpClient): OkHttpClient =
    baseClient.newBuilder()
        .followRedirects(false)
        .build()

@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class WalletBackend

/**
 * An [OkHttpClient] suitable for talking to Wallet Backend (adds required X-Auth-Token header, and
 * verifies the signed responses of the endpoints marked with `SignedResponse`).
 */
@Single
@WalletBackend
internal fun provideWalletBackendOkHttpClient(
    baseClient: OkHttpClient,
    configLogic: ConfigLogic,
    responseSignatureInterceptor: ResponseSignatureInterceptor,
): OkHttpClient = baseClient
    .newBuilder() // share cache, connection pool, global interceptors etc. with baseClient
    .addInterceptor(HeaderInterceptor("X-Auth-Token", configLogic.environmentConfig.WALLET_AUTH_TOKEN))
    // After the base client's interceptors, so it sees responses before HttpFailureInterceptor
    // turns a 408/429 into an exception; the request-signing interceptors added by
    // HttpMessageSigningApiFactory run inside it.
    .addInterceptor(responseSignatureInterceptor)
    .build()

/**
 * Retrofit instance suitable for talking to Wallet Backend.
 */
@Single
internal fun provideRetrofit(
    converterFactory: GsonConverterFactory,
    @WalletBackend walletBackendOkHttpClient: OkHttpClient,
    configLogic: ConfigLogic,
): Retrofit = Retrofit
    .Builder()
    .baseUrl(configLogic.environmentConfig.serverHostURL)
    .client(walletBackendOkHttpClient)
    .addConverterFactory(converterFactory)
    .build()

@Factory
internal fun provideMdvmApi(retrofit: Retrofit): MdvmApi =
    retrofit.create(MdvmApi::class.java)

@Factory
internal fun provideMdvmApiClient(
    mdvmApi: MdvmApi,
    @WalletBackend walletBackendOkHttpClient: OkHttpClient,
    baseRetrofit: Retrofit,
    clock: Clock,
): MdvmApiClient = MdvmApiClientImpl(
    api = mdvmApi,
    baseClient = walletBackendOkHttpClient,
    baseRetrofit = baseRetrofit,
    clock = clock,
)

@Factory
internal fun provideRwscaApi(retrofit: Retrofit): RwscaApi =
    retrofit.create(RwscaApi::class.java)

@Factory
internal fun provideRwscaApiClient(
    rwscaApi: RwscaApi,
    signingApiFactory: HttpMessageSigningApiFactory,
): RwscaApiClient = RwscaApiClientImpl(
    api = rwscaApi,
    signingApiFactory = signingApiFactory,
)

@Factory
internal fun providePushNotificationsApi(retrofit: Retrofit): PushNotificationsApi =
    retrofit.create(PushNotificationsApi::class.java)

@Factory
internal fun providePushNotificationsApiClient(
    pushNotificationsApi: PushNotificationsApi,
    signingApiFactory: HttpMessageSigningApiFactory,
): PushNotificationsApiClient = PushNotificationsApiClientImpl(
    pushNotificationsApi = pushNotificationsApi,
    signingApiFactory = signingApiFactory,
)

@OpenId4VciVp
@Single
fun provideOpenId4VciVpKtorHttpClient(
    @OpenId4VciVp okHttpClient: OkHttpClient,
    logController: LogController,
    configLogic: ConfigLogic,
): HttpClient {
    return HttpClient(engineFactory = OkHttp) {
        engine {
            preconfigured = okHttpClient
        }
        // WD-5012: a request that cannot connect is sent twice more. This covers every request on
        // this client: presentation, issuance and wallet attestation. Each attempt gets its own
        // trace id, so an error shows the last one.
        retryConnectionFailures()
        val ktorLogger = object : Logger {
            override fun log(message: String) {
                logController.d(tag = "OpenId4VciVp") { message }
            }
        }
        // Always install the Logging plugin, even if LogLevel is none,
        // to prevent the default Logging plugin of the core to be applied.
        install(Logging) {
            logger = ktorLogger
            level = if (configLogic.isLogcatEnabled || configLogic.isLogWriterEnabled) {
                LogLevel.ALL
            } else {
                LogLevel.NONE
            }
        }
        install(ContentNegotiation) {
            json(
                json = Json {
                    ignoreUnknownKeys = true
                    prettyPrint = true
                    isLenient = true
                },
                contentType = ContentType.Application.Json
            )
        }
    }
}
