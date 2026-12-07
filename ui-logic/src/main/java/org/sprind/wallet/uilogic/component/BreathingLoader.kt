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

package org.sprind.wallet.uilogic.component

import android.animation.ValueAnimator
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import eu.europa.ec.resourceslogic.theme.values.ThemeColors
import eu.europa.ec.uilogic.component.preview.PreviewTheme
import eu.europa.ec.uilogic.component.preview.ThemeModeWithGermanAndEnglishPreviews
import eu.europa.ec.uilogic.component.utils.SPACING_LARGE
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/** End states carry the [description] TalkBack announces when the ring lands on its glyph. */
sealed interface BreathingLoaderState {
    data object Loading : BreathingLoaderState
    data class Success(val description: String) : BreathingLoaderState
    data class Error(val description: String) : BreathingLoaderState
}

private enum class Ending { CHECK, CROSS }

/**
 * The app-wide loading ring from the motion styleguide (06 Loading & Progress): a spinning,
 * breathing head over a light track, ending in a check or a cross. Switching state keeps the
 * track and snaps the head out, so the glyph lands inside the same ring without a restart.
 *
 * While loading the ring is an indeterminate progress bar; the end state's description is
 * announced through a polite live region.
 */
@Composable
fun BreathingLoader(
    modifier: Modifier = Modifier,
    state: BreathingLoaderState = BreathingLoaderState.Loading,
    size: Dp = LOADER_SIZE,
) {
    val reduceMotion = rememberReduceMotion()
    val trackColor = ThemeColors.loaderTrack
    val headColor = ThemeColors.loaderHead
    val errorColor = ThemeColors.loaderError

    val trackAlpha = remember { Animatable(if (reduceMotion) 1f else 0f) }
    LaunchedEffect(Unit) {
        trackAlpha.animateTo(1f, tween(TRACK_FADE_IN_MS, easing = LinearEasing))
    }

    val glyph = when (state) {
        BreathingLoaderState.Loading -> null
        is BreathingLoaderState.Success -> Ending.CHECK
        is BreathingLoaderState.Error -> Ending.CROSS
    }
    val glyphScale = remember { Animatable(GLYPH_SCALE_START) }
    val glyphAlpha = remember { Animatable(0f) }
    LaunchedEffect(glyph) {
        if (glyph == null) {
            glyphScale.snapTo(GLYPH_SCALE_START)
            glyphAlpha.snapTo(0f)
        } else if (reduceMotion) {
            glyphScale.snapTo(1f)
            glyphAlpha.snapTo(1f)
        } else {
            launchGlyphPop(glyphScale, glyphAlpha)
        }
    }

    val head = if (glyph == null && !reduceMotion) rememberHeadMotion() else null

    val semanticsModifier = Modifier.clearAndSetSemantics {
        liveRegion = LiveRegionMode.Polite
        when (state) {
            BreathingLoaderState.Loading ->
                progressBarRangeInfo = ProgressBarRangeInfo.Indeterminate
            is BreathingLoaderState.Success -> contentDescription = state.description
            is BreathingLoaderState.Error -> contentDescription = state.description
        }
    }

    Canvas(modifier = modifier.size(size).then(semanticsModifier)) {
        val unit = this.size.width / RING_VIEWBOX
        val ringColor = if (glyph == Ending.CROSS) errorColor else trackColor
        drawRing(color = ringColor.copy(alpha = trackAlpha.value), unit = unit)

        head?.let { (rotation, dash) ->
            drawRing(
                color = headColor,
                unit = unit,
                startAngle = rotation.value,
                sweepAngle = dash.value / PATH_LENGTH * FULL_TURN,
            )
        }

        if (glyph != null) {
            scale(glyphScale.value) {
                drawGlyph(
                    path = if (glyph == Ending.CHECK) CHECK_PATH else CROSS_PATH,
                    color = (if (glyph == Ending.CHECK) trackColor else errorColor)
                        .copy(alpha = glyphAlpha.value),
                )
            }
        }
    }
}

private data class HeadMotion(val rotation: State<Float>, val dash: State<Float>)

