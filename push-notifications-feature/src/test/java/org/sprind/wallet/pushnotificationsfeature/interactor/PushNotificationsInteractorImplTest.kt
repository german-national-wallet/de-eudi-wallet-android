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
import eu.europa.ec.testlogic.extension.runTest
import eu.europa.ec.testlogic.rule.CoroutineTestRule
import junit.framework.TestCase.assertEquals
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.mockito.Mock
import org.mockito.MockitoAnnotations
import org.mockito.kotlin.any
import org.mockito.kotlin.never
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import org.sprind.wallet.authenticationlogic.model.toMdvmError
import org.sprind.wallet.authenticationlogic.provider.MdvmAuthContext
import org.sprind.wallet.authenticationlogic.provider.MdvmAuthContextProvider
import org.sprind.wallet.authenticationlogic.provider.WalletRevocationConfirmer
import org.sprind.wallet.networklogic.common.model.ApiResult
import org.sprind.wallet.networklogic.mdvm.model.error.MdvmErrorResponse
import org.sprind.wallet.networklogic.pushnotifications.api.PushNotificationsApiClient
import org.sprind.wallet.networklogic.pushnotifications.api.SigningPushNotificationsApiClient
import org.sprind.wallet.networklogic.pushnotifications.model.PushNotificationsChallengeResponse
import org.sprind.wallet.networklogic.pushnotifications.model.PushNotificationsErrorResponse
import java.security.PrivateKey

class PushNotificationsInteractorImplTest {

    @get:Rule
    val coroutineRule = CoroutineTestRule()

    @Mock
    private lateinit var pushNotificationsApiClient: PushNotificationsApiClient

    @Mock
    private lateinit var signingPushNotificationsApiClient: SigningPushNotificationsApiClient

    @Mock
    private lateinit var mdvmAuthContextProvider: MdvmAuthContextProvider

    @Mock
    private lateinit var walletRevocationConfirmer: WalletRevocationConfirmer

    @Mock
    private lateinit var mdvmAuthPrvk: PrivateKey

    @Mock
    private lateinit var logController: LogController

    private lateinit var closeable: AutoCloseable

    private val subject by lazy {
        PushNotificationsInteractorImpl(
            pushNotificationsApiClient = pushNotificationsApiClient,
            mdvmAuthContextProvider = mdvmAuthContextProvider,
            walletRevocationConfirmer = walletRevocationConfirmer,
            logController = logController,
        )
    }

    private val authContext by lazy {
        MdvmAuthContext(
            mdvmToken = "test-mdvm-token",
            mdvmAuthPrvk = mdvmAuthPrvk,
        )
    }

    private val challengeResponse = PushNotificationsChallengeResponse(
        authChallenge = "test-challenge",
    )

    private val mdvmError = MdvmErrorResponse(code = "test-mdvm-error").toMdvmError()

    private val pnsError = PushNotificationsErrorResponse(errorCode = "test-pns-error")

    @Before
    fun before() {
        closeable = MockitoAnnotations.openMocks(this)
        whenever(pushNotificationsApiClient.signingApi(any())).thenReturn(signingPushNotificationsApiClient)
    }

    @After
    fun after() {
        closeable.close()
    }

    // region registerFcmToken

    @Test
    fun `registerFcmToken returns Success and registers when all steps succeed`() = coroutineRule.runTest {
        whenever(mdvmAuthContextProvider.getMdvmAuthContext()).thenReturn(ApiResult.Success(authContext))
        whenever(pushNotificationsApiClient.getChallenge()).thenReturn(ApiResult.Success(challengeResponse))
        whenever(
            signingPushNotificationsApiClient.register(
                mppRegistrationToken = "fcm-token",
                authChallenge = "test-challenge",
                mdvmToken = "test-mdvm-token",
            )
        ).thenReturn(ApiResult.Success(Unit))

        val actual = subject.registerFcmToken("fcm-token")

        assertEquals(ApiResult.Success(Unit), actual)
        verify(signingPushNotificationsApiClient).register(
            mppRegistrationToken = "fcm-token",
            authChallenge = "test-challenge",
            mdvmToken = "test-mdvm-token",
        )
    }

    @Test
    fun `registerFcmToken returns Failure with mapped error code when MDVM auth context fails`() = coroutineRule.runTest {
        whenever(mdvmAuthContextProvider.getMdvmAuthContext()).thenReturn(ApiResult.Failure(mdvmError))

        val actual = subject.registerFcmToken("fcm-token")

        assertEquals(
            ApiResult.Failure(PushNotificationsErrorResponse(errorCode = "test-mdvm-error")),
            actual,
        )
        verify(pushNotificationsApiClient, never()).getChallenge()
        verify(pushNotificationsApiClient, never()).signingApi(any())
        verify(signingPushNotificationsApiClient, never()).register(any(), any(), any())
    }

