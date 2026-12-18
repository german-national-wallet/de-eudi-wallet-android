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

package org.sprind.wallet.commonfeature.util

/**
 * The link to open for a provider's [this]: over https when it has no scheme, unchanged for http,
 * https and mailto, and null for any other scheme, so a link from a certificate cannot launch
 * another app.
 */
fun String.toOpenableLink(): String? {
    val link = trim()
    if (link.isEmpty()) return null
    return when (URI_SCHEME.find(link)?.groupValues?.get(1)?.lowercase()) {
        null -> "https://$link"
        in OPENABLE_SCHEMES -> link
        else -> null
    }
}

/**
 * [toOpenableLink], narrowed to http and https: the links the system browser opens. A report target
 * must be one, since `openUrl` drops `mailto:` and a report button that leads nowhere is worse than
 * none.
 */
fun String.toOpenableWebLink(): String? =
    toOpenableLink()?.takeIf { it.substringBefore(':').lowercase() in WEB_SCHEMES }

// A port ("host:8080") is not a scheme.
private val URI_SCHEME = Regex("^([a-zA-Z][a-zA-Z0-9+.-]*):(?!\\d)")
private val OPENABLE_SCHEMES = setOf("https", "http", "mailto")
private val WEB_SCHEMES = setOf("https", "http")
