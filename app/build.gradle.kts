plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
}

// Opt-in laboratory build only. Production remains arm64 and uses the formal signing script.
val emulatorBuild = providers.gradleProperty("qingkeEmulator").map { it.toBoolean() }.orElse(false)

android {
    namespace = "com.lzx21.schedule"
    compileSdk = 37
    compileSdkMinor = 2
    buildToolsVersion = "36.0.0"

    defaultConfig {
        applicationId = "com.lzx21.schedule"
        minSdk = 26
        targetSdk = 36
        ndk { abiFilters += if (emulatorBuild.get()) "x86_64" else "arm64-v8a" }
        versionCode = 26
        versionName = "1.7.0"
    }

    buildTypes {
        getByName("release") {
            if (emulatorBuild.get()) signingConfig = signingConfigs.getByName("debug")
            isDebuggable = false
            isJniDebuggable = false
            // Keep the device-tested code paths for the first release.
            // APK signing and the upgrade lineage are applied by tools/build-release.ps1.
            isMinifyEnabled = false
            isShrinkResources = false
        }
    }

    sourceSets.getByName("main").kotlin.directories.add("src/bit/java")
    // Reuse the existing, school-independent inbox and agenda feature sources.
    // Only these directories are shared; the TJU importer/application are excluded.
    sourceSets.getByName("main").kotlin.directories.addAll(listOf(
        "../tju-app/src/main/java/com/lzx21/schedule/messages",
        "../tju-app/src/main/java/com/lzx21/schedule/ui/agenda",
    ))
    sourceSets.getByName("test").kotlin.directories.add("../tju-app/src/test/java/com/lzx21/schedule/messages")

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
    }
    testOptions.unitTests.isIncludeAndroidResources = true
    testOptions.unitTests.all {
        // Native graphics and SQLite shadows register process-global JNI state on Windows.
        // Keep each test class in its own worker instead of mixing incompatible runtime modes.
        it.forkEvery = 1
        it.maxParallelForks = 2
        // Only forward caller-supplied network settings for Robolectric's SDK resolver.
        listOf("http.proxyHost", "http.proxyPort", "https.proxyHost", "https.proxyPort", "http.nonProxyHosts").forEach { key ->
            System.getProperty(key)?.let { value -> it.systemProperty(key, value) }
        }
        it.systemProperty("robolectric.dependency.repo.url", "https://repo.maven.apache.org/maven2")
    }
}

ksp { arg("room.schemaLocation", "$projectDir/schemas") }

androidComponents {
    beforeVariants(selector().withBuildType("release")) { variant ->
        variant.hostTests.values.filter { it.type == com.android.build.api.variant.HostTestBuilder.UNIT_TEST_TYPE }
            .forEach { it.enable = true }
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2025.10.01"))
    implementation("androidx.activity:activity-compose:1.11.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel:2.9.4")
    implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:2.9.4")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.4")
    implementation("androidx.room:room-runtime:2.8.3")
    implementation("androidx.room:room-ktx:2.8.3")
    ksp("androidx.room:room-compiler:2.8.3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui-tooling-preview")

    debugImplementation("androidx.compose.ui:ui-tooling")

    implementation(project(":school-browser"))

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.10.2")
    testImplementation("org.robolectric:robolectric:4.16.1")
    testImplementation("androidx.test:core:1.7.0")
    testImplementation("androidx.compose.ui:ui-test-junit4")
}
