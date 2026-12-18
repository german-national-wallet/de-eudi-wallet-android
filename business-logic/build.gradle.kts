/*
 * Copyright (c) 2025 European Commission
 *
 * Licensed under the EUPL, Version 1.2 or - as soon they will be approved by the European
 * Commission - subsequent versions of the EUPL (the "Licence"); You may not use this work
 * except in compliance with the Licence.
 *
 * You may obtain a copy of the Licence at:
 * https://joinup.ec.europa.eu/software/page/eupl
 *
 * Unless required by applicable law or agreed to in writing, software distributed under
 * the Licence is distributed on an "AS IS" basis, WITHOUT WARRANTIES OR CONDITIONS OF
 * ANY KIND, either express or implied. See the Licence for the specific language
 * governing permissions and limitations under the Licence.
 */

import com.android.build.api.dsl.LibraryExtension
import project.convention.logic.config.LibraryModule
import project.convention.logic.kover.KoverExclusionRules
import project.convention.logic.kover.excludeFromKoverReport

plugins {
    id("project.android.library")
    // BEGIN EUDI-removed
    // id("project.rqes.sdk")
    // END EUDI-removed
}

extensions.configure<LibraryExtension>("android") {
    namespace = "eu.europa.ec.businesslogic"
}

moduleConfig {
    module = LibraryModule.BusinessLogic
}

dependencies {
    implementation(project(LibraryModule.ResourcesLogic.path))
    implementation(libs.gson)
    implementation(libs.androidx.security)
    implementation(libs.androidx.appAuth)
    implementation(libs.google.phonenumber)
    implementation(libs.timber)
    implementation(libs.treessence)
    implementation(libs.bouncy.castle.prov)
    implementation(libs.multipaz.android)

    testImplementation(project(LibraryModule.TestLogic.path))
    androidTestImplementation(project(LibraryModule.TestLogic.path))
}

excludeFromKoverReport(
    excludedClasses = KoverExclusionRules.BusinessLogic.classes,
    excludedPackages = KoverExclusionRules.BusinessLogic.packages,
)

// The *TrustAnchorsTest pinning tests read the anchor lists and their PEMs from disk, outside what
// Gradle tracks: declare them, so changing a certificate reruns the tests instead of reusing a
// cached result.
tasks.withType<Test>().configureEach {
    inputs.files(fileTree("src") { include("*/java/**/*TrustAnchors.kt") })
        .withPathSensitivity(PathSensitivity.RELATIVE)
    inputs.files(fileTree("../resources-logic/src") { include("*/res/raw/*.pem") })
        .withPathSensitivity(PathSensitivity.RELATIVE)
}
