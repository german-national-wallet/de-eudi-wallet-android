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

import org.sprind.wallet.authenticationlogic.model.MdvmError
import org.sprind.wallet.authenticationlogic.model.MdvmRegistration
import org.sprind.wallet.authenticationlogic.model.MdvmResult
import org.sprind.wallet.businesslogic.controller.deviceupdate.DeviceUpdateBlock
import org.sprind.wallet.businesslogic.controller.deviceupdate.DeviceUpdateReason
import org.sprind.wallet.businesslogic.controller.deviceupdate.DeviceUpdateRequiredStore
import org.sprind.wallet.networklogic.common.model.ApiResult
import org.sprind.wallet.networklogic.mdvm.model.error.MdvmErrorCategory
import org.sprind.wallet.networklogic.mdvm.model.error.MdvmErrorType
import org.sprind.wallet.networklogic.mdvm.model.error.category

/**
 * Blocks the app with the phone-update screen when the MDVM answers a registration or renewal
 * with a [MdvmErrorCategory.DEVICE_UPDATE_REQUIRED] error.
 *
 * A success clears the block only for a forced renewal: a non-forced call may return the cached
 * registration without reaching the MDVM, which says nothing about the phone. The block also
 * clears itself after an OS update, see [DeviceUpdateRequiredStore].
 */
internal class DeviceUpdateRequiredHandlingMdvmInteractor(
    private val deviceUpdateRequiredStore: DeviceUpdateRequiredStore,
    private val delegate: MdvmInteractor,
) : MdvmInteractor {

    override suspend fun mdvmRegistration(forceRenewal: Boolean): MdvmResult<MdvmRegistration> =
        delegate.mdvmRegistration(forceRenewal).also { result ->
            when (result) {
                is ApiResult.Failure ->
                    result.error.toDeviceUpdateBlock()?.let(deviceUpdateRequiredStore::markRequired)

                is ApiResult.Success ->
                    if (forceRenewal && deviceUpdateRequiredStore.blockFlow.value != null) {
                        deviceUpdateRequiredStore.clear()
                    }
            }
        }

    private fun MdvmError.toDeviceUpdateBlock(): DeviceUpdateBlock? =
        type.toDeviceUpdateReason()?.let { DeviceUpdateBlock(reason = it, errorCode = code, traceId = traceId) }

    private fun MdvmErrorType.toDeviceUpdateReason(): DeviceUpdateReason? {
        if (category != MdvmErrorCategory.DEVICE_UPDATE_REQUIRED) return null
        return when (this) {
            MdvmErrorType.OUTDATED_OS_VERSION -> DeviceUpdateReason.OUTDATED_OS_VERSION
            MdvmErrorType.OUTDATED_PATCH_LEVEL -> DeviceUpdateReason.OUTDATED_PATCH_LEVEL
            MdvmErrorType.DEVICE_VULNERABLE_FIXABLE -> DeviceUpdateReason.DEVICE_VULNERABLE_FIXABLE
            // Unreachable while every type in the category is listed above, which a test checks.
            // Not a fallback copy: a guessed reason could send the user to update an OS that is
            // already current, so an unmapped type falls through to the generic error sheet.
            else -> null
        }
    }
}
