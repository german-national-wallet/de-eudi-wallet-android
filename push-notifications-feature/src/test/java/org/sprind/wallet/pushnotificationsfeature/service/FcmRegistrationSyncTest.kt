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

package org.sprind.wallet.pushnotificationsfeature.service

import eu.europa.ec.businesslogic.controller.log.LogController
import eu.europa.ec.testlogic.extension.runTest
import eu.europa.ec.testlogic.rule.CoroutineTestRule
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.mockito.Mock
import org.mockito.MockitoAnnotations
import org.mockito.kotlin.any
import org.mockito.kotlin.doAnswer
import org.mockito.kotlin.never
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import org.sprind.wallet.authenticationlogic.controller.storage.MdvmRegistrationStorageController
import org.sprind.wallet.authenticationlogic.model.MdvmRegistration
import org.sprind.wallet.businesslogic.controller.revocation.WalletRevocationStore
import org.sprind.wallet.businesslogic.controller.storage.EncryptedPrefsUnavailableException
import org.sprind.wallet.businesslogic.controller.storage.PlainPrefsController
import org.sprind.wallet.networklogic.common.model.ApiResult
import org.sprind.wallet.networklogic.pushnotifications.model.PushNotificationsErrorResponse
import org.sprind.wallet.pushnotificationsfeature.interactor.PushNotificationsInteractor
import org.sprind.wallet.pushnotificationsfeature.service.FcmRegistrationSync.Companion.EXPIRED_REGISTRATION
import org.sprind.wallet.pushnotificationsfeature.service.FcmRegistrationSync.Companion.FCM_REGISTERED_AT_KEY
import org.sprind.wallet.pushnotificationsfeature.service.FcmRegistrationSync.Companion.LEGACY_FCM_TOKEN_REGISTERED_KEY
import org.sprind.wallet.pushnotificationsfeature.service.FcmRegistrationSync.Companion.RENEWAL_INTERVAL_MS

class FcmRegistrationSyncTest {

    @get:Rule
    val coroutineRule = CoroutineTestRule()

    @Mock
    private lateinit var walletRevocationStore: WalletRevocationStore

    @Mock
    private lateinit var mdvmRegistrationStorageController: MdvmRegistrationStorageController

    @Mock
    private lateinit var pushNotificationsInteractor: PushNotificationsInteractor

    @Mock
    private lateinit var logController: LogController

    private lateinit var closeable: AutoCloseable

    private val prefs = FakePlainPrefsController()
    private var notificationsEnabled = true
    private var tokenFetches = 0
    private var tokenDeletions = 0
    private var tokenProvider: suspend () -> String = { TOKEN }
    private var tokenDeleter: suspend () -> Unit = {}

    private val subject by lazy {
        FcmRegistrationSync(
            plainPrefsController = prefs,
            walletRevocationStore = walletRevocationStore,
            mdvmRegistrationStorageController = mdvmRegistrationStorageController,
            pushNotificationsInteractor = pushNotificationsInteractor,
            notificationsEnabled = { notificationsEnabled },
            tokenProvider = { tokenFetches++; tokenProvider() },
            tokenDeleter = { tokenDeletions++; tokenDeleter() },
            clock = { NOW },
            ioDispatcher = coroutineRule.testDispatcher,
            logController = logController,
        )
    }

    @Before
    fun setUp() {
        closeable = MockitoAnnotations.openMocks(this)
        whenever(walletRevocationStore.isRevoked()).thenReturn(false)
        whenever(mdvmRegistrationStorageController.getMdvmRegistration()).thenReturn(
            MdvmRegistration(mdvm_wi_id = "wi", mdvm_token = "token", wi_mdvm_auth_keys_alias = "alias")
        )
    }

    @After
    fun tearDown() {
        closeable.close()
    }

    // region consent given

    @Test
    fun `creates the account and stores the time when consent is given and nothing is stored`() =
        coroutineRule.runTest {
            givenRegisterSucceeds()

            subject.sync()

            verify(pushNotificationsInteractor).registerFcmToken(TOKEN)
            assertEquals(NOW, prefs.getLong(FCM_REGISTERED_AT_KEY))
        }

    @Test
    fun `fetches the token but does not update a registration younger than the interval`() =
        coroutineRule.runTest {
            prefs.setLong(FCM_REGISTERED_AT_KEY, NOW - RENEWAL_INTERVAL_MS + 1)

            subject.sync()

            // The fetch is what runs the SDK's 7-day check and surfaces a new token.
            assertEquals(1, tokenFetches)
            verify(pushNotificationsInteractor, never()).registerFcmToken(any())
            assertEquals(NOW - RENEWAL_INTERVAL_MS + 1, prefs.getLong(FCM_REGISTERED_AT_KEY))
        }

