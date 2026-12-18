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

package org.sprind.wallet.authenticationlogic.controller.mdvm

import android.os.Build
import com.google.gson.JsonParseException
import eu.europa.ec.businesslogic.BuildConfig
import eu.europa.ec.businesslogic.config.ConfigLogic
import eu.europa.ec.businesslogic.controller.log.LogController
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okio.ByteString
import okio.ByteString.Companion.encodeUtf8
import okio.ByteString.Companion.toByteString
import org.sprind.wallet.authenticationlogic.model.MdvmError
import org.sprind.wallet.authenticationlogic.model.MdvmRegistration
import org.sprind.wallet.authenticationlogic.model.MdvmResult
import org.sprind.wallet.authenticationlogic.model.toMdvmError
import org.sprind.wallet.networklogic.common.model.ApiResult
import org.sprind.wallet.networklogic.common.model.map
import org.sprind.wallet.networklogic.common.model.mapError
import org.sprind.wallet.networklogic.mdvm.api.MdvmApiClient
import org.sprind.wallet.networklogic.mdvm.api.MdvmSkipIntegrityChecksHeaderValue
import org.sprind.wallet.networklogic.mdvm.model.MdvmApiResult
import org.sprind.wallet.networklogic.mdvm.model.error.MdvmErrorType
import org.sprind.wallet.networklogic.mdvm.model.request.MdvmRegisterRequest
import org.sprind.wallet.networklogic.mdvm.model.request.MdvmRenewalRequest
import org.sprind.wallet.networklogic.mdvm.model.response.MdvmChallengeResponse
import org.sprind.wallet.rasplogic.RaspManager
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.ProviderException

interface MdvmController {
    suspend fun register(): MdvmResult<MdvmRegistration>

    /**
     * @param mdvmWiId The mdvm_wi_id from a previously obtained and persisted [MdvmRegistration].
     * @param wiMdvmAuthKeysAlias The KeyStore alias of the wi_mdvm_auth key pair that was
     *   previously [register]ed, as stored in [MdvmRegistration.wi_mdvm_auth_keys_alias].
     */
    suspend fun renewal(mdvmWiId: String, wiMdvmAuthKeysAlias: String): MdvmResult<MdvmRegistration>
}

