package com.hunter.steady.ui.screens

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hunter.steady.domain.*
import com.hunter.steady.friends.*
import com.hunter.steady.platform.FriendsPrefs
import com.hunter.steady.platform.Social
import com.hunter.steady.ui.AppViewModel
import com.hunter.steady.ui.components.*
import com.hunter.steady.ui.theme.LocalSteady
import com.hunter.steady.ui.theme.SteadyIcons
import com.hunter.steady.ui.theme.Tints
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/** What every Friends screen needs. [go] opens another: "chat/p:abc", "friend/abc"; see FriendsScreen. */
class FriendsUi(val vm: AppViewModel, val g: SteadyGraph, val s: Snapshot, val p: FriendsPrefs, val go: (String) -> Unit, val back: () -> Unit) {
    val social: Social get() = vm.social
    val plan get() = g.plan!!; val me get() = s.me.orEmpty(); val today get() = vm.today.toString()
    fun nameOf(id: String) = if (id == s.me) "You" else s.name(id)
    /** Changes to the journal, waited for. */
    val change: suspend ((Plan) -> Unit) -> Unit = { block -> vm.repo.mutate { g -> g.plan?.let(block) } }
    /** Run it, and say why if it didn't work. */
    fun act(after: () -> Unit = {}, block: suspend () -> Unit) = vm.launch { try { block(); after() } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { vm.messages.post(Social.words(e)) } }
}

/** A Friends screen: a title, a way back, and cards. */
@Composable
fun FriendsPage(title: String, back: () -> Unit, actions: @Composable RowScope.() -> Unit = {}, bottom: @Composable () -> Unit = {}, content: LazyListScope.() -> Unit) =
    SkyScaffold(topBar = { BackTopBar(title, back, actions) }, bottomBar = bottom) { pad -> LazyColumn(Modifier.padding(pad), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp), content = content) }

private val pictures = LruCache<String, Bitmap>(60)
/** A friend's photo, fetched and opened the first time it's wanted. */
@Composable
fun sealedPhoto(social: Social, ref: PhotoRef?, maxSide: Int): Bitmap? {
    val key = "${ref?.id}-$maxSide"; var image by remember(key) { mutableStateOf(pictures.get(key)) }
    LaunchedEffect(key) { if (ref != null && image == null) image = withContext(Dispatchers.IO) { runCatching { social.engine.photo(ref)?.let { shrink(it, maxSide) } }.getOrNull() }?.also { pictures.put(key, it) } }
    return image
}
private fun shrink(bytes: ByteArray, side: Int): Bitmap? {
    val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }; BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)
    var n = 1; while (maxOf(o.outWidth, o.outHeight) / (n * 2) >= side) n *= 2
    return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = n })
}

/** Round photo, or an initial, with an optional ring of the day's progress. */
@Composable
fun FriendFace(social: Social, name: String, photo: PhotoRef?, size: Dp = 44.dp, progress: Double? = null) {
    val look = LocalSteady.current; val image = sealedPhoto(social, photo, 256)
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        if (progress != null) Canvas(Modifier.fillMaxSize()) { val w = 3.dp.toPx(); val inset = Offset(w / 2, w / 2); val sz = Size(this.size.width - w, this.size.height - w)
            drawArc(look.surface2, 0f, 360f, false, inset, sz, style = Stroke(w)); if (progress > 0) drawArc(look.gradient, -90f, (360 * progress.coerceIn(0.0, 1.0)).toFloat(), false, inset, sz, style = Stroke(w, cap = StrokeCap.Round)) }
        val inner = Modifier.padding(if (progress == null) 0.dp else 5.dp).fillMaxSize().clip(CircleShape)
        if (image != null) Image(image.asImageBitmap(), null, inner, contentScale = ContentScale.Crop)
        else Box(inner.background(look.gradient), contentAlignment = Alignment.Center) { Text(name.take(1).uppercase().ifBlank { "?" }, color = look.onAccent, fontWeight = FontWeight.Bold, fontSize = (size.value * 0.4f).sp) }
    }
}
@Composable fun FriendsUi.Face(id: String, size: Dp = 44.dp, progress: Double? = null) = FriendFace(social, if (id == s.me) social.engine.myName else s.name(id), social.engine.avatarOf(id), size, progress)

