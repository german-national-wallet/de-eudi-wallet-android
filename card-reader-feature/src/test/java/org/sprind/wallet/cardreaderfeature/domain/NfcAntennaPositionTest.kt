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

import org.junit.Test
import kotlin.test.assertEquals

class NfcAntennaPositionTest {

    @Test
    fun `the top third of the back reads as the top, boundary included`() {
        assertPosition(NfcAntennaPosition.TOP, locationY = 0, deviceHeight = 150)
        assertPosition(NfcAntennaPosition.TOP, locationY = 20, deviceHeight = 150)
        assertPosition(NfcAntennaPosition.TOP, locationY = 31, deviceHeight = 164)
        // Exactly a third down.
        assertPosition(NfcAntennaPosition.TOP, locationY = 50, deviceHeight = 150)
    }

    @Test
    fun `the middle third of the back reads as the middle, boundaries excluded`() {
        assertPosition(NfcAntennaPosition.MIDDLE, locationY = 51, deviceHeight = 150)
        assertPosition(NfcAntennaPosition.MIDDLE, locationY = 75, deviceHeight = 150)
        assertPosition(NfcAntennaPosition.MIDDLE, locationY = 99, deviceHeight = 150)
    }

    @Test
    fun `the bottom third of the back reads as the bottom, boundary included`() {
        // Exactly two thirds down.
        assertPosition(NfcAntennaPosition.BOTTOM, locationY = 100, deviceHeight = 150)
        assertPosition(NfcAntennaPosition.BOTTOM, locationY = 130, deviceHeight = 150)
        assertPosition(NfcAntennaPosition.BOTTOM, locationY = 150, deviceHeight = 150)
    }

    @Test
    fun `a device that reports no usable height falls back to the top`() {
        assertPosition(NfcAntennaPosition.TOP, locationY = 130, deviceHeight = 0)
        assertPosition(NfcAntennaPosition.TOP, locationY = 130, deviceHeight = -1)
    }

    private fun assertPosition(expected: NfcAntennaPosition, locationY: Int, deviceHeight: Int) {
        assertEquals(
            expected,
            nfcAntennaPositionOf(
                locationYMillimeters = locationY, deviceHeightMillimeters = deviceHeight
            ),
            "locationY = $locationY, deviceHeight = $deviceHeight",
        )
    }
}
