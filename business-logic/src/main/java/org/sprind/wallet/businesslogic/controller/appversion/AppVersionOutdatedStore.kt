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

package org.sprind.wallet.businesslogic.controller.appversion

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.koin.core.annotation.Single

/**
 * The MDVM error that rejected the app version: the screen shows [errorCode] and [traceId] so the
 * user can quote them to support.
 *
 * @property traceId null when the MDVM answer carried none.
 */
data class AppVersionOutdatedBlock(
    val errorCode: String,
    val traceId: String?,
)

/**
 * Set when the MDVM rejects the app version with `OUTDATED_APP_VERSION`. In memory and one-way on
 * purpose: a blocked app makes no more MDVM calls, and an app update or restart clears it.
 */
interface AppVersionOutdatedStore {

    /** The current block, or null when the MDVM has not rejected the app version. */
    val blockFlow: StateFlow<AppVersionOutdatedBlock?>

    fun markOutdated(block: AppVersionOutdatedBlock)
}

@Single(binds = [AppVersionOutdatedStore::class])
class AppVersionOutdatedStoreImpl : AppVersionOutdatedStore {

    private val block = MutableStateFlow<AppVersionOutdatedBlock?>(null)

    override val blockFlow: StateFlow<AppVersionOutdatedBlock?> = block.asStateFlow()

    override fun markOutdated(block: AppVersionOutdatedBlock) {
        this.block.value = block
    }
}
