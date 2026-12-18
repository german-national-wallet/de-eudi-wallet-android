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

package org.sprind.wallet.presentationfeature

import eu.europa.ec.resourceslogic.R
import eu.europa.ec.resourceslogic.provider.ResourceProvider

/** WD-5514: the last wallet PIN try gets its own text, which warns that the next miss locks the PID. */
internal fun ResourceProvider.wrongPinMessage(triesRemaining: Int?): String = getString(
    if (triesRemaining == 1) {
        R.string.pid_presentation_wallet_pin_entry_error_wrong_pin_2nd
    } else {
        R.string.pid_presentation_wallet_pin_entry_error_wrong_pin
    }
)