val DailyGoal.friendTint: Color get() = when (this) { DailyGoal.CALORIES -> Tints.food; DailyGoal.PROTEIN -> Tints.workout; DailyGoal.WATER -> Tints.water; DailyGoal.PHOTO -> Tints.photo; DailyGoal.WORKOUT -> Tints.weight; DailyGoal.SUPPLEMENTS -> Tints.supplement }
fun goalOf(raw: String) = DailyGoal.entries.firstOrNull { it.raw == raw }

/** One small ring per goal the person tracks. */
@Composable
fun GoalDots(goals: List<SharedGoal>, size: Dp = 16.dp) = Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
    for (g in goals) { val goal = goalOf(g.goal) ?: continue; val tint = goal.friendTint
        Box(Modifier.size(size).semantics { contentDescription = "${goal.label} ${if (g.met) "done" else "${(g.progress * 100).toInt()} percent"}" }, contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize()) { val w = 3.dp.toPx(); val inset = Offset(w / 2, w / 2); val sz = Size(this.size.width - w, this.size.height - w)
                drawArc(tint.copy(alpha = .22f), 0f, 360f, false, inset, sz, style = Stroke(w)); drawArc(if (g.met) tint else tint.copy(alpha = .6f), -90f, (360 * g.progress.coerceIn(0.0, 1.0)).toFloat(), false, inset, sz, style = Stroke(w, cap = StrokeCap.Round)) }
            if (g.met) Icon(Icons.Default.Check, null, Modifier.size(size * .55f), tint = tint)
        } }
}

@Composable fun SmallCount(icon: String, n: Int, tint: Color, words: String) = Row(Modifier.semantics(mergeDescendants = true) { contentDescription = words }, verticalAlignment = Alignment.CenterVertically) {
    Icon(SteadyIcons.get(icon), null, Modifier.size(14.dp), tint = tint); Text(" $n", color = tint, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelMedium) }

/** An icon in a soft square, then words. */
@Composable
fun NoteRow(icon: String, tint: Color, title: String, detail: String? = null, more: String? = null, onClick: (() -> Unit)? = null, trailing: @Composable () -> Unit = {}) =
    Row(Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(38.dp).clip(RoundedCornerShape(10.dp)).background(tint.copy(alpha = .16f)), contentAlignment = Alignment.Center) { Icon(SteadyIcons.get(icon), null, Modifier.size(20.dp), tint = tint) }
        Spacer(Modifier.width(12.dp)); Column(Modifier.weight(1f)) { Text(title, fontWeight = FontWeight.SemiBold); detail?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }; more?.let { Dim(it) } }
        trailing()
    }
val WorkoutCategory.icon get() = when (this) { WorkoutCategory.CARDIO -> "run"; WorkoutCategory.STRENGTH -> "lifting"; WorkoutCategory.MOBILITY -> "mobility"; WorkoutCategory.SPORTS -> "sports"; WorkoutCategory.OTHER -> "mixed" }

@Composable fun Value(label: String, value: String) = Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) { Text(label, Modifier.weight(1f)); Text(value, color = LocalSteady.current.textDim) }

/** Words across the top that switch what's below. */
@Composable
fun <T> Pages(options: List<T>, selected: T, label: (T) -> String, onSelect: (T) -> Unit) { val look = LocalSteady.current
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(20.dp)) { options.forEach { o -> val on = o == selected
        Column(Modifier.clickable { onSelect(o) }.padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) { Text(label(o), fontWeight = if (on) FontWeight.Bold else FontWeight.Normal, color = if (on) look.primary else look.textDim)
            Spacer(Modifier.height(4.dp)); Box(Modifier.height(2.dp).width(24.dp).background(if (on) look.accent else Color.Transparent)) } } } }

