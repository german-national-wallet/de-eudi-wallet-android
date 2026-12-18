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

package org.sprind.wallet.cardreaderfeature.domain

/**
 * Route-level representation of the card reader journey.
 *
 * This is intentionally independent from Navigation Compose for now so the
 * flow order, progress, and route transitions can be tested in isolation
 * before the UI is split into multiple destinations.
 */
enum class CardReaderRoute {
    ONBOARDING_CARD,
    // Dead end of the card question: without a German ID card or residence permit no PID can be
    // issued, so the flow stops here and points the user to a citizen's office.
    NO_CARD_INFO,
    ONBOARDING_PIN,
    // What the flow is about to do, confirmed before it starts asking for data.
    PROGRESS_STEPS,
    // Dead end of the card PIN question: without a PIN letter, or with the PIN forgotten, the PIN
    // can only be set at a citizen's office, so the flow stops here and points the user there.
    NO_PIN_LETTER_INFO,
    CONSENT,
    // Shown right after the consent when the device has NFC switched off, so the
    // user can turn it on before the card ever has to be tapped.
    NFC_ACTIVATION,
    ENTER_PIN,
    NFC_SCAN_EID_PIN,
    PIN_BLOCKED_ERROR,
    // Input screen where the user types the CAN.
    ENTER_CAN,
    // Follow-up NFC prompt shown after the CAN has been entered.
    NFC_SCAN_CAN,
    ENTER_CAN_SUCCESS,
    // Warns that the PIN entry after the CAN is the last one before the PIN is blocked.
    LAST_TRY_PIN,
    // Dead end of a blocked PIN: the PUK that unblocks it is entered in the AusweisApp, not here.
    EID_BLOCKED,
    NFC_SCAN_PUK,
    TRANSPORT_PIN_LETTER,
    ENTER_TRANSPORT_PIN,
    NFC_SCAN_TRANSPORT_PIN,
    ENTER_NEW_PIN_INSTRUCTIONS,
    ENTER_NEW_PIN,
    CONFIRM_NEW_PIN,
    NFC_SCAN_NEW_PIN,
    ISSUANCE_CONSENT,
    COMPLETED,
}

val CardReaderRoute.isNfcPrompt: Boolean
    get() = when (this) {
        CardReaderRoute.NFC_SCAN_EID_PIN,
        CardReaderRoute.NFC_SCAN_CAN,
        CardReaderRoute.NFC_SCAN_PUK,
        CardReaderRoute.NFC_SCAN_TRANSPORT_PIN,
        CardReaderRoute.NFC_SCAN_NEW_PIN,
        -> true

        else -> false
    }

/**
 * Whether the toolbar offers the back arrow on this route.
 *
 * These come after the card has taken a code, which cannot be gone back to: the CAN success and
 * last try screens after the CAN, the issuance consent after the whole read, the blocked PIN after
 * the last PIN. Back is disabled there, so the arrow would do nothing; the user moves on with the
 * screen's buttons instead.
 */
val CardReaderRoute.showsBackAction: Boolean
    get() = when (this) {
        CardReaderRoute.ENTER_CAN_SUCCESS,
        CardReaderRoute.LAST_TRY_PIN,
        CardReaderRoute.EID_BLOCKED,
        CardReaderRoute.ISSUANCE_CONSENT,
        -> false

        else -> true
    }

/**
 * Whether the toolbar offers the close ("X") action on this route.
 *
 * These keep only the back arrow, as the designs and iOS show: on the card question, the flow's
 * first screen, back already leaves the issuance, and the citizen's office dead ends have nowhere
 * to continue to.
 */
val CardReaderRoute.showsCloseAction: Boolean
    get() = when (this) {
        CardReaderRoute.ONBOARDING_CARD,
        CardReaderRoute.NO_CARD_INFO,
        CardReaderRoute.NO_PIN_LETTER_INFO,
        -> false

        else -> true
    }

/**
 * Whether the toolbar shows the "?" help action, which opens the route's help page or sheet.
 *
 * The NFC activation step just hands the user to the system settings, the blocked PIN screen draws
 * its artwork in place of the toolbar, and the success screen hides the toolbar altogether, so on
 * those the icon would open nothing. The opening card question, the steps overview, the data consent
 * and the last try warning go without it, as their designs do; the card question opens its sheet
 * from the "Uses the eID function" link instead.
 */
val CardReaderRoute.showsToolbarHelpAction: Boolean
    get() = when (this) {
        CardReaderRoute.ONBOARDING_CARD,
        CardReaderRoute.PROGRESS_STEPS,
        CardReaderRoute.CONSENT,
        CardReaderRoute.NO_CARD_INFO,
        CardReaderRoute.NFC_ACTIVATION,
        CardReaderRoute.NO_PIN_LETTER_INFO,
        CardReaderRoute.LAST_TRY_PIN,
        CardReaderRoute.EID_BLOCKED,
        CardReaderRoute.COMPLETED,
        -> false

        else -> true
    }

fun CardReaderRoute.defaultNavigationPolicy(): CardReaderNavigationPolicy = CardReaderNavigationPolicy(
    backBehavior = when {
        // Detours rather than steps along the flow: they are not in the ordered route list, so back
        // resolves through the return target the flow remembered when it opened the detour.
        this == CardReaderRoute.NO_CARD_INFO ||
            this == CardReaderRoute.NO_PIN_LETTER_INFO ||
            this == CardReaderRoute.NFC_ACTIVATION -> CardReaderBackBehavior.PREVIOUS_ROUTE
        isNfcPrompt -> CardReaderBackBehavior.PREVIOUS_ROUTE
        // Reached in either flow, so it is in neither list. There is nothing to go back to, so back
        // asks before leaving, as the close action does.
        this == CardReaderRoute.EID_BLOCKED -> CardReaderBackBehavior.CONFIRM_CANCEL
        // A detour of the PIN change after the CAN, which the card has already taken.
        this == CardReaderRoute.LAST_TRY_PIN -> CardReaderBackBehavior.DISABLED
        else -> CardReaderBackBehavior.EXIT_TO_DASHBOARD
    },
)
