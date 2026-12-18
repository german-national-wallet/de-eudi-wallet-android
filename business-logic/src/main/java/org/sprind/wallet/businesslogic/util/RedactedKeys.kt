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

package org.sprind.wallet.businesslogic.util

import android.util.Log
import eu.europa.ec.businesslogic.BuildConfig

/**
 * Decides which header names, body fields and query parameters have their value replaced before
 * a log line is written or exported. Shared by the network log and the telemetry interceptor, so
 * they cannot drift.
 *
 * Known secrets ([isSecret]) are hidden everywhere. What leaves the device ([isRedactedForExport])
 * shows only the keys on the architecture allowlist, so a new field (credential data, PID claims,
 * tokens) stays hidden until it is explicitly allowed. The on-device network log ([isRedacted])
 * follows the export rule on staging and production and hides only the known secrets on dev and
 * sandbox, to keep debugging possible.
 */
object RedactedKeys {

    const val REDACTED = "REDACTED"

    fun isRedacted(key: String, flavor: String = BuildConfig.FLAVOR): Boolean = when (flavor) {
        BuildConfig.FLAVOR_NAME_DEV, BuildConfig.FLAVOR_NAME_SANDBOX -> isSecret(key)
        else -> isRedactedForExport(key)
    }

    fun isRedactedForExport(key: String): Boolean = isSecret(key) || key.lowercase() !in ALLOWED_KEYS

    /** A credential, token or signature off the allowlist: its whole value is hidden, objects included. */
    fun isSecret(key: String): Boolean = key.lowercase() in SECRET_KEYS

    /**
     * The lowest [Log] priority of a library's log (wallet-core) that goes into a diagnostic report:
     * info on dev and sandbox, warnings and errors only on staging and production. wallet-core has
     * no warning level, so its records are errors only there.
     */
    fun minimumLibraryLogPriority(flavor: String = BuildConfig.FLAVOR): Int = when (flavor) {
        BuildConfig.FLAVOR_NAME_DEV, BuildConfig.FLAVOR_NAME_SANDBOX -> Log.INFO
        else -> Log.WARN
    }

    /**
     * A free-text log line as it goes into a diagnostic report. Staging and production reduce URLs
     * to their host and replace tokens, credentials and long IDs (32 or more characters with a
     * digit) with [REDACTED]; dev and sandbox keep the line as it is.
     */
    fun redactedFreeText(text: String, flavor: String = BuildConfig.FLAVOR): String = when (flavor) {
        BuildConfig.FLAVOR_NAME_DEV, BuildConfig.FLAVOR_NAME_SANDBOX -> text
        else -> FREE_TEXT_RULES.fold(text) { redacted, (pattern, replacement) ->
            pattern.replace(redacted, replacement)
        }
    }

    private val FREE_TEXT_RULES = listOf(
        Regex("""(https?://[^/\s?#"')]+)[^\s"')]*""") to "\$1/$REDACTED",
        Regex("""(?=[A-Za-z0-9+/=_-]*[0-9])[A-Za-z0-9+/=_-]{32,}""") to REDACTED,
    )

    internal val SECRET_KEYS: Set<String> = setOf(
        "X-Auth-Token",
        "Signature-Input",
        "Signature",
        "rwsca-pin-session-token",
        "apiKey",
        "Authorization",
        "Proxy-Authorization",
        "WWW-Authenticate",
        "DPoP",
        "DPoP-Nonce",
        "OAuth-Client-Attestation",
        "OAuth-Client-Attestation-PoP",
        "Location",
        "Cookie",
        "Set-Cookie",
        "access_token",
        "refresh_token",
        "c_nonce",
        "pp_c_nonce",
        "credential",
        "credentials",
        "rwsca_pin_session_token",
        "rwscd_key_binding_signature",
        "rwsca_wi_wrapped_prvk",
        "rwsca_wte",
        "pap_devicecheck_assertion",
        "pre-authorized_code",
        "tx_code",
        "code",
        "code_verifier",
        "wi_rasp_response",
        "wpb_wia",
        "wpb_wi_revocation_code",
        "proof",
        "proofs",
    ).map { it.lowercase() }.toSet()

    // The architecture allowlist, the same as iOS.
    private val MDVM_KEYS = listOf(
        "auth-challenge",
        "mdvm_auth_challenge",
        "mdvm_rasp_challenge",
        "wi_rasp_kid",
        "wi_rasp_symk_kid",
        "mdvm_wi_id",
        "mdvm-wi-id",
        "wi_mdvm_auth_pubk",
        "wi_mdvm_reattest_pubk",
        "wi_android_key_attestation",
        "wi_platform_attestation_challenge",
        "wi_devicecheck_pubk",
        "mpp_devicecheck_attestation",
        "pap_devicecheck_attestation",
        "wi_mdvm_register_pop",
        "wi_mdvm_auth_pop",
        "wi_device_class",
        "mdvm_token",
        "mdvm-token",
    )

    private val WPB_KEYS = listOf(
        "wpb_auth_challenge",
        "wpb_wi_id",
        "wpb-wi-id",
        "wi_wpb_enc_pubk",
    )

    private val RWSCA_KEYS = listOf(
        "rwsca_auth_challenge",
        "rwsca_account_id",
        "rwsca-account-id",
        "rwsca_pin_enc_pubk",
        "rwsca_pin_retry_counter",
        "rwsca_wi_enc_pubk",
        "wi_rwsca_enc_pubk",
    )

    private val PNS_KEYS = listOf(
        "pns_auth_challenge",
    )

    private val ISSUANCE_KEYS = listOf(
        "pp_meta_data",
        "ep_meta_data",
        "pp_access_cert",
        "ep_access_cert",
        "pp_registration_cert",
        "ep_registration_cert",
        "wpb_client_id",
        "wpb_redirect_uri",
        "client_id",
    )

    private val PRESENTATION_KEYS = listOf(
        "rp_access_cert",
        "rp_registration_cert",
        "rp_client_id",
        "rp_dcql_query",
        "dcql_query",
    )

    private val NON_ASSET_KEYS = listOf(
        "content-type",
        "content-length",
        "accept",
        "date",
        "retry-after",
        "traceparent",
        "error",
        "trace_id",
        "number_of_keys",
    )

    internal val ALLOWED_KEYS: Set<String> = (
        MDVM_KEYS + WPB_KEYS + RWSCA_KEYS + PNS_KEYS + ISSUANCE_KEYS + PRESENTATION_KEYS + NON_ASSET_KEYS
        ).map { it.lowercase() }.toSet()
}