@Composable
fun FriendsUi.PickFriends(selected: Set<String>, among: List<String> = s.friends.map { it.id }, onChange: (Set<String>) -> Unit) = Column {
    if (among.isEmpty()) Dim("Add a friend first.")
    among.forEach { id -> val on = id in selected
        Row(Modifier.fillMaxWidth().clickable { onChange(if (on) selected - id else selected + id) }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) { Face(id, 32.dp); Spacer(Modifier.width(12.dp)); Text(s.name(id), Modifier.weight(1f)); Checkbox(on, { onChange(if (on) selected - id else selected + id) }) } }
}

/** A day and a time, as two buttons that open Android's own pickers. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WhenRow(day: LocalDate, minutes: Int, first: LocalDate = LocalDate.now(), label: Boolean = true, onChange: (LocalDate, Int) -> Unit) {
    var pickingDay by remember { mutableStateOf(false) }; var pickingTime by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) { if (label) Text("When", Modifier.weight(1f))
        OutlinedButton(onClick = { pickingDay = true }) { Text(day.format(DateTimeFormatter.ofPattern("EEE, MMM d"))) }; OutlinedButton(onClick = { pickingTime = true }) { Text(ClockText.format(minutes)) } }
    if (pickingDay) { val state = rememberDatePickerState(day.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(), selectableDates = object : SelectableDates { override fun isSelectableDate(utcTimeMillis: Long) = utcTimeMillis >= first.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli() })
        DatePickerDialog({ pickingDay = false }, confirmButton = { TextButton({ state.selectedDateMillis?.let { onChange(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate(), minutes) }; pickingDay = false }) { Text("Done") } }) { DatePicker(state) } }
    if (pickingTime) { val state = rememberTimePickerState(minutes / 60, minutes % 60, ClockText.use24Hour)
        AlertDialog({ pickingTime = false }, confirmButton = { TextButton({ onChange(day, state.hour * 60 + state.minute); pickingTime = false }) { Text("Done") } }, dismissButton = { TextButton({ pickingTime = false }) { Text("Cancel") } }, text = { TimePicker(state) }) }
}

@Composable
fun Confirm(title: String, text: String, yes: String, danger: Boolean = true, onNo: () -> Unit, onYes: () -> Unit) = AlertDialog(onNo, title = { Text(title) }, text = { Text(text) },
    confirmButton = { TextButton({ onNo(); onYes() }) { Text(yes, color = if (danger) MaterialTheme.colorScheme.error else Color.Unspecified) } }, dismissButton = { TextButton(onNo) { Text("Cancel") } })

/** A photo to send: drawn again, which leaves behind where and when it was taken. */
class Picked(val jpeg: ByteArray, val size: Pair<Int, Int>, val preview: Bitmap)
private fun picked(b: Bitmap): Picked {
    // JPEG has no see-through, which would come out black.
    val flat = Bitmap.createBitmap(b.width, b.height, Bitmap.Config.ARGB_8888); android.graphics.Canvas(flat).apply { drawColor(android.graphics.Color.WHITE); drawBitmap(b, 0f, 0f, null) }
    return Picked(ByteArrayOutputStream().also { flat.compress(Bitmap.CompressFormat.JPEG, 82, it) }.toByteArray(), flat.width to flat.height, flat)
}
/** With [crop], they choose which square of it to keep first, and it comes back [maxSide] by [maxSide]. */
@Composable
fun rememberPhotoPicker(maxSide: Int = 1440, crop: Boolean = false, onError: (String) -> Unit, onPicked: (Picked) -> Unit): () -> Unit {
    val ctx = LocalContext.current; val scope = rememberCoroutineScope(); val done by rememberUpdatedState(onPicked); var cropping by remember { mutableStateOf<Bitmap?>(null) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> uri ?: return@rememberLauncherForActivityResult
        scope.launch(Dispatchers.Main) { val b = withContext(Dispatchers.IO) { decodeScaledBitmap(ctx, uri, if (crop) 2048 else maxSide) }
            if (b == null) onError("That photo couldn't be read. Try another one.") else if (crop) cropping = b else done(withContext(Dispatchers.IO) { picked(b) }) } }
    cropping?.let { b -> CropPhoto(b, { cropping = null }) { c -> cropping = null; scope.launch(Dispatchers.Main) { done(withContext(Dispatchers.IO) { picked(b.cropped(c, maxSide)) }) } } }
    return { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
}

fun ago(at: Instant): String = if (at > Instant.now().minusSeconds(60)) "Just now" else android.text.format.DateUtils.getRelativeTimeSpanString(at.toEpochMilli(), System.currentTimeMillis(), android.text.format.DateUtils.MINUTE_IN_MILLIS).toString()
fun dayWords(d: LocalDate): String { val today = LocalDate.now(); return when (d) { today -> "Today"; today.minusDays(1) -> "Yesterday"; today.plusDays(1) -> "Tomorrow"; else -> d.format(DateTimeFormatter.ofPattern(if (d.isAfter(today.minusMonths(6)) && d.isBefore(today.plusMonths(6))) "EEE, MMM d" else "MMM d, yyyy")) } }
/** For the middle of a sentence. */
fun dayInWords(d: LocalDate): String = dayWords(d).let { if (it == "Today" || it == "Tomorrow" || it == "Yesterday") it.lowercase() else it }
fun Instant.localDay(): LocalDate = atZone(ZoneId.systemDefault()).toLocalDate()
fun Instant.clock(): String = atZone(ZoneId.systemDefault()).let { ClockText.format(it.hour * 60 + it.minute) }

/** What a friend just sent, over whatever is on screen. Tap it to go there. */
@Composable
fun FriendBannerHost(vm: AppViewModel, modifier: Modifier = Modifier, open: (String) -> Unit) {
    var now by remember { mutableStateOf<com.hunter.steady.platform.Banner?>(null) }; val look = LocalSteady.current
    LaunchedEffect(Unit) { vm.social.banner.collect { now = it } }; LaunchedEffect(now) { if (now != null) { kotlinx.coroutines.delay(5000); now = null } }
    val b = now ?: return
    Row(modifier.statusBarsPadding().padding(10.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(look.surface2).clickable { now = null; open(b.link) }.padding(start = 16.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(SteadyIcons.get("friends"), null, Modifier.size(22.dp), tint = look.accent); Spacer(Modifier.width(12.dp)); Column(Modifier.weight(1f)) { Text(b.title, fontWeight = FontWeight.SemiBold); Text(b.text, maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium) }
        IconButton({ now = null }) { Icon(Icons.Default.Close, "Dismiss") } }
}

/** Unread messages, for the badge on the dashboard. */
@Composable
fun friendsWaiting(vm: AppViewModel): Int { val s by vm.social.state.collectAsState(); return remember(s) { if (!s.on) 0 else (s.friends.filter { !it.muted }.map { Chat(it.id) } + s.lists.groups.filter { !it.muted }.map { Chat(group = it.id) }).sumOf(s::unread).coerceAtMost(99) } }

/** Friends' day at a glance, once there are any. */
@Composable
fun FriendsCard(vm: AppViewModel, open: (com.hunter.steady.ui.Overlay) -> Unit) {
    val s by vm.social.state.collectAsState(); if (!s.on || s.friends.isEmpty()) return; val today = vm.today.toString()
    val closed = s.friends.count { s.status(it.id)?.closedAllGoals(today) == true }
    SteadyCard(onClick = { open(com.hunter.steady.ui.Overlay.Friends()) }) {
        SectionHeader("Friends", SteadyIcons.get("friends"), opens = true)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { s.friends.sortedByDescending { s.status(it.id)?.todayFraction(today) ?: -1.0 }.take(5).forEach { f -> Column(Modifier.width(54.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            FriendFace(vm.social, s.name(f.id), vm.social.engine.avatarOf(f.id), 48.dp, s.status(f.id)?.todayFraction(today) ?: 0.0); Text(s.name(f.id), style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) } } }
        if (closed > 0) Dim(if (closed == s.friends.size && closed > 1) "Everyone closed their goals today" else "$closed of ${s.friends.size} closed every goal today")
    }
}
