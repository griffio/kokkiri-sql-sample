buildscript {
    dependencies {
        classpath(libs.flyway.postgresql)
        classpath(libs.postgresql.jdbc)
    }
}

import io.ktor.plugin.features.DockerPortMapping
import io.ktor.plugin.features.DockerPortMappingProtocol
import java.net.URI
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

plugins {
    alias(libs.plugins.kotlinJvm)
    alias(libs.plugins.kotlinSerialization)
    alias(libs.plugins.ktor)
    alias(libs.plugins.flyway)
    alias(libs.plugins.testballoon)
    application
}

group = "griffio"
version = "1.0.0"

kotlin {
    jvmToolchain(25)

    sourceSets {
        main {
            kotlin.srcDir(layout.buildDirectory.dir("generated/pgd/kotlin"))
        }
    }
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

// The pgd Gradle plugin is not published, so use the pinned CLI release.
// The archive and unpacked CLI live in the ignored project-local .gradle directory.
val pgdVersion = "0.2.1"
val pgdArchiveUrl = "https://github.com/griffio/kokkiri-sql/releases/download/v$pgdVersion/pgd.zip"
val pgdArchiveSha256 = "ed74fc45326fe4b4f644a2a9c233e22d5af1deb0f0c0370e4b4c87fe4a69ac1d"
val pgdCache = layout.projectDirectory.dir(".gradle/pgd/$pgdVersion")
val pgdArchive = pgdCache.file("pgd.zip")
val pgdDistribution = pgdCache.dir("dist")
val pgdManagedExecutable = pgdDistribution.file("pgd/bin/pgd")
val pgdCliOverride = providers.gradleProperty("pgdCli")
    .orElse(providers.environmentVariable("PGD_CLI"))
val pgdCli = pgdCliOverride.orElse(pgdManagedExecutable.asFile.absolutePath)

fun sha256(file: java.io.File): String {
    val digest = MessageDigest.getInstance("SHA-256")
    file.inputStream().use { input ->
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            digest.update(buffer, 0, count)
        }
    }
    return digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
}

val downloadPgd by tasks.registering {
    inputs.property("url", pgdArchiveUrl)
    inputs.property("sha256", pgdArchiveSha256)
    outputs.file(pgdArchive)
    outputs.upToDateWhen {
        pgdArchive.asFile.isFile && sha256(pgdArchive.asFile) == pgdArchiveSha256
    }
    doLast {
        val archiveFile = pgdArchive.asFile
        archiveFile.parentFile.mkdirs()
        val temporaryFile = archiveFile.resolveSibling("${archiveFile.name}.part")
        try {
            val connection = URI(pgdArchiveUrl).toURL().openConnection().apply {
                connectTimeout = 30_000
                readTimeout = 120_000
            }
            connection.getInputStream().use { input ->
                temporaryFile.outputStream().use { output -> input.copyTo(output) }
            }
            val actualSha256 = sha256(temporaryFile)
            check(actualSha256 == pgdArchiveSha256) {
                "pgd v$pgdVersion archive checksum mismatch: expected $pgdArchiveSha256, got $actualSha256"
            }
            Files.move(
                temporaryFile.toPath(),
                archiveFile.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
            )
        } finally {
            temporaryFile.delete()
        }
    }
}

val installPgd by tasks.registering(Sync::class) {
    dependsOn(downloadPgd)
    from(zipTree(pgdArchive))
    into(pgdDistribution)
}

val pgdDirectory = layout.projectDirectory.dir("db")
val pgdInputs = files(fileTree(pgdDirectory) {
    include("migrations/**", "queries/**", "pgd.toml")
})
val pgdGeneratedKotlin = layout.buildDirectory.dir("generated/pgd/kotlin")

val pgdCheck by tasks.registering(Exec::class) {
    group = "verification"
    description = "Checks the pgd queries against the project migrations."
    inputs.property("pgdVersion", pgdVersion)
    inputs.property("pgdExecutable", pgdCli)
    inputs.files(pgdInputs)
    if (!pgdCliOverride.isPresent) dependsOn(installPgd)
    workingDir(layout.projectDirectory)
    environment("JAVA_HOME", System.getProperty("java.home"))
    commandLine(pgdCli.get(), "check", "--dir", pgdDirectory.asFile.absolutePath)
}

val pgdGenerate by tasks.registering(Exec::class) {
    group = "build"
    description = "Generates Kotlin from the pgd queries."
    inputs.property("pgdVersion", pgdVersion)
    inputs.property("pgdExecutable", pgdCli)
    inputs.files(pgdInputs)
    outputs.dir(pgdGeneratedKotlin)
    outputs.files(pgdDirectory.file("schema.md"), pgdDirectory.file("schema.json"))
    if (!pgdCliOverride.isPresent) dependsOn(installPgd)
    workingDir(layout.projectDirectory)
    environment("JAVA_HOME", System.getProperty("java.home"))
    commandLine(
        pgdCli.get(),
        "generate",
        "--dir", pgdDirectory.asFile.absolutePath,
        "--out", pgdGeneratedKotlin.get().asFile.absolutePath,
    )
}

tasks.named("compileKotlin") {
    dependsOn(pgdGenerate)
}

tasks.named("check") {
    dependsOn(pgdCheck)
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
