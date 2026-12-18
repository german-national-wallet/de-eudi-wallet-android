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

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.sprind.wallet.businesslogic.controller.deviceupdate.DeviceUpdateBlock
import org.sprind.wallet.businesslogic.controller.deviceupdate.DeviceUpdateReason
import org.sprind.wallet.businesslogic.controller.deviceupdate.DeviceUpdateRequiredStore

/** Starts blocked with [reason] when given, under a placeholder error code and trace ID. */
internal class InMemoryDeviceUpdateRequiredStore(
    reason: DeviceUpdateReason? = null,
) : DeviceUpdateRequiredStore {
    private val block = MutableStateFlow(reason?.let { DeviceUpdateBlock(it, errorCode = it.name, traceId = "initial-trace") })
    override val blockFlow: StateFlow<DeviceUpdateBlock?> = block

    override fun markRequired(block: DeviceUpdateBlock) {
        this.block.value = block
    }

    override fun clear() {
        block.value = null
    }
}
