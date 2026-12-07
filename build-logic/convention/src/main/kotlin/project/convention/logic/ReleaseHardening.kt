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

package project.convention.logic

import com.android.build.api.artifact.SingleArtifact
import com.android.build.api.variant.ApplicationAndroidComponentsExtension
import org.gradle.api.DefaultTask
import org.gradle.api.Project
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.SetProperty
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.w3c.dom.Element
import javax.xml.parsers.DocumentBuilderFactory
import javax.xml.transform.OutputKeys
import javax.xml.transform.TransformerFactory
import javax.xml.transform.dom.DOMSource
import javax.xml.transform.stream.StreamResult

/**
 * Strips development-only components from release builds of every flavor except
 * [AppFlavor.Dev] (WD-3858).
 *
 * Dev is exempt because the baseline-profile generator runs against
 * devNonMinifiedRelease and needs `ProfileInstallReceiver`; the one profile it
 * produces (app/src/main/baseline-prof.txt) serves all flavors.
 *
 * "Release" covers every build type ending in it: release, plus the
 * baseline-profile plugin's nonMinifiedRelease and benchmarkRelease.
 */
private val hardenedFlavors = (AppFlavor.entries - AppFlavor.Dev).map(AppFlavor::flavorName).toSet()

/** Shipped by kotlinx-coroutines-core; lets kotlinx-coroutines-debug dump full coroutine call stacks. */
private const val DEBUG_PROBES = "DebugProbesKt.bin"

/** Merged-manifest elements to drop, as `<tag>` to `android:name`. All come from third-party libraries. */
private val strippedManifestElements = setOf(
    // com.governikus:ausweisapp: package visibility of the AusweisApp dev build.
    "package" to "com.governikus.ausweisapp2.dev",
    // androidx.profileinstaller: exported, DUMP-protected tooling surface
    // (BENCHMARK_OPERATION, SAVE_PROFILE, ...). Baseline profiles are still
    // installed at startup by ProfileInstallerInitializer (androidx.startup).
    "receiver" to "androidx.profileinstaller.ProfileInstallReceiver",
)

internal fun Project.configureReleaseHardening(extension: ApplicationAndroidComponentsExtension) {
    extension.onVariants(extension.selector().all()) { variant ->
        val isRelease = variant.buildType?.endsWith(AppBuildType.RELEASE.name, ignoreCase = true) == true
        if (!isRelease || variant.flavorName !in hardenedFlavors) return@onVariants

        variant.packaging.resources.excludes.add(DEBUG_PROBES)

        val strip = tasks.register(
            "strip${variant.name.replaceFirstChar(Char::uppercase)}DevComponents",
            StripManifestElementsTask::class.java,
        ) {
            elements.set(strippedManifestElements.map { (tag, name) -> "$tag|$name" })
        }
        variant.artifacts.use(strip)
            .wiredWithFiles(StripManifestElementsTask::mergedManifest, StripManifestElementsTask::updatedManifest)
            .toTransform(SingleArtifact.MERGED_MANIFEST)
    }
}

/** Removes the given `<tag android:name="...">` elements from a merged manifest. */
@CacheableTask
internal abstract class StripManifestElementsTask : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val mergedManifest: RegularFileProperty

    /** Entries of the form `tag|android:name`. */
    @get:Input
    abstract val elements: SetProperty<String>

    @get:OutputFile
    abstract val updatedManifest: RegularFileProperty

    @TaskAction
    fun strip() {
        val document = DocumentBuilderFactory.newInstance()
            .apply { isNamespaceAware = true }
            .newDocumentBuilder()
            .parse(mergedManifest.get().asFile)

        val notFound = elements.get().map { it.split('|', limit = 2) }.filter { (tag, name) ->
            val nodes = document.getElementsByTagName(tag)
            val matches = (0 until nodes.length)
                .map { nodes.item(it) as Element }
                .filter { it.getAttributeNS(ANDROID_NS, "name") == name }
            matches.forEach { it.parentNode.removeChild(it) }
            matches.isEmpty()
        }
        // A library that renamed one of these would otherwise ship it silently.
        check(notFound.isEmpty()) {
            "Release hardening (WD-3858): not found in the merged manifest, so not stripped: " +
                notFound.joinToString { (tag, name) -> "<$tag android:name=\"$name\">" } +
                ". Check whether the library renamed it, then update strippedManifestElements in ReleaseHardening.kt."
        }

        TransformerFactory.newInstance().newTransformer().apply {
            setOutputProperty(OutputKeys.INDENT, "yes")
        }.transform(DOMSource(document), StreamResult(updatedManifest.get().asFile))
    }

    private companion object {
        const val ANDROID_NS = "http://schemas.android.com/apk/res/android"
    }
}
