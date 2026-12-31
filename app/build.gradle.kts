import kotlinx.kover.gradle.plugin.dsl.AggregationType
import kotlinx.kover.gradle.plugin.dsl.CoverageUnit
import java.util.zip.ZipFile

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.detekt)
    alias(libs.plugins.spotless)
    alias(libs.plugins.kover)
    alias(libs.plugins.roborazzi)
    alias(libs.plugins.baselineprofile)
    jacoco
}

fun releaseSetting(name: String) =
    providers
        .gradleProperty(name)
        .orElse(providers.environmentVariable(name))

val configuredVersionCode = releaseSetting("VERSION_CODE")
val configuredVersionName = releaseSetting("VERSION_NAME")

val resolvedVersionCode: Int =
    if (configuredVersionCode.isPresent) {
        val value = configuredVersionCode.get().trim()
        val parsed = value.toIntOrNull()
        if (parsed == null || parsed !in 1..2_100_000_000) {
            throw GradleException("VERSION_CODE must be an integer between 1 and 2100000000, but was '$value'.")
        }
        parsed
    } else {
        1
    }

val resolvedVersionName: String =
    if (configuredVersionName.isPresent) {
        configuredVersionName.get().trim().ifBlank {
            throw GradleException("VERSION_NAME must not be blank.")
        }
    } else {
        "1.0"
    }

val releaseStoreFile = releaseSetting("RELEASE_STORE_FILE")
val releaseStorePassword = releaseSetting("RELEASE_STORE_PASSWORD")
val releaseKeyAlias = releaseSetting("RELEASE_KEY_ALIAS")
val releaseKeyPassword = releaseSetting("RELEASE_KEY_PASSWORD")

val releaseSigningValues = listOf(releaseStoreFile, releaseStorePassword, releaseKeyAlias, releaseKeyPassword)
val hasReleaseSigning = releaseSigningValues.all { it.isPresent && it.get().isNotBlank() }
val hasPartialReleaseSigning = !hasReleaseSigning && releaseSigningValues.any { it.isPresent && it.get().isNotBlank() }

if (hasPartialReleaseSigning) {
    logger.warn(
        "Release signing is partially configured, so the release build will be unsigned. " +
            "Provide RELEASE_STORE_FILE, RELEASE_STORE_PASSWORD, RELEASE_KEY_ALIAS and RELEASE_KEY_PASSWORD to sign releases.",
    )
}

android {
    namespace = "com.tecruz.countrytracker"
    compileSdk {
        version =
            release(
                libs.versions.compileSdk
                    .get()
                    .toInt(),
            ) {
                minorApiLevel =
                    libs.versions.compileSdkMinor
                        .get()
                        .toInt()
            }
    }

    defaultConfig {
        applicationId = "com.tecruz.countrytracker"
        minSdk =
            libs.versions.minSdk
                .get()
                .toInt()
        targetSdk =
            libs.versions.targetSdk
                .get()
                .toInt()
        versionCode = resolvedVersionCode
        versionName = resolvedVersionName

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables {
            useSupportLibrary = true
        }
    }

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = file(releaseStoreFile.get())
                storePassword = releaseStorePassword.get()
                keyAlias = releaseKeyAlias.get()
                keyPassword = releaseKeyPassword.get()
            }
        }
    }

    buildTypes {
        debug {
            enableUnitTestCoverage = true
            enableAndroidTestCoverage = true
        }
        release {
            isMinifyEnabled = true
            // Resource shrinking stays off until the signed candidate can be smoke-tested on a
            // device. R8 already removes unused code, and lint-identified unused resources are
            // deleted directly instead. Revisit after the first Play release.
            isShrinkResources = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            if (hasReleaseSigning) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
        // Created by the Baseline Profile plugin. The benchmark and non-minified
        // variants are installed on a device, so they need a signing identity even
        // when release signing is not configured locally.
        maybeCreate("benchmarkRelease").apply {
            signingConfig = signingConfigs.getByName("debug")
        }
        maybeCreate("nonMinifiedRelease").apply {
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
        }
    }

    sourceSets {
        getByName("androidTest") {
            assets.srcDir("$projectDir/schemas")
        }
    }

    lint {
        baseline = file("lint-baseline.xml")
        warningsAsErrors = false
        abortOnError = true
        checkReleaseBuilds = true
        xmlReport = true
        htmlReport = true
        htmlOutput = file("${project.layout.buildDirectory.get()}/reports/lint/lint-results.html")
        xmlOutput = file("${project.layout.buildDirectory.get()}/reports/lint/lint-results.xml")
        checkDependencies = true
    }
}