/** Rotation and breath run on unrelated periods on purpose, so the head never settles. */
@Composable
private fun rememberHeadMotion(): HeadMotion {
    val transition = rememberInfiniteTransition(label = "breathingLoaderHead")
    val rotation = transition.animateFloat(
        initialValue = 0f,
        targetValue = FULL_TURN,
        animationSpec = infiniteRepeatable(tween(ROTATION_MS, easing = LinearEasing)),
        label = "rotation",
    )
    val dash = transition.animateFloat(
        initialValue = DASH_MIN,
        targetValue = DASH_MAX,
        animationSpec = infiniteRepeatable(
            animation = tween(BREATH_MS / 2, easing = BREATH_EASING),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "breath",
    )
    return HeadMotion(rotation, dash)
}

private suspend fun launchGlyphPop(scale: Animatable<Float, *>, alpha: Animatable<Float, *>) {
    coroutineScope {
        launch {
            scale.animateTo(
                targetValue = 1f,
                animationSpec = keyframes {
                    durationMillis = GLYPH_SETTLE_MS
                    GLYPH_SCALE_START at 0 using FastOutSlowInEasing
                    GLYPH_SCALE_OVERSHOOT at GLYPH_IN_MS using FastOutSlowInEasing
                },
            )
        }
        launch { alpha.animateTo(1f, tween(GLYPH_IN_MS, easing = FastOutSlowInEasing)) }
    }
}

private fun DrawScope.drawRing(
    color: Color,
    unit: Float,
    startAngle: Float = 0f,
    sweepAngle: Float = FULL_TURN,
) {
    val radius = RING_RADIUS * unit
    val center = RING_VIEWBOX / 2 * unit
    drawArc(
        color = color,
        startAngle = startAngle,
        sweepAngle = sweepAngle,
        useCenter = false,
        topLeft = Offset(center - radius, center - radius),
        size = Size(radius * 2, radius * 2),
        style = Stroke(width = RING_STROKE * unit, cap = StrokeCap.Round),
    )
}

private fun DrawScope.drawGlyph(path: List<Offset>, color: Color) {
    val unit = size.width / GLYPH_VIEWBOX
    val glyphPath = Path().apply {
        moveTo(path.first().x * unit, path.first().y * unit)
        path.drop(1).forEach { lineTo(it.x * unit, it.y * unit) }
        close()
    }
    drawPath(glyphPath, color)
}

/**
 * "Remove animations" in the accessibility settings zeroes the animator scale. Toggling it doesn't
 * recreate the activity, so the setting is observed rather than read once.
 */
@Composable
private fun rememberReduceMotion(): Boolean {
    val resolver = LocalContext.current.contentResolver
    var reduceMotion by remember { mutableStateOf(!ValueAnimator.areAnimatorsEnabled()) }
    DisposableEffect(resolver) {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                // Read the setting itself: the animator scale may not be updated yet.
                reduceMotion = Settings.Global.getFloat(
                    resolver,
                    Settings.Global.ANIMATOR_DURATION_SCALE,
                    1f,
                ) == 0f
            }
        }
        resolver.registerContentObserver(
            Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE),
            false,
            observer,
        )
        onDispose { resolver.unregisterContentObserver(observer) }
    }
    return reduceMotion
}

private val LOADER_SIZE = 48.dp

private const val RING_VIEWBOX = 48f
private const val RING_RADIUS = 22f
private const val RING_STROKE = 4f
private const val PATH_LENGTH = 138f
private const val DASH_MIN = 20f
private const val DASH_MAX = 60f
private const val FULL_TURN = 360f
private const val GLYPH_VIEWBOX = 64f

private const val ROTATION_MS = 1150
private const val BREATH_MS = 3150
private const val TRACK_FADE_IN_MS = 280
private const val GLYPH_IN_MS = 210
private const val GLYPH_SETTLE_MS = 490
private const val GLYPH_SCALE_START = 0.7f
private const val GLYPH_SCALE_OVERSHOOT = 1.04f
private val BREATH_EASING = CubicBezierEasing(0.42f, 0f, 0.58f, 1f)

private val CHECK_PATH = listOf(
    Offset(28f, 43.111f),
    Offset(17.859f, 32.967f),
    Offset(20.967f, 29.859f),
    Offset(28f, 36.889f),
    Offset(43.029f, 21.859f),
    Offset(46.141f, 24.971f),
)

private val CROSS_PATH = listOf(
    Offset(44.996f, 22.116f),
    Offset(35.112f, 32f),
    Offset(44.996f, 41.884f),
    Offset(41.884f, 44.996f),
    Offset(32f, 35.112f),
    Offset(22.116f, 44.996f),
    Offset(19.004f, 41.884f),
    Offset(28.888f, 32f),
    Offset(19.004f, 22.116f),
    Offset(22.116f, 19.004f),
    Offset(32f, 28.888f),
    Offset(41.884f, 19.004f),
)

@ThemeModeWithGermanAndEnglishPreviews
@Composable
private fun BreathingLoaderPreview() {
    PreviewTheme {
        Row(horizontalArrangement = Arrangement.spacedBy(SPACING_LARGE.dp)) {
            listOf(
                BreathingLoaderState.Loading,
                BreathingLoaderState.Success("Done"),
                BreathingLoaderState.Error("Failed"),
            ).forEach { BreathingLoader(state = it) }
        }
    }
}