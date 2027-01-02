plugins {
    id("moss.app")
}

val catalogue = providers.gradleProperty("mapsCatalogue")
    .getOrElse("https://github.com/leonard-roepcke/moss/releases/download/maps-regions/regions.json")

android {
    ndkVersion = "27.2.12479018"
    defaultConfig {
        buildConfigField("String", "CATALOGUE", "\"$catalogue\"")
        ndk {
            abiFilters += listOf("arm64-v8a", "x86_64")
        }
    }
    buildFeatures {
        buildConfig = true
    }
}

dependencies {
    implementation(libs.maps.maplibre)
    implementation(libs.maps.valhalla)
    implementation(libs.maps.okhttp)
    testImplementation(libs.json)
}

tasks.matching { it.name == "stripReleaseDebugSymbols" }.configureEach {
    doLast {
        val unstripped = outputs.files.asFileTree.filter { it.length() > 50_000_000 }
        check(unstripped.isEmpty) { "Native libraries still have debug symbols. Install the NDK version from apps/maps/build.gradle.kts." }
    }
}