    @Test
    fun `renews a registration as old as the interval`() = coroutineRule.runTest {
        prefs.setLong(FCM_REGISTERED_AT_KEY, NOW - RENEWAL_INTERVAL_MS)
        givenRegisterSucceeds()

        subject.sync()

        verify(pushNotificationsInteractor).registerFcmToken(TOKEN)
        assertEquals(NOW, prefs.getLong(FCM_REGISTERED_AT_KEY))
    }

    @Test
    fun `renews a registration stored in the future after a clock change`() =
        coroutineRule.runTest {
            prefs.setLong(FCM_REGISTERED_AT_KEY, NOW + 1)
            givenRegisterSucceeds()

            subject.sync()

            assertEquals(NOW, prefs.getLong(FCM_REGISTERED_AT_KEY))
        }

    @Test
    fun `leaves the time unchanged when the registration fails`() = coroutineRule.runTest {
        prefs.setLong(FCM_REGISTERED_AT_KEY, 0L)
        whenever(pushNotificationsInteractor.registerFcmToken(TOKEN))
            .thenReturn(ApiResult.Failure(PushNotificationsErrorResponse(errorCode = "E")))

        subject.sync()

        assertEquals(0L, prefs.getLong(FCM_REGISTERED_AT_KEY))
    }

    @Test
    fun `does not register when the token cannot be fetched`() = coroutineRule.runTest {
        tokenProvider = { throw IOException("no Play Services") }

        subject.sync()

        verify(pushNotificationsInteractor, never()).registerFcmToken(any())
        assertNull(prefs.getLong(FCM_REGISTERED_AT_KEY))
    }

    @Test
    fun `an expired registration is updated with consent`() = coroutineRule.runTest {
        // What onNewToken leaves behind for a stored registration.
        prefs.setLong(FCM_REGISTERED_AT_KEY, EXPIRED_REGISTRATION)
        givenRegisterSucceeds()

        subject.sync()

        verify(pushNotificationsInteractor).registerFcmToken(TOKEN)
        assertEquals(NOW, prefs.getLong(FCM_REGISTERED_AT_KEY))
    }

    @Test
    fun `overlapping runs register only once`() = coroutineRule.runTest {
        // A quick background/foreground cycle starts a second run while the first awaits the
        // token; the second must see the time the first stored instead of registering again.
        val token = CompletableDeferred<String>()
        tokenProvider = { token.await() }
        givenRegisterSucceeds()

        val runs = List(2) { launch { subject.sync() } }
        token.complete(TOKEN)
        runs.joinAll()

        verify(pushNotificationsInteractor).registerFcmToken(TOKEN)
        assertEquals(NOW, prefs.getLong(FCM_REGISTERED_AT_KEY))
    }

    // endregion

    // region consent withdrawn or never given

    @Test
    fun `does not touch the FCM SDK or the backend without consent and registration`() =
        coroutineRule.runTest {
            notificationsEnabled = false

            subject.sync()

            assertEquals(0, tokenFetches)
            assertEquals(0, tokenDeletions)
            verify(pushNotificationsInteractor, never()).registerFcmToken(any())
            verify(pushNotificationsInteractor, never()).deleteRegistration()
        }

    @Test
    fun `deletes the account and the token and clears the time when consent was withdrawn`() =
        coroutineRule.runTest {
            notificationsEnabled = false
            prefs.setLong(FCM_REGISTERED_AT_KEY, NOW)
            whenever(pushNotificationsInteractor.deleteRegistration()).thenReturn(ApiResult.Success(Unit))

            subject.sync()

            assertEquals(1, tokenDeletions)
            assertEquals(0, tokenFetches)
            assertNull(prefs.getLong(FCM_REGISTERED_AT_KEY))
        }

    @Test
    fun `keeps the time and the token when the deletion fails, so the next run retries`() =
        coroutineRule.runTest {
            notificationsEnabled = false
            prefs.setLong(FCM_REGISTERED_AT_KEY, NOW)
            whenever(pushNotificationsInteractor.deleteRegistration())
                .thenReturn(ApiResult.Failure(PushNotificationsErrorResponse(errorCode = "E")))

            subject.sync()

            assertEquals(0, tokenDeletions)
            assertEquals(NOW, prefs.getLong(FCM_REGISTERED_AT_KEY))
        }

    @Test
    fun `clears the time even when the FCM token cannot be deleted`() = coroutineRule.runTest {
        notificationsEnabled = false
        prefs.setLong(FCM_REGISTERED_AT_KEY, NOW)
        whenever(pushNotificationsInteractor.deleteRegistration()).thenReturn(ApiResult.Success(Unit))
        tokenDeleter = { throw IOException("offline") }

        subject.sync()

        assertNull(prefs.getLong(FCM_REGISTERED_AT_KEY))
    }

