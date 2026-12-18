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

package org.sprind.wallet.networklogic.common

import org.junit.Assert.assertEquals
import org.junit.Test
import org.sprind.wallet.networklogic.mdvm.api.DoubleSigningMdvmApi
import org.sprind.wallet.networklogic.mdvm.api.MdvmApi
import org.sprind.wallet.networklogic.mdvm.api.SigningMdvmApi
import org.sprind.wallet.networklogic.pushnotifications.api.PushNotificationsApi
import org.sprind.wallet.networklogic.pushnotifications.api.SigningPushNotificationsApi
import org.sprind.wallet.networklogic.rwsca.api.DoubleSigningRwscaApi
import org.sprind.wallet.networklogic.rwsca.api.RwscaApi
import org.sprind.wallet.networklogic.rwsca.api.SigningRwscaApi
import org.sprind.wallet.networklogic.walletbackend.api.DoubleSigningWalletApi
import org.sprind.wallet.networklogic.walletbackend.api.SigningWalletApi
import org.sprind.wallet.networklogic.walletbackend.api.WalletApi

/**
 * Pins which backend endpoints have their responses verified, and how: the backend signs exactly
 * these, so a missing or extra annotation, or a wrong label, would accept unsigned responses or
 * reject every real one.
 */
class SignedEndpointsTest {

    private data class Signing(val label: String, val useAuthChallenge: Boolean)

    @Test
    fun `exactly the endpoints the backend signs verify their responses`() {
        val actual = WALLET_BACKEND_APIS.flatMap { api ->
            api.declaredMethods.mapNotNull { method ->
                method.getAnnotation(SignedResponse::class.java)?.let {
                    "${api.simpleName}.${method.name}" to Signing(it.label, it.useAuthChallenge)
                }
            }
        }.toMap()

        assertEquals(EXPECTED, actual)
    }

    private companion object {
        // Every Retrofit interface of the wallet backend.
        val WALLET_BACKEND_APIS = listOf(
            MdvmApi::class.java,
            SigningMdvmApi::class.java,
            DoubleSigningMdvmApi::class.java,
            RwscaApi::class.java,
            SigningRwscaApi::class.java,
            DoubleSigningRwscaApi::class.java,
            WalletApi::class.java,
            SigningWalletApi::class.java,
            DoubleSigningWalletApi::class.java,
            PushNotificationsApi::class.java,
            SigningPushNotificationsApi::class.java,
        )

        // WD-5531 / WD-5405: exactly the endpoints wallet-backend marks @SignedResponse. Unsigned: the
        // responses whose content is already a signed JWT (/v1/wpb/attestation, MDVM challenge and register).
        val EXPECTED = mapOf(
            "RwscaApi.wiMetaData" to Signing("rwsca-resp-sig", useAuthChallenge = false),
            "DoubleSigningRwscaApi.initializePinAndStartPinSession" to Signing("rwsca-resp-sig", useAuthChallenge = true),
            "DoubleSigningRwscaApi.startPinSession" to Signing("rwsca-resp-sig", useAuthChallenge = true),
            "SigningWalletApi.register" to Signing("wpb-resp-sig", useAuthChallenge = true),
            "DoubleSigningMdvmApi.renewal" to Signing("mdvm-resp-sig", useAuthChallenge = true),
        )
    }
}
