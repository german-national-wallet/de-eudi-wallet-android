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
 * Back navigation behavior for one route inside a predefined card reader flow.
 */
enum class CardReaderBackBehavior {
    PREVIOUS_ROUTE,
    EXIT_TO_DASHBOARD,
    DISABLED,

    /** Asks, as the close action does, before the flow is left. */
    CONFIRM_CANCEL,
}

/**
 * Close navigation behavior for one route inside a predefined card reader flow.
 */
enum class CardReaderCloseBehavior {
    CANCEL_AND_EXIT_TO_DASHBOARD,
    NO_ACTION,
}

/**
 * Navigation metadata attached to one route in a flow definition.
 */
data class CardReaderNavigationPolicy(
    val backBehavior: CardReaderBackBehavior,
    val closeBehavior: CardReaderCloseBehavior = CardReaderCloseBehavior.CANCEL_AND_EXIT_TO_DASHBOARD,
)
