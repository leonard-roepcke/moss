plugins {
    id("moss.app")
}

val endpoint = providers.gradleProperty("writeEndpoint").getOrElse("https://api.groq.com/openai/v1")

android {
    buildFeatures {
        buildConfig = true
    }
    defaultConfig {
        buildConfigField("String", "ENDPOINT", "\"$endpoint\"")
        manifestPlaceholders["cleartext"] = endpoint.startsWith("http:").toString()
    }
}

dependencies {
    testImplementation(libs.json)
}
