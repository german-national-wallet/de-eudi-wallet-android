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

package org.sprind.wallet.commonfeature.interactor

import eu.europa.ec.businesslogic.controller.log.LogController
import org.sprind.wallet.authenticationlogic.model.MdvmRegistration
import org.sprind.wallet.authenticationlogic.model.MdvmResult
import org.sprind.wallet.authenticationlogic.model.toMdvmError
import org.sprind.wallet.commonfeature.debug.MdvmErrorSimulationStore
import org.sprind.wallet.networklogic.common.model.ApiResult
import org.sprind.wallet.networklogic.mdvm.model.error.MdvmErrorResponse
import java.util.UUID

/**
 * Debug-only decorator (wired in dev and sandbox only) that fails the next MDVM registration with
 * the error armed in [MdvmErrorSimulationStore], as if the backend had returned it, without
 * calling [delegate].
 *
 * It answers before the cached registration is reused, so the error fires on the next request
 * whether or not the MDVM token is still valid. The decorators above it handle the error as
 * they would a real one (outdated app version, revocation self-lock).
 *
 * The armed error is one-shot and goes to whichever MDVM call runs first, including background
 * ones with no UI: the startup registration in `WalletRegistrationInteractor`, or the forced
 * renewal of `WalletRevocationConfirmerImpl` on a revocation push or a pending recheck on resume.
 * A tester who sees no error screen should check the log for the simulated code.
 *
 * The simulated answer carries a fresh trace ID from [traceIdFactory], in the W3C format of a real
 * one, so screens that show it can be checked. No backend log matches it.
 */
internal class ErrorSimulatingMdvmInteractor(
    private val simulationStore: MdvmErrorSimulationStore,
    private val logController: LogController,
    private val delegate: MdvmInteractor,
    private val traceIdFactory: () -> String = ::randomTraceId,
) : MdvmInteractor {

    override suspend fun mdvmRegistration(forceRenewal: Boolean): MdvmResult<MdvmRegistration> {
        val error = simulationStore.take() ?: return delegate.mdvmRegistration(forceRenewal)
        val traceId = traceIdFactory()
        logController.w(LOG_TAG) { "Simulating MDVM error ${error.code} armed in the debug menu, trace ID $traceId" }
        return ApiResult.Failure(
            MdvmErrorResponse(code = error.code, description = SIMULATED_DESCRIPTION, traceId = traceId).toMdvmError()
        )
    }

    private companion object {
        const val LOG_TAG = "ErrorSimulatingMdvmInteractor"
        const val SIMULATED_DESCRIPTION = "Simulated from the debug menu"
    }
}

/** A random W3C trace ID: 32 lowercase hex characters, as the client generates for real requests. */
private fun randomTraceId(): String = UUID.randomUUID().toString().replace("-", "")
