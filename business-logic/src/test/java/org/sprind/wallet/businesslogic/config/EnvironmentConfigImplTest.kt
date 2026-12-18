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

import eu.europa.ec.businesslogic.config.LogConfigImpl
import org.junit.Assert
import org.junit.Test
import java.net.URI

class EnvironmentConfigImplTest {
    /**
     * This URL is used as the `baseUrl` for Retrofit, which requires the URL to end in '/'.
     */
    @Test
    fun `featureFlagApiBaseUrl ends in slash`() {
        Assert.assertTrue(
            EnvironmentConfigImpl(LogConfigImpl()).featureFlagApiBaseUrl.endsWith("/")
        )
    }

    /**
     * Runs against whichever flavor is being tested, so it holds every flavor - including
     * ones added later - to the rule that log files must stay exportable: they can only be
     * shared through the debug menu, so writing them without one would leave them stranded
     * on the user's device.
     */
    @Test
    fun `a flavor writing log files also carries the debug menu to export them`() {
        val config = EnvironmentConfigImpl(LogConfigImpl())

        if (config.logConfig.isLogWriterEnabled) {
            Assert.assertTrue(config.enableDebugMenu)
        }
    }

    /**
     * WD-5524: a request fails after 30s without a response (matches iOS). This checks one flavor;
     * the others get the same values because the properties are final in [EnvironmentConfig].
     */
    @Test
    fun `http requests time out after 30 seconds`() {
        val config = EnvironmentConfigImpl(LogConfigImpl())

        Assert.assertEquals(30L, config.connectTimeoutSeconds)
        Assert.assertEquals(30L, config.readTimeoutSeconds)
        Assert.assertEquals(30L, config.writeTimeoutSeconds)
    }

    @Test
    fun `the wallet backend host is covered by a pinned pattern`() {
        val config = EnvironmentConfigImpl(LogConfigImpl())
        val host = URI(config.serverHostURL).host

        val isPinned = config.certificatePinnerSpecs.any { spec ->
            val suffix = spec.pattern.removePrefix("**.").removePrefix("*.")
            host == suffix || host.endsWith(".$suffix")
        }

        Assert.assertTrue("No pinned pattern covers $host", isPinned)
    }
}
