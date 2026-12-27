package com.hunter.steady

import android.app.Application
import android.content.Context
import com.hunter.steady.data.SettingsStore
import com.hunter.steady.data.SteadyRepository
import com.hunter.steady.data.db.SteadyDatabase
import com.hunter.steady.domain.ExerciseDatabase
import com.hunter.steady.platform.AppLock
import com.hunter.steady.platform.Messages
import com.hunter.steady.platform.Reminders
import com.hunter.steady.platform.WeatherService
import com.hunter.steady.platform.Widgets
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class AppContainer(val context: Context) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val db = SteadyDatabase.open(context)
    val settings = SettingsStore(context)
    val repository = SteadyRepository(db) { graph ->
        runCatching { Widgets.publish(context, graph) }
        Reminders.reschedule(context, settings.flow.first(), graph)
    }
    val lock = AppLock(context)
    val messages = Messages()
    val weather = WeatherService(context)
    val exerciseDb: ExerciseDatabase by lazy {
        runCatching { ExerciseDatabase.parse(context.assets.open("Exercises.json").bufferedReader().readText()) }.getOrElse { ExerciseDatabase(emptyList()) }
    }
}

class SteadyApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        container.scope.launch {
            container.repository.load()
            runCatching { Reminders.refresh(this@SteadyApp) } // a force stop wipes every alarm
        }
    }
}
