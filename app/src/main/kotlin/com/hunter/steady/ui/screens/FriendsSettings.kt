package com.hunter.steady.ui.screens

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.*
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.hunter.steady.domain.*
import com.hunter.steady.friends.*
import com.hunter.steady.platform.*
import com.hunter.steady.ui.AppViewModel
import com.hunter.steady.ui.components.*
import com.hunter.steady.ui.theme.*
import java.time.Instant
import java.time.LocalDate
import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.hunter.steady.DeepLinks
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

// Inviting, other phones, settings, and news from Steady.

private fun qr(text: String): ImageBitmap { val m = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 640, 640, mapOf(EncodeHintType.MARGIN to 2)); val px = IntArray(m.width * m.height) { if (m[it % m.width, it / m.width]) 0xFF000000.toInt() else 0xFFFFFFFF.toInt() }
    return android.graphics.Bitmap.createBitmap(px, m.width, m.height, android.graphics.Bitmap.Config.ARGB_8888).asImageBitmap() }
@Composable private fun Code(text: String, what: String) { val image = remember(text) { qr(text) }; Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { Image(image, what, Modifier.size(240.dp).clip(RoundedCornerShape(12.dp)), filterQuality = FilterQuality.None) } }

@Composable
fun InviteScreen(ui: FriendsUi) { with(ui) { val ctx = LocalContext.current; val waiting by DeepLinks.invite.collectAsState(); var link by rememberSaveable { mutableStateOf<String?>(null) }; var working by remember { mutableStateOf(false) }; var pasted by rememberSaveable { mutableStateOf("") }
    fun accept(i: InviteLink) { working = true; vm.launch { try { val id = social.engine.accept(i, social.engine.myName); DeepLinks.invite.value = null; social.shareSoon(); vm.messages.post("You and ${social.state.value.name(id)} are friends 🎉"); back() } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { vm.messages.post(Social.words(e)) } finally { working = false } } }
    FriendsPage(if (waiting != null) "An invite" else "Invite a friend", { DeepLinks.invite.value = null; back() }) {
        waiting?.let { i -> item { SteadyCard { Text("${i.name.ifBlank { "Someone" }} wants to be friends", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold); Text("You'll see each other's goals, streak, and posts, and can message each other."); PrimaryButton(if (working) "Adding…" else "Be friends", enabled = !working) { accept(i) }; TextButton({ DeepLinks.invite.value = null; back() }) { Text("Not now") } } }; return@FriendsPage }
        item { SteadyCard { SectionHeader("Send them a link"); if (link == null) { PrimaryButton(if (working) "Making a link…" else "Make an invite", enabled = !working) { working = true; vm.launch { try { link = social.engine.invite(social.engine.myName) } catch (e: Exception) { vm.messages.post(Social.words(e)) } finally { working = false } } } }
            else { Code(link!!, "Invite code"); PrimaryButton("Share the link") { ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "Add me on Steady: $link"), "Share invite")) }; Dim("They can scan this, or open the link on their phone.") }
            Dim("It works once, for one person, for a week. Send it only to the person it's for.") } }
        item { SteadyCard { SectionHeader("Got one from a friend?"); TextButton({ go("scan") }) { Icon(Icons.Default.QrCodeScanner, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Scan their code") }
            OutlinedTextField(pasted, { pasted = it }, Modifier.fillMaxWidth(), label = { Text("Or paste their link") }, singleLine = true); Button({ InviteLink.parse(pasted)?.let { DeepLinks.invite.value = it } ?: vm.messages.post("That isn't a Steady invite. Copy the whole link.") }, enabled = pasted.isNotBlank()) { Text("Open it") } } }
    }
} }

