buildscript {
    dependencies {
        classpath(libs.flyway.postgresql)
        classpath(libs.postgresql.jdbc)
    }
}

import io.ktor.plugin.features.DockerPortMapping
import io.ktor.plugin.features.DockerPortMappingProtocol

plugins {
    alias(libs.plugins.kotlinJvm)
    alias(libs.plugins.kotlinSerialization)
    alias(libs.plugins.ktor)
    alias(libs.plugins.flyway)
    alias(libs.plugins.testballoon)
    // No version: resolved from the composite build included in settings.gradle.kts.
    id("io.pgdescribe")
    application
}

group = "griffio"
version = "1.0.0"

kotlin {
    jvmToolchain(25)
}

application {
    mainClass.set("griffio.bookreviews.MainKt")
}

ktor {
    docker {
        jreVersion.set(JavaVersion.VERSION_25)
        localImageName.set("book-reviews")
        imageTag.set(version.toString())
        portMappings.set(listOf(DockerPortMapping(8080, 8080, DockerPortMappingProtocol.TCP)))
    }
}

// db/ is the whole schema truth: plain-SQL Flyway migrations that pgd applies to
// a throwaway Postgres to describe every query in db/queries. pgdGenerate writes
// Kotlin into build/generated/pgd/kotlin and puts it on the main source set, so
// compileKotlin depends on it; pgdCheck is wired into the `check` lifecycle.
pgd {
    directory.set(layout.projectDirectory.dir("db"))
}

// The same migration files reach the runtime through the classpath at
// db/migration, where Flyway looks for them — so the app, the tests and the
// Docker image all migrate from the identical SQL that pgd described against.
val migrationResources = layout.buildDirectory.dir("generated/migrations")

val copyMigrations by tasks.registering(Copy::class) {
    from(layout.projectDirectory.dir("db/migrations"))
    into(migrationResources.map { it.dir("db/migration") })
}

sourceSets.main {
    resources.srcDir(migrationResources)
}

tasks.processResources {
    dependsOn(copyMigrations)
}

flyway {
    url = System.getenv("DATABASE_URL") ?: "jdbc:postgresql://localhost:5432/book-reviews"
    user = System.getenv("DATABASE_USER") ?: "postgres"
    password = System.getenv("DATABASE_PASSWORD") ?: ""
    locations = arrayOf("filesystem:${layout.projectDirectory.dir("db/migrations").asFile}")
}

dependencies {
    implementation(libs.kotlin.stdlib)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.html)

    implementation(libs.ktor.server.core)
    implementation(libs.ktor.server.netty)
    implementation(libs.ktor.server.html.builder)
    implementation(libs.ktor.server.sessions)
    implementation(libs.ktor.server.auth)
    implementation(libs.ktor.server.status.pages)

    // pgd generates plain java.sql against the driver — no runtime library.
    implementation(libs.postgresql.jdbc)
    implementation(libs.hikari)
    implementation(libs.flyway.core)
    implementation(libs.flyway.postgresql)

    implementation(libs.logback)

    testImplementation(libs.kotlin.test)
    testImplementation(libs.testballoon.core)
    testImplementation(platform(libs.zonky.embedded.postgres.bom))
    testImplementation(libs.zonky.embedded.postgres)
    testImplementation(libs.ktor.server.test.host)
    testImplementation(libs.playwright)
}

// End-to-end (Playwright) suites live in the test source set but only activate
// when E2E=1, so the fast unit loop stays fast.
tasks.test {
    environment("E2E", "0")
}

val e2eTest by tasks.registering(Test::class) {
    description = "Playwright end-to-end tests"
    group = "verification"
    testClassesDirs = sourceSets.test.get().output.classesDirs
    classpath = sourceSets.test.get().runtimeClasspath
    useJUnitPlatform()
    environment("E2E", "1")
}
