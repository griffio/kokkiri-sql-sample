pluginManagement {
    // The pgd Gradle plugin is not published anywhere yet, so the tool is
    // consumed as a composite build. `id("io.pgdescribe")` in build.gradle.kts
    // resolves to ../pg-describe/pgd-gradle with no version.
    includeBuild("../pg-describe")

    repositories {
        gradlePluginPortal()
        mavenCentral()
    }
}

dependencyResolutionManagement {
    repositories {
        mavenCentral()
    }
}

rootProject.name = "book-reviews"
