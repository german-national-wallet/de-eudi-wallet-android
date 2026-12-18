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

package org.sprind.wallet.dashboardfeature.ui.settings.ratelimits

import eu.europa.ec.testlogic.rule.CoroutineTestRule
import org.junit.Rule
import org.junit.Test
import org.sprind.wallet.businesslogic.config.FakeRateLimit
import org.sprind.wallet.businesslogic.config.FakeRateLimitController
import org.sprind.wallet.businesslogic.config.FakeRateLimitTarget
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.time.Duration.Companion.seconds

class RateLimitsViewModelTest {

    @get:Rule
    val coroutineRule = CoroutineTestRule()

    private val fakeRateLimitController = InMemoryFakeRateLimitController()
    private val subject by lazy { RateLimitsViewModel(fakeRateLimitController) }

    @Test
    fun `a fake 429 is set up for MDVM with 30 s at first, and nothing is armed`() {
        assertEquals(FakeRateLimit(FakeRateLimitTarget.MDVM, 30.seconds), subject.viewState.value.fakeRateLimit)
        assertNull(subject.viewState.value.armedFakeRateLimit)
    }

    @Test
    fun `arming the chosen fake 429 stores it and shows it as armed`() {
        subject.setEvent(Event.OnFakeRateLimitTargetSelected(FakeRateLimitTarget.OTHER_HOST))
        subject.setEvent(Event.OnFakeRateLimitRetryAfterSelected(retryAfter = null))
        subject.setEvent(Event.OnArmFakeRateLimit)

        val expected = FakeRateLimit(FakeRateLimitTarget.OTHER_HOST, retryAfter = null)
        assertEquals(expected, fakeRateLimitController.armed)
        assertEquals(expected, subject.viewState.value.armedFakeRateLimit)
    }

    @Test
    fun `disarming clears the fake 429`() {
        subject.setEvent(Event.OnArmFakeRateLimit)
        subject.setEvent(Event.OnDisarmFakeRateLimit)

        assertNull(fakeRateLimitController.armed)
        assertNull(subject.viewState.value.armedFakeRateLimit)
    }

    @Test
    fun `coming back shows that the fake 429 was used meanwhile`() {
        subject.setEvent(Event.OnArmFakeRateLimit)
        fakeRateLimitController.consume(assertNotNull(fakeRateLimitController.armed))

        subject.setEvent(Event.OnResume)

        assertNull(subject.viewState.value.armedFakeRateLimit)
    }

    @Test
    fun `a fake 429 armed earlier shows as armed, with its choices selected`() {
        val fake = FakeRateLimit(FakeRateLimitTarget.WPB, 90.seconds)
        fakeRateLimitController.arm(fake)

        assertEquals(fake, subject.viewState.value.armedFakeRateLimit)
        assertEquals(fake, subject.viewState.value.fakeRateLimit)
    }

    class InMemoryFakeRateLimitController : FakeRateLimitController {
        override var armed: FakeRateLimit? = null
        override fun arm(fake: FakeRateLimit) { armed = fake }
        override fun disarm() { armed = null }
        override fun consume(fake: FakeRateLimit): Boolean = (armed == fake).also { if (it) armed = null }
    }
}