/** Copies the root NOTICE into the app's assets without duplicating its text. */
abstract class PackageNoticeTask : DefaultTask() {
    @get:InputFile
    abstract val notice: RegularFileProperty

    @get:OutputDirectory
    abstract val outputDirectory: DirectoryProperty

    @TaskAction
    fun packageNotice() {
        val destination =
            outputDirectory
                .get()
                .asFile
                .apply { mkdirs() }
                .resolve("NOTICE")
        notice.get().asFile.copyTo(destination, overwrite = true)
    }
}

// The Unicode CLDR names require their copyright and permission notice to
// accompany distributed copies. Ship the repository NOTICE as an asset, copied
// rather than duplicated so the two cannot drift, and check it in the release
// bundle in CI.
val packageNotice =
    tasks.register<PackageNoticeTask>("packageNotice") {
        notice.set(rootProject.layout.projectDirectory.file("NOTICE"))
        outputDirectory.set(layout.buildDirectory.dir("generated/noticeAssets"))
    }

androidComponents {
    onVariants { variant ->
        variant.sources.assets?.addGeneratedSourceDirectory(packageNotice, PackageNoticeTask::outputDirectory)
    }
}

// Baseline Profile generation is driven by the :baselineprofile test module.
// Profiles are written into the source tree so a reviewed profile can ship with
// the release they were generated for (regenerate for every release).
baselineProfile {
    saveInSrc = true
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

detekt {
    buildUponDefaultConfig = true
    allRules = false
    config.setFrom(files("$rootDir/config/detekt/detekt.yml"))
    baseline = file("$rootDir/config/detekt/baseline.xml")
    parallel = true
}

tasks.withType<io.gitlab.arturbosch.detekt.Detekt>().configureEach {
    reports {
        html.required.set(true)
        xml.required.set(true)
        txt.required.set(false)
        sarif.required.set(false)
    }
}

// Spotless Configuration
spotless {
    kotlin {
        target("src/**/*.kt")
        targetExclude("**/build/**")
        ktlint(libs.versions.ktlint.get())
            .editorConfigOverride(
                mapOf(
                    "android" to "true",
                    "max_line_length" to "120",
                    "indent_size" to "4",
                    "continuation_indent_size" to "4",
                    "insert_final_newline" to "true",
                    "ktlint_standard_no-wildcard-imports" to "disabled",
                    "ktlint_standard_package-name" to "disabled",
                    "ktlint_standard_function-naming" to "disabled",
                    "ktlint_standard_backing-property-naming" to "disabled",
                ),
            )
        trimTrailingWhitespace()
        endWithNewline()
    }
    kotlinGradle {
        target("*.gradle.kts")
        ktlint(libs.versions.ktlint.get())
    }
}

// Kover Configuration
kover {
    reports {
        filters {
            excludes {
                // Generated classes
                classes(
                    "*.R",
                    "*.R$*",
                    "*.BuildConfig",
                    "*.Manifest*",
                    // Test classes and test-only helpers
                    "*.*Test*",
                    // Room generated
                    "*.*_Impl*",
                )
                packages(
                    // Preview-only infrastructure
                    "*.preview",
                )
                annotatedBy(
                    // Room's generated database implementation
                    "androidx.room.Database",
                    "com.tecruz.countrytracker.core.designsystem.preview.DevicePreviews",
                    "com.tecruz.countrytracker.core.designsystem.preview.DeviceThemePreviews",
                )
            }
        }

        total {
            xml {
                onCheck = false
            }
            html {
                onCheck = false
            }
            verify {
                rule {
                    // Aggregate line coverage. Measured baseline after the exclusion cleanup:
                    // 67.59% (1491 covered / 2206 lines). Floor of the baseline minus 2 points.
                    minBound(65, CoverageUnit.LINE, AggregationType.COVERED_PERCENTAGE)
                }
            }
        }
    }
}

// JaCoCo Configuration (instrumented tests only — unit test coverage is handled by Kover)
jacoco {
    toolVersion = "0.8.14"
}

// Exclude generated files from instrumented-test coverage
val jacocoExcludes =
    listOf(
        "**/R.class",
        "**/R$*.class",
        "**/BuildConfig.*",
        "**/Manifest*.*",
        "**/*Test*.*",
        "android/**/*.*",
        // Room generated
        "**/*_Impl*.*",
        "**/dao/*Dao_Impl*.*",
        // Preview only - keep everything else included for maximum measurement
        "**/preview/*.*",
    )

fun debugClassDirectories(): ConfigurableFileCollection =
    files(
        fileTree(
            "${project.layout.buildDirectory.get()}/intermediates/javac/debug/compileDebugJavaWithJavac/classes",
        ) { exclude(jacocoExcludes) },
        fileTree(
            "${project.layout.buildDirectory.get()}/intermediates/built_in_kotlinc/debug/compileDebugKotlin/classes",
        ) { exclude(jacocoExcludes) },
    )

tasks.register<JacocoReport>("jacocoAndroidTestReport") {
    group = "verification"
    description = "Generates code coverage report for instrumented tests (on-device)"

    dependsOn("connectedDebugAndroidTest")

    reports {
        xml.required.set(true)
        html.required.set(true)
        csv.required.set(false)
        xml.outputLocation.set(
            file(
                "${project.layout.buildDirectory.get()}/reports/jacoco/jacocoAndroidTestReport/jacocoAndroidTestReport.xml",
            ),
        )
        html.outputLocation.set(
            file("${project.layout.buildDirectory.get()}/reports/jacoco/jacocoAndroidTestReport/html"),
        )
    }

    val mainSrc = "${project.projectDir}/src/main/kotlin"

    sourceDirectories.setFrom(files(mainSrc))
    classDirectories.setFrom(debugClassDirectories())
    executionData.setFrom(
        fileTree(project.layout.buildDirectory.get()) {
            include("outputs/code_coverage/**/connected/**/*.ec")
        },
    )
}

/**
 * Combined report: merges JaCoCo unit test .exec files with instrumented test .ec
 * files into a single JaCoCo HTML/XML report.
 *
 * Note: for unit-test-only coverage with Compose-aware instrumentation, prefer
 * Kover tasks (koverHtmlReport / koverXmlReport). This combined report uses
 * JaCoCo data for both unit and instrumented tests.
 */
tasks.register<JacocoReport>("jacocoCombinedReport") {
    group = "verification"
    description = "Generates combined JaCoCo coverage report for both unit and instrumented tests"

    dependsOn("testDebugUnitTest", "connectedDebugAndroidTest")

    reports {
        xml.required.set(true)
        html.required.set(true)
        csv.required.set(false)
        xml.outputLocation.set(
            file("${project.layout.buildDirectory.get()}/reports/jacoco/jacocoCombinedReport/jacocoCombinedReport.xml"),
        )
        html.outputLocation.set(file("${project.layout.buildDirectory.get()}/reports/jacoco/jacocoCombinedReport/html"))
    }

    val mainSrc = "${project.projectDir}/src/main/kotlin"

    sourceDirectories.setFrom(files(mainSrc))
    classDirectories.setFrom(debugClassDirectories())
    executionData.setFrom(
        fileTree(project.layout.buildDirectory.get()) {
            include(
                // JaCoCo unit test coverage
                "outputs/unit_test_code_coverage/**/*.exec",
                // JaCoCo instrumented test coverage
                "outputs/code_coverage/**/connected/**/*.ec",
            )
        },
    )
}

dependencies {
    // Core Android
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.core.splashscreen)
    implementation(libs.androidx.activity.compose)

    // Lifecycle
    implementation(libs.bundles.lifecycle)

    // Compose
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.bundles.compose)

    // Navigation
    implementation(libs.androidx.navigation.compose)
    implementation(libs.kotlinx.serialization.json)

    // Room
    implementation(libs.bundles.room)
    ksp(libs.androidx.room.compiler)

    // Koin
    implementation(libs.koin.android)
    implementation(libs.koin.androidx.compose)

    // Coroutines
    implementation(libs.kotlinx.coroutines.android)

    // Baseline Profiles are installed by the ProfileInstaller at app startup.
    implementation(libs.androidx.profileinstaller)

    // Unit Testing
    testImplementation(libs.bundles.testing)
    testImplementation(libs.robolectric)
    testImplementation(libs.roborazzi)
    testImplementation(libs.roborazzi.compose)
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)
    testImplementation(libs.androidx.compose.ui.test.manifest)

    // Android Testing
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.bundles.android.testing)
    androidTestImplementation(libs.mockk.android)
    androidTestImplementation(libs.androidx.room.testing)

    // Debug
    debugImplementation(libs.bundles.compose.debug)

    // Baseline Profile and macrobenchmarks, run from the :baselineprofile module.
    baselineProfile(project(":baselineprofile"))
}

