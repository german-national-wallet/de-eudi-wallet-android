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

package org.sprind.wallet.networklogic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import java.net.URI
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Pins the hosts each build may reach over plain http: only the host of the flavor's
 * `responseSigningCrlUrl` (its `EnvironmentConfigImpl`), which serves the CRL of the response
 * signing subCA. Unit tests get no merged resources, so the config each variant ends up with is
 * resolved from the source sets. No host is named here: the open-source mirror publishes this test
 * with placeholder configs.
 */
class NetworkSecurityConfigTest {

    @Test
    fun `every variant allows cleartext to its MDVM CRL host only`() {
        FLAVORS.forEach { flavor ->
            val host = URI(crlUrlOf(flavor)).host
            BUILD_TYPES.forEach { buildType ->
                val config = configOf(flavor, buildType)
                assertEquals("$flavor$buildType ($config)", listOf(host), cleartextHosts(config))
            }
        }
    }

    @Test
    fun `cleartext stays off by default in every config`() {
        configFiles().forEach { config ->
            val baseConfig = config.elements("base-config").single()
            assertEquals("$config", "false", baseConfig.getAttribute("cleartextTrafficPermitted"))
        }
    }

    @Test
    fun `every config file belongs to a known source set`() {
        val known = (FLAVORS.flatMap { flavor -> BUILD_TYPES.map { flavor + it } } +
            FLAVORS + BUILD_TYPES.map { it.lowercase() } + "main").toSet()

        configFiles().forEach { config ->
            val sourceSet = config.relativeTo(File("src")).path.substringBefore(File.separator)
            assertTrue("$config: add its source set to this test", sourceSet in known)
        }
    }

    /** The flavor's `responseSigningCrlUrl`, read from the source of its `EnvironmentConfigImpl`. */
    private fun crlUrlOf(flavor: String): String {
        val config = File("../business-logic/src/$flavor/java/org/sprind/wallet/businesslogic/config/EnvironmentConfigImpl.kt")
        val urls = Regex("""responseSigningCrlUrl[^"]*"([^"]*)"""").findAll(config.readText()).map { it.groupValues[1] }
        return urls.single()
    }

    /** The config of the highest-priority source set that has one, as resource merging picks it. */
    private fun configOf(flavor: String, buildType: String): File =
        listOf(flavor + buildType, buildType.lowercase(), flavor, "main")
            .map { File("src/$it/$CONFIG_PATH") }
            .first { it.exists() }

    private fun configFiles(): List<File> =
        File("src").listFiles().orEmpty().map { File(it, CONFIG_PATH) }.filter { it.exists() }

    /** The domains of the domain-configs that permit cleartext; each must leave out subdomains. */
    private fun cleartextHosts(config: File): List<String> =
        config.elements("domain-config")
            .filter { it.getAttribute("cleartextTrafficPermitted") == "true" }
            .flatMap { domainConfig ->
                domainConfig.childElements("domain").map { domain ->
                    assertEquals("$config: ${domain.textContent}", "false", domain.getAttribute("includeSubdomains"))
                    domain.textContent.trim()
                }
            }

    private fun File.elements(name: String): List<Element> {
        val nodes = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(this).getElementsByTagName(name)
        return (0 until nodes.length).map { nodes.item(it) as Element }
    }

    private fun Element.childElements(name: String): List<Element> =
        (0 until childNodes.length).map { childNodes.item(it) }.filterIsInstance<Element>().filter { it.tagName == name }

    private companion object {
        const val CONFIG_PATH = "res/xml/network_security_config.xml"
        val BUILD_TYPES = listOf("Debug", "Release")
        val FLAVORS = listOf("dev", "staging", "sandbox", "production")
    }
}
