package com.hunter.steady.data

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "steady_settings")

/** Non-secret preferences, named after the source UserDefaults/AppStorage keys (DATA_MODEL_MAP.md §Settings). */
data class AppSettings(
    val palette: String = "emerald",          // theme.palette
    val appearance: String = "system",        // theme.mode: system | dark | light
    val hideWeight: Boolean = false,          // privacy.hideWeight
    val fastingEnabled: Boolean = false,      // fasting.enabled
    val fastingTargetHours: Int = 16,         // fasting.targetHours
    val saltLoss: String = "typical",         // sweat.saltLoss
    val placeholderCleanupDone: Boolean = false, // schedule.placeholderCleanup.v1
    val lockPhotos: Boolean = true,           // privacy: protected areas
    val lockCycle: Boolean = true,
    val lockWeight: Boolean = false,
    val use24Hour: Boolean = false,
    val remindersWeighIn: Boolean = false,
    val remindersWater: Boolean = false,
    val remindersStreak: Boolean = false,
    val remindersWorkouts: Boolean = false,
    val remindersSupplements: Boolean = false,
    val weighInHour: Int = 7,
    val ongoingStatus: Boolean = false,
    val aiModel: String = "gemini-flash-latest", // ai.model (fast) — accurate uses gemini-flash-latest grounded
    val aiFast: Boolean = true,
    val labAwareCoaching: Boolean = false,
    val weatherManualTempF: Int? = null,
    val weatherManualHumidity: Int? = null,
    val healthConnectEnabled: Boolean = false,
    val calendarSyncId: Long? = null,
    val widgetLayoutSmall: String = "",
    val widgetLayoutMedium: String = "",
    val widgetLayoutLarge: String = "",
    val widgetButtons: String = "",
    val proteinTap: String = "logFood",
    val onboardingAiSkipped: Boolean = false,
) {
    val anyReminder get() = remindersWeighIn || remindersWater || remindersStreak || remindersWorkouts || remindersSupplements
}

class SettingsStore(private val context: Context) {
    private object K {
        val palette = stringPreferencesKey("theme.palette")
        val appearance = stringPreferencesKey("theme.mode")
        val hideWeight = booleanPreferencesKey("privacy.hideWeight")
        val fasting = booleanPreferencesKey("fasting.enabled")
        val fastingHours = intPreferencesKey("fasting.targetHours")
        val salt = stringPreferencesKey("sweat.saltLoss")
        val cleanup = booleanPreferencesKey("schedule.placeholderCleanup.v1")
        val lockPhotos = booleanPreferencesKey("lock.photos")
        val lockCycle = booleanPreferencesKey("lock.cycle")
        val lockWeight = booleanPreferencesKey("lock.weight")
        val h24 = booleanPreferencesKey("display.24h")
        val rWeigh = booleanPreferencesKey("reminders.weighIn")
        val rWater = booleanPreferencesKey("reminders.water")
        val rStreak = booleanPreferencesKey("reminders.streak")
        val rWorkouts = booleanPreferencesKey("reminders.workouts")
        val rSupps = booleanPreferencesKey("reminders.supplements")
        val weighHour = intPreferencesKey("reminders.weighInHour")
        val ongoing = booleanPreferencesKey("status.ongoing")
        val aiModel = stringPreferencesKey("ai.model")
        val aiFast = booleanPreferencesKey("ai.fast")
        val labAware = booleanPreferencesKey("ai.labAware")
        val wTemp = intPreferencesKey("weather.manualTempF")
        val wHum = intPreferencesKey("weather.manualHumidity")
        val hc = booleanPreferencesKey("health.connect")
        val cal = stringPreferencesKey("calendar.syncId")
        val wS = stringPreferencesKey("widget.layout.small")
        val wM = stringPreferencesKey("widget.layout.medium")
        val wL = stringPreferencesKey("widget.layout.large")
        val wB = stringPreferencesKey("widget.buttons")
        val pTap = stringPreferencesKey("widget.protein.tap")
        val aiSkip = booleanPreferencesKey("onboarding.aiSkipped")
    }

