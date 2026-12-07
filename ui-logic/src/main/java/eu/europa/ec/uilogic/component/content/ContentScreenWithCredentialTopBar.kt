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

package eu.europa.ec.uilogic.component.content

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import eu.europa.ec.resourceslogic.R
import eu.europa.ec.resourceslogic.theme.values.ThemeColors
import eu.europa.ec.uilogic.component.AppIcons
import eu.europa.ec.uilogic.component.preview.PreviewTheme
import eu.europa.ec.uilogic.component.preview.ThemeModeWithGermanAndEnglishPreviews
import eu.europa.ec.uilogic.component.utils.BORDER_STROKE_1
import eu.europa.ec.uilogic.component.utils.NAVIGATION_ICON_BOX_SIZE
import eu.europa.ec.uilogic.component.utils.SIZE_MEDIUM_LARGE
import eu.europa.ec.uilogic.component.utils.SPACING_LARGE
import eu.europa.ec.uilogic.component.utils.SPACING_MEDIUM
import eu.europa.ec.uilogic.component.utils.SPACING_SMALL
import eu.europa.ec.uilogic.component.wrap.WrapAsyncImage
import eu.europa.ec.uilogic.component.wrap.WrapIcon
import eu.europa.ec.uilogic.extension.throttledClickable

/** What sits at the right end of the credential's name card. */
sealed interface ContentCredentialTopBarBrand {

    /** The PID's: the federal eagle. */
    data object FederalEagle : ContentCredentialTopBarBrand

    /**
     * Another credential's: the issuer's [logoUri] on a panel in the issuer's [issuerColor], which also
     * fills the header when the issuer has no background image.
     */
    data class Issuer(val logoUri: String?, val issuerColor: Color) : ContentCredentialTopBarBrand
}

/**
 * The header of a credential's detail screen: a picture with the back button over it and, over the
 * picture's lower end, a card with the credential's [title] and its issuer ([subtitle]).
 *
 * By default, the picture is the PID pattern. Other credentials pass the issuer's
 * [backgroundImageUri], or the color of its [brand] when it has no image.
 */
data class ContentCredentialTopBarConfig(
    val title: String,
    val onBackIconPress: () -> Unit,
    val subtitle: String? = null,
    val brand: ContentCredentialTopBarBrand = ContentCredentialTopBarBrand.FederalEagle,
    val backgroundImageUri: String? = null,
)

/**
 * A credential's detail screen: the header with the back button over it, then the [bodyContent], and
 * the [stickyBottom] at the bottom.
 */
@Composable
fun ContentScreenWithCredentialTopBar(
    contentCredentialTopBarConfig: ContentCredentialTopBarConfig,
    isLoading: Boolean = false,
    onBack: (() -> Unit)? = null,
    stickyBottom: @Composable ((PaddingValues) -> Unit)? = null,
    contentErrorConfig: ContentErrorConfig? = null,
    bodyContent: @Composable ColumnScope.() -> Unit,
) {
    ContentScreen(
        isLoading = isLoading,
        navigatableAction = ScreenNavigateAction.NONE,
        onBack = onBack,
        contentErrorConfig = contentErrorConfig,
        stickyBottom = stickyBottom,
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            Column(modifier = Modifier.fillMaxSize()) {
                CredentialHeader(contentCredentialTopBarConfig)
                bodyContent()
            }
            BackButton(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()),
                onClick = contentCredentialTopBarConfig.onBackIconPress,
            )
        }
    }
}

@Composable
private fun CredentialHeader(config: ContentCredentialTopBarConfig) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(CREDENTIAL_TOP_BAR_ASPECT_RATIO)
    ) {
        TopBarPicture(config)
        NameCard(
            modifier = Modifier.align(Alignment.BottomStart),
            config = config,
        )
    }
}

@Composable
private fun TopBarPicture(config: ContentCredentialTopBarConfig) {
    when {
        config.backgroundImageUri != null -> WrapAsyncImage(
            source = config.backgroundImageUri,
            contentDescription = null,
            modifier = Modifier.fillMaxSize(),
            contentScale = ContentScale.Crop,
            alignment = Alignment.CenterStart,
        )

        config.brand is ContentCredentialTopBarBrand.Issuer -> Box(
            modifier = Modifier
                .fillMaxSize()
                .background(config.brand.issuerColor)
        )

        else -> Image(
            modifier = Modifier.fillMaxSize(),
            painter = painterResource(id = R.drawable.pid_background),
            contentDescription = null,
            contentScale = ContentScale.Crop,
        )
    }
}

