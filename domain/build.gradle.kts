// Pure Kotlin: every engine runs in plain JVM tests with no Android, database or network.
plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
}
// No pinned toolchain: builds with any JDK 21+ (Terminal's openjdk@21 or Android Studio's bundled JBR), emitting Java 21 bytecode.
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_21) } }
java { sourceCompatibility = JavaVersion.VERSION_21; targetCompatibility = JavaVersion.VERSION_21 }
dependencies {
    implementation(libs.kotlinx.serialization.json)
    testImplementation(libs.junit)
}
