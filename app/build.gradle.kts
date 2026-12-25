import com.google.firebase.crashlytics.buildtools.gradle.CrashlyticsExtension
import com.google.gms.googleservices.GoogleServicesPlugin.MissingGoogleServicesStrategy
import com.mikepenz.aboutlibraries.plugin.DuplicateMode
import com.mikepenz.aboutlibraries.plugin.DuplicateRule
import dev.detekt.gradle.Detekt
import dev.detekt.gradle.report.ReportMergeTask
import org.gradle.api.file.Directory
import org.gradle.api.provider.Provider
import org.gradle.api.tasks.OutputDirectory
import org.gradle.process.CommandLineArgumentProvider
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

class ScreenshotDirArgumentProvider(
    @get:OutputDirectory
    val screenshotDir: Provider<Directory>,
) : CommandLineArgumentProvider {
    override fun asArguments(): Iterable<String> =
        listOf("-Dseshat.screenshotDir=${screenshotDir.get().asFile.absolutePath}")
}

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.google.services)
    alias(libs.plugins.firebase.crashlytics)
    alias(libs.plugins.detekt)
    alias(libs.plugins.kover)
    alias(libs.plugins.aboutlibraries.android)
}

android {
    namespace = "net.neoturbine.seshat"
    compileSdk {
        version =
            release(37) {
                minorApiLevel = 1
            }
    }

    val resolvedVersionCode =
        providers
            .environmentVariable("SESHAT_VERSION_CODE")
            .map { value ->
                requireNotNull(value.toIntOrNull()) {
                    "SESHAT_VERSION_CODE must be a positive integer, was '$value'."
                }.also { code ->
                    require(code > 0) { "SESHAT_VERSION_CODE must be > 0, was $code." }
                }
            }.orElse(4)
            .get()
    val resolvedVersionName =
        providers
            .environmentVariable("SESHAT_VERSION_NAME")
            .orElse("0.1.$resolvedVersionCode")
            .get()

    defaultConfig {
        applicationId = "net.neoturbine.seshat"
        minSdk = 35
        targetSdk = 36
        versionCode = resolvedVersionCode
        versionName = resolvedVersionName
    }

    // Do not remove or modify these signingConfigs. They are necessary for building, installing,
    // and updating Android apps in AI Studio.
    signingConfigs {
        create("release") {
            val keystorePath = System.getenv("KEYSTORE_PATH") ?: "$rootDir/my-upload-key.jks"
            storeFile = file(keystorePath)
            storePassword = System.getenv("STORE_PASSWORD")
            keyAlias = "upload"
            keyPassword = System.getenv("KEY_PASSWORD")
        }
        create("debugConfig") {
            storeFile = file("$rootDir/debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    buildTypes {
        release {
            isCrunchPngs = false
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            manifestPlaceholders["crashlyticsCollectionEnabled"] = true
            configure<CrashlyticsExtension> {
                mappingFileUploadEnabled = !providers.gradleProperty("skipCrashlyticsMappingUpload").isPresent
            }
            // Do not remove or modify this signingConfig assignment. It is necessary for Android apps in
            // AI Studio.
            signingConfig = signingConfigs.getByName("release")
        }
        debug {
            manifestPlaceholders["crashlyticsCollectionEnabled"] = false
            configure<CrashlyticsExtension> {
                mappingFileUploadEnabled = false
            }
            val localDebugKeystore = file("$rootDir/debug.keystore")
            if (localDebugKeystore.exists()) {
                signingConfig = signingConfigs.getByName("debugConfig")
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            val includeScreenshots = providers.gradleProperty("includeScreenshots").isPresent
            all {
                it.maxParallelForks =
                    (Runtime.getRuntime().availableProcessors() / 2).coerceIn(1, 4)
                val screenshotsDir =
                    if (it.name == "testDebugUnitTest") {
                        layout.buildDirectory.dir("reports/ui-screenshots")
                    } else {
                        layout.buildDirectory.dir("reports/ui-screenshots-${it.name}")
                    }
                if (includeScreenshots) {
                    it.jvmArgumentProviders.add(
                        ScreenshotDirArgumentProvider(screenshotsDir),
                    )
                } else {
                    it.exclude("**/SeshatScreenshotFlowRobolectricTest*")
                }
                it.systemProperty(
                    "robolectric.dependency.repo.url",
                    "https://maven-central.storage-download.googleapis.com/maven2",
                )
            }
        }
    }
    dependenciesInfo {
        includeInApk = false
        includeInBundle = true
    }
    lint {
        abortOnError = true
        warningsAsErrors = true
        checkReleaseBuilds = true
        checkDependencies = false
        checkTestSources = true
        disable +=
            setOf(
                "GradleDependency",
                "AndroidGradlePluginVersion",
                "NewerVersionAvailable",
                "OldTargetApi",
            )
    }
}

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(21)
    }
}

kotlin {
    compilerOptions {
        jvmTarget = JvmTarget.JVM_17
    }
}

composeCompiler {
    stabilityConfigurationFiles.add(layout.projectDirectory.file("compose_compiler_config.conf"))
}

detekt {
    buildUponDefaultConfig = true
    config.setFrom(rootProject.file("config/detekt/detekt.yml"))
    basePath.set(rootProject.projectDir)
}

val detektReportMergeSarif =
    tasks.register<ReportMergeTask>("detektReportMergeSarif") {
        output.set(layout.buildDirectory.file("reports/detekt/merged.sarif"))
        input.from(
            layout.buildDirectory.file("reports/detekt/detekt.sarif"),
            layout.buildDirectory.file("reports/detekt/debug.sarif"),
        )
        mustRunAfter(tasks.withType<Detekt>().matching { it.name == "detekt" || it.name == "detektDebug" })
    }

tasks.withType<Detekt>().configureEach {
    reports {
        html.required.set(true)
        sarif.required.set(true)
    }
    if (name == "detekt" || name == "detektDebug") {
        finalizedBy(detektReportMergeSarif)
    }
}

kover {
    reports {
        filters {
            excludes {
                androidGeneratedClasses()
                classes("*.BuildConfig", "*.R", "*.R$*")
                annotatedBy("androidx.compose.ui.tooling.preview.Preview")
            }
        }
    }
}

aboutLibraries {
    offlineMode = true
    collect {
        configPath = rootProject.layout.projectDirectory.dir("config/aboutlibraries")
        fetchRemoteLicense = false
        includePlatform = false
    }
    library {
        duplicationMode = DuplicateMode.MERGE
        duplicationRule = DuplicateRule.SIMPLE
    }
}

tasks.named("check") {
    dependsOn(":spotlessCheck", tasks.named("detektDebug"))
}

googleServices { missingGoogleServicesStrategy = MissingGoogleServicesStrategy.WARN }

tasks
    .matching {
        it.name in setOf("assembleRelease", "bundleRelease", "packageRelease", "packageReleaseBundle")
    }.configureEach {
        val configFile = layout.projectDirectory.file("google-services.json").asFile
        doFirst {
            check(configFile.isFile) {
                "Missing app/google-services.json — release builds require a valid Firebase configuration."
            }
        }
    }

dependencies {
    constraints {
        // Inherited by testImplementation (Robolectric); Guava's Gradle Module Metadata handles
        // Android vs. JVM variant selection automatically from this single -android floor.
        implementation(libs.guava) {
            because("Fix CVE-2026-102554 in transitive Firebase Firestore and Robolectric Guava dependencies")
        }
        testImplementation(libs.bouncycastle.bcprov) {
            because(
                "Fix CVE-2026-8763, CVE-2026-13506, CVE-2026-5598, CVE-2026-0636 in transitive Robolectric Bouncy Castle dependency",
            )
        }
        testImplementation(libs.jsoup) {
            because("Fix CVE-2026-75140 in transitive Compose accessibility test jsoup dependency")
        }
        add("androidLintTool", libs.guava) {
            because("Fix CVE-2026-102554 in transitive Android Lint Guava dependency")
        }
        add("androidLintTool", libs.bouncycastle.bcprov) {
            because("Fix CVE-2026-8763 and CVE-2026-13506 in transitive Android Lint Bouncy Castle dependency")
        }
        add("androidLintTool", libs.bouncycastle.bcpkix) {
            because("Keep Android Lint Bouncy Castle PKIX module version-aligned with bcprov")
        }
        add("androidLintTool", libs.bouncycastle.bcutil) {
            because("Keep Android Lint Bouncy Castle util module version-aligned with bcprov")
        }
        add("androidLintTool", libs.commons.lang3) {
            because("Fix CVE-2025-48924 in transitive Android Lint commons-lang3 dependency")
        }
        add("androidLintTool", libs.httpclient) {
            because("Fix CVE-2020-13956 in transitive Android Lint httpclient dependency")
        }
    }

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material.icons.core)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material3.adaptive.navigation)
    implementation(libs.androidx.compose.material3.adaptive.navigation.suite)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.core.splashscreen)
    implementation(libs.androidx.datastore)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.profileinstaller)
    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.coroutines.play.services)
    implementation(libs.kotlinx.serialization.core)
    implementation(libs.kotlinx.serialization.json)
    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.crashlytics)
    implementation(libs.firebase.firestore)
    implementation(libs.firebase.auth)
    implementation(libs.androidx.credentials)
    implementation(libs.androidx.credentials.play.services)
    implementation(libs.googleid)

    testImplementation(libs.androidx.compose.ui.test.junit4)
    testImplementation(libs.androidx.compose.ui.test.junit4.accessibility)
    testImplementation(libs.androidx.core)
    testImplementation(libs.androidx.junit)
    testImplementation(libs.androidx.work.testing)
    testImplementation(libs.junit)
    testImplementation(libs.konsist)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.mockito.core)
    testImplementation(libs.robolectric)

    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.tooling)

    detektPlugins(libs.compose.rules.detekt)
}
