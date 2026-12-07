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

package org.sprind.wallet.dashboardfeature.ui.documentdetail

import androidx.annotation.StringRes
import eu.europa.ec.resourceslogic.R

/** The texts of the detail screen itself, which differ between the PID and an EAA. */
internal data class DetailScreenTexts(
    @param:StringRes val personalData: Int,
    @param:StringRes val issuer: Int,
    @param:StringRes val activities: Int,
    @param:StringRes val createdOn: Int,
    @param:StringRes val validUntil: Int,
    @param:StringRes val delete: Int,
)

internal fun detailScreenTexts(isPid: Boolean): DetailScreenTexts =
    if (isPid) {
        DetailScreenTexts(
            personalData = R.string.pid_inspection_pid_details_list_1,
            issuer = R.string.pid_inspection_pid_details_list_2,
            activities = R.string.pid_inspection_pid_details_list_3,
            createdOn = R.string.pid_inspection_pid_details_label_1,
            validUntil = R.string.pid_inspection_pid_details_label_2,
            delete = R.string.pid_inspection_pid_details_sec_button,
        )
    } else {
        DetailScreenTexts(
            personalData = R.string.eaa_inspection_eaa_details_list_1,
            issuer = R.string.eaa_inspection_eaa_details_list_2,
            activities = R.string.eaa_inspection_eaa_details_list_3,
            createdOn = R.string.eaa_inspection_eaa_details_label_1,
            validUntil = R.string.eaa_inspection_eaa_details_label_2,
            delete = R.string.eaa_inspection_eaa_details_sec_button,
        )
    }