/*
 * Robolectric resolves its Android runtime jar from Maven Central at test time, outside
 * Gradle's cache and retries. CI repeatedly got HTTP 429 there and lost whole jobs during
 * class setup. Resolve the exact jar through Gradle instead and run Robolectric offline
 * against that directory. The coordinate (cataloged in gradle/libs.versions.toml) must
 * describe the SDK declared in app/src/test/resources/robolectric.properties;
 * verifyRobolectricRuntime enforces it by reading the resolved jar's build.prop, so an
 * SDK bump fails loudly instead of silently.
 */
val robolectricRuntime by configurations.creating {
    isCanBeConsumed = false
    isCanBeResolved = true
}

dependencies {
    robolectricRuntime(libs.android.all.instrumented)
}

val robolectricRuntimeDirectory = layout.buildDirectory.dir("robolectric-runtime")

val prepareRobolectricRuntime by tasks.registering(Sync::class) {
    from(robolectricRuntime)
    into(robolectricRuntimeDirectory)
}

val verifyRobolectricRuntime by tasks.registering {
    dependsOn(prepareRobolectricRuntime)
    val propertiesFile = file("src/test/resources/robolectric.properties")
    val runtimeDirectory = robolectricRuntimeDirectory.get().asFile
    doLast {
        val configuredSdk =
            propertiesFile
                .readLines()
                .map(String::trim)
                .firstOrNull { it.startsWith("sdk=") }
                ?.substringAfter("sdk=")
                ?: throw GradleException("$propertiesFile must declare sdk=")
        val runtimeJar =
            runtimeDirectory
                .listFiles()
                .orEmpty()
                .firstOrNull { it.extension == "jar" }
                ?: throw GradleException("No Robolectric runtime jar was resolved into $runtimeDirectory")
        val runtimeSdk =
            ZipFile(runtimeJar).use { zip ->
                val entry =
                    zip.getEntry("build.prop")
                        ?: throw GradleException("${runtimeJar.name} has no build.prop")
                zip.getInputStream(entry).bufferedReader().useLines { lines ->
                    lines
                        .map(String::trim)
                        .firstOrNull { it.startsWith("ro.build.version.sdk=") }
                        ?.substringAfter("=")
                }
            } ?: throw GradleException("${runtimeJar.name} build.prop has no ro.build.version.sdk")
        if (runtimeSdk != configuredSdk) {
            throw GradleException(
                "Robolectric runtime ${runtimeJar.name} is API $runtimeSdk but robolectric.properties " +
                    "declares sdk=$configuredSdk. Update the android-all-instrumented coordinate " +
                    "in gradle/libs.versions.toml.",
            )
        }
    }
}

tasks.withType<Test>().configureEach {
    javaLauncher.set(
        javaToolchains.launcherFor {
            languageVersion.set(
                org.gradle.jvm.toolchain.JavaLanguageVersion
                    .of(
                        libs.versions.testJdk
                            .get()
                            .toInt(),
                    ),
            )
        },
    )
    dependsOn(verifyRobolectricRuntime)
    systemProperty("robolectric.offline", "true")
    systemProperty("robolectric.dependency.dir", robolectricRuntimeDirectory.get().asFile.absolutePath)
}