/** Reads an invite, or the code of a phone being added. */
@Composable
fun ScanScreen(ui: FriendsUi) { with(ui) { val ctx = LocalContext.current; var granted by remember { mutableStateOf(ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) }; val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
    var status by remember { mutableStateOf<String?>(null) }; var pairing by remember { mutableStateOf<String?>(null) }; var done by remember { mutableStateOf(false) }
    FriendsPage("Scan a code", back) { item { if (!granted) SteadyCard { EmptyState("Camera access needed to scan", "Steady uses the camera only while this screen is open. You can also paste a friend's link.", "Allow camera" to { ask.launch(Manifest.permission.CAMERA) }) }
        else Box(Modifier.fillMaxWidth().height(420.dp).clip(RoundedCornerShape(16.dp))) { CameraScanner(onCode = { t -> if (!done) { val i = InviteLink.parse(t); if (i != null) { done = true; DeepLinks.invite.value = i; back() } else if ("/pair#" in t && s.on) pairing = t else status = "That isn't a Steady code." } }, onError = { status = it }, qr = true) } }
        item { Dim(status ?: "Point the camera at a friend's invite code, or at the code on another phone of yours.") } }
    pairing?.let { t -> Confirm("Add this phone?", "Only do this for a phone that's yours. It gets everything you have in Friends and can read and write as you.", "Add it", danger = false, onNo = { pairing = null }) { act({ vm.messages.post("Added. It'll finish on that phone."); back() }) { social.engine.giveKeys(t) } } }
} }

/** On a phone that's joining one that already has Friends. */
@Composable
fun TakeOverScreen(ui: FriendsUi) { with(ui) { var second by rememberSaveable { mutableStateOf(true) }; val pairing = remember { social.engine.startPairing() }; val moved by rememberUpdatedState(!second)
    LaunchedEffect(pairing) { while (true) { delay(3000); try { if (social.engine.takeKeys(pairing)) { vm.launch { runCatching { social.joined(sharesProgress = moved) } }; vm.messages.post("Friends is on this phone now"); break } } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) {} } }
    FriendsPage("Add this phone", back) { item { SteadyCard { Text("On the phone that has Friends, open Friends, settings, Your phones, and scan this."); Code(pairing.link, "Code for adding this phone"); Dim("Keep this screen open until it's done. The code works for ten minutes.") } }
        item { SteadyCard { SectionHeader("How you'll use this phone"); ChoiceRows(listOf(true, false), second, { if (it) "As well as the other one" else "Instead of the other one" }, { if (it) "Your goals keep coming from the other phone." else "Your goals come from what you log here." }) { second = it } } } }
} }

