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

package org.sprind.wallet.commonfeature.ui.relyingpartydetails

import kotlinx.serialization.Serializable
import org.sprind.wallet.corelogic.model.ProviderInfo

/**
 * The relying party's service details (WD-5511), and the navigation route to them: so only types
 * Navigation carries without a custom NavType.
 */
@Serializable
data class RelyingPartyDetails(
    /** The relying party's name as the request screen shows it, which titles the screen. */
    val title: String,
    /** The rows, as the relying party's validated registration certificate states them. */
    val name: String = "",
    val country: String = "",
    val identifier: String = "",
    /**
     * Where "Report suspicious activity" sends the user: the supervisory authority the certificate
     * names. Without one there is no report button; there is no default authority.
     */
    val supervisoryAuthorityUri: String? = null,
) {
    companion object {

        /**
         * The details the request screen opens: titled with its [title], the rows from its
         * certificate's [provider] when there is one, and its own [reportUri], which a certificate
         * that names no one (no [provider]) still carries.
         */
        fun of(title: String, provider: ProviderInfo?, reportUri: String?) = RelyingPartyDetails(
            title = title,
            name = provider?.name ?: title,
            country = provider?.country.orEmpty(),
            identifier = provider?.identifier.orEmpty(),
            supervisoryAuthorityUri = reportUri,
        )
    }
}
