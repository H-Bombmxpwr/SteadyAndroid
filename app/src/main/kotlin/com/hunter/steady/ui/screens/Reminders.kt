package com.hunter.steady.ui.screens

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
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
    // Both live in system settings, so look again when the user comes back from there.
    var canPost by remember { mutableStateOf(Reminders.canPost(ctx)) }
    var exact by remember { mutableStateOf(Reminders.canBeExact(ctx)) }
    val system = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        canPost = Reminders.canPost(ctx); exact = Reminders.canBeExact(ctx)
        vm.repo.graph?.let { Reminders.reschedule(ctx, s, it, vm.tc) }
    }
    LaunchedEffect(s) { canPost = Reminders.canPost(ctx) }
    Column {
        if ((s.anyReminder || s.ongoingStatus) && !canPost) SteadyCard {
            Text("Notifications are off for Steady", fontWeight = FontWeight.SemiBold)
            Dim("None of these can show up until you allow notifications.")
            Button(onClick = { system.launch(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName)) }) { Text("Open notification settings") }
        } else if (s.anyReminder && !exact && Build.VERSION.SDK_INT >= 31) SteadyCard {
            Text("Get reminders on time", fontWeight = FontWeight.SemiBold)
            Dim("Android can hold reminders back, sometimes by an hour or so, unless you allow \"Alarms & reminders\" for Steady.")
            Button(onClick = { system.launch(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:${ctx.packageName}"))) }) { Text("Allow on-time reminders") }
        }
        LabeledSwitch("Weigh-in", s.remindersWeighIn, { on -> toggle(on) { it.copy(remindersWeighIn = on) } })
        if (s.remindersWeighIn) Stepper("Weigh-in time", "${s.weighInHour}:00", { vm.updateSettings { it.copy(weighInHour = maxOf(4, it.weighInHour - 1)) } }, { vm.updateSettings { it.copy(weighInHour = minOf(11, it.weighInHour + 1)) } })
        LabeledSwitch("Hydration nudges", s.remindersWater, { on -> toggle(on) { it.copy(remindersWater = on) } }, "Includes a \"Log a bottle\" button.")
        LabeledSwitch("Workouts (30 min before)", s.remindersWorkouts, { on -> toggle(on) { it.copy(remindersWorkouts = on) } })
        LabeledSwitch("Bedtime", s.remindersBedtime, { on -> toggle(on) { it.copy(remindersBedtime = on) } }, "Half an hour before you'd need to be in bed for a full night before tomorrow's first plan. A little earlier after a short week, if Health Connect shares your sleep.")
        LabeledSwitch("Supplements", s.remindersSupplements, { on -> toggle(on) { it.copy(remindersSupplements = on) } })
        LabeledSwitch("Streak guard (8 PM if today doesn't count yet)", s.remindersStreak, { on -> toggle(on) { it.copy(remindersStreak = on) } })
        LabeledSwitch("Ongoing status notification", s.ongoingStatus, { on -> toggle(on) { it.copy(ongoingStatus = on) } }, "A quiet, dismissible notification with calories left and protein — Android's closest equivalent to the iPhone Live Activity. No numbers on the lock screen.")
        Dim("Do Not Disturb silences reminders. Force-stopping Steady pauses them until you open it again.")
    }
}
