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

package org.sprind.wallet.cardreaderfeature.ui.document.consent

import com.governikus.ausweisapp.sdkwrapper.card.core.AccessRight
import eu.europa.ec.resourceslogic.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class EidConsentTest {

    @Test
    fun `every right that reads or verifies a data group has a label`() {
        val reading = AccessRight.entries - WRITING_OR_MANAGING
        reading.forEach { assertNotNull("$it has no label", it.labelRes()) }
    }

    @Test
    fun `rights that write to or manage the card are not listed`() {
        WRITING_OR_MANAGING.forEach { assertNull("$it is listed", it.labelRes()) }
    }

    @Test
    fun `the new rights use their own labels`() {
        assertEquals(R.string.pid_issuance_data_consent_label_pseudonym, AccessRight.PSEUDONYM.labelRes())
        assertEquals(
            R.string.pid_issuance_data_consent_label_age_verification,
            AccessRight.AGE_VERIFICATION.labelRes(),
        )
        assertEquals(
            R.string.pid_issuance_data_consent_label_residence_permit_2,
            AccessRight.RESIDENCE_PERMIT_II.labelRes(),
        )
    }
}

private val WRITING_OR_MANAGING = setOf(
    AccessRight.WRITE_ADDRESS,
    AccessRight.WRITE_COMMUNITY_ID,
    AccessRight.WRITE_RESIDENCE_PERMIT_I,
    AccessRight.WRITE_RESIDENCE_PERMIT_II,
    AccessRight.CAN_ALLOWED,
    AccessRight.PIN_MANAGEMENT,
)