private val PhoneName = mapOf("ios" to "iPhone", "android" to "Android phone")
@Composable
fun DevicesScreen(ui: FriendsUi) { with(ui) { var removing by remember { mutableStateOf<Device?>(null) }; val mine = s.lists.me?.devices.orEmpty()
    FriendsPage("Your phones", back) {
        item { SteadyCard { mine.forEach { d -> Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) { Column(Modifier.weight(1f)) { Text((PhoneName[d.platform] ?: "Phone") + if (d.`this`) " (this one)" else "", fontWeight = FontWeight.SemiBold); Dim("Added ${dayWords(Instant.parse(d.added).localDay())}, last here ${dayWords(Instant.parse(d.seen).localDay()).lowercase()}") }; if (!d.`this`) TextButton({ removing = d }) { Text("Turn off", color = MaterialTheme.colorScheme.error) } } } } }
        item { SteadyCard { Text("Add another phone"); Dim("On that phone, open Friends and choose Add this phone. Then scan the code it shows."); TextButton({ go("scan") }) { Icon(Icons.Default.QrCodeScanner, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Scan its code") } } }
        item { SteadyCard { LabeledSwitch("Share goals from this phone", p.sharesProgress, { on -> social.update { it.copy(sharesProgress = on) }; social.shareSoon() }, "Leave this on for one phone only: the one you log on.") } } }
    removing?.let { d -> Confirm("Turn off Friends on that ${PhoneName[d.platform] ?: "phone"}?", "Do this if it's lost or sold. It can't read anything new, and your keys are replaced. What's already on it stays there.", "Turn off", onNo = { removing = null }) { act({ vm.messages.post("Turned off") }) { social.engine.removeDevice(d.id) } } }
} }

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FriendsSettings(ui: FriendsUi) { with(ui) { val ctx = LocalContext.current; var name by rememberSaveable { mutableStateOf(social.engine.myName) }; var off by remember { mutableStateOf(false) }; var working by remember { mutableStateOf(false) }; val mine = sealedPhoto(social, social.engine.avatarOf(me), 256)
    val pick = rememberPhotoPicker(256, square = true, onError = { vm.messages.post(it) }) { social.engine.setProfile(social.engine.myName, it.jpeg) }
    /** The photo's own bytes again, since a profile is always sent whole. */
    fun save(photo: Boolean) = act { val old = if (photo) social.engine.avatarOf(me)?.let { social.engine.photo(it) } else null; social.engine.setProfile(name.trim(), old); social.shareNow() }
    val asks = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}; val can = Reminders.canPost(ctx); val earned = badges(vm, g).filter { it.earned && Shareable.ok(it) }
    FriendsPage("Friends settings", back) {
        item { SteadyCard { SectionHeader("You"); Row(verticalAlignment = Alignment.CenterVertically) { Box(Modifier.clip(CircleShape).clickable(onClickLabel = "Change photo", onClick = pick)) { Face(me, 64.dp) }; Spacer(Modifier.width(12.dp)); OutlinedTextField(name, { name = it.take(40) }, Modifier.weight(1f), label = { Text("Name") }, singleLine = true) }
            Row { if (name.isNotBlank() && name.trim() != social.engine.myName) TextButton({ save(true) }) { Text("Save name") }; TextButton(pick) { Text(if (mine == null) "Add a photo" else "Change photo") }; if (mine != null) TextButton({ save(false) }) { Text("Remove photo") } }
            TextButton({ go("preview") }) { Text("See what friends see") } } }
        item { SteadyCard { SectionHeader("What you share"); LabeledSwitch("Goals", p.shareGoals, { on -> social.update { it.copy(shareGoals = on) }; social.shareSoon() }, "Which you've closed today, never the amounts."); LabeledSwitch("Streak", p.shareStreak, { on -> social.update { it.copy(shareStreak = on) }; social.shareSoon() })
            LabeledSwitch("Finished workouts", p.workoutsSince != null, { on -> social.update { it.copy(workoutsSince = if (on) System.currentTimeMillis() else null) }; social.shareSoon() }, "Name, type, and length of what you finish from now on, in your friends' feeds.") } }
        item { SteadyCard { SectionHeader("Badges"); LabeledSwitch("Share new ones as I earn them", p.shareNewBadges, { on -> social.update { it.copy(shareNewBadges = on) } }); if (earned.isEmpty()) Dim("Badges you earn can show on your profile.") else { Dim("Tap the ones friends can see. Weight badges are never shared.")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { earned.forEach { m -> val on = m.id in p.badges; FilterChip(on, { social.update { it.copy(badges = if (on) it.badges - m.id else it.badges + m.id) }; social.shareSoon() }, { Text(m.label) }) } } } } }
        item { SteadyCard { SectionHeader("Notifications"); if (!can) { Text("Notifications are off for Steady.", color = MaterialTheme.colorScheme.error); TextButton({ if (android.os.Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) asks.launch(Manifest.permission.POST_NOTIFICATIONS) else ctx.startActivity(Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, ctx.packageName)) }) { Text("Turn on") } }
            LabeledSwitch("Messages", p.messages, { on -> social.update { it.copy(messages = on) } }); LabeledSwitch("Nudges", p.nudges, { on -> social.update { it.copy(nudges = on) } }); LabeledSwitch("Friends closing every goal", p.closed, { on -> social.update { it.copy(closed = on) } }); LabeledSwitch("Friends' streaks", p.streaks, { on -> social.update { it.copy(streaks = on) } })
            LabeledSwitch("Hide what messages say", p.hideText, { on -> social.update { it.copy(hideText = on) } }, "Notifications show who it's from and nothing else."); if (com.hunter.steady.BuildConfig.FIREBASE_APP.isEmpty() || p.token == null) Dim("Google can't wake Steady on this phone, so with the app closed it looks for messages about every 15 minutes.") } }
        item { SteadyCard { SectionHeader("Privacy"); LabeledSwitch("Read receipts", s.lists.me?.receipts != false, { on -> act { social.engine.setReceipts(on) } }, "Off means friends don't see when you've read their messages, and you don't see when they have.")
            if (s.lists.blocked.isNotEmpty()) { Text("Blocked", fontWeight = FontWeight.SemiBold); s.lists.blocked.forEach { id -> Row(verticalAlignment = Alignment.CenterVertically) { Text(s.name(id), Modifier.weight(1f)); TextButton({ act { social.engine.unblock(id) } }) { Text("Unblock") } } } } } }
        item { SteadyCard { NoteRow("friends", LocalSteady.current.accent, "Your phones", "${s.lists.me?.devices?.size ?: 1}", onClick = { go("devices") }); NoteRow("bell", Tints.sleep, "News and feedback", onClick = { go("news") }) } }
        item { SteadyCard { TextButton({ off = true }, enabled = !working) { Text("Turn off Friends", color = MaterialTheme.colorScheme.error) }; Dim("A new phone gets your friends back from a password-protected backup, or from this phone. Without either, they'd need to add you again.") } } }
    if (off) Confirm("Turn off Friends?", "This removes you for your friends and deletes your messages, posts, and everything else from the server, on all your phones. It can't be undone. Your journal stays.", "Turn off", onNo = { off = false }) { working = true; vm.launch { try { social.turnOff(); back() } catch (e: Exception) { vm.messages.post(Social.words(e)) } finally { working = false } } }
} }
object Shareable { fun ok(m: Milestone) = m.group != Milestone.Group.WEIGHT }

@Composable
fun NewsScreen(ui: FriendsUi) { with(ui) { var news by remember { mutableStateOf<List<Announcement>?>(null) }; var mine by remember { mutableStateOf<List<FeedbackLine>>(emptyList()) }; var text by rememberSaveable { mutableStateOf("") }; var problem by remember { mutableStateOf<String?>(null) }; var again by remember { mutableIntStateOf(0) }
    LaunchedEffect(again) { try { val all = social.engine.announcements(); news = all; mine = social.engine.feedback(); social.update { it.copy(seenAnnouncement = all.firstOrNull()?.id?.toString() ?: it.seenAnnouncement, seenNews = System.currentTimeMillis()) }; problem = null } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { problem = Social.words(e) } }
    FriendsPage("News and feedback", back) { problem?.let { p -> item { SteadyCard(tint = Tints.warn) { Text(p); TextButton({ again++ }) { Text("Try again") } } } }
        news?.forEach { a -> item(a.id) { SteadyCard { Text(a.title, fontWeight = FontWeight.Bold); Dim(dayWords(Instant.parse(a.at).localDay())); Text(a.body) } } }; if (news?.isEmpty() == true) item { SteadyCard { Dim("No news yet.") } }
        item { SteadyCard { SectionHeader("Tell the developer"); OutlinedTextField(text, { text = it.take(4000) }, Modifier.fillMaxWidth(), placeholder = { Text("Something broken, missing, or good?") }, minLines = 3); PrimaryButton("Send", enabled = text.isNotBlank()) { act({ text = ""; again++; vm.messages.post("Sent. Thank you.") }) { social.engine.giveFeedback(text.trim(), "Android ${com.hunter.steady.BuildConfig.VERSION_NAME}, Android ${android.os.Build.VERSION.RELEASE}") } }; Dim("This isn't end-to-end encrypted, so it can be read and answered. Answers come here.") } }
        if (mine.isNotEmpty()) item { SteadyCard { mine.forEach { f -> Text((if (f.answer) "Steady: " else "You: ") + f.text, Modifier.padding(vertical = 4.dp), fontWeight = if (f.answer) FontWeight.SemiBold else FontWeight.Normal); Dim(dayWords(Instant.parse(f.at).localDay())) } } } }
} }
