/*
 * Copyright (c) 2023 European Commission
 *
 * Licensed under the EUPL, Version 1.2 or - as soon they will be approved by the European
 * Commission - subsequent versions of the EUPL (the "Licence"); You may not use this work
 * except in compliance with the Licence.
 *
 * You may obtain a copy of the Licence at:
 * https://joinup.ec.europa.eu/software/page/eupl
 *
 * Unless required by applicable law or agreed to in writing, software distributed under
 * the Licence is distributed on an "AS IS" basis, WITHOUT WARRANTIES OR CONDITIONS OF
 * ANY KIND, either express or implied. See the Licence for the specific language
 * governing permissions and limitations under the Licence.
 */

package eu.europa.ec.uilogic.navigation.helper

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.core.os.bundleOf
import androidx.navigation.NavController
import eu.europa.ec.businesslogic.util.safeLet
import eu.europa.ec.corelogic.util.CoreActions
import eu.europa.ec.uilogic.BuildConfig
import eu.europa.ec.uilogic.extension.openUrl
import eu.europa.ec.uilogic.navigation.IssuanceScreens
import eu.europa.ec.uilogic.navigation.PresentationScreens
import eu.europa.ec.uilogic.navigation.Screen

fun <T> generateComposableArguments(arguments: Map<String, T>): String {
    if (arguments.isEmpty()) return ""
    return StringBuilder().apply {
        append("?")
        arguments.onEachIndexed { index, entry ->
            if (index > 0) {
                append("&")
            }
            append("${entry.key}=${entry.value}")
        }
    }.toString()
}

fun generateComposableNavigationLink(screen: Screen, arguments: String): String =
    generateComposableNavigationLink(screen.screenName, arguments)

fun generateComposableNavigationLink(screen: String, arguments: String): String =
    "${screen}$arguments"

fun hasDeepLink(deepLinkUri: Uri?): DeepLinkAction? {
    return safeLet(
        deepLinkUri,
        deepLinkUri?.scheme
    ) { uri, scheme ->
        DeepLinkAction(link = uri, type = DeepLinkType.parse(scheme, uri.path, uri.host))
    }
}

fun handleDeepLinkAction(
    navController: NavController,
    uri: Uri,
    arguments: String? = null
) {
    hasDeepLink(uri)?.let { action ->
        handleDeepLinkAction(navController, action, arguments)
    }
}

fun handleDeepLinkAction(
    navController: NavController,
    action: DeepLinkAction,
    arguments: String? = null
) {
    val screen: Screen

    when (action.type) {
        DeepLinkType.OPENID4VP -> {
            screen = PresentationScreens.PresentationRequest
        }

        DeepLinkType.CREDENTIAL_OFFER -> {
            screen = IssuanceScreens.DocumentOffer
        }

        DeepLinkType.ISSUANCE -> {
            notify(
                navController.context,
                CoreActions.VCI_RESUME_ACTION,
                bundleOf(Pair("uri", action.link.toString()))
            )
            return
        }

        DeepLinkType.EXTERNAL -> {
            navController.context.openUrl(action.link)
            return
        }

        DeepLinkType.DYNAMIC_PRESENTATION -> {
            notify(
                navController.context,
                CoreActions.VCI_DYNAMIC_PRESENTATION,
                bundleOf(Pair("uri", action.link.toString()))
            )
            return
        }


    }

    val navigationLink = arguments?.let {
        generateComposableNavigationLink(
            screen = screen,
            arguments = arguments
        )
    } ?: screen.screenRoute

    navController.navigate(navigationLink) {
        popUpTo(screen.screenRoute) { inclusive = true }
    }
}

data class DeepLinkAction(val link: Uri, val type: DeepLinkType)

/**
 * @param schemas the schemes the wallet recognises as this type.
 * @param path the path the wallet recognises as this type, when the scheme alone is not enough.
 * @param host the host the wallet recognises as this type, when the scheme alone is not enough.
 * @param isAcceptedFromOtherApps whether the wallet acts on a link of this type when another app
 * sends it in. Types default to being ignored on intake: a type is only acted upon once the wallet
 * owns a scheme for it, so [EXTERNAL] - which is what every unrecognised scheme parses to - and
 * [DYNAMIC_PRESENTATION] - which the wallet only ever derives itself - stay inert.
 */
enum class DeepLinkType(
    val schemas: List<String>,
    val path: String? = null,
    val host: String? = null,
    val isAcceptedFromOtherApps: Boolean = false
) {

    OPENID4VP(
        schemas = listOf(
            BuildConfig.OPENID4VP_SCHEME,
            BuildConfig.EUDI_OPENID4VP_SCHEME,
            BuildConfig.MDOC_OPENID4VP_SCHEME,
            BuildConfig.HAIP_OPENID4VP_SCHEME
        ),
        isAcceptedFromOtherApps = true
    ),
    CREDENTIAL_OFFER(
        schemas = listOf(
            BuildConfig.CREDENTIAL_OFFER_SCHEME,
            BuildConfig.CREDENTIAL_OFFER_HAIP_SCHEME
        ),
        isAcceptedFromOtherApps = true
    ),
    ISSUANCE(
        schemas = listOf(BuildConfig.ISSUE_AUTHORIZATION_SCHEME),
        path = BuildConfig.ISSUE_AUTHORIZATION_PATH,
        host = BuildConfig.ISSUE_AUTHORIZATION_HOST,
        isAcceptedFromOtherApps = true
    ),
    EXTERNAL(
        emptyList()
    ),
    DYNAMIC_PRESENTATION(
        emptyList()
    );

    companion object {
        fun parse(scheme: String, path: String? = null, host: String? = null): DeepLinkType = when {

            OPENID4VP.schemas.contains(scheme) -> {
                OPENID4VP
            }

            CREDENTIAL_OFFER.schemas.contains(scheme) -> {
                CREDENTIAL_OFFER
            }

            // Intent filters match hosts case-insensitively; a near miss would reach EXTERNAL
            // and open the browser with the authorization code attached.
            ISSUANCE.schemas.contains(scheme) &&
                host?.lowercase() == ISSUANCE.host &&
                path?.trimEnd('/') == ISSUANCE.path -> {
                ISSUANCE
            }

            else -> EXTERNAL
        }
    }
}

private fun notify(context: Context, action: String, bundle: Bundle? = null) {
    Intent().also { intent ->
        intent.action = action
        // The resume broadcast carries the authorization code: keep it inside the app.
        intent.setPackage(context.packageName)
        bundle?.let { intent.putExtras(it) }
        context.sendBroadcast(intent)
    }
}