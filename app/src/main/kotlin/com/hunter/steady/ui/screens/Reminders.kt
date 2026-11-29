package com.hunter.steady.ui.screens

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import com.hunter.steady.data.AppSettings
import com.hunter.steady.domain.SteadyGraph
import com.hunter.steady.platform.Reminders
import com.hunter.steady.ui.AppViewModel
import com.hunter.steady.ui.components.*

@Composable
fun ReminderSettings(vm: AppViewModel, g: SteadyGraph) {
    val ctx = LocalContext.current; val s by vm.settings.collectAsState()
    var pending by remember { mutableStateOf<((AppSettings) -> AppSettings)?>(null) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        val change = pending; pending = null
        if (ok && change != null) vm.updateSettings(change) else if (!ok) vm.messages.post("Notifications are off for Steady. Turn them on in system Settings → Apps → Steady.")
    }
    // Permission is requested at the moment a reminder is switched on (spec §6.4).
    fun toggle(on: Boolean, change: (AppSettings) -> AppSettings) {
        if (on && !Reminders.canPost(ctx) && Build.VERSION.SDK_INT >= 33) { pending = change; ask.launch(Manifest.permission.POST_NOTIFICATIONS) } else vm.updateSettings(change)
    }
    LaunchedEffect(s) { Reminders.channels(ctx); vm.repo.graph?.let { Reminders.reschedule(ctx, s, it, vm.tc) } }
    Column {
        LabeledSwitch("Weigh-in", s.remindersWeighIn, { on -> toggle(on) { it.copy(remindersWeighIn = on) } })
        if (s.remindersWeighIn) Stepper("Weigh-in time", "${s.weighInHour}:00", { vm.updateSettings { it.copy(weighInHour = maxOf(4, it.weighInHour - 1)) } }, { vm.updateSettings { it.copy(weighInHour = minOf(11, it.weighInHour + 1)) } })
        LabeledSwitch("Hydration nudges", s.remindersWater, { on -> toggle(on) { it.copy(remindersWater = on) } }, "Includes a \"Log a bottle\" button.")
        LabeledSwitch("Workouts (30 min before)", s.remindersWorkouts, { on -> toggle(on) { it.copy(remindersWorkouts = on) } })
        LabeledSwitch("Supplements", s.remindersSupplements, { on -> toggle(on) { it.copy(remindersSupplements = on) } })
        LabeledSwitch("Streak guard (8 PM if today doesn't count yet)", s.remindersStreak, { on -> toggle(on) { it.copy(remindersStreak = on) } })
        LabeledSwitch("Ongoing status notification", s.ongoingStatus, { on -> toggle(on) { it.copy(ongoingStatus = on) } }, "A quiet, dismissible notification with calories left and protein — Android's closest equivalent to the iPhone Live Activity. No numbers on the lock screen.")
        Dim("Reminders use inexact alarms, so they can arrive a few minutes late under battery saver. They're rebuilt after a restart or time-zone change.")
    }
}
