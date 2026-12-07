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

import eu.europa.ec.businesslogic.controller.log.LogController
import junit.framework.TestCase.assertEquals
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.mockito.kotlin.mock
import org.sprind.wallet.authenticationlogic.model.MdvmRegistration
import org.sprind.wallet.authenticationlogic.model.RwscaCreatedKeys
import org.sprind.wallet.authenticationlogic.model.RwscaError
import org.sprind.wallet.authenticationlogic.model.RwscaPinSession
import org.sprind.wallet.authenticationlogic.model.RwscaRegistration
import org.sprind.wallet.authenticationlogic.model.RwscaResult
import org.sprind.wallet.authenticationlogic.model.RwscaSignature
import org.sprind.wallet.authenticationlogic.model.toMdvmError
import org.sprind.wallet.authenticationlogic.model.toRwscaError
import org.sprind.wallet.authenticationlogic.provider.WalletRevocationConfirmer
import org.sprind.wallet.networklogic.common.model.ApiResult
import org.sprind.wallet.networklogic.mdvm.model.error.MdvmErrorResponse
import org.sprind.wallet.networklogic.rwsca.model.error.RwscaErrorResponse
import java.io.IOException

class RevocationConfirmingRwscaControllerTest {

    private val revoked: RwscaResult<Nothing> =
        ApiResult.Failure(RwscaErrorResponse(code = "ACCOUNT_REVOKED").toRwscaError())

    private val locked: RwscaResult<Nothing> =
        ApiResult.Failure(RwscaErrorResponse(code = "ACCOUNT_LOCKED").toRwscaError())

    // The MDVM refusing during an RWSCA call carries the same code, but the MDVM decorator
    // already handled it.
    private val revokedByMdvm: RwscaResult<Nothing> = ApiResult.Failure(
        RwscaError.FromMdvm(MdvmErrorResponse(code = "ACCOUNT_REVOKED").toMdvmError())
    )

    private val confirmer = FakeConfirmer()
    private val delegate = FakeRwscaController()

    private val subject = RevocationConfirmingRwscaController(
        revocationConfirmer = confirmer,
        logController = mock<LogController>(),
        delegate = delegate,
    )

    private val hookedCalls: List<suspend () -> RwscaResult<*>> = listOf(
        { subject.startPinSession(mdvmRegistration, rwscaRegistration, mock(), RwscaController.StartPinSessionMode.SubsequentPinSession) },
        { subject.createKeys(mdvmRegistration, rwscaRegistration, numberOfKeys = 1, ppCNonce = "nonce") },
        { subject.signData(mdvmRegistration, rwscaRegistration, RwscaPinSession("pin-session"), "wrapped", "hash") },
        { subject.deleteAccount(mdvmRegistration, rwscaRegistration) },
    )

    @Test
    fun `ACCOUNT_REVOKED from RWSCA confirms once and returns the original failure`() = runTest {
        hookedCalls.forEach { call ->
            confirmer.calls = 0
            delegate.result = revoked

            val actual = call()

            assertEquals(revoked, actual)
            assertEquals(1, confirmer.calls)
        }
    }

    @Test
    fun `the original failure is returned when the confirmation throws`() = runTest {
        confirmer.failure = IOException("device offline")
        hookedCalls.forEach { call ->
            delegate.result = revoked

            assertEquals(revoked, call())
        }
    }

    @Test
    fun `other RWSCA codes do not confirm`() = runTest {
        delegate.result = locked
        hookedCalls.forEach { call -> assertEquals(locked, call()) }
        assertEquals(0, confirmer.calls)
    }

    @Test
    fun `ACCOUNT_REVOKED from the MDVM does not confirm`() = runTest {
        delegate.result = revokedByMdvm
        hookedCalls.forEach { call -> assertEquals(revokedByMdvm, call()) }
        assertEquals(0, confirmer.calls)
    }

    @Test
    fun `success does not confirm`() = runTest {
        delegate.result = null
        hookedCalls.forEach { call -> assert(call() is ApiResult.Success) }
        assertEquals(0, confirmer.calls)
    }

    @Test
    fun `register passes through without confirming`() = runTest {
        delegate.result = revoked
        assertEquals(revoked, subject.register(mdvmRegistration))
        assertEquals(0, confirmer.calls)
    }

    private class FakeConfirmer : WalletRevocationConfirmer {
        var calls = 0
        var failure: Exception? = null

        override suspend fun confirmRevocation() {
            calls++
            failure?.let { throw it }
        }

        override suspend fun runPendingRecheck() = Unit
    }

    /** Returns [result] from every call, or a canned success when it is null. */
    private class FakeRwscaController : RwscaController {
        var result: RwscaResult<Nothing>? = null

        override suspend fun createKeys(
            mdvmRegistration: MdvmRegistration,
            rwscaRegistration: RwscaRegistration,
            numberOfKeys: Int,
            ppCNonce: String,
        ): RwscaResult<RwscaCreatedKeys> =
            result ?: ApiResult.Success(RwscaCreatedKeys(emptyList(), walletTrustEvidence = "wte"))

        override suspend fun deleteAccount(
            mdvmRegistration: MdvmRegistration,
            rwscaRegistration: RwscaRegistration,
        ): RwscaResult<Unit> = result ?: ApiResult.Success(Unit)

        override suspend fun register(mdvmRegistration: MdvmRegistration): RwscaResult<RwscaRegistration> =
            result ?: ApiResult.Success(rwscaRegistration)

        override suspend fun signData(
            mdvmRegistration: MdvmRegistration,
            rwscaRegistration: RwscaRegistration,
            pinSession: RwscaPinSession,
            wrappedPrivateKey: String,
            keyBindingDataHash: String,
        ): RwscaResult<RwscaSignature> = result ?: ApiResult.Success(RwscaSignature("signature"))

        override suspend fun startPinSession(
            mdvmRegistration: MdvmRegistration,
            rwscaRegistration: RwscaRegistration,
            withPinKeys: RwscaController.WithPinKeys,
            mode: RwscaController.StartPinSessionMode,
        ): RwscaResult<RwscaPinSession> = result ?: ApiResult.Success(RwscaPinSession("pin-session"))
    }

    private companion object {
        val mdvmRegistration = MdvmRegistration(
            mdvm_wi_id = "test-wi-id",
            mdvm_token = "test-mdvm-token",
            wi_mdvm_auth_keys_alias = "test-key-alias",
        )
        val rwscaRegistration = RwscaRegistration(rwsca_account_id = "test-account-id")
    }
}
