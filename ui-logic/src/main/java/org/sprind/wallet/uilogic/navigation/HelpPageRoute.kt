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

package org.sprind.wallet.uilogic.navigation

import androidx.compose.ui.res.stringResource
import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import androidx.navigation.toRoute
import eu.europa.ec.resourceslogic.R
import kotlinx.serialization.Serializable
import org.sprind.wallet.uilogic.component.WebPageScreen

/**
 * Route to the help page a "?" button opens. Lives here rather than in a feature, so any feature
 * can open it without depending on another one.
 *
 * @property url the page to read, already resolved for the app's language.
 */
@Serializable
data class HelpPageRoute(val url: String)

fun NavGraphBuilder.helpPageGraph(navController: NavController) {
    composable<HelpPageRoute> { backStackEntry ->
        WebPageScreen(
            url = backStackEntry.toRoute<HelpPageRoute>().url,
            onBack = { navController.popBackStack() },
            title = stringResource(R.string.settings_faq_title),
        )
    }
}