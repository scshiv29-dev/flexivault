import groovy.json.JsonSlurper
import java.util.Properties
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Autofill, passkeys and their resources are shared with the React Native app
// until cutover, so there is one copy.
val current = "../../android/app/src"
val currentPackage = "$current/main/java/com/shivamchaudhary/flexiauth"
@Suppress("UNCHECKED_CAST")
val expo = (JsonSlurper().parse(file("../../app.json")) as Map<String, Map<String, Any>>).getValue("expo")

// The same signing file as the current app. Updates only install over it when
// the key is the same. Without the file, release builds stay unsigned.
val signingRoot = file("../../android")
val signing = Properties().apply {
    signingRoot.resolve("keystore.properties").takeIf { it.exists() }?.inputStream()?.use(::load)
}

android {
    namespace = "com.shivamchaudhary.flexiauth"
    compileSdk = 36
    buildToolsVersion = "36.0.0"

    defaultConfig {
        applicationId = "com.shivamchaudhary.flexiauth"
        minSdk = 24
        targetSdk = 36
        versionCode = (expo.getValue("android") as Map<*, *>)["versionCode"] as Int
        versionName = expo["version"] as String
    }
    if (!signing.isEmpty) signingConfigs.create("release") {
        storeFile = signingRoot.resolve(signing.getProperty("storeFile"))
        storePassword = signing.getProperty("storePassword")
        keyAlias = signing.getProperty("keyAlias")
        keyPassword = signing.getProperty("keyPassword")
    }
    buildTypes {
        debug {
            // Installs beside the current app, with its own empty vault.
            applicationIdSuffix = ".native.debug"
            versionNameSuffix = "-native"
        }
        release {
            signingConfig = signingConfigs.findByName("release")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
        }
    }
    sourceSets {
        getByName("main") {
            kotlin.srcDirs("$currentPackage/autofill", "$currentPackage/passkeys")
            res.srcDir("$current/main/res")
        }
        getByName("test") { kotlin.srcDirs("$current/test/java/com/shivamchaudhary/flexiauth/autofill", "$current/test/java/com/shivamchaudhary/flexiauth/passkeys") }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        // java.time and java.util.Base64 on Android 7.
        isCoreLibraryDesugaringEnabled = true
    }
    buildFeatures { compose = true }
    packaging { resources.excludes += setOf("META-INF/*.version", "META-INF/LICENSE*", "DebugProbesKt.bin", "kotlin-tooling-metadata.json") }
    testOptions.unitTests {
        isIncludeAndroidResources = true
        all {
            it.maxHeapSize = "2g"
            it.maxParallelForks = 2
        }
    }
    lint {
        checkDependencies = true
        error += "NewApi"
    }
}
kotlin { compilerOptions { jvmTarget.set(JvmTarget.JVM_17) } }

// The React Native bridges; the repository calls the shared code directly.
tasks.withType<org.jetbrains.kotlin.gradle.tasks.KotlinCompile>().configureEach {
    exclude("FlexiVault*Module.kt", "FlexiVault*Package.kt")
}

dependencies {
    implementation(project(":core"))
    implementation(platform("androidx.compose:compose-bom:2026.03.00"))
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.activity:activity-compose:1.12.4")
    implementation("androidx.fragment:fragment-ktx:1.8.9")
    implementation("androidx.appcompat:appcompat:1.7.1")
    implementation("androidx.core:core-splashscreen:1.2.0")
    implementation("androidx.biometric:biometric:1.2.0-alpha04")
    implementation("androidx.credentials:credentials:1.6.0")
    implementation("com.journeyapps:zxing-android-embedded:4.3.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.1.5")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    testImplementation("org.robolectric:robolectric:4.16.1")
    testImplementation("androidx.test:core:1.7.0")
    testImplementation(platform("androidx.compose:compose-bom:2026.03.00"))
    testImplementation("androidx.compose.ui:ui-test-junit4")
}
