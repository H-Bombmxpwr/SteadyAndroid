import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
}

// CI supplies secrets through the environment; local builds keep using the ignored properties file.
val keystoreProps = Properties().apply {
    val f = rootProject.file("keystore.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}

fun signingValue(environment: String, property: String): String? =
    providers.environmentVariable(environment).orNull?.takeIf { it.isNotBlank() }
        ?: keystoreProps.getProperty(property)?.takeIf { it.isNotBlank() }

// Local, gitignored settings (SDK path, API keys).
val localProps = Properties().apply {
    val f = rootProject.file("local.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}

val releaseStoreFile = signingValue("ANDROID_SIGNING_STORE_FILE", "storeFile")
val requireReleaseSigning = providers.gradleProperty("steady.requireReleaseSigning").orNull == "true"
check(!requireReleaseSigning || releaseStoreFile != null) { "Release signing is required. Configure the Android signing secrets (docs/ci-builds.md)." }
val releaseVersionCode = providers.gradleProperty("steady.versionCode").orNull?.let {
    requireNotNull(it.toIntOrNull()?.takeIf { code -> code in 1..2_100_000_000 }) {
        "steady.versionCode must be an integer between 1 and 2100000000"
    }
} ?: 1

android {
    namespace = "com.hunter.steady"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        applicationId = "com.hunter.steady.android"
        minSdk = 28
        targetSdk = 37
        versionCode = releaseVersionCode
        versionName = providers.gradleProperty("steady.versionName").orElse("1.0.0").get()
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // Optional owner-funded AI proxy (spec §7.2). Empty = BYOK only. Never a raw API key.
        resValue("string", "package_name", "com.hunter.steady.android")
        buildConfigField("String", "AI_PROXY_URL", "\"${(project.findProperty("steady.aiProxyUrl") ?: "")}\"")
        // USDA FoodData Central key for food search (free at https://fdc.nal.usda.gov/api-key-signup), kept in the
        // gitignored local.properties as steady.fdcKey. Empty = the shared DEMO_KEY (a handful of searches an hour).
        // Lookup order: STEADY_FDC_KEY env var (CI), -Psteady.fdcKey / gradle.properties, then local.properties.
        val fdcKey = providers.environmentVariable("STEADY_FDC_KEY").orNull?.takeIf { it.isNotBlank() }
            ?: (project.findProperty("steady.fdcKey") as String?)?.takeIf { it.isNotBlank() }
            ?: localProps.getProperty("steady.fdcKey").orEmpty()
        buildConfigField("String", "FDC_API_KEY", "\"$fdcKey\"")
        // Friends (docs/friends.md). -Psteady.friendsServer=http://10.0.2.2:8099 tries a debug build against a server on this computer.
        buildConfigField("String", "FRIENDS_SERVER", "\"${providers.gradleProperty("steady.friendsServer").orElse("https://steady.hxr.life").get()}\"")
        // Wakes the phone when a friend writes. From Firebase's google-services.json: the gitignored app/google-services.json,
        // or its contents in the GOOGLE_SERVICES_JSON env var (CI). Without it Friends works, and checks every 15 minutes.
        val firebase = (providers.environmentVariable("GOOGLE_SERVICES_JSON").orNull?.takeIf { it.isNotBlank() } ?: file("google-services.json").takeIf { it.exists() }?.readText())
            ?.let { groovy.json.JsonSlurper().parseText(it) as Map<*, *> }
        val project = firebase?.get("project_info") as Map<*, *>?
        val client = (firebase?.get("client") as List<*>?)?.map { it as Map<*, *> }?.first { ((it["client_info"] as Map<*, *>)["android_client_info"] as Map<*, *>)["package_name"] == "com.hunter.steady.android" }
        mapOf("PROJECT" to project?.get("project_id"), "SENDER" to project?.get("project_number"), "APP" to (client?.get("client_info") as Map<*, *>?)?.get("mobilesdk_app_id"),
            "KEY" to ((client?.get("api_key") as List<*>?)?.first() as Map<*, *>?)?.get("current_key")).forEach { (name, value) -> buildConfigField("String", "FIREBASE_$name", "\"${value ?: ""}\"") }
    }

    signingConfigs {
        if (releaseStoreFile != null) {
            create("release") {
                storeFile = rootProject.file(releaseStoreFile)
                storePassword = requireNotNull(signingValue("ANDROID_KEYSTORE_PASSWORD", "storePassword")) { "Missing release store password" }
                keyAlias = requireNotNull(signingValue("ANDROID_KEY_ALIAS", "keyAlias")) { "Missing release key alias" }
                keyPassword = requireNotNull(signingValue("ANDROID_KEY_PASSWORD", "keyPassword")) { "Missing release key password" }
            }
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            resValue("string", "package_name", "com.hunter.steady.android.debug")
            versionNameSuffix = "-debug"
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfigs.findByName("release")?.let { signingConfig = it }
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
        resValues = true
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }
    testOptions { unitTests.isIncludeAndroidResources = true }
}

kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_21) } }

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
    arg("room.generateKotlin", "true")
}

dependencies {
    implementation(project(":domain"))
    implementation(project(":friends"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.process)
    implementation(libs.androidx.navigation.compose)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons)
    debugImplementation(libs.compose.ui.tooling)
    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)
    implementation(libs.datastore.preferences)
    implementation(libs.work.runtime)
    implementation(libs.glance.appwidget)
    implementation(libs.glance.material3)
    implementation(libs.health.connect)
    implementation(libs.camerax.camera2)
    implementation(libs.camerax.lifecycle)
    implementation(libs.camerax.view)
    implementation(libs.biometric)
    implementation(libs.mlkit.barcode)
    implementation(libs.mlkit.text)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.okhttp)
    implementation(libs.firebase.messaging)
    implementation(libs.zxing)
    implementation(libs.media3.transformer)
    implementation(libs.media3.common)
    implementation(libs.media3.effect)
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.okhttp.mockwebserver)
}

// Dev helper: wipe the DEBUG app's data on the connected phone/emulator so the next launch starts at onboarding.
// Attach it to Run in Android Studio (Run → Edit Configurations → app → Before launch → + → Run Gradle task → :app:clearDebugData).
// Never touches the release app (com.hunter.steady.android) — that's the copy a friend or you actually use.
tasks.register<Exec>("clearDebugData") {
    group = "steady"
    description = "Clears com.hunter.steady.android.debug's data on the connected device (fresh onboarding)."
    executable(androidComponents.sdkComponents.adb.get().asFile)
    args("shell", "pm", "clear", "com.hunter.steady.android.debug")
    isIgnoreExitValue = true // first-ever run: app not installed yet, nothing to clear
}
