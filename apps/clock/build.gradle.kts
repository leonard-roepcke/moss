plugins {
    id("moss.app")
}

dependencies {
    implementation(project(":core:link"))
    testImplementation(libs.json)
}
