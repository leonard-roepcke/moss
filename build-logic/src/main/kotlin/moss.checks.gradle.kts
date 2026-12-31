plugins {
    id("dev.detekt")
}

detekt {
    buildUponDefaultConfig = true
    parallel = false
    config.setFrom(rootProject.file("config/detekt/detekt.yml"))
    source.setFrom("src/main/java", "src/debug/java", "src/test/java")
}
