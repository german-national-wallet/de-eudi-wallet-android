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

package org.sprind.wallet.cardreaderfeature.domain

enum class NfcAntennaPosition {
    TOP,
    MIDDLE,
    BOTTOM,
}

/**
 * Maps a reported antenna location to the third of the device back it falls into.
 *
 * Android measures the location from the top left of the device, as seen facing the screen in
 * portrait, so a small [locationYMillimeters] means the antenna is near the top.
 *
 * @param locationYMillimeters the antenna's distance from the top, in millimetres.
 * @param deviceHeightMillimeters the device's height, in millimetres.
 * @return the position, or [NfcAntennaPosition.TOP] when the height is unknown.
 */
fun nfcAntennaPositionOf(
    locationYMillimeters: Int,
    deviceHeightMillimeters: Int,
): NfcAntennaPosition {
    if (deviceHeightMillimeters <= 0) return NfcAntennaPosition.TOP

    val shareFromTop = locationYMillimeters.toFloat() / deviceHeightMillimeters
    return when {
        shareFromTop <= TOP_THIRD_END -> NfcAntennaPosition.TOP
        shareFromTop >= BOTTOM_THIRD_START -> NfcAntennaPosition.BOTTOM
        else -> NfcAntennaPosition.MIDDLE
    }
}

private const val TOP_THIRD_END = 1f / 3
private const val BOTTOM_THIRD_START = 2f / 3