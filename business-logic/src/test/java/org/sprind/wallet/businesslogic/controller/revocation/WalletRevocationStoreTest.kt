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

package org.sprind.wallet.businesslogic.controller.revocation

import org.sprind.wallet.businesslogic.controller.storage.PlainPrefsController
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.mockito.Mock
import org.mockito.MockitoAnnotations
import org.mockito.kotlin.eq
import org.mockito.kotlin.inOrder
import org.mockito.kotlin.any
import org.mockito.kotlin.never
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

class WalletRevocationStoreTest {

    @Mock
    private lateinit var prefsController: PlainPrefsController

    private lateinit var closeable: AutoCloseable

    @Before
    fun setUp() {
        closeable = MockitoAnnotations.openMocks(this)
    }

    private val revocation = WalletRevocation(errorCode = "ACCOUNT_REVOKED", traceId = "trace-1")

    private fun makeStore(
        revokedInPrefs: Boolean = false,
        errorCodeInPrefs: String? = null,
        traceIdInPrefs: String? = null,
    ): WalletRevocationStore {
        whenever(prefsController.getBool(eq("wallet_revoked"), eq(false)))
            .thenReturn(revokedInPrefs)
        whenever(prefsController.getString("wallet_revocation_error_code")).thenReturn(errorCodeInPrefs)
        whenever(prefsController.getString("wallet_revocation_trace_id")).thenReturn(traceIdInPrefs)
        return WalletRevocationStoreImpl(prefsController)
    }

    @Test
    fun `revoked flag round-trips through preferences`() {
        val store = makeStore(revokedInPrefs = false)
        assertFalse(store.isRevoked())

        whenever(prefsController.getBool(eq("wallet_revoked"), eq(false))).thenReturn(true)
        assertTrue(store.isRevoked())
    }

    @Test
    fun `markRevoked writes the details before the flag, with commit semantics`() {
        makeStore().markRevoked(revocation)

        inOrder(prefsController) {
            verify(prefsController).setStringSync("wallet_revocation_error_code", "ACCOUNT_REVOKED")
            verify(prefsController).setStringSync("wallet_revocation_trace_id", "trace-1")
            verify(prefsController).setBoolSync("wallet_revoked", true)
        }
    }

    @Test
    fun `markRevoked without a trace ID drops the one of an earlier revocation`() {
        makeStore().markRevoked(revocation.copy(traceId = null))

        verify(prefsController).clear("wallet_revocation_trace_id")
        verify(prefsController, never()).setStringSync(eq("wallet_revocation_trace_id"), any())
    }

    @Test
    fun `revocationFlow is seeded with the persisted details`() {
        val store = makeStore(revokedInPrefs = true, errorCodeInPrefs = "ACCOUNT_REVOKED", traceIdInPrefs = "trace-1")

        assertEquals(revocation, store.revocationFlow.value)
    }

    @Test
    fun `a wallet locked before the details were recorded still reads as revoked`() {
        val store = makeStore(revokedInPrefs = true)

        assertEquals(WalletRevocation(errorCode = null, traceId = null), store.revocationFlow.value)
    }

    @Test
    fun `revocationFlow follows mark and clear`() {
        val store = makeStore(revokedInPrefs = true)

        store.clearRevoked()
        assertNull(store.revocationFlow.value)

        store.markRevoked(revocation)
        assertEquals(revocation, store.revocationFlow.value)
    }

    @Test
    fun `clearRevoked removes the details before the flag`() {
        makeStore().clearRevoked()

        inOrder(prefsController) {
            verify(prefsController).clear("wallet_revocation_error_code")
            verify(prefsController).clear("wallet_revocation_trace_id")
            verify(prefsController).clear("wallet_revoked")
        }
    }

    @Test
    fun `recheck-pending flag is independent of the revoked flag`() {
        val store = makeStore()

        store.markRecheckPending()
        verify(prefsController).setBoolSync("wallet_revocation_recheck_pending", true)

        store.clearRecheckPending()
        verify(prefsController).clear("wallet_revocation_recheck_pending")

        whenever(prefsController.getBool(eq("wallet_revocation_recheck_pending"), eq(false)))
            .thenReturn(true)
        assertTrue(store.isRecheckPending())
        assertFalse(store.isRevoked())
    }
}
