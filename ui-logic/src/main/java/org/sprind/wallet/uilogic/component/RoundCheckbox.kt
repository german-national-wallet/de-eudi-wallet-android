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

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import eu.europa.ec.resourceslogic.theme.values.ThemeColors
import eu.europa.ec.uilogic.component.AppIcons
import eu.europa.ec.uilogic.component.preview.PreviewTheme
import eu.europa.ec.uilogic.component.preview.ThemeModeWithGermanAndEnglishPreviews
import eu.europa.ec.uilogic.component.wrap.WrapIcon
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/**
 * The designs' round checkbox ("Checkboxes M&M"): an outlined circle that fills with the primary
 * container color and shows a checkmark once [checked].
 *
 * It only draws the mark and is hidden from the accessibility tree; use [RoundCheckboxRow], which
 * makes the whole row, label included, one checkbox for screen readers and keyboards.
 */
@Composable
fun RoundCheckbox(
    checked: Boolean,
    modifier: Modifier = Modifier,
) {
    val fillProgress = remember { Animatable(initialAnimatedValue(checked)) }
    val checkScale = remember { Animatable(initialAnimatedValue(checked)) }

    // Seeded from the live value so the first composition doesn't animate, and reassigned before
    // the cancellable animation so a canceled run (fast double tap) can't desync the guard.
    var previousChecked by remember { mutableStateOf(checked) }
    LaunchedEffect(checked) {
        val wasChecked = previousChecked
        previousChecked = checked
        if (wasChecked != checked) {
            animateCheckedChange(checked, fillProgress, checkScale)
        }
    }

    val fillColor = MaterialTheme.colorScheme.primaryContainer

    Box(
        modifier = modifier
            .size(CHECKBOX_SIZE)
            .clearForAccessibility(),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(MARK_SIZE)
                .clip(CircleShape)
                .drawBehind {
                    drawCircle(color = fillColor, radius = fillProgress.value * size.minDimension / 2f)
                }
                .border(width = BORDER_WIDTH, color = ThemeColors.primaryButtonOutline, shape = CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            if (checked) {
                WrapIcon(
                    iconData = AppIcons.Checkmark,
                    modifier = Modifier
                        .size(CHECK_SIZE)
                        .graphicsLayer {
                            scaleX = checkScale.value
                            scaleY = checkScale.value
                        },
                    customTint = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
        }
    }
}

private fun initialAnimatedValue(checked: Boolean): Float = if (checked) 1f else 0f

/**
 * The motion styleguide's checkbox pattern: a radial wash from the center, then the checkmark
 * scales in [CHECK_DELAY_MS] into it. Unchecking snaps back, like the PIN cells.
 */
private suspend fun animateCheckedChange(
    checked: Boolean,
    fillProgress: Animatable<Float, AnimationVector1D>,
    checkScale: Animatable<Float, AnimationVector1D>,
) {
    if (checked) {
        checkScale.snapTo(0f)
        coroutineScope {
            launch {
                fillProgress.animateTo(1f, tween(FILL_DURATION_MS, easing = CHECKBOX_EASING))
            }
            launch {
                // delayMillis, unlike a coroutine delay, follows the animator duration scale.
                checkScale.animateTo(
                    1f,
                    tween(CHECK_DURATION_MS, delayMillis = CHECK_DELAY_MS, easing = CHECKBOX_EASING),
                )
            }
        }
    } else {
        fillProgress.snapTo(0f)
        checkScale.snapTo(0f)
    }
}

/**
 * A [RoundCheckbox] followed by its label [content]. The whole row toggles the checkbox and is
 * exposed as a single checkbox, announced with the label and its checked state.
 *
 * Links inside the label (for example a `LinkAnnotation` in the text) stay separately reachable:
 * tapping them opens the link without toggling the checkbox.
 *
 * @param checked whether the checkbox is ticked.
 * @param onCheckedChange invoked with the new value when the row is toggled.
 */
@Composable
fun RoundCheckboxRow(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable RowScope.() -> Unit,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .toggleable(value = checked, onValueChange = onCheckedChange, role = Role.Checkbox),
        horizontalArrangement = Arrangement.Start,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RoundCheckbox(checked = checked)
        content()
    }
}

// The design component's footprint: the 26dp mark in an 11dp state layer and 4dp of padding.
private val CHECKBOX_SIZE = 56.dp
private val MARK_SIZE = 26.dp
private val BORDER_WIDTH = 1.5.dp
private val CHECK_SIZE = 24.dp

// Per the motion styleguide (01 Microinteractions, "Checkbox Animation").
private val CHECKBOX_EASING = CubicBezierEasing(0.42f, 0f, 0.58f, 1f)
private const val FILL_DURATION_MS = 360
private const val CHECK_DURATION_MS = 350
private const val CHECK_DELAY_MS = 126 // 35% of FILL_DURATION_MS

@ThemeModeWithGermanAndEnglishPreviews
@Composable
private fun RoundCheckboxRowPreview() {
    PreviewTheme {
        var checked by remember { mutableStateOf(true) }
        RoundCheckboxRow(checked = checked, onCheckedChange = { checked = it }) {
            Text(text = "I agree to the terms of use.", style = MaterialTheme.typography.bodyLarge)
        }
    }
}
