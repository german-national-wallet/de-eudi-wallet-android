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

package org.sprind.wallet.corelogic.presentationerror

import java.net.URI

/**
 * The verifier answered our response, or our refusal of its request, with an error.
 *
 * Raised from `TransferEvent.Rejected`, which wallet-core reports for both. [PresentationErrorMapper]
 * classifies it as `RELYING_PARTY_REJECTED`.
 *
 * @property redirectUri where the verifier asked to send the user afterwards, if it did.
 */
class VerifierRejectedException(val redirectUri: URI? = null) : Exception(MESSAGE) {
    companion object {
        const val MESSAGE = "Verifier rejected the response"
    }
}
