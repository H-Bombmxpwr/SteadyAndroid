package com.hunter.steady.platform

/** True only when a Firebase project's google-services.json was supplied at build time (OWNER_SETUP.md §Friends). */
object SocialConfig {
    val isConfigured: Boolean get() = runCatching { Class.forName("com.google.firebase.FirebaseApp"); false }.getOrDefault(false)
}
