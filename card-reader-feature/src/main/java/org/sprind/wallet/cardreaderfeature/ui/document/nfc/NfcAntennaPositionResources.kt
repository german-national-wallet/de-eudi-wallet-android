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

package org.sprind.wallet.cardreaderfeature.ui.document.nfc

import androidx.annotation.RawRes
import androidx.annotation.StringRes
import eu.europa.ec.resourceslogic.R
import org.sprind.wallet.cardreaderfeature.domain.NfcAntennaPosition

/** Animation of the card held against the antenna at this position. */
@get:RawRes
internal val NfcAntennaPosition.tappingAnimation: Int
    get() = when (this) {
        NfcAntennaPosition.TOP -> R.raw.nfc_tapping_top
        NfcAntennaPosition.MIDDLE -> R.raw.nfc_tapping_middle
        NfcAntennaPosition.BOTTOM -> R.raw.nfc_tapping_bottom
    }

/** Title of the prompt that asks for the card when a card PIN is scanned. */
@get:StringRes
internal val NfcAntennaPosition.tapTitle: Int
    get() = when (this) {
        NfcAntennaPosition.TOP -> R.string.nfc_scanning_nfc_tap_title_card_pin_android_ios
        NfcAntennaPosition.MIDDLE -> R.string.nfc_scanning_nfc_tap_title_card_pin_android_1
        NfcAntennaPosition.BOTTOM -> R.string.nfc_scanning_nfc_tap_title_card_pin_android_2
    }

/** Banner saying which part of the phone has to touch the card. */
@get:StringRes
internal val NfcAntennaPosition.tapBanner: Int
    get() = when (this) {
        NfcAntennaPosition.TOP -> R.string.nfc_scanning_nfc_tap_banner_android_ios
        NfcAntennaPosition.MIDDLE -> R.string.nfc_scanning_nfc_tap_banner_android_1
        NfcAntennaPosition.BOTTOM -> R.string.nfc_scanning_nfc_tap_banner_android_2
    }

/** Line of the scan dialog that asks for the card while it is waited for. */
@get:StringRes
internal val NfcAntennaPosition.readyParagraph: Int
    get() = when (this) {
        NfcAntennaPosition.TOP -> R.string.nfc_scanning_system_sheet_nfc_paragraph_start_top
        NfcAntennaPosition.MIDDLE -> R.string.nfc_scanning_system_sheet_nfc_paragraph_start
        NfcAntennaPosition.BOTTOM -> R.string.nfc_scanning_system_sheet_nfc_paragraph_start_bottom
    }
