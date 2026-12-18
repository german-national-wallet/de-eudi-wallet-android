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

package org.sprind.wallet.authenticationlogic.controller.rwsca

import com.google.gson.JsonObject
import com.nimbusds.jose.EncryptionMethod
import com.nimbusds.jose.JOSEException
import com.nimbusds.jose.JOSEObjectType
import com.nimbusds.jose.JWEAlgorithm
import com.nimbusds.jose.JWEHeader
import com.nimbusds.jose.JWEObject
import com.nimbusds.jose.Payload
import com.nimbusds.jose.crypto.ECDHEncrypter
import com.nimbusds.jose.jwk.ECKey
import eu.europa.ec.businesslogic.controller.log.LogController
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okio.ByteString.Companion.toByteString
import org.sprind.wallet.analyticslogic.controller.Telemetry
import org.sprind.wallet.authenticationlogic.controller.mdvm.MdvmKeyManager
import org.sprind.wallet.authenticationlogic.jwt.decryptJwe
import org.sprind.wallet.authenticationlogic.jwt.generateEphemeralEncryptionKey
import org.sprind.wallet.authenticationlogic.model.RwscaError
import org.sprind.wallet.authenticationlogic.model.MdvmError
import org.sprind.wallet.authenticationlogic.model.RwscaPinSession
import org.sprind.wallet.authenticationlogic.model.RwscaRegistration
import org.sprind.wallet.networklogic.common.RequestSigningException
import org.sprind.wallet.networklogic.common.model.ApiResult
import org.sprind.wallet.networklogic.common.model.map
import org.sprind.wallet.networklogic.common.model.mapError
import org.sprind.wallet.authenticationlogic.model.MdvmRegistration
import org.sprind.wallet.authenticationlogic.model.RwscaCreatedKeys
import org.sprind.wallet.authenticationlogic.model.RwscaError.FromMdvm
import org.sprind.wallet.authenticationlogic.model.RwscaResult
import org.sprind.wallet.authenticationlogic.model.RwscaSignature
import org.sprind.wallet.authenticationlogic.model.toRwscaError
import org.sprind.wallet.authenticationlogic.model.RwscaWrappedKey
import org.sprind.wallet.networklogic.mdvm.model.error.MdvmErrorType
import org.sprind.wallet.networklogic.rwsca.model.error.RwscaErrorType
import org.sprind.wallet.networklogic.rwsca.api.RwscaApiClient
import org.sprind.wallet.networklogic.rwsca.api.SigningRwscaApiClient
import org.sprind.wallet.networklogic.rwsca.model.request.RwscaCreateKeysRequest
import org.sprind.wallet.networklogic.rwsca.model.request.RwscaInitializePinAndStartPinSessionRequest
import org.sprind.wallet.networklogic.rwsca.model.request.RwscaSignDataRequest
import org.sprind.wallet.networklogic.rwsca.model.request.RwscaStartPinSessionRequest
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.KeyPair
import java.security.ProviderException
import java.text.ParseException

private const val PIN_SIGNATURE_JWE_TYPE = "rwsca-pin-signature+jwe"
private const val PIN_PUBK_JWE_TYPE = "rwsca-pin-pubk+jwe"
private const val PIN_SESSION_TOKEN_RESPONSE_JWE_TYPE = "rwsca-pin-session-token-response+jwe"
private const val PIN_SESSION_TOKEN_REQUEST_JWE_TYPE = "rwsca-pin-session-token-request+jwe"

interface RwscaController {
    enum class StartPinSessionMode {
        /**
         * The first time we are starting a pin session for this PIN for this rWSCA registration.
         * This could be on first use, or if the rWSCA registration was deleted and recreated,
         * or if the PIN was changed (the latter two options do not yet exist as of March 2026.
         */
        InitialPinSession,

        /**
         * A subsequent time we are starting a pin session for this PIN for this rWSCA
         * registration.
         */
        SubsequentPinSession,
    }

    suspend fun createKeys(
        mdvmRegistration: MdvmRegistration,
        rwscaRegistration: RwscaRegistration,
        numberOfKeys: Int,
        ppCNonce: String,
    ): RwscaResult<RwscaCreatedKeys>

    /**
     * Does not throw for a request that fails in transit or a KeyStore failure; those are returned
     * as an [ApiResult.Failure], like a server error.
     */
    suspend fun deleteAccount(
        mdvmRegistration: MdvmRegistration,
        rwscaRegistration: RwscaRegistration,
    ): RwscaResult<Unit>

