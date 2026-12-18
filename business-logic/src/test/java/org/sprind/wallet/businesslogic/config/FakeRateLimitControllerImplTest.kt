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
package org.sprind.wallet.businesslogic.config

import org.junit.Test
import org.sprind.wallet.businesslogic.controller.storage.PlainPrefsController
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

class FakeRateLimitControllerImplTest {

    private val prefs = InMemoryPlainPrefs()
    private val subject = FakeRateLimitControllerImpl(prefs)

    @Test
    fun `nothing is armed at first`() {
        assertNull(subject.armed)
        assertFalse(subject.consume(FakeRateLimit(FakeRateLimitTarget.MDVM, retryAfter = 30.seconds)))
    }

    @Test
    fun `an armed fake survives a restart`() {
        subject.arm(FakeRateLimit(FakeRateLimitTarget.MDVM, retryAfter = 30.seconds))

        assertEquals(
            FakeRateLimit(FakeRateLimitTarget.MDVM, retryAfter = 30.seconds),
            FakeRateLimitControllerImpl(prefs).armed,
        )
    }

    @Test
    fun `a fake without Retry-After survives a restart too`() {
        subject.arm(FakeRateLimit(FakeRateLimitTarget.OTHER_HOST, retryAfter = null))

        assertEquals(FakeRateLimit(FakeRateLimitTarget.OTHER_HOST, retryAfter = null), FakeRateLimitControllerImpl(prefs).armed)
    }

    @Test
    fun `consuming the armed fake uses it up, also after a restart`() {
        val fake = FakeRateLimit(FakeRateLimitTarget.WPB, retryAfter = 90.seconds)
        subject.arm(fake)

        assertTrue(subject.consume(fake))
        assertNull(subject.armed)
        assertFalse(subject.consume(fake))
        assertNull(FakeRateLimitControllerImpl(prefs).armed)
    }

    @Test
    fun `a fake that is no longer the armed one is not consumed`() {
        val old = FakeRateLimit(FakeRateLimitTarget.RWSCA, retryAfter = null)
        val new = FakeRateLimit(FakeRateLimitTarget.MDVM, retryAfter = 30.seconds)
        subject.arm(old)
        subject.arm(new)

        assertFalse(subject.consume(old))
        assertEquals(new, subject.armed)
    }

    @Test
    fun `the target is stored by name, so reordering the enum keeps it`() {
        subject.arm(FakeRateLimit(FakeRateLimitTarget.PID_ISSUER, retryAfter = 30.seconds))

        assertEquals("PID_ISSUER", prefs.getString("DebugFakeRateLimitTargetName"))
    }

    @Test
    fun `an unknown stored target is ignored`() {
        prefs.setStringSync("DebugFakeRateLimitTargetName", "REMOVED_TARGET")

        assertNull(FakeRateLimitControllerImpl(prefs).armed)
    }

    @Test
    fun `disarming clears the fake`() {
        subject.arm(FakeRateLimit(FakeRateLimitTarget.PID_ISSUER, retryAfter = 30.seconds))

        subject.disarm()

        assertNull(subject.armed)
        assertNull(FakeRateLimitControllerImpl(prefs).armed)
    }

    private class InMemoryPlainPrefs : PlainPrefsController {
        private val values = mutableMapOf<String, Any>()
        override fun getBool(key: String, defaultValue: Boolean) = values[key] as? Boolean ?: defaultValue
        override fun setBool(key: String, value: Boolean) { values[key] = value }
        override fun setBoolSync(key: String, value: Boolean) { values[key] = value }
        override fun getLong(key: String) = values[key] as? Long
        override fun setLong(key: String, value: Long) { values[key] = value }
        override fun setLongSync(key: String, value: Long) { values[key] = value }
        override fun getString(key: String) = values[key] as? String
        override fun setStringSync(key: String, value: String) { values[key] = value }
        override fun clear(key: String) { values.remove(key) }
    }
}
