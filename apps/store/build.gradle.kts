plugins {
    id("moss.app")
}

dependencies {
    implementation(project(":core:net"))
    testImplementation(libs.json)
}
