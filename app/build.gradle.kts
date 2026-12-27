import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

android {
    namespace = "com.rfwalker.app"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.rfwalker.app"
        minSdk = 30
        targetSdk = 36
        versionCode = 2
        versionName = "1.0.1"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // Settings > About. "unknown" when git is missing or this is not a git checkout.
        val gitHash = runCatching {
            providers.exec { commandLine("git", "rev-parse", "--short", "HEAD") }.standardOutput.asText.get().trim()
        }.getOrNull()?.ifEmpty { null } ?: "unknown"
        buildConfigField("String", "GIT_HASH", "\"$gitHash\"")
        // Debug builds keep 0 (shown as "—") so BuildConfig does not change on every debug build and tests stay cacheable.
        buildConfigField("long", "BUILD_TIME_MS", "0L")
    }

    buildFeatures { compose = true; buildConfig = true }

    // The release key lives outside the repo, next to its password file. Without them the release APK is left unsigned.
    val releaseKey = File(System.getProperty("user.home"), ".android/rfwalker-release.jks")
    val releaseKeyProps = File(System.getProperty("user.home"), ".android/rfwalker-release.properties")
    if (releaseKey.exists() && releaseKeyProps.exists()) {
        val props = Properties().apply { releaseKeyProps.inputStream().use { load(it) } }
        signingConfigs.create("release") {
            storeFile = releaseKey
            storePassword = props.getProperty("storePassword")
            keyAlias = props.getProperty("keyAlias")
            keyPassword = props.getProperty("storePassword")
        }
    }

    buildTypes {
        // Shrunk build for sharing the APK (the unshrunk debug APK is ~66 MB, mostly icons and
        // tooling). Signed with the release key since v1.0; builds before that used the debug key.
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            signingConfig = signingConfigs.findByName("release")
            buildConfigField("long", "BUILD_TIME_MS", "${System.currentTimeMillis()}L")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    testOptions { unitTests.isReturnDefaultValues = true }

    // API level rule (docs/02-architecture.md): a platform call newer than minSdk without a version check is fatal,
    // so every assembleRelease (lintVitalRelease) fails on it. Found 2026-12-04: TelephonyCallback (API 31) unguarded.
    lint { fatal += "NewApi" }
}

kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
}

// Room schema JSON per database version, committed so every later version gets a real migration.
ksp { arg("room.schemaLocation", "$projectDir/schemas") }
// MigrationTestHelper reads the exported schemas from the test APK's assets.
android.sourceSets.getByName("androidTest").assets.directories.add("$projectDir/schemas")

dependencies {
    implementation(project(":core"))

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.androidx.compose.ui.tooling.preview)
    debugImplementation(libs.androidx.compose.ui.tooling)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation.compose)

    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    implementation(libs.androidx.hilt.navigation.compose)

    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.kotlinx.coroutines.android)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)

    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.core)
    androidTestImplementation(libs.androidx.room.testing)
    androidTestImplementation(libs.kotlinx.coroutines.test)

    // room-testing's MigrationTestHelper needs kotlinx-serialization 1.8; navigation brings 1.7.3 into the tested
    // (debug) APK, whose copy wins in the test APK and fails with AbstractMethodError. Debug only; release unchanged.
    constraints {
        debugImplementation("org.jetbrains.kotlinx:kotlinx-serialization-core:1.8.1") {
            because("MigrationTestHelper (room-migration 2.8.5) is built against kotlinx-serialization 1.8")
        }
    }
}
