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
    }
}

rootProject.name = "moss"

listOf("core", "apps").forEach { group ->
    rootDir.resolve(group).listFiles().orEmpty()
        .filter { it.resolve("build.gradle.kts").exists() }
        .sortedBy { it.name }
        .forEach { include(":$group:${it.name}") }
}
