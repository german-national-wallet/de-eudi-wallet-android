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

package org.sprind.wallet.businesslogic.config

import eu.europa.ec.resourceslogic.R

/**
 * The MDVM subCAs that backend response signatures (RFC 9421, `Signature-Cert-Chain`) must chain up to:
 * "German National Wallet Internal MDVM Test 01".
 */
val responseSigningTrustAnchors = intArrayOf(
    R.raw.german_national_wallet_internal_mdvm_test_01,
)

/**
 * The certificate-policy OID that the signing certificate of each backend service carries in the MDVM
 * test PKI, by the label it signs responses under. The signing certificate must list its label's OID:
 * all services share the subCA above, so the OID tells them apart.
 */
val responseSigningPolicyOids = mapOf(
    "mdvm-resp-sig" to "1.3.6.1.4.1.66404.2.2.0.1.1.1.2",
    "rwsca-resp-sig" to "1.3.6.1.4.1.66404.2.2.0.1.1.1.3",
    "wpb-resp-sig" to "1.3.6.1.4.1.66404.2.2.0.1.1.1.4",
)
