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

import org.sprind.wallet.businesslogic.controller.storage.PlainPrefsController
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * Which requests a [FakeRateLimit] answers.
 *
 * An armed fake is stored by the constant's name: renaming one only drops a fake armed under the old
 * name.
 */
enum class FakeRateLimitTarget {
    /** Wallet Backend `/v1/mdvm/...`: app attestation (startup registration, before the eID step). */
    MDVM,

    /** Wallet Backend `/v1/wpb/...`: wallet registration and wallet attestation. */
    WPB,

    /** Wallet Backend `/v2/rwsca/...`: the remote HSM (PIN, signing). */
    RWSCA,

    /** The PID provider (OpenID4VCI issuer) of the current environment. */
    PID_ISSUER,

    /**
     * Any other host, except the telemetry and feature flag services: typically a relying party
     * (OpenID4VP) or another credential issuer.
     */
    OTHER_HOST,
}

/**
 * A fake HTTP 429, for testing the rate-limit dialog in the real flows (debug menu, dev and
 * sandbox only, WD-5474): the next request to [target] is answered as the gateway would, with
 * [retryAfter] as `Retry-After`, or without that header when it is `null`.
 */
data class FakeRateLimit(
    val target: FakeRateLimitTarget,
    val retryAfter: Duration?,
)

/**
 * The [FakeRateLimit] waiting for its request. It is kept in plain preferences, so it survives a
 * restart (to hit startup registration) and the network layer can read it without user
 * authentication. It answers a single request: once used it is cleared, so the retry succeeds.
 *
 * Outside the builds with a debug menu ([debugConfigAvailable]) nothing is ever armed, whoever
 * injects it.
 */
interface FakeRateLimitController {

    /** The fake waiting for its request, or `null`. Cheap: read from storage once, then kept. */
    val armed: FakeRateLimit?

    fun arm(fake: FakeRateLimit)

    fun disarm()

    /**
     * Clears the armed fake if it is still [fake], and says whether it was: of concurrent
     * requests that matched the same fake, only one gets it.
     */
    fun consume(fake: FakeRateLimit): Boolean
}

class FakeRateLimitControllerImpl(
    private val prefs: PlainPrefsController,
) : FakeRateLimitController {

    private val lock = Any()

    // Read once, then kept in memory: the interceptor asks on every request.
    @Volatile
    private var current: FakeRateLimit? = null

    @Volatile
    private var loaded = false

    override val armed: FakeRateLimit?
        get() = when {
            !debugConfigAvailable -> null
            // Most requests find nothing armed: answer them without taking the lock.
            loaded -> current
            else -> synchronized(lock) { load() }
        }

    override fun arm(fake: FakeRateLimit) {
        if (!debugConfigAvailable) return
        synchronized(lock) {
            prefs.setLongSync(KEY_RETRY_AFTER_SECONDS, fake.retryAfter?.inWholeSeconds ?: NO_RETRY_AFTER)
            // Written last: it is what marks the fake as armed.
            prefs.setStringSync(KEY_TARGET, fake.target.name)
            current = fake
            loaded = true
        }
    }

    override fun disarm() = synchronized(lock) {
        prefs.clear(KEY_TARGET)
        prefs.clear(KEY_RETRY_AFTER_SECONDS)
        current = null
        loaded = true
    }

    override fun consume(fake: FakeRateLimit): Boolean {
        if (!debugConfigAvailable) return false
        return synchronized(lock) {
            (load() == fake).also { consumed -> if (consumed) disarm() }
        }
    }

    private fun load(): FakeRateLimit? {
        if (!loaded) {
            val target = prefs.getString(KEY_TARGET)?.let { name ->
                FakeRateLimitTarget.entries.firstOrNull { it.name == name }
            }
            current = target?.let {
                FakeRateLimit(
                    target = it,
                    retryAfter = prefs.getLong(KEY_RETRY_AFTER_SECONDS)
                        ?.takeIf { seconds -> seconds != NO_RETRY_AFTER }
                        ?.seconds,
                )
            }
            loaded = true
        }
        return current
    }

    private companion object {
        // A new key: the first version stored the enum ordinal as a Long under "DebugFakeRateLimitTarget".
        const val KEY_TARGET = "DebugFakeRateLimitTargetName"
        const val KEY_RETRY_AFTER_SECONDS = "DebugFakeRateLimitRetryAfterSeconds"
        const val NO_RETRY_AFTER = -1L
    }
}