    val flow: Flow<AppSettings> = context.dataStore.data.map { p -> read(p) }

    private fun read(p: Preferences) = AppSettings(
        palette = p[K.palette] ?: "emerald", appearance = p[K.appearance] ?: "system", hideWeight = p[K.hideWeight] ?: false,
        fastingEnabled = p[K.fasting] ?: false, fastingTargetHours = (p[K.fastingHours] ?: 0).let { if (it == 0) 16 else it },
        saltLoss = p[K.salt] ?: "typical", placeholderCleanupDone = p[K.cleanup] ?: false,
        lockPhotos = p[K.lockPhotos] ?: true, lockCycle = p[K.lockCycle] ?: true, lockWeight = p[K.lockWeight] ?: false,
        use24Hour = p[K.h24] ?: false, remindersWeighIn = p[K.rWeigh] ?: false, remindersWater = p[K.rWater] ?: false,
        remindersStreak = p[K.rStreak] ?: false, remindersWorkouts = p[K.rWorkouts] ?: false, remindersSupplements = p[K.rSupps] ?: false,
        weighInHour = p[K.weighHour] ?: 7, ongoingStatus = p[K.ongoing] ?: false, aiModel = p[K.aiModel] ?: "gemini-flash-latest",
        aiFast = p[K.aiFast] ?: true, labAwareCoaching = p[K.labAware] ?: false, weatherManualTempF = p[K.wTemp],
        weatherManualHumidity = p[K.wHum], healthConnectEnabled = p[K.hc] ?: false, calendarSyncId = p[K.cal]?.toLongOrNull(),
        widgetLayoutSmall = p[K.wS] ?: "", widgetLayoutMedium = p[K.wM] ?: "", widgetLayoutLarge = p[K.wL] ?: "",
        widgetButtons = p[K.wB] ?: "", proteinTap = p[K.pTap] ?: "logFood", onboardingAiSkipped = p[K.aiSkip] ?: false,
    )

    suspend fun update(change: (AppSettings) -> AppSettings) {
        context.dataStore.edit { p ->
            val n = change(read(p))
            p[K.palette] = n.palette; p[K.appearance] = n.appearance; p[K.hideWeight] = n.hideWeight
            p[K.fasting] = n.fastingEnabled; p[K.fastingHours] = n.fastingTargetHours; p[K.salt] = n.saltLoss
            p[K.cleanup] = n.placeholderCleanupDone; p[K.lockPhotos] = n.lockPhotos; p[K.lockCycle] = n.lockCycle
            p[K.lockWeight] = n.lockWeight; p[K.h24] = n.use24Hour; p[K.rWeigh] = n.remindersWeighIn; p[K.rWater] = n.remindersWater
            p[K.rStreak] = n.remindersStreak; p[K.rWorkouts] = n.remindersWorkouts; p[K.rSupps] = n.remindersSupplements
            p[K.weighHour] = n.weighInHour; p[K.ongoing] = n.ongoingStatus; p[K.aiModel] = n.aiModel; p[K.aiFast] = n.aiFast
            p[K.labAware] = n.labAwareCoaching
            if (n.weatherManualTempF != null) p[K.wTemp] = n.weatherManualTempF else p.remove(K.wTemp)
            if (n.weatherManualHumidity != null) p[K.wHum] = n.weatherManualHumidity else p.remove(K.wHum)
            p[K.hc] = n.healthConnectEnabled
            if (n.calendarSyncId != null) p[K.cal] = n.calendarSyncId.toString() else p.remove(K.cal)
            p[K.wS] = n.widgetLayoutSmall; p[K.wM] = n.widgetLayoutMedium; p[K.wL] = n.widgetLayoutLarge; p[K.wB] = n.widgetButtons
            p[K.pTap] = n.proteinTap; p[K.aiSkip] = n.onboardingAiSkipped
        }
    }

    suspend fun clear() { context.dataStore.edit { it.clear() } }
}