    /**
     * Does not throw for a request that fails in transit or a KeyStore failure; those are returned
     * as an [ApiResult.Failure], like a server error.
     */
    suspend fun register(mdvmRegistration: MdvmRegistration): RwscaResult<RwscaRegistration>

    suspend fun signData(
        mdvmRegistration: MdvmRegistration,
        rwscaRegistration: RwscaRegistration,
        pinSession: RwscaPinSession,
        wrappedPrivateKey: String,
        keyBindingDataHash: String,
    ): RwscaResult<RwscaSignature>

    /**
     * Does not throw for a request that fails in transit or a KeyStore failure; those are returned
     * as an [ApiResult.Failure], like a server error.
     */
    suspend fun startPinSession(
        mdvmRegistration: MdvmRegistration,
        rwscaRegistration: RwscaRegistration,
        withPinKeys: WithPinKeys,
        mode: StartPinSessionMode,
    ): RwscaResult<RwscaPinSession>

    /**
     * The ability to run a sensitive block of code that requires the
     * wi_rwsca_pin_* key pair. Through this interface, the knowledge
     * how to construct and manage the lifetime of those keys can be
     * decoupled (live outside [RwscaController]) from the logic inside
     * [RwscaController] that uses the keys.
     */
    interface WithPinKeys {
        /**
         * Runs the given block, passing it wiRwscaPinKeys that are generated
         * on-the-fly and whose lifetime ends when the block exits.
         */
        suspend fun <T> execute(
            block: suspend (wiRwscaPinKeys: KeyPair) -> T
        ): T
    }
}

