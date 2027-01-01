plugins {
    id("moss.app")
}

android {
    buildTypes {
        release {
            proguardFiles("proguard-rules.pro")
        }
    }
}

dependencies {
    implementation(libs.pdfbox.android)
    testImplementation(libs.json)
}
