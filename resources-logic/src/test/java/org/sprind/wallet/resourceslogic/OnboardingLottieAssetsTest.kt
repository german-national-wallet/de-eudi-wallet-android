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

package org.sprind.wallet.resourceslogic

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import eu.europa.ec.resourceslogic.R
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Guards the onboarding Lottie exports against the Multiply blend mode (WD-5236).
 *
 * lottie-android emulates Multiply with PorterDuff MODULATE, which on recent Android versions
 * erases what is drawn beneath the layer, while the web preview looks fine. A designer re-export
 * brings the layers back; switch any listed here to Normal (`bm` 0), baking the multiplied colour
 * into the fill where the tint matters.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class OnboardingLottieAssetsTest {

    private val animations = mapOf(
        "onboarding_1_animation" to R.raw.onboarding_1_animation,
        "onboarding_2_animation" to R.raw.onboarding_2_animation,
        "onboarding_3_animation" to R.raw.onboarding_3_animation,
    )

    @Test
    fun `onboarding animations have no Multiply layers`() {
        val resources = ApplicationProvider.getApplicationContext<Context>().resources
        animations.forEach { (name, res) ->
            val json = resources.openRawResource(res).bufferedReader().use { it.readText() }
            val root = JSONObject(json)
            val multiplyLayers = layersOf(root).filter { it.optInt("bm") == BLEND_MODE_MULTIPLY }
                .map { it.optString("nm") }

            assertTrue("$name has Multiply layers: $multiplyLayers", multiplyLayers.isEmpty())
        }
    }

    private fun layersOf(root: JSONObject): List<JSONObject> {
        val precomps = root.optJSONArray("assets").objects().mapNotNull { it.optJSONArray("layers") }
        return (precomps + listOfNotNull(root.optJSONArray("layers"))).flatMap { it.objects() }
    }

    private fun JSONArray?.objects(): List<JSONObject> =
        if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }

    private companion object {
        const val BLEND_MODE_MULTIPLY = 1
    }
}