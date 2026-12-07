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
import androidx.annotation.DrawableRes
import androidx.annotation.RawRes
import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import com.airbnb.lottie.RenderMode
import com.airbnb.lottie.compose.LottieAnimation
import com.airbnb.lottie.compose.LottieCompositionSpec
import com.airbnb.lottie.compose.LottieConstants
import com.airbnb.lottie.compose.animateLottieCompositionAsState
import com.airbnb.lottie.compose.rememberLottieComposition

/**
 * A Lottie animation from `res/raw`, looping by default.
 *
 * Takes both `.json` and `.lottie` files, which the designers export.
 *
 * @param animation the raw resource holding the animation.
 * @param modifier applied to the animation; give it the size the design draws it at.
 * @param iterations how many times to play it; loops forever by default.
 * @param isPlaying whether the animation should advance.
 * @param restartOnPlay whether playback should restart from the beginning when resumed.
 * @param contentScale how the animation fills [modifier]'s bounds.
 * @param alignment where the animation sits in [modifier]'s bounds when it doesn't fill them.
 * @param placeholder drawn with the same scale and alignment until the animation has loaded;
 *  large files with embedded images take a moment to parse. Use the animation's first frame. It
 *  also replaces the animation entirely while the system has animations turned off.
 * @param forceHardwareRendering skips Lottie's switch to software rendering for files with more
 *  than four masks and mattes, which redraws the whole frame on the CPU and uploads it every frame.
 */
@Composable
fun WrapLottieAnimation(
    @RawRes animation: Int,
    modifier: Modifier = Modifier,
    iterations: Int = LottieConstants.IterateForever,
    isPlaying: Boolean = true,
    restartOnPlay: Boolean = true,
    contentScale: ContentScale = ContentScale.Fit,
    alignment: Alignment = Alignment.Center,
    @DrawableRes placeholder: Int? = null,
    forceHardwareRendering: Boolean = false,
) {
    // "Remove animations" and test devices turn animator scaling off; a still frame is what they ask for.
    val animationsEnabled = remember { ValueAnimator.areAnimatorsEnabled() }
    if (!animationsEnabled && placeholder != null) {
        LottiePlaceholder(placeholder, modifier, contentScale, alignment)
        return
    }

    val composition by rememberLottieComposition(LottieCompositionSpec.RawRes(animation))
    val progress by animateLottieCompositionAsState(
        composition = composition,
        iterations = iterations,
        isPlaying = isPlaying,
        restartOnPlay = restartOnPlay,
    )

    if (composition == null && placeholder != null) {
        LottiePlaceholder(placeholder, modifier, contentScale, alignment)
        return
    }

    LottieAnimation(
        composition = composition,
        modifier = modifier,
        progress = { progress },
        contentScale = contentScale,
        alignment = alignment,
        renderMode = if (forceHardwareRendering) RenderMode.HARDWARE else RenderMode.AUTOMATIC,
    )
}

@Composable
private fun LottiePlaceholder(
    @DrawableRes placeholder: Int,
    modifier: Modifier,
    contentScale: ContentScale,
    alignment: Alignment,
) {
    Image(
        painter = painterResource(placeholder),
        contentDescription = null,
        modifier = modifier,
        contentScale = contentScale,
        alignment = alignment,
    )
}