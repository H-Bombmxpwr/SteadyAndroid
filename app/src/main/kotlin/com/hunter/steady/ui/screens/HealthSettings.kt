package com.hunter.steady.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.health.connect.client.PermissionController
import com.hunter.steady.domain.HealthImport
import com.hunter.steady.platform.HealthConnect
import com.hunter.steady.ui.AppViewModel
import com.hunter.steady.ui.components.Dim
import kotlinx.coroutines.launch

@Composable
fun HealthConnectSettings(vm: AppViewModel) {
    val ctx = LocalContext.current; val scope = rememberCoroutineScope()
    val hc = remember { HealthConnect(ctx) }
    var granted by remember { mutableStateOf<Set<String>>(emptySet()) }
    var status by remember { mutableStateOf<String?>(null) }
    val request = rememberLauncherForActivityResult(PermissionController.createRequestPermissionResultContract()) { g -> granted = g }
    LaunchedEffect(Unit) { if (hc.status() == HealthConnect.Status.Available) granted = hc.granted() }
    Column {
        when (hc.status()) {
            HealthConnect.Status.Unavailable -> { Text("Health Connect isn't available on this phone."); Dim("Everything in Steady works without it.") }
            HealthConnect.Status.NeedsUpdate -> {
                Text("Health Connect needs to be installed or updated.")
                Button(onClick = { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=com.google.android.apps.healthdata")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }) { Text("Open Play Store") }
            }
            HealthConnect.Status.Available -> {
                Text(if (granted.isEmpty()) "Not connected." else "Connected: ${granted.size} of ${hc.all.size} permissions.")
                Dim("Reads weight, steps, sleep and workouts; writes Steady's own weight, water, calories/protein and workouts. Never cycle, photos or labs.")
                Button(onClick = { request.launch(hc.all) }) { Text(if (granted.isEmpty()) "Connect" else "Review permissions") }
                if (granted.isNotEmpty()) OutlinedButton(onClick = { scope.launch {
                    status = runCatching {
                        val snap = hc.read(30, vm.tc)
                        val res = vm.repo.mutate { g -> val p = g.plan!!
                            HealthImport.mergeWeights(p, snap.weights, ctx.packageName, vm.tc) to HealthImport.mergeWorkouts(p, snap.sessions, ctx.packageName, vm.tc) }
                        vm.updateSettings { it.copy(healthConnectEnabled = true) }
                        "Imported ${res?.first ?: 0} weigh-ins and ${res?.second ?: 0} workouts from the last 30 days" + (snap.stepsToday?.let { " · $it steps today" } ?: "") +
                            if (snap.missing.isNotEmpty()) " · some data types weren't allowed" else ""
                    }.getOrElse { "Health Connect error: ${it.message}" }
                } }) { Text("Import last 30 days") }
                if (granted.isNotEmpty()) OutlinedButton(onClick = { scope.launch {
                    status = runCatching { val g = vm.repo.graph!!; val v = System.currentTimeMillis()
                        g.plan!!.days.filter { it.date >= vm.today.minusDays(30) }.forEach { hc.writeDay(it, vm.tc.zone, v) }; "Wrote the last 30 days to Health Connect." }.getOrElse { "Health Connect error: ${it.message}" }
                } }) { Text("Write last 30 days") }
                status?.let { Dim(it) }
                Dim("Android shows ~30 days of history before extra history permission. Background sync isn't used; importing runs when you tap.")
            }
        }
    }
}
