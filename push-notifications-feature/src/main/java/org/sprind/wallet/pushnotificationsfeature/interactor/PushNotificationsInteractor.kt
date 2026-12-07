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

package org.sprind.wallet.pushnotificationsfeature.interactor

import eu.europa.ec.businesslogic.controller.log.LogController
import org.sprind.wallet.authenticationlogic.provider.MdvmAuthContextProvider
import org.sprind.wallet.authenticationlogic.provider.WalletRevocationConfirmer
import org.sprind.wallet.networklogic.common.model.ApiResult
import org.sprind.wallet.networklogic.pushnotifications.api.PushNotificationsApiClient
import org.sprind.wallet.networklogic.pushnotifications.api.SigningPushNotificationsApiClient
import org.sprind.wallet.networklogic.pushnotifications.model.PushNotificationsErrorResponse

/**
 * Orchestrates FCM token registration with the push notifications backend and the
 * wallet-revocation flow triggered by push notifications.
 *
 * The revocation flow is driven by a single push action, [FcmMessageDispatcher.ACTION_RENEW_MDVM_TOKEN].
 * The push is only a signal: [WalletRevocationConfirmer] asks the MDVM to confirm, and only its
 * explicit `ACCOUNT_REVOKED` locks the wallet.
 */
interface PushNotificationsInteractor {
    /**
     * Registers the given FCM token with the push notifications backend.
     *
     * @param token The FCM registration token to register.
     * @return Success or a [PushNotificationsErrorResponse] on failure.
     */
    suspend fun registerFcmToken(token: String): ApiResult<Unit, PushNotificationsErrorResponse>

    /**
     * Deletes the current push notifications registration from the backend.
     *
     * @return Success or a [PushNotificationsErrorResponse] on failure.
     */
    suspend fun deleteRegistration(): ApiResult<Unit, PushNotificationsErrorResponse>

    /**
     * Handles a wallet-revocation push notification: asks the MDVM to confirm the revocation,
     * see [WalletRevocationConfirmer.confirmRevocation]. May throw if the renewal stack throws.
     */
    suspend fun handleRevocationPush()

    /**
     * Runs the one-shot recheck left behind by an inconclusive revocation confirmation, see
     * [WalletRevocationConfirmer.runPendingRecheck].
     */
    suspend fun runPendingRevocationRecheck()
}

private typealias PushNotificationsResult = ApiResult<Unit, PushNotificationsErrorResponse>

private typealias PushNotificationApiClientBlock =
        suspend SigningPushNotificationsApiClient.(authChallenge: String, mdvmToken: String) -> PushNotificationsResult

class PushNotificationsInteractorImpl(
    private val pushNotificationsApiClient: PushNotificationsApiClient,
    private val mdvmAuthContextProvider: MdvmAuthContextProvider,
    private val walletRevocationConfirmer: WalletRevocationConfirmer,
    private val logController: LogController,
) : PushNotificationsInteractor {

    override suspend fun registerFcmToken(token: String): PushNotificationsResult =
        apiClientCall { authChallenge, mdvmToken ->
            register(
                mppRegistrationToken = token,
                authChallenge = authChallenge,
                mdvmToken = mdvmToken,
            ).also {
                when (it) {
                    is ApiResult.Success -> logController.d(TAG) { "FCM token registered with push notifications backend" }
                    is ApiResult.Failure -> logController.e(TAG) { "Push notifications registration failed: ${it.error.errorCode}" }
                }
            }
        }

    override suspend fun deleteRegistration(): PushNotificationsResult =
        apiClientCall { authChallenge, mdvmToken ->
            delete(
                authChallenge = authChallenge,
                mdvmToken = mdvmToken,
            ).also {
                when (it) {
                    is ApiResult.Success -> logController.d(TAG) { "Push notifications registration deleted" }
                    is ApiResult.Failure -> logController.e(TAG) { "Push notifications deletion failed: ${it.error.errorCode}" }
                }
            }
        }

    private suspend fun apiClientCall(block: PushNotificationApiClientBlock): PushNotificationsResult {
        val authContext = when (val result = mdvmAuthContextProvider.getMdvmAuthContext()) {
            is ApiResult.Failure -> {
                logController.e(TAG) { "Failed to get MDVM auth context: ${result.error.code}" }
                return ApiResult.Failure(
                    PushNotificationsErrorResponse(errorCode = result.error.code)
                )
            }

            is ApiResult.Success -> result.response
        }

        val challenge = when (val challengeResult = pushNotificationsApiClient.getChallenge()) {
            is ApiResult.Failure -> {
                logController.e(TAG) { "Failed to get push notifications challenge: ${challengeResult.error.errorCode}" }
                return ApiResult.Failure(challengeResult.error)
            }

            is ApiResult.Success -> challengeResult.response.authChallenge
        }

        val signingClient = pushNotificationsApiClient.signingApi(authContext.mdvmAuthPrvk)
        return signingClient.block(challenge, authContext.mdvmToken)
    }

    override suspend fun handleRevocationPush() = walletRevocationConfirmer.confirmRevocation()

    override suspend fun runPendingRevocationRecheck() = walletRevocationConfirmer.runPendingRecheck()

    companion object {
        private const val TAG = "PushNotifInteractor"
    }
}