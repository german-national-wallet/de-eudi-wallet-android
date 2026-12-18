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

package org.sprind.wallet.presentationfeature.pidrefresh

import eu.europa.ec.businesslogic.controller.log.LogController
import eu.europa.ec.corelogic.controller.WalletCoreDocumentsController
import eu.europa.ec.presentationfeature.interactor.PID_REFRESH_TIMEOUT
import eu.europa.ec.presentationfeature.interactor.awaitReissue
import eu.europa.ec.presentationfeature.interactor.reissuePidsFlow
import eu.europa.ec.resourceslogic.provider.ResourceProvider
import org.koin.core.annotation.Factory
import org.sprind.wallet.corelogic.controller.ReissuanceTracker

enum class PidRefreshOutcome {
    REFRESHED,

    /** The issuer refused the refresh token: the PID has to be added with the eID card. */
    REJECTED,

    /** Failed for a reason a retry may overcome, e.g. no connection. */
    FAILED,
}

interface PidRefreshInteractor {

    /** Re-issues the PIDs with the refresh token. Needs an open rWSCA PIN session. */
    suspend fun refreshPid(): PidRefreshOutcome
}

@Factory(binds = [PidRefreshInteractor::class])
class PidRefreshInteractorImpl(
    private val walletCoreDocumentsController: WalletCoreDocumentsController,
    private val resourceProvider: ResourceProvider,
    private val logController: LogController,
    private val reissuanceTracker: ReissuanceTracker,
) : PidRefreshInteractor {

    override suspend fun refreshPid(): PidRefreshOutcome {
        val failure = reissuePidsFlow(walletCoreDocumentsController, reissuanceTracker, logController).awaitReissue(
            label = "PID refresh",
            logController = logController,
            genericErrorMessage = resourceProvider.genericErrorMessage(),
            timeout = PID_REFRESH_TIMEOUT,
            nothingToReissueIsFailure = true,
        )
        return when {
            failure == null -> PidRefreshOutcome.REFRESHED
            failure.refreshRejected -> PidRefreshOutcome.REJECTED
            else -> PidRefreshOutcome.FAILED
        }
    }
}
