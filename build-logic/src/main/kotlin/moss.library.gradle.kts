plugins {
    id("com.android.library")
    id("moss.checks")
}

val libs = the<VersionCatalogsExtension>().named("libs")

android {
    namespace = "io.github.leonardroepcke.moss.${project.name}"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }
    defaultConfig {
        minSdk = 29
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    add("testImplementation", libs.findLibrary("junit").get())
}
