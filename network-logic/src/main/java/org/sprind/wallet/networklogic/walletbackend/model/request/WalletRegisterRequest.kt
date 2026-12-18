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

package org.sprind.wallet.networklogic.walletbackend.model.request

import com.google.gson.annotations.SerializedName

/**
 * @property walletInstanceEncryptionPublicKey Standard Base64 of the DER SubjectPublicKeyInfo of an
 *   ephemeral P-256 key, to which the WPB encrypts the revocation code in the response.
 */
data class WalletRegisterRequest(
    @SerializedName("wi_wpb_enc_pubk")
    val walletInstanceEncryptionPublicKey: String,
)