internal class MdvmControllerImpl(
    private val mdvmApiClient: MdvmApiClient,
    private val mdvmKeyManager: MdvmKeyManager,
    private val configLogic: ConfigLogic,
    private val logController: LogController,
    private val raspManager: RaspManager,
    // Empty for a build without a RASP key.
    private val raspKeyId: String,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : MdvmController {
    private val logTag = "MdvmController"

    private data class ChallengeContext(
        val authChallenge: String,
        val challengeNonce: ByteString,
        val skipIntegrityChecks: MdvmSkipIntegrityChecksHeaderValue,
        val raspKeyId: String?,
        val raspResponse: String,
    )

    /**
     * Fetches a challenge for the MDVM register/renewal flow.
     */
    private suspend fun prepareChallenge(): MdvmResult<ChallengeContext> {
        val requestedRaspKeyId = raspKeyId.ifEmpty { null }
        val challengeResponse: MdvmApiResult<MdvmChallengeResponse> =
            mdvmApiClient.challenge(requestedRaspKeyId)
        if (challengeResponse is ApiResult.Failure) {
            return ApiResult.Failure(
                challengeResponse.error.toMdvmError().withoutUnsignedRevocation()
            )
        }
        val challenge = (challengeResponse as ApiResult.Success).response
        // This is a SignedJWT (serialized to String) with claims "iat" and "nonce".
        val mdvmAuthChallengeJwt = challenge.mdvm_auth_challenge
        val challengeNonce = mdvmAuthChallengeJwt.encodeUtf8().sha256()
        val raspChallenge = challenge.mdvm_rasp_challenge.takeIf { requestedRaspKeyId != null }
        // Always sent, empty without an answer.
        val raspResponse = raspChallenge?.let {
            // The SDK check blocks; callers may be on Main.
            withContext(ioDispatcher) { raspManager.respond(it) }
        }.orEmpty()
        if (requestedRaspKeyId != null && raspChallenge == null) {
            logController.w(logTag) { "No mdvm_rasp_challenge for the requested RASP key id" }
        } else if (raspChallenge != null && raspResponse.isEmpty()) {
            logController.w(logTag) { "mdvm_rasp_challenge issued, no RASP answer produced" }
        }

        val skipIntegrityChecks = MdvmSkipIntegrityChecksHeaderValue.fromValue(
            BuildConfig.MDVM_SKIP_INTEGRITY_CHECKS_HEADER_VALUE
        )
        @Suppress("KotlinConstantConditions")
        return ApiResult.Success(ChallengeContext(
            authChallenge = mdvmAuthChallengeJwt,
            challengeNonce = challengeNonce,
            skipIntegrityChecks = skipIntegrityChecks,
            raspKeyId = requestedRaspKeyId,
            raspResponse = raspResponse,
        ))
    }

    /**
     * Server errors arrive as [ApiResult.Failure], but local ones (no connectivity, unreachable
     * host, unparseable response body, KeyStore failures) are thrown; turn those into a
     * client-side [MdvmError] too. [IllegalStateException] is included as a safety net so that an
     * inconsistent state during registration shows an error instead of crashing on startup; it is
     * logged. Anything else is a programming error and still propagates.
     *
     * Must stay `inline`: [block] is a non-suspend lambda that calls suspend functions, which only
     * compiles because it is inlined into the suspending caller.
     */
    private inline fun <T> catchingLocalErrors(block: () -> MdvmResult<T>): MdvmResult<T> =
        try {
            block()
        } catch (e: IOException) {
            localFailure(e)
        } catch (e: JsonParseException) {
            localFailure(e)
        } catch (e: GeneralSecurityException) {
            localFailure(e)
        } catch (e: ProviderException) {
            localFailure(e)
        } catch (e: IllegalStateException) {
            localFailure(e)
        }

    private fun localFailure(exception: Exception): MdvmResult<Nothing> {
        logController.e(logTag, exception)
        return ApiResult.Failure(exception.toMdvmError())
    }

    override suspend fun register(): MdvmResult<MdvmRegistration> = catchingLocalErrors {
        val ctx = when (val result = prepareChallenge()) {
            is ApiResult.Failure -> return@catchingLocalErrors ApiResult.Failure(result.error)
            is ApiResult.Success -> result.response
        }
        val wiMdvmAuthKeysInfo = mdvmKeyManager.createAuthKeys(ctx.challengeNonce)
        val signingApiClient = mdvmApiClient.signingApi(
            wiMdvmAuthPrvk = wiMdvmAuthKeysInfo.keyPair.private,
        )
        signingApiClient.register(
            request = MdvmRegisterRequest(
                wi_mdvm_auth_pubk = wiMdvmAuthKeysInfo.keyPair.public.encoded.toByteString()
                    .base64(),
                wi_device_class = getDeviceClass(),
                wi_android_key_attestation = getWiAndroidKeyAttestation(wiMdvmAuthKeysInfo),
                pap_playintegrity_attestation = "",
                wi_rasp_symk_kid = ctx.raspKeyId,
                wi_rasp_response = ctx.raspResponse,
            ),
            authChallenge = ctx.authChallenge,
            skipIntegrityChecks = ctx.skipIntegrityChecks,
        ).map { response ->
            MdvmRegistration(
                mdvm_wi_id = response.mdvm_wi_id,
                mdvm_token = response.mdvm_token,
                wi_mdvm_auth_keys_alias = wiMdvmAuthKeysInfo.keystoreAlias,
            )
        }.mapError { it.toMdvmError().withoutUnsignedRevocation() }
    }

    /**
     * The wallet self-locks on [MdvmErrorType.ACCOUNT_REVOKED], so it is only trusted from the
     * renewal, whose responses the backend signs. The challenge and register never send it and are
     * unsigned (their success content is a signed JWT): one claiming it is a generic error.
     */
    private fun MdvmError.withoutUnsignedRevocation(): MdvmError =
        if (type == MdvmErrorType.ACCOUNT_REVOKED) {
            MdvmError(MdvmErrorType.UNKNOWN, serverResponse = null, clientTraceId = traceId)
        } else {
            this
        }

    override suspend fun renewal(
        mdvmWiId: String,
        wiMdvmAuthKeysAlias: String,
    ): MdvmResult<MdvmRegistration> = catchingLocalErrors {
        val ctx = when (val result = prepareChallenge()) {
            is ApiResult.Failure -> return@catchingLocalErrors ApiResult.Failure(result.error)
            is ApiResult.Success -> result.response
        }
        val wiMdvmAuthKeys = mdvmKeyManager.getExistingAuthKeys(wiMdvmAuthKeysAlias)
            ?:
            // This shouldn't happen unless we start protecting the key with biometrics and
            // the enrolled biometrics (fingerprints) then change. If and when we do this,
            // we'd have to catch this case and re-do the registration from scratch.
            return@catchingLocalErrors ApiResult.Failure(
                MdvmError(MdvmErrorType.MDVM_KEY_NOT_FOUND, serverResponse = null)
            )
        val wiMdvmReattestKeysInfo = mdvmKeyManager.createReattestKeys(ctx.challengeNonce)
        val doubleSigningApiClient = mdvmApiClient.doubleSigningApi(
            wiMdvmAuthPrvk = wiMdvmAuthKeys.private,
            wiMdvmReattestPrvk = wiMdvmReattestKeysInfo.keyPair.private
        )
        try {
            doubleSigningApiClient.renewal(
                request = MdvmRenewalRequest(
                    wi_device_class = getDeviceClass(),
                    wi_android_key_attestation = getWiAndroidKeyAttestation(wiMdvmReattestKeysInfo),
                    pap_playintegrity_attestation = "",
                    wi_rasp_symk_kid = ctx.raspKeyId,
                    wi_rasp_response = ctx.raspResponse,
                ),
                mdvmWiId = mdvmWiId,
                authChallenge = ctx.authChallenge,
                skipIntegrityChecks = ctx.skipIntegrityChecks,
            )
                .map { response ->
                    MdvmRegistration(
                        mdvm_wi_id = mdvmWiId,
                        mdvm_token = response.mdvm_token,
                        wi_mdvm_auth_keys_alias = wiMdvmAuthKeysAlias,
                    )
                }
                .mapError { it.toMdvmError() }
        } finally {
            mdvmKeyManager.deleteReattestKeys()
        }
    }

    private fun getWiAndroidKeyAttestation(keyMaterial: MdvmKeyInfo): List<String> =
        keyMaterial.attestationChain.map { it.encoded.toByteString().base64() }

    private fun getDeviceClass(): Map<String, String> = mapOf(
        "device" to Build.DEVICE,
        "versionRelease" to Build.VERSION.RELEASE,
        "versionPatch" to Build.VERSION.SECURITY_PATCH,
        "model" to Build.MODEL,
        "product" to Build.PRODUCT,
        "hardware" to Build.HARDWARE,
        "id" to Build.ID,
    )
}
