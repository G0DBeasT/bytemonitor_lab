import java.util.Properties
import java.io.FileInputStream

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.google.devtools.ksp)
}

val appVersionName = "2.4.0"


base {
    archivesName.set("ByteMonitor-v$appVersionName")
}

android {
    namespace = "com.godbeast.datamonitor"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.godbeast.datamonitor"
        minSdk = 29
        targetSdk = 37
        versionCode = 42
        versionName = appVersionName
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        create("release") {
            val keystorePropertiesFile = rootProject.file("local.properties")
            val keystoreProperties = Properties()

            if (keystorePropertiesFile.exists()) {
                keystoreProperties.load(FileInputStream(keystorePropertiesFile))
            }

            val releaseStoreFile = keystoreProperties.getProperty("RELEASE_STORE_FILE")
            if (!releaseStoreFile.isNullOrEmpty() && file(releaseStoreFile).exists()) {
                storeFile = file(releaseStoreFile)
                storePassword = keystoreProperties.getProperty("RELEASE_STORE_PASSWORD") ?: ""
                keyAlias = keystoreProperties.getProperty("RELEASE_KEY_ALIAS") ?: ""
                keyPassword = keystoreProperties.getProperty("RELEASE_KEY_PASSWORD") ?: ""
            }
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            val releaseSigning = signingConfigs.getByName("release")
            if (releaseSigning.storeFile != null) {
                signingConfig = releaseSigning
            } else {
                signingConfig = signingConfigs.getByName("debug")
            }
            ndk {
                debugSymbolLevel = "FULL"
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }

    // Screenshot tests live in src/test and render Compose on the JVM through
    // Robolectric. They are OPT-IN (-PenableScreenshots=true) so a normal
    // assembleDebug/assembleRelease never resolves Roborazzi/Robolectric and
    // cannot be broken by them. See preview/README.md and .github/workflows.
    testOptions {
        unitTests.isIncludeAndroidResources = true
        unitTests.all {
            it.systemProperty("robolectric.logging.enabled", "true")
            it.maxHeapSize = "3g"
            // Roborazzi writes/compares baselines relative to the module dir.
            it.workingDir = projectDir
            // The Roborazzi Gradle plugin is not applied, so forward its flags
            // from -P… to the test JVM ourselves.
            listOf("roborazzi.test.record", "roborazzi.test.verify", "roborazzi.test.compare")
                .forEach { key ->
                    project.findProperty(key)?.let { value ->
                        it.systemProperty(key, value.toString())
                    }
                }
        }
    }

    // The screenshot sources live OUTSIDE the default test source set, so they
    // are only compiled when -PenableScreenshots=true pulls in their deps.
    // Without this, `assembleDebug` and `testDebugUnitTest` never see them.
    if (project.hasProperty("enableScreenshots")) {
        sourceSets.getByName("test").java.srcDir("src/screenshotTest/java")
    }


    @Suppress("UnstableApiUsage")
    bundle {
        language {
            enableSplit = false
        }
    }


}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.core.splashscreen)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.navigation3.ui)
    implementation(libs.androidx.navigation3.runtime)
    implementation(libs.androidx.compose.material3.adaptive.navigation3)
    implementation(libs.androidx.compose.material3.adaptive.layout)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.core)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.retrofit)
    implementation(libs.converter.moshi)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.accompanist.permissions)
    implementation(libs.logging.interceptor)
    implementation(libs.okhttp)
    implementation(libs.moshi.kotlin)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.material)
    implementation(libs.play.app.update)
    implementation(libs.play.app.update.ktx)
    implementation(libs.androidx.fragment.ktx)
    implementation(libs.androidx.work.runtime.ktx)
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.androidx.core)
    testImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.runner)
    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    "ksp"(libs.moshi.kotlin.codegen)

    // Only wired when explicitly requested, so the app build stays independent
    // of the screenshot tooling.
    if (project.hasProperty("enableScreenshots")) {
        testImplementation(libs.roborazzi)
        testImplementation(libs.roborazzi.compose)
        testImplementation(libs.roborazzi.junit.rule)
        testImplementation(libs.robolectric)
        testImplementation(libs.androidx.compose.ui.test.junit4)
        testImplementation(libs.androidx.core)
    }
}
tasks.register<Copy>("copyReleaseOutputs") {
    description = "Copies the release APK and AAB files to a single directory for easier access."
    dependsOn("bundleRelease", "assembleRelease")
    from(layout.buildDirectory.dir("outputs/bundle/release")) {
        include("*.aab")
    }
    from(layout.buildDirectory.dir("outputs/apk/release")) {
        include("*.apk")
    }
    into(layout.buildDirectory.dir("outputs/all-releases"))
}