internal class RwscaControllerImpl(
    private val rwscaApiClient: RwscaApiClient,
    private val mdvmKeyManager: MdvmKeyManager,
    private val telemetry: Telemetry,
    private val logController: LogController,
    private val cryptoDispatcher: CoroutineDispatcher = Dispatchers.Default,
): RwscaController {
    private val logTag = "RwscaController"

    // rwsca_wi_enc_pubk, fetched once per app run. It encrypts the PIN proof and the PIN public key on
    // session start and the PIN session token on signData; cleared when the RWSCA rejects it.
    @Volatile
    private var cachedEncryptionKey: ECKey? = null

    private data class ChallengeContext(
        val rwscaAuthChallenge: String,
        val wiMdvmAuthKeys: KeyPair,
    )

    private suspend fun prepareChallenge(mdvmRegistration: MdvmRegistration): RwscaResult<ChallengeContext> {
        val challengeResponse = rwscaApiClient.challenge()
        val rwscaAuthChallenge = when (challengeResponse) {
            is ApiResult.Failure -> return ApiResult.Failure(challengeResponse.error.toRwscaError())
            is ApiResult.Success -> challengeResponse.response.rwsca_auth_challenge
        }
        val existingWiMdvmAuthKeysAlias = mdvmRegistration.wi_mdvm_auth_keys_alias

        val wiMdvmAuthKeys = mdvmKeyManager.getExistingAuthKeys(wiMdvmAuthKeysAlias = existingWiMdvmAuthKeysAlias)
            ?:
            return ApiResult.Failure(
                FromMdvm(MdvmError(MdvmErrorType.MDVM_KEY_NOT_FOUND, serverResponse = null))
            )
        return ApiResult.Success(
            ChallengeContext(
                rwscaAuthChallenge = rwscaAuthChallenge,
                wiMdvmAuthKeys = wiMdvmAuthKeys,
            )
        )
    }

    private data class SigningApiContext(
        val signingApi: SigningRwscaApiClient,
        val rwscaAuthChallenge: String,
        val wiMdvmAuthKeys: KeyPair,
    )

    private suspend fun prepareSigningApi(mdvmRegistration: MdvmRegistration): RwscaResult<SigningApiContext> {
        val ctx = when(val result = prepareChallenge(mdvmRegistration)) {
            is ApiResult.Failure -> return ApiResult.Failure(result.error)
            is ApiResult.Success -> result.response
        }
        val signingApi = rwscaApiClient.signingApi(
            mdvmAuthPrvk = ctx.wiMdvmAuthKeys.private,
        )
        return ApiResult.Success(
            SigningApiContext(
                signingApi = signingApi,
                rwscaAuthChallenge = ctx.rwscaAuthChallenge,
                wiMdvmAuthKeys = ctx.wiMdvmAuthKeys,
            )
        )
    }

    override suspend fun createKeys(
        mdvmRegistration: MdvmRegistration,
        rwscaRegistration: RwscaRegistration,
        numberOfKeys: Int,
        ppCNonce: String,
    ): RwscaResult<RwscaCreatedKeys> {
        val ctx = when (val result = prepareSigningApi(mdvmRegistration)) {
            is ApiResult.Failure -> return ApiResult.Failure(result.error)
            is ApiResult.Success -> result.response
        }
        val request = RwscaCreateKeysRequest(
            number_of_keys = numberOfKeys,
            pp_c_nonce = ppCNonce,
        )
        return ctx.signingApi.createKeys(
            request = request,
            authChallenge = ctx.rwscaAuthChallenge,
            mdvmToken = mdvmRegistration.mdvm_token,
            rwscaAccountId = rwscaRegistration.rwsca_account_id,
        ).map {
            RwscaCreatedKeys(
                wrappedKeys = it.rwsca_wi_keys.map { key ->
                    RwscaWrappedKey(
                        encodedPublicKey = key.rwscd_wi_pubk,
                        wrappedPrivateKey = key.rwsca_wi_wrapped_prvk,
                    )
                },
                walletTrustEvidence = it.rwsca_wte,
            )
        }.mapError { it.toRwscaError() }
    }

    override suspend fun deleteAccount(
        mdvmRegistration: MdvmRegistration,
        rwscaRegistration: RwscaRegistration
    ): RwscaResult<Unit> = catchingLocalErrors {
        val ctx = when (val result = prepareSigningApi(mdvmRegistration)) {
            is ApiResult.Failure -> return@catchingLocalErrors ApiResult.Failure(result.error)
            is ApiResult.Success -> result.response
        }
        ctx.signingApi.deleteAccount(
            authChallenge = ctx.rwscaAuthChallenge,
            mdvmToken = mdvmRegistration.mdvm_token,
            rwscaAccountId = rwscaRegistration.rwsca_account_id,
        ).mapError { it.toRwscaError() }
    }

    /** Registering while the wallet PIN is set shows an error instead of crashing (WD-5474). */
    override suspend fun register(mdvmRegistration: MdvmRegistration): RwscaResult<RwscaRegistration> = catchingLocalErrors {
        val ctx = when (val result = prepareSigningApi(mdvmRegistration)) {
            is ApiResult.Failure -> return@catchingLocalErrors ApiResult.Failure(result.error)
            is ApiResult.Success -> result.response
        }
        ctx.signingApi.register(
            ctx.rwscaAuthChallenge,
            mdvmRegistration.mdvm_token
        ).map {
            RwscaRegistration(
                rwsca_account_id = it.rwsca_account_id,
            )
        }.mapError { it.toRwscaError() }
    }

    /**
     * On an unknown `kid`, e.g. after the RWSCA rotated `rwsca_wi_enc_pubk`, fetches the metadata
     * again and retries once. Each attempt has its own challenge and JWE.
     *
     * A failure in transit is thrown as an [IOException], not returned: the presentation error
     * mapper finds it in the cause chain and offers a retry.
     */
    override suspend fun signData(
        mdvmRegistration: MdvmRegistration,
        rwscaRegistration: RwscaRegistration,
        pinSession: RwscaPinSession,
        wrappedPrivateKey: String,
        keyBindingDataHash: String,
    ): RwscaResult<RwscaSignature> {
        val result = signDataOnce(mdvmRegistration, rwscaRegistration, pinSession, wrappedPrivateKey, keyBindingDataHash)
        return if (result !is ApiResult.Failure || result.error.code != RwscaErrorType.UNKNOWN_ENCRYPTION_KID.code) {
            result
        } else {
            cachedEncryptionKey = null
            signDataOnce(mdvmRegistration, rwscaRegistration, pinSession, wrappedPrivateKey, keyBindingDataHash)
        }
    }

    private suspend fun signDataOnce(
        mdvmRegistration: MdvmRegistration,
        rwscaRegistration: RwscaRegistration,
        pinSession: RwscaPinSession,
        wrappedPrivateKey: String,
        keyBindingDataHash: String,
    ): RwscaResult<RwscaSignature> {
        // Normally the key cached by the Start PIN Session operation.
        val encryptionKey = when (val result = encryptionKey()) {
            is ApiResult.Failure -> return ApiResult.Failure(result.error)
            is ApiResult.Success -> result.response
        }
        val ctx = when (val result = prepareSigningApi(mdvmRegistration)) {
            is ApiResult.Failure -> return ApiResult.Failure(result.error)
            is ApiResult.Success -> result.response
        }
        val request = RwscaSignDataRequest(
            rwsca_wi_wrapped_prvk = wrappedPrivateKey,
            wi_key_binding_data_hash = keyBindingDataHash,
            // A fresh ephemeral key per JWE, inside ECDHEncrypter.
            rwsca_pin_session_token = withContext(cryptoDispatcher) {
                encrypt(
                    pinSession.rwsca_pin_session_token_jwt.encodeToByteArray(),
                    PIN_SESSION_TOKEN_REQUEST_JWE_TYPE,
                    encryptionKey,
                )
            },
        )
        return ctx.signingApi.signData(
            request = request,
            authChallenge = ctx.rwscaAuthChallenge,
            mdvmToken = mdvmRegistration.mdvm_token,
            rwscaAccountId = rwscaRegistration.rwsca_account_id,
        ).map { RwscaSignature(it.rwscd_key_binding_signature) }
         .mapError { it.toRwscaError() }
    }

    /**
     * Server errors arrive as [ApiResult.Failure], but a request that fails in transit (no
     * connectivity, unreachable host, timeout) is thrown as an [IOException]. Turn it into a
     * client-side `RwscaError`, `NO_INTERNET` for a plain transport failure, so that the caller
     * can tell the user they are offline instead of crashing (WD-4685).
     *
     * On an unknown `kid`, fetches the metadata again and retries once, as [signData] does. The
     * RWSCA rejects the `kid` before it checks or initializes the PIN, so no PIN try is used up.
     * Both attempts use the same PIN keys: deriving them reads the PIN, which can be read only once.
     */
    override suspend fun startPinSession(
        mdvmRegistration: MdvmRegistration,
        rwscaRegistration: RwscaRegistration,
        withPinKeys: RwscaController.WithPinKeys,
        mode: RwscaController.StartPinSessionMode,
    ): RwscaResult<RwscaPinSession> = catchingLocalErrors {
        // The lifetime of wiRwscaPinKeys only lasts for the duration of the below block.
        // Do not hold a reference outside of the below block.
        withPinKeys.execute { wiRwscaPinKeys ->
            val result = requestPinSession(mdvmRegistration, rwscaRegistration, wiRwscaPinKeys, mode)
            if (result !is ApiResult.Failure || result.error.code != RwscaErrorType.UNKNOWN_ENCRYPTION_KID.code) {
                result
            } else {
                cachedEncryptionKey = null
                requestPinSession(mdvmRegistration, rwscaRegistration, wiRwscaPinKeys, mode)
            }
        }
    }

    private suspend fun requestPinSession(
        mdvmRegistration: MdvmRegistration,
        rwscaRegistration: RwscaRegistration,
        wiRwscaPinKeys: KeyPair,
        mode: RwscaController.StartPinSessionMode,
    ): RwscaResult<RwscaPinSession> {
        val pinEncryptionKey = when (val result = encryptionKey()) {
            is ApiResult.Failure -> return ApiResult.Failure(result.error)
            is ApiResult.Success -> result.response
        }
        val ctx = when(val result = prepareChallenge(mdvmRegistration)) {
            is ApiResult.Failure -> return ApiResult.Failure(result.error)
            is ApiResult.Success -> result.response
        }
        val initializeFirst = (mode == RwscaController.StartPinSessionMode.InitialPinSession)
        val api = rwscaApiClient.doubleSigningApi(
            mdvmAuthPrvk = ctx.wiMdvmAuthKeys.private,
            rwscaPinPrvk = wiRwscaPinKeys.private,
            encryptPinSignature = { encrypt(it, PIN_SIGNATURE_JWE_TYPE, pinEncryptionKey).encodeToByteArray() },
        )
        // wi_rwsca_enc_prvk: one request only, never stored; dropped when this function returns.
        val encryptionKey = withContext(cryptoDispatcher) { generateEphemeralEncryptionKey() }
        val encryptionPublicKey = encryptionKey.toECPublicKey().encoded.toByteString().base64()
        val result = if (initializeFirst) {
            val request = RwscaInitializePinAndStartPinSessionRequest(
                wi_rwsca_pin_pubk = withContext(cryptoDispatcher) {
                    encrypt(wiRwscaPinKeys.public.encoded, PIN_PUBK_JWE_TYPE, pinEncryptionKey)
                },
                wi_rwsca_enc_pubk = encryptionPublicKey,
            )
            api.initializePinAndStartPinSession(
                request,
                authChallenge = ctx.rwscaAuthChallenge,
                mdvmToken = mdvmRegistration.mdvm_token,
                rwscaAccountId = rwscaRegistration.rwsca_account_id,
            ).map { it.rwsca_pin_session_token }
                .mapError { it.toRwscaError() }
                .decryptPinSession(encryptionKey)
        } else {
            api.startPinSession(
                RwscaStartPinSessionRequest(wi_rwsca_enc_pubk = encryptionPublicKey),
                authChallenge = ctx.rwscaAuthChallenge,
                mdvmToken = mdvmRegistration.mdvm_token,
                rwscaAccountId = rwscaRegistration.rwsca_account_id,
            ).map { it.rwsca_pin_session_token }
                .mapError { it.toRwscaError() }
                .decryptPinSession(encryptionKey)
        }
        if (result is ApiResult.Failure && result.error.code in setOf(RwscaErrorType.SIGNATURE_VERIFICATION_FAILURE.code, RwscaErrorType.MALFORMED_PIN_PUB_KEY.code)) {
            cachedEncryptionKey = null
        }
        return result
    }

    /**
     * Decrypts the PIN session token that the RWSCA encrypted to [encryptionKey]. A token
     * that is not such a JWE, including a plain JWS, is a failure, so that an intermediary cannot
     * strip the encryption.
     */
    private suspend fun RwscaResult<String>.decryptPinSession(encryptionKey: ECKey): RwscaResult<RwscaPinSession> =
        when (this) {
            is ApiResult.Failure -> this
            is ApiResult.Success -> withContext(cryptoDispatcher) {
                decryptJwe(
                    compactJwe = response,
                    recipientKey = encryptionKey,
                    expectedType = PIN_SESSION_TOKEN_RESPONSE_JWE_TYPE,
                )
            }.fold(
                onSuccess = { ApiResult.Success(RwscaPinSession(rwsca_pin_session_token_jwt = it)) },
                onFailure = {
                    // Why it failed (e.g. a plain JWS, another typ, a wrong key), never the token.
                    logController.w(logTag) { "PIN session token did not decrypt: ${it::class.simpleName}: ${it.message}" }
                    ApiResult.Failure(
                        RwscaError.FromRwsca(
                            type = RwscaErrorType.PIN_SESSION_TOKEN_DECRYPTION_FAILED,
                            serverResponse = null,
                            // Normally the session-start request's trace, under which the RWSCA verified
                            // the PIN. Without an active span it is the last request's, which may be
                            // another one sent in the meantime.
                            clientTraceId = telemetry.currentTraceId(),
                        )
                    )
                },
            )
        }

    /**
     * The RWSCA encryption key `rwsca_wi_enc_pubk`, fetched from the metadata once and then kept in
     * memory while the app runs.
     */
    private suspend fun encryptionKey(): RwscaResult<ECKey> =
        cachedEncryptionKey?.let { ApiResult.Success(it) }
            ?: when (val result = rwscaApiClient.wiMetaData()) {
                is ApiResult.Failure -> ApiResult.Failure(result.error.toRwscaError())
                is ApiResult.Success -> ApiResult.Success(
                    parseEncryptionKey(result.response.rwsca_wi_enc_pubk).also { cachedEncryptionKey = it }
                )
            }

    /**
     * Runs [block], returning a local failure as a client-side failure: a request that failed in
     * transit ([IOException]) or a KeyStore failure ([GeneralSecurityException], [ProviderException]),
     * as `MdvmController.catchingLocalErrors` does. Anything else is a programming error and still
     * propagates.
     *
     * A cancelled coroutine still throws [kotlinx.coroutines.CancellationException]: OkHttp
     * reports a cancelled call as `IOException("Canceled")`, which must not become a failure.
     *
     * Must stay `inline`: [block] is a non-suspend lambda that calls suspend functions, which only
     * compiles because it is inlined into the suspending caller.
     */
    private suspend inline fun <T> catchingLocalErrors(block: () -> RwscaResult<T>): RwscaResult<T> =
        try {
            block()
        } catch (e: IOException) {
            localFailure(e)
        } catch (e: GeneralSecurityException) {
            localFailure(e)
        } catch (e: ProviderException) {
            localFailure(e)
        }

    private suspend fun localFailure(exception: Exception): RwscaResult<Nothing> {
        currentCoroutineContext().ensureActive()
        return ApiResult.Failure(exception.toRwscaError())
    }

    private fun parseEncryptionKey(jwk: JsonObject): ECKey =
        try {
            ECKey.parse(jwk.toString())
        } catch (e: ParseException) {
            throw RequestSigningException(e)
        }

    private fun encrypt(payload: ByteArray, type: String, key: ECKey): String =
        try {
            JWEObject(
                JWEHeader.Builder(JWEAlgorithm.ECDH_ES, EncryptionMethod.A256GCM)
                    .type(JOSEObjectType(type))
                    .keyID(key.keyID)
                    .build(),
                Payload(payload),
            ).apply { encrypt(ECDHEncrypter(key)) }.serialize()
        } catch (e: JOSEException) {
            throw RequestSigningException(e)
        }
}
