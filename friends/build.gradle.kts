// Friends: sealing, the server at steady.hxr.life, and what friends share. Plain Kotlin, so all of it runs in JVM tests.
plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
}
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_21) } }
java { sourceCompatibility = JavaVersion.VERSION_21; targetCompatibility = JavaVersion.VERSION_21 }
dependencies {
    api(project(":domain"))
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.okhttp)
    implementation(libs.bouncycastle)
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}
// STEADY_TEST_SERVER=http://127.0.0.1:8099 also runs two phones against a real server (LiveTest).
tasks.test {
    inputs.property("server", providers.environmentVariable("STEADY_TEST_SERVER").orElse(""))
    testLogging { events("failed", "skipped"); exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL }
}
