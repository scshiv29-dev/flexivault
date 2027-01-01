import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    `java-library`
    id("org.jetbrains.kotlin.jvm")
}

// Plain JVM module: vault logic with no Android or UI dependency, so the
// compatibility tests run in seconds without a device.
java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}
kotlin { compilerOptions { jvmTarget.set(JvmTarget.JVM_17) } }

// Shared with the React Native app until cutover, so there is one copy.
val sharedCrypto = "../../android/app/src/main/java/com/shivamchaudhary/flexiauth/crypto"
sourceSets.main { kotlin.srcDir(sharedCrypto) }
tasks.named<org.jetbrains.kotlin.gradle.tasks.KotlinCompile>("compileKotlin") {
    exclude("FlexiVaultCrypto*.kt")
}

dependencies {
    // Android provides org.json at runtime.
    compileOnly("org.json:json:20240303")
    testImplementation("org.json:json:20240303")
    api("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.10.2")
    testImplementation("junit:junit:4.13.2")
}
