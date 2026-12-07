/*
 * Copyright (c) 2023 European Commission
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

pluginManagement {
    includeBuild("build-logic")
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        maven {
            url = uri("https://central.sonatype.com/repository/maven-snapshots/")
            mavenContent { snapshotsOnly() }
        }
        maven {
            url = uri("https://jitpack.io")
        }
    }
}

file("rasp-logic/repositories.settings.gradle.kts")
    .takeIf { it.exists() }
    ?.let { apply(from = it) }

rootProject.name = "wallet"

include(":app")
include(":business-logic")
include(":ui-logic")
include(":network-logic")
include(":resources-logic")
include(":assembly-logic")
include(":startup-feature")
include(":test-logic")
include(":test-feature")
include(":common-feature")
include(":card-reader-feature")
include(":dashboard-feature")
include(":presentation-feature")
include(":issuance-feature")
include(":analytics-logic")
include(":baseline-profile")
// The end-to-end suite is withheld from the open-source mirror (oss-sync/denylist), so include it
// only when it is there.
if (file("automation-logic").isDirectory) {
    include(":automation-logic")
}
if (file("automation-feature").isDirectory) {
    include(":automation-feature")
}
include(":authentication-logic")
include(":core-logic")
include(":core:wallet-core")
include(":core:document-manager")
include(":core:transfer-manager")
include(":openid4vci")
include(":feature-flags")
include(":wallet-pin-feature")
include(":push-notifications-feature")
include(":storage-logic")
include(":rasp-logic")
include(":revocation-feature")
include(":onboarding-feature")
