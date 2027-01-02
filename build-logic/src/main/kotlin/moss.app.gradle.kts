plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("moss.checks")
}

val libs = the<VersionCatalogsExtension>().named("libs")
val appVersionName = providers.gradleProperty("appVersion").getOrElse("0.0.0")
val appVersionCode = appVersionName.split(".").map { it.toInt() }.fold(0) { total, part -> total * 1000 + part }
val keystorePath = providers.environmentVariable("KEYSTORE_FILE").orNull

android {
    namespace = "io.github.leonardroepcke.${project.name}"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }
    defaultConfig {
        applicationId = "io.github.leonardroepcke.${project.name}"
        minSdk = 29
        targetSdk = 36
        versionCode = maxOf(appVersionCode, 1)
        versionName = appVersionName
    }
    signingConfigs {
        if (keystorePath != null) {
            create("release") {
                storeFile = file(keystorePath)
                storePassword = providers.environmentVariable("KEYSTORE_PASSWORD").get()
                keyAlias = providers.environmentVariable("KEY_ALIAS").get()
                keyPassword = providers.environmentVariable("KEY_PASSWORD").get()
            }
        }
    }
    sourceSets.getByName("main").baselineProfiles.srcDir(rootProject.file("config/baseline"))
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            signingConfig = signingConfigs.findByName("release")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
    }
}

dependencies {
    add("implementation", project(":core:ui"))
    add("implementation", libs.findLibrary("profileinstaller").get())
    add("testImplementation", libs.findLibrary("junit").get())
}