/**
 * A round button that stays legible on top of any picture. The circle is 40dp, the touch target 48dp,
 * and a double tap goes through once, so the screen is not popped twice.
 */
@Composable
private fun BackButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .padding(horizontal = SPACING_SMALL.dp)
            .minimumInteractiveComponentSize()
            .size(NAVIGATION_ICON_BOX_SIZE.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.tertiaryContainer)
            .border(BORDER_STROKE_1.dp, ThemeColors.tertiaryOutline, CircleShape)
            .throttledClickable(
                onClick = onClick,
                role = Role.Button,
            ),
        contentAlignment = Alignment.Center,
    ) {
        WrapIcon(
            iconData = AppIcons.ArrowBack,
            customTint = MaterialTheme.colorScheme.onSurface,
        )
    }
}

@Composable
private fun NameCard(
    config: ContentCredentialTopBarConfig,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(topStart = SPACING_LARGE.dp, topEnd = SPACING_LARGE.dp)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(NAME_CARD_HEIGHT.dp)
            .clip(shape)
            .background(MaterialTheme.colorScheme.surface)
            .border(BORDER_STROKE_1.dp, MaterialTheme.colorScheme.outlineVariant, shape),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = SPACING_MEDIUM.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = config.title,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
            config.subtitle?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        CredentialBrandLogo(config.brand)
    }
}

/**
 * The [brand] at the trailing edge of a credential's name card, filling its height: the PID's eagle, or
 * the issuer's logo on a panel in the issuer's color. Shared by every place that names a credential in
 * this style, so the credential reads the same wherever it is shown.
 */
@Composable
fun CredentialBrandLogo(brand: ContentCredentialTopBarBrand) {
    when (brand) {
        ContentCredentialTopBarBrand.FederalEagle -> Box(
            modifier = Modifier.fillMaxHeight(),
            contentAlignment = Alignment.Center,
        ) {
            Image(
                modifier = Modifier
                    .padding(end = SIZE_MEDIUM_LARGE.dp)
                    .size(EAGLE_SIZE.dp),
                painter = painterResource(id = R.drawable.pid_card_eagle),
                contentDescription = null,
            )
        }

        is ContentCredentialTopBarBrand.Issuer -> Box(
            modifier = Modifier
                .width(ISSUER_PANEL_WIDTH.dp)
                .fillMaxHeight()
                .background(brand.issuerColor)
                .padding(horizontal = LOGO_HORIZONTAL_PADDING.dp, vertical = SPACING_SMALL.dp),
            contentAlignment = Alignment.TopCenter,
        ) {
            brand.logoUri?.let { uri ->
                WrapAsyncImage(
                    source = uri,
                    contentDescription = null,
                    modifier = Modifier.sizeIn(
                        maxWidth = ISSUER_LOGO_MAX_WIDTH.dp,
                        maxHeight = ISSUER_LOGO_MAX_HEIGHT.dp,
                    ),
                    contentScale = ContentScale.Fit,
                )
            }
        }
    }
}

private const val NAME_CARD_HEIGHT = 78
private const val EAGLE_SIZE = 68
private const val LOGO_HORIZONTAL_PADDING = 14
private const val ISSUER_PANEL_WIDTH = 109
private const val ISSUER_LOGO_MAX_WIDTH = 80
private const val ISSUER_LOGO_MAX_HEIGHT = 60

/** The design's 360 x 285 header: the picture with the name card over its lower end. */
private const val CREDENTIAL_TOP_BAR_ASPECT_RATIO = 360f / 285f

@Composable
@ThemeModeWithGermanAndEnglishPreviews
private fun PidTopBarPreview() {
    PreviewTheme {
        ContentScreenWithCredentialTopBar(
            contentCredentialTopBarConfig = ContentCredentialTopBarConfig(
                title = stringResource(R.string.global_pid_credential_name),
                subtitle = stringResource(R.string.__variable_text_pid_credential_1_var_issuer_name),
                onBackIconPress = {},
            ),
        ) {}
    }
}

@Composable
@ThemeModeWithGermanAndEnglishPreviews
private fun IssuerTopBarPreview() {
    PreviewTheme {
        ContentScreenWithCredentialTopBar(
            contentCredentialTopBarConfig = ContentCredentialTopBarConfig(
                title = "Mitgliedskarte",
                subtitle = "VERS",
                onBackIconPress = {},
                brand = ContentCredentialTopBarBrand.Issuer(
                    logoUri = null,
                    issuerColor = Color(0xFFFFCD00),
                ),
            ),
        ) {}
    }
}
