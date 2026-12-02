package com.hunter.steady.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.hunter.steady.platform.Gemini
import com.hunter.steady.ui.AppViewModel
import com.hunter.steady.ui.components.*
import kotlinx.coroutines.launch

/** Step-by-step Gemini key setup (each user brings their own free key; none is bundled). */
@Composable
fun KeySetup(vm: AppViewModel, onDone: (() -> Unit)? = null) {
    val ctx = LocalContext.current; val scope = rememberCoroutineScope(); val clip = LocalClipboardManager.current
    val gemini = remember { Gemini(ctx) { vm.settings.value } }
    var key by remember { mutableStateOf("") }
    var status by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var saved by remember { mutableStateOf(gemini.userKey != null) }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Turn on AI food logging (free, ~2 minutes)", fontWeight = FontWeight.Bold)
        Dim("Describe a meal, photograph a plate, or paste a recipe link and Gemini breaks it into foods with full nutrition. It uses your own free Google key, so it stays on your quota.")
        listOf(
            "Tap \"Open Google AI Studio\" and sign in with any Google account.",
            "Tap \"Get API key\" → \"Create API key\" (any project is fine).",
            "Copy the key (a long string of letters and numbers), come back, and paste it below.",
            "Tap \"Save & test\".",
        ).forEachIndexed { i, s -> Text("${i + 1}. $s") }
        OutlinedButton(onClick = { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://aistudio.google.com/apikey")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }) {
            Icon(Icons.Default.OpenInNew, null); Text("  Open Google AI Studio")
        }
        Row {
            OutlinedTextField(key, { key = it.trim() }, Modifier.weight(1f), label = { Text("Paste your key") }, singleLine = true, visualTransformation = PasswordVisualTransformation())
            IconButton(onClick = { clip.getText()?.text?.trim()?.let { key = it } }) { Icon(Icons.Default.ContentPaste, "Paste from clipboard") }
        }
        Button(enabled = key.length > 20 && !busy, onClick = {
            busy = true; status = "Testing…"
            if (!gemini.setKey(key)) { busy = false; saved = false; status = "This phone couldn't store the key securely. Restart Steady and try again."; return@Button }
            scope.launch {
                status = gemini.checkKey(); busy = false
                saved = status == "Estimates work."
                if (saved) { status = "Key saved and working."; key = ""; onDone?.invoke() }
                else gemini.setKey(null)
            }
        }) { Text("Save & test") }
        status?.let { Text(it, color = if (saved) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error) }
        Dim("The key is stored encrypted on this phone only — never backed up or shared. Everything else in Steady works without it.")
    }
}

/** Shown on the dashboard until a key is set or the user dismisses it. */
@Composable
fun KeySetupCard(vm: AppViewModel) {
    val ctx = LocalContext.current
    val s by vm.settings.collectAsState()
    var configured by remember { mutableStateOf(Gemini(ctx) { vm.settings.value }.isConfigured) }
    var open by remember { mutableStateOf(false) }
    if (configured || s.onboardingAiSkipped) return
    SteadyCard(tint = MaterialTheme.colorScheme.primary) {
        if (!open) {
            SectionHeader("Set up AI food logging", Icons.Default.AutoAwesome)
            Dim("Add your free Gemini key to describe meals, snap a plate, or import recipes.")
            Row { Button(onClick = { open = true }) { Text("Set it up") }; TextButton(onClick = { vm.updateSettings { it.copy(onboardingAiSkipped = true) } }) { Text("Not now") } }
        } else KeySetup(vm) { configured = true }
    }
}
