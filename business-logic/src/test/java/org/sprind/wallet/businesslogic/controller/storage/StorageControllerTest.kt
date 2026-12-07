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

package org.sprind.wallet.businesslogic.controller.storage

import android.content.Context
import android.security.keystore.UserNotAuthenticatedException
import eu.europa.ec.businesslogic.controller.storage.EncryptedPrefsController
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import org.mockito.Mock
import org.mockito.Mockito.mock
import org.mockito.kotlin.any
import org.mockito.kotlin.doAnswer
import org.mockito.kotlin.eq
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import org.sprind.wallet.businesslogic.controller.storage.AppDataCompatibility
import org.sprind.wallet.businesslogic.controller.storage.CURRENT_APP_DATA_VERSION
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class StorageControllerTest {
    private val testAppDataVersion = 5

    @Mock
    private lateinit var prefsController: EncryptedPrefsController

    private lateinit var appDataCompatibility: AppDataCompatibility

    private val persistedAppDataVersion = IntBox(null)

    @Before
    fun before() {
        prefsController = makeFakePrefsController(persistedAppDataVersion)
        appDataCompatibility = AppDataCompatibility(prefsController, testAppDataVersion)
    }

    @Test
    fun `app data version is valid`() {
        assertTrue(AppDataCompatibility.NOT_INITIALIZED_VERSION < CURRENT_APP_DATA_VERSION)
    }

    @Test
    fun `NOT_INITIALIZED_VERSION value has not changed`() {
        assertEquals(0, AppDataCompatibility.NOT_INITIALIZED_VERSION)
    }

    @Test
    fun `on first run, we shouldn't clear app data but store the current version`() {
        assertFalse(appDataCompatibility.shouldClearAppData())
        assertEquals(testAppDataVersion, persistedAppDataVersion.value)
    }

    @Test
    fun `when app data version hasn't changed, we shouldn't clear app data`() {
        persistedAppDataVersion.value = testAppDataVersion
        assertFalse(appDataCompatibility.shouldClearAppData())
        assertEquals(testAppDataVersion, persistedAppDataVersion.value)
    }

    @Test
    fun `when app data version changes, we should clear app data but not update the stored version`() {
        persistedAppDataVersion.value = testAppDataVersion - 1
        assertTrue(appDataCompatibility.shouldClearAppData())
        assertEquals(testAppDataVersion - 1, persistedAppDataVersion.value)
    }

    @Test
    fun `requireAccessible throws Locked after the auth window has expired`() {
        val locked = makeLockedPrefsController()
        val controller = StorageControllerImpl(mock(Context::class.java), locked.first)

        assertThrows(EncryptedPrefsUnavailableException.Locked::class.java) {
            controller.requireAccessible()
        }
    }

    @Test
    fun `onInitializeStorage that failed as Locked runs again once unlocked`() {
        val (prefs, isLocked) = makeLockedPrefsController()
        val controller = StorageControllerImpl(mock(Context::class.java), prefs)

        assertThrows(EncryptedPrefsUnavailableException.Locked::class.java) {
            controller.onInitializeStorage()
        }
        isLocked.value = false
        controller.onInitializeStorage()

        verify(prefs).setInt(AppDataCompatibility.PREF_KEY, CURRENT_APP_DATA_VERSION)
    }

    class IntBox(var value: Int?)

    class BoolBox(var value: Boolean)

    companion object {
        /**
         * A fake EncryptedPrefsController that reads/writes currentVersion.value for
         * reads/write access to the AppDataCompatibility pref entry.
         */
        fun makeFakePrefsController(currentVersion: IntBox): EncryptedPrefsController {
            val result = mock(EncryptedPrefsController::class.java)
            whenever(
                result.getInt(
                    eq(AppDataCompatibility.PREF_KEY),
                    eq(AppDataCompatibility.NOT_INITIALIZED_VERSION)
                )
            )
                .thenAnswer({ currentVersion.value })
            doAnswer { invocation ->
                currentVersion.value = invocation.getArgument<Int>(1)
                null
            }.whenever(result).setInt(eq(AppDataCompatibility.PREF_KEY), any())
            return result
        }

        /** Prefs that throw Locked while the returned flag is true, then behave like an empty store. */
        fun makeLockedPrefsController(): Pair<EncryptedPrefsController, BoolBox> {
            val isLocked = BoolBox(true)
            val result = mock(EncryptedPrefsController::class.java)
            whenever(result.getInt(any(), any())).thenAnswer {
                if (isLocked.value) {
                    throw EncryptedPrefsUnavailableException.Locked(UserNotAuthenticatedException())
                }
                AppDataCompatibility.NOT_INITIALIZED_VERSION
            }
            return result to isLocked
        }
    }

}