    @Test
    fun `registerFcmToken returns Failure when getChallenge fails`() = coroutineRule.runTest {
        whenever(mdvmAuthContextProvider.getMdvmAuthContext()).thenReturn(ApiResult.Success(authContext))
        whenever(pushNotificationsApiClient.getChallenge()).thenReturn(ApiResult.Failure(pnsError))

        val actual = subject.registerFcmToken("fcm-token")

        assertEquals(ApiResult.Failure(pnsError), actual)
        verify(pushNotificationsApiClient, never()).signingApi(any())
        verify(signingPushNotificationsApiClient, never()).register(any(), any(), any())
    }

    @Test
    fun `registerFcmToken returns Failure when register fails`() = coroutineRule.runTest {
        whenever(mdvmAuthContextProvider.getMdvmAuthContext()).thenReturn(ApiResult.Success(authContext))
        whenever(pushNotificationsApiClient.getChallenge()).thenReturn(ApiResult.Success(challengeResponse))
        whenever(
            signingPushNotificationsApiClient.register(any(), any(), any())
        ).thenReturn(ApiResult.Failure(pnsError))

        val actual = subject.registerFcmToken("fcm-token")

        assertEquals(ApiResult.Failure(pnsError), actual)
    }

    // endregion

    // region deleteRegistration

    @Test
    fun `deleteRegistration returns Success and deletes when all steps succeed`() = coroutineRule.runTest {
        whenever(mdvmAuthContextProvider.getMdvmAuthContext()).thenReturn(ApiResult.Success(authContext))
        whenever(pushNotificationsApiClient.getChallenge()).thenReturn(ApiResult.Success(challengeResponse))
        whenever(
            signingPushNotificationsApiClient.delete(
                authChallenge = "test-challenge",
                mdvmToken = "test-mdvm-token",
            )
        ).thenReturn(ApiResult.Success(Unit))

        val actual = subject.deleteRegistration()

        assertEquals(ApiResult.Success(Unit), actual)
        verify(signingPushNotificationsApiClient).delete(
            authChallenge = "test-challenge",
            mdvmToken = "test-mdvm-token",
        )
    }

    @Test
    fun `deleteRegistration returns Failure with mapped error code when MDVM auth context fails`() = coroutineRule.runTest {
        whenever(mdvmAuthContextProvider.getMdvmAuthContext()).thenReturn(ApiResult.Failure(mdvmError))

        val actual = subject.deleteRegistration()

        assertEquals(
            ApiResult.Failure(PushNotificationsErrorResponse(errorCode = "test-mdvm-error")),
            actual,
        )
        verify(pushNotificationsApiClient, never()).getChallenge()
        verify(pushNotificationsApiClient, never()).signingApi(any())
        verify(signingPushNotificationsApiClient, never()).delete(any(), any())
    }

    @Test
    fun `deleteRegistration returns Failure when getChallenge fails`() = coroutineRule.runTest {
        whenever(mdvmAuthContextProvider.getMdvmAuthContext()).thenReturn(ApiResult.Success(authContext))
        whenever(pushNotificationsApiClient.getChallenge()).thenReturn(ApiResult.Failure(pnsError))

        val actual = subject.deleteRegistration()

        assertEquals(ApiResult.Failure(pnsError), actual)
        verify(pushNotificationsApiClient, never()).signingApi(any())
        verify(signingPushNotificationsApiClient, never()).delete(any(), any())
    }

    @Test
    fun `deleteRegistration returns Failure when delete fails`() = coroutineRule.runTest {
        whenever(mdvmAuthContextProvider.getMdvmAuthContext()).thenReturn(ApiResult.Success(authContext))
        whenever(pushNotificationsApiClient.getChallenge()).thenReturn(ApiResult.Success(challengeResponse))
        whenever(
            signingPushNotificationsApiClient.delete(any(), any())
        ).thenReturn(ApiResult.Failure(pnsError))

        val actual = subject.deleteRegistration()

        assertEquals(ApiResult.Failure(pnsError), actual)
    }

    // endregion

    // region revocation

    @Test
    fun `handleRevocationPush delegates to the revocation confirmer`() = coroutineRule.runTest {
        subject.handleRevocationPush()

        verify(walletRevocationConfirmer).confirmRevocation()
    }

    @Test
    fun `runPendingRevocationRecheck delegates to the revocation confirmer`() = coroutineRule.runTest {
        subject.runPendingRevocationRecheck()

        verify(walletRevocationConfirmer).runPendingRecheck()
    }

    // endregion
}