    @Test
    fun `an expired registration is deleted without consent`() = coroutineRule.runTest {
        // A new token while a deletion is still owed must not drop that deletion.
        notificationsEnabled = false
        prefs.setLong(FCM_REGISTERED_AT_KEY, EXPIRED_REGISTRATION)
        whenever(pushNotificationsInteractor.deleteRegistration()).thenReturn(ApiResult.Success(Unit))

        subject.sync()

        verify(pushNotificationsInteractor).deleteRegistration()
        assertNull(prefs.getLong(FCM_REGISTERED_AT_KEY))
    }

    // endregion

    // region legacy flag

    @Test
    fun `a legacy registered flag is renewed with consent and replaced by the time`() =
        coroutineRule.runTest {
            prefs.setBool(LEGACY_FCM_TOKEN_REGISTERED_KEY, true)
            givenRegisterSucceeds()

            subject.sync()

            verify(pushNotificationsInteractor).registerFcmToken(TOKEN)
            assertEquals(NOW, prefs.getLong(FCM_REGISTERED_AT_KEY))
            assertFalse(prefs.contains(LEGACY_FCM_TOKEN_REGISTERED_KEY))
        }

    @Test
    fun `a legacy registered flag is deleted without consent`() = coroutineRule.runTest {
        // Earlier versions registered regardless of the notification permission.
        notificationsEnabled = false
        prefs.setBool(LEGACY_FCM_TOKEN_REGISTERED_KEY, true)
        whenever(pushNotificationsInteractor.deleteRegistration()).thenReturn(ApiResult.Success(Unit))

        subject.sync()

        verify(pushNotificationsInteractor).deleteRegistration()
        assertNull(prefs.getLong(FCM_REGISTERED_AT_KEY))
        assertFalse(prefs.contains(LEGACY_FCM_TOKEN_REGISTERED_KEY))
    }

    @Test
    fun `a legacy unregistered flag counts as not registered`() = coroutineRule.runTest {
        notificationsEnabled = false
        prefs.setBool(LEGACY_FCM_TOKEN_REGISTERED_KEY, false)

        subject.sync()

        verify(pushNotificationsInteractor, never()).deleteRegistration()
    }

    // endregion

    // region preconditions

    @Test
    fun `does nothing when the wallet is revoked`() = coroutineRule.runTest {
        whenever(walletRevocationStore.isRevoked()).thenReturn(true)

        subject.sync()

        assertEquals(0, tokenFetches)
        verify(pushNotificationsInteractor, never()).registerFcmToken(any())
    }

    @Test
    fun `does nothing before the wallet is registered with the MDVM`() = coroutineRule.runTest {
        // The push backend call is authenticated with the MDVM registration and can only fail
        // without it; a not-yet-onboarded install must not fetch a token on every resume.
        whenever(mdvmRegistrationStorageController.getMdvmRegistration()).thenReturn(null)

        subject.sync()

        assertEquals(0, tokenFetches)
        verify(pushNotificationsInteractor, never()).registerFcmToken(any())
        assertNull(prefs.getLong(FCM_REGISTERED_AT_KEY))
    }

    @Test
    fun `postpones the run when the MDVM registration cannot be read`() = coroutineRule.runTest {
        doAnswer { throw EncryptedPrefsUnavailableException.Locked(Exception("not authenticated")) }
            .whenever(mdvmRegistrationStorageController).getMdvmRegistration()

        subject.sync()

        verify(pushNotificationsInteractor, never()).registerFcmToken(any())
        verify(logController).e(any(), any<Throwable>())
    }

    @Test
    fun `propagates failures unrelated to the encrypted preferences`() = coroutineRule.runTest {
        whenever(mdvmRegistrationStorageController.getMdvmRegistration())
            .thenThrow(IllegalStateException("bug"))

        val failure = runCatching { subject.sync() }.exceptionOrNull()

        assertTrue(failure is IllegalStateException)
    }

    // endregion

    private suspend fun givenRegisterSucceeds() {
        whenever(pushNotificationsInteractor.registerFcmToken(TOKEN)).thenReturn(ApiResult.Success(Unit))
    }

    private class FakePlainPrefsController : PlainPrefsController {
        private val values = mutableMapOf<String, Any>()

        fun contains(key: String) = key in values

        override fun getBool(key: String, defaultValue: Boolean) = values[key] as? Boolean ?: defaultValue
        override fun setBool(key: String, value: Boolean) { values[key] = value }
        override fun setBoolSync(key: String, value: Boolean) { values[key] = value }
        override fun getLong(key: String) = values[key] as? Long
        override fun setLong(key: String, value: Long) { values[key] = value }
        override fun setLongSync(key: String, value: Long) { values[key] = value }
        override fun getString(key: String) = values[key] as? String
        override fun setStringSync(key: String, value: String) { values[key] = value }
        override fun clear(key: String) { values.remove(key) }
    }

    companion object {
        private const val TOKEN = "fcm-token"
        private const val NOW = 1_800_000_000_000L
    }
}
