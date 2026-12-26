// Top-level build file where you can add configuration options common to all sub-projects/modules.
buildscript {
    repositories {
        mavenCentral()
    }
    dependencies {
        constraints {
            // Minimum-version security floors (`require` allows any higher version requested by plugins).
            classpath("org.bouncycastle:bcprov-jdk18on") {
                version { require("1.87") }
                because("Fix CVE-2026-8763, CVE-2026-13506, CVE-2026-5598, CVE-2026-0636 in AGP buildscript")
            }
            classpath("org.bouncycastle:bcpkix-jdk18on") {
                version { require("1.87") }
                because("Align Bouncy Castle PKIX module and fix medium-severity advisory in AGP buildscript")
            }
            classpath("org.bouncycastle:bcutil-jdk18on") {
                version { require("1.87") }
                because("Keep Bouncy Castle modules version-aligned with bcprov/bcpkix")
            }
            // Use the -android coordinate so Dependabot PRs stay aligned with libs.versions.toml;
            // Guava's Gradle Module Metadata automatically selects the standard-JVM (-jre) variant here.
            classpath("com.google.guava:guava") {
                version { require("33.8.0-android") }
                because("Fix CVE-2026-102554 in AGP buildscript")
            }
            classpath("org.bitbucket.b_c:jose4j") {
                version { require("0.9.7") }
                because("Fix high-severity jose4j vulnerability in AGP bundletool")
            }
            classpath("org.jdom:jdom2") {
                version { require("2.0.6.1") }
                because("Fix CVE-2021-33813 XXE vulnerability in AGP jetifier-processor")
            }
            classpath("org.apache.commons:commons-lang3") {
                version { require("3.22.0") }
                because("Fix CVE-2025-48924 uncontrolled recursion vulnerability in AGP sdklib")
            }
            classpath("org.freemarker:freemarker") {
                version { require("2.3.35") }
                because("Fix CVE-2026-84939 path traversal vulnerability in Kover HTML report generator")
            }
        }
    }
}

plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.google.services) apply false
    alias(libs.plugins.firebase.crashlytics) apply false
    alias(libs.plugins.spotless)
    alias(libs.plugins.detekt) apply false
    alias(libs.plugins.kover) apply false
    alias(libs.plugins.aboutlibraries.android) apply false
}

spotless {
    kotlin {
        target("**/*.kt")
        targetExclude("**/build/**/*.kt", ".gradle/**/*.kt")
        ktlint(libs.versions.ktlint.get())
            .setEditorConfigPath(rootProject.file(".editorconfig"))
    }
    kotlinGradle {
        target("*.gradle.kts", "app/*.gradle.kts")
        ktlint(libs.versions.ktlint.get())
            .setEditorConfigPath(rootProject.file(".editorconfig"))
    }
    format("shell") {
        target("fastlane/*.sh")
        trimTrailingWhitespace()
        endWithNewline()
        lineEndings = com.diffplug.spotless.LineEnding.UNIX
    }
}

tasks.register("qualityCheck") {
    group = "verification"
    description = "Runs Spotless formatting check, type-resolved Detekt static analysis, and Android + Compose Lint."
    dependsOn("spotlessCheck", ":app:detekt", ":app:detektDebug", ":app:lintDebug")
}
