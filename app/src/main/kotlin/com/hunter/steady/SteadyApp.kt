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
import com.hunter.steady.platform.Social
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
    val repository: SteadyRepository = SteadyRepository(db, beforeChange = { g ->
        val plan = g.plan; val profile = g.profile
        if (plan != null && profile != null) com.hunter.steady.domain.TargetHistory.update(plan, profile, com.hunter.steady.domain.TimeContext())
    }) { graph ->
        settings.current().unitSettings?.let { com.hunter.steady.domain.Units.use = it }
        runCatching { Widgets.publish(context, graph) }
        Reminders.reschedule(context, settings.flow.first(), graph)
        social.shareSoon()
    }
    val social = Social(context, scope, repository, settings)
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
        androidx.lifecycle.ProcessLifecycleOwner.get().lifecycle.addObserver(object : androidx.lifecycle.DefaultLifecycleObserver {
            override fun onStart(owner: androidx.lifecycle.LifecycleOwner) = container.social.opened()
            override fun onStop(owner: androidx.lifecycle.LifecycleOwner) = container.social.closed()
        })
        container.scope.launch {
            container.settings.current().unitSettings?.let { com.hunter.steady.domain.Units.use = it }
            container.repository.load()
            container.social.load()
            container.repository.graph?.plan?.let { if (com.hunter.steady.domain.TargetHistory.isBehind(it, com.hunter.steady.domain.TimeContext())) container.repository.mutate { } }
            runCatching { Reminders.refresh(this@SteadyApp) } // a force stop wipes every alarm
        }
    }
}
