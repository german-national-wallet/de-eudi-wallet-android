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
import org.sprind.wallet.authenticationlogic.model.toMdvmError
import org.sprind.wallet.businesslogic.controller.deviceunusable.DeviceUnusableBlock
import org.sprind.wallet.businesslogic.controller.deviceunusable.DeviceUnusableReason
import org.sprind.wallet.businesslogic.controller.deviceunusable.DeviceUnusableStore
import org.sprind.wallet.networklogic.common.model.ApiResult
import org.sprind.wallet.networklogic.mdvm.model.error.MdvmErrorCategory
import org.sprind.wallet.networklogic.mdvm.model.error.MdvmErrorResponse
import org.sprind.wallet.networklogic.mdvm.model.error.MdvmErrorType
import org.sprind.wallet.networklogic.mdvm.model.error.category

/**
 * Blocks the wallet and wipes its data (see [DeviceUnusableHandler]) when the MDVM answers a
 * registration or renewal with a [MdvmErrorCategory.DEVICE_UNUSABLE] error.
 *
 * Once blocked, no call reaches the MDVM again: each one short-circuits to the stored error. The
 * blocking screen gates the UI only; background work (e.g. the push-token registration after the
 * wipe) can still ask for a registration, and must not re-register the wiped wallet as a new
 * instance.
 */
internal class DeviceUnusableHandlingMdvmInteractor(
    private val store: DeviceUnusableStore,
    private val handler: DeviceUnusableHandler,
    private val delegate: MdvmInteractor,
) : MdvmInteractor {

    override suspend fun mdvmRegistration(forceRenewal: Boolean): MdvmResult<MdvmRegistration> {
        currentBlock()?.let { return ApiResult.Failure(it.toMdvmError()) }
        return delegate.mdvmRegistration(forceRenewal).also { result ->
            if (result is ApiResult.Failure) {
                result.error.toDeviceUnusableBlock()?.let { handler.block(it) }
            }
        }
    }

    /**
     * Reads through to storage: [DeviceUnusableStore.blockFlow] may still hold a null cached
     * while the storage was locked, after the device was unlocked but before the app resumed.
     */
    private fun currentBlock(): DeviceUnusableBlock? =
        runCatching { store.load() }.getOrNull() ?: store.blockFlow.value

    private fun DeviceUnusableBlock.toMdvmError(): MdvmError =
        MdvmErrorResponse(code = errorCode, traceId = traceId).toMdvmError()

    private fun MdvmError.toDeviceUnusableBlock(): DeviceUnusableBlock? =
        type.toDeviceUnusableReason()?.let { DeviceUnusableBlock(reason = it, errorCode = code, traceId = traceId) }

    private fun MdvmErrorType.toDeviceUnusableReason(): DeviceUnusableReason? {
        if (category != MdvmErrorCategory.DEVICE_UNUSABLE) return null
        return when (this) {
            MdvmErrorType.DEVICE_VULNERABLE_UNFIXABLE -> DeviceUnusableReason.DEVICE_VULNERABLE_UNFIXABLE
            MdvmErrorType.INVALID_BOOTLOADER_STATE -> DeviceUnusableReason.INVALID_BOOTLOADER_STATE
            MdvmErrorType.SECURITY_VIOLATION -> DeviceUnusableReason.SECURITY_VIOLATION
            // Unreachable while every type in the category is listed above, which a test checks.
            else -> null
        }
    }
}
