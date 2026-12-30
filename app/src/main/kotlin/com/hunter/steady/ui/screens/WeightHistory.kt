package com.hunter.steady.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.hunter.steady.domain.*
import com.hunter.steady.platform.PhotoStore
import com.hunter.steady.platform.ProtectedArea
import com.hunter.steady.ui.AppViewModel
import com.hunter.steady.ui.LocalActivity
import com.hunter.steady.ui.components.*
import com.hunter.steady.ui.theme.LocalSteady
import com.hunter.steady.ui.theme.Tints
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.format.DateTimeFormatter

private enum class WeightRange(val label: String, val days: Long?) { M1("1M", 30), M3("3M", 91), M6("6M", 182), Y1("1Y", 365), ALL("All", null) }

/** One row of the history: a day with a weigh-in, progress photos, or both. */
private data class WeightDay(val date: LocalDate, val weight: Double?, val trend: Double?, val change: Double?, val photos: List<PhotoEntry>)

/**
 * Every weigh-in over time with the progress photos taken alongside. Opened by tapping a weight graph or the weight
 * card. Drag across the graph to scrub; the selected day shows its weight, change, trend and photos. Weight follows
 * the weight lock (Settings → Privacy) and photos keep their own lock — locked photos show a padlock until unlocked.
 */
@Composable
fun WeightHistoryScreen(vm: AppViewModel, g: SteadyGraph, close: () -> Unit) {
    val s by vm.settings.collectAsState()
    LockGate(vm, ProtectedArea.WEIGHT, s.hideWeight && s.lockWeight, "Weight history", close) { WeightHistory(vm, g, close) }
}

@Composable
private fun WeightHistory(vm: AppViewModel, g: SteadyGraph, close: () -> Unit) {
    val plan = g.plan!!; val profile = g.profile!!
    val ctx = LocalContext.current; val activity = LocalActivity.current
    val store = remember { PhotoStore(ctx) }
    val s by vm.settings.collectAsState()
    val unlocked by vm.lock.unlocked.collectAsState()
    val photosVisible = !s.lockPhotos || ProtectedArea.PHOTOS in unlocked
    var range by remember { mutableStateOf(WeightRange.M3) }
    var selected by remember { mutableStateOf<LocalDate?>(null) }
    var viewing by remember { mutableStateOf<Pair<LocalDate, PhotoEntry>?>(null) }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()

    val trend = remember(plan.days.size, plan.days.sumOf { it.weight ?: 0.0 }) { CalorieEngine.weightTrend(plan) }
    val trendBy = trend.associateBy { it.date }
    // Every day with a weigh-in or a photo, newest first; change is vs the previous weigh-in.
    val history = remember(trend, plan.days.sumOf { it.photos.size }) {
        val photosBy = plan.days.filter { it.photos.isNotEmpty() }.associate { it.date to it.photos.sortedBy { p -> p.createdAt } }
        val dates = (trend.map { it.date } + photosBy.keys).toSortedSet()
        var prev: Double? = null
        dates.map { d ->
            val w = trendBy[d]?.raw
            WeightDay(d, w, trendBy[d]?.trend, if (w != null && prev != null) w - prev!! else null, photosBy[d].orEmpty()).also { if (w != null) prev = w }
        }.reversed()
    }
    val today = vm.today
    val start = range.days?.let { today.minusDays(it - 1) } ?: (history.lastOrNull()?.date ?: today)
    val inRange = history.filter { it.date >= start }
    val weighIns = inRange.filter { it.weight != null }

    viewing?.let { (d, p) -> PhotoViewer(store, d, p, history.firstOrNull { it.date == d }?.weight) { viewing = null } }

    SkyScaffold(topBar = { BackTopBar("Weight history", close) }) { pad ->
        LazyColumn(Modifier.padding(pad), state = listState, contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item { TextTabs(WeightRange.entries, range, { it.label }, spread = true) { range = it; selected = null } }
            item {
                SteadyCard(tint = Tints.weight) {
                    if (weighIns.isEmpty()) { Dim("No weigh-ins in this range yet."); return@SteadyCard }
                    val sel = selected?.let { d -> inRange.firstOrNull { it.date == d } } ?: weighIns.first()
                    // The selected (or latest) day, then the graph.
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(sel.weight?.let { Units.weight(it) } ?: "No weigh-in", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.width(8.dp))
                        Dim(sel.date.format(DateTimeFormatter.ofPattern("EEE, MMM d, yyyy")))
                    }
                    Dim(listOfNotNull(sel.trend?.let { "trend ${Units.weight(it)}" }, sel.change?.let { changeText(it) + " vs previous" }).joinToString(" · "))
                    Spacer(Modifier.height(8.dp))
                    WeightChart(weighIns.reversed(), start, today, sel.date,
                        goal = plan.goalWeight.takeIf { profile.mode.tracksGoalWeight },
                        photoDays = inRange.filter { it.photos.isNotEmpty() }.map { it.date }.toSet()) { selected = it }
                    Row(Modifier.fillMaxWidth()) {
                        Dim(start.format(DateTimeFormatter.ofPattern("MMM d")), Modifier.weight(1f))
                        Dim(today.format(DateTimeFormatter.ofPattern("MMM d")))
                    }
                    Dim("Drag across the graph to see any day. Pink marks = progress photos.")
                    if (sel.photos.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        PhotoStrip(store, sel.date, sel.photos, photosVisible, big = true,
                            onUnlock = { vm.lock.authenticate(activity, ProtectedArea.PHOTOS) { ok, m -> if (!ok) m?.let { vm.messages.post(it) } } }) { viewing = sel.date to it }
                    } else nearestPhoto(inRange, sel.date)?.let { near ->
                        TextButton(onClick = { selected = near.date }) {
                            Icon(Icons.Default.PhotoCamera, null, Modifier.size(18.dp)); Text(" Nearest photo: ${near.date.format(DateTimeFormatter.ofPattern("MMM d"))}")
                        }
                    }
                }
            }
            if (weighIns.isNotEmpty()) item {
                val ws = weighIns.mapNotNull { it.weight }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatTile("Change", changeText(ws.first() - ws.last()), Modifier.weight(1f), Tints.weight, "${weighIns.size} weigh-in${if (weighIns.size == 1) "" else "s"}")
                    StatTile("Lowest", Units.weightValue(ws.min()), Modifier.weight(1f), Tints.supplement, Units.weightUnit)
                    StatTile("Highest", Units.weightValue(ws.max()), Modifier.weight(1f), Tints.food, Units.weightUnit)
                }
            }
            item { SectionHeader("Every entry", Icons.Default.History, Tints.weight) }
            if (inRange.isEmpty()) item { EmptyState("Nothing in this range", "Log your weight from the Dashboard or a day's page, and take progress photos from Photos.") }
            items(inRange, key = { it.date.toString() }) { d ->
                val isSel = d.date == selected
                SteadyCard(tint = if (isSel) Tints.weight else null, onClick = {
                    selected = d.date; scope.launch { listState.animateScrollToItem(1) }
                }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(d.date.format(DateTimeFormatter.ofPattern("EEE, MMM d, yyyy")), fontWeight = FontWeight.SemiBold)
                            Dim(listOfNotNull(d.trend?.let { "trend ${Units.weightValue(it)}" }, if (d.photos.isNotEmpty()) "${d.photos.size} photo${if (d.photos.size == 1) "" else "s"}" else null).joinToString(" · ").ifEmpty { "Photo only" })
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(d.weight?.let { Units.weight(it) } ?: "—", fontWeight = FontWeight.Bold)
                            d.change?.let { c -> Text(changeText(c), style = MaterialTheme.typography.bodySmall,
                                color = when { c < 0 -> Tints.supplement; c > 0 -> Tints.warn; else -> LocalSteady.current.textDim }) }
                        }
                    }
                    if (d.photos.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        PhotoStrip(store, d.date, d.photos, photosVisible, big = false,
                            onUnlock = { vm.lock.authenticate(activity, ProtectedArea.PHOTOS) { ok, m -> if (!ok) m?.let { vm.messages.post(it) } } }) { viewing = d.date to it }
                    }
                }
            }
        }
    }
}

private fun changeText(c: Double) = "${Units.weightChange(c)} ${Units.weightUnit}"

private fun nearestPhoto(days: List<WeightDay>, to: LocalDate): WeightDay? =
    days.filter { it.photos.isNotEmpty() }.minByOrNull { kotlin.math.abs(it.date.toEpochDay() - to.toEpochDay()) }
        ?.takeIf { kotlin.math.abs(it.date.toEpochDay() - to.toEpochDay()) <= 7 }

@Composable
private fun PhotoStrip(store: PhotoStore, date: LocalDate, photos: List<PhotoEntry>, visible: Boolean, big: Boolean, onUnlock: () -> Unit, onOpen: (PhotoEntry) -> Unit) {
    val h = if (big) 200.dp else 96.dp
    if (!visible) {
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(LocalSteady.current.surface2).clickable(onClick = onUnlock).padding(12.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Lock, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp))
            Text("${photos.size} progress photo${if (photos.size == 1) "" else "s"}, tap to unlock", style = MaterialTheme.typography.bodySmall)
        }
        return
    }
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(photos, key = { it.id }) { p ->
            val bmp = remember(p.filename) { store.thumbnail(p.filename) }
            Box(Modifier.height(h).aspectRatio(0.75f).clip(RoundedCornerShape(12.dp)).background(LocalSteady.current.surface2).clickable { onOpen(p) }) {
                bmp?.let { Image(it.asImageBitmap(), "Progress photo from $date", Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
            }
        }
    }
}

@Composable
private fun PhotoViewer(store: PhotoStore, date: LocalDate, photo: PhotoEntry, weight: Double?, onClose: () -> Unit) {
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        SecureWindow()
        Surface(Modifier.fillMaxSize(), color = androidx.compose.ui.graphics.Color.Black) {
            Box(Modifier.fillMaxSize().clickable(onClick = onClose)) {
                val bmp = remember(photo.filename) { store.load(photo.filename, 2048) }
                bmp?.let { Image(it.asImageBitmap(), "Progress photo from $date", Modifier.fillMaxSize(), contentScale = ContentScale.Fit) }
                Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().background(androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.55f)).padding(16.dp)) {
                    Text(date.format(DateTimeFormatter.ofPattern("EEEE, MMM d, yyyy")), color = androidx.compose.ui.graphics.Color.White, fontWeight = FontWeight.Bold)
                    weight?.let { Text(Units.weight(it), color = androidx.compose.ui.graphics.Color.White) }
                }
                IconButton(onClick = onClose, Modifier.align(Alignment.TopEnd).padding(8.dp)) { Icon(Icons.Default.Close, "Close", tint = androidx.compose.ui.graphics.Color.White) }
            }
        }
    }
}

/**
 * Weight over [start]..[end] by real date (gaps between weigh-ins stay proportional): faint dots for each weigh-in,
 * a solid trend line, the goal dashed, pink ticks on photo days, and a marker on [selected]. Tap or drag to select.
 */
@Composable
private fun WeightChart(points: List<WeightDay>, start: LocalDate, end: LocalDate, selected: LocalDate, goal: Double?, photoDays: Set<LocalDate>, onSelect: (LocalDate) -> Unit) {
    val ws = points.mapNotNull { it.weight } + points.mapNotNull { it.trend } + listOfNotNull(goal?.takeIf { g -> points.any { (it.weight ?: 0.0) - g < 15 } })
    val lo = ws.min() - 1; val hi = ws.max() + 1
    val span = maxOf(1L, end.toEpochDay() - start.toEpochDay()).toFloat()
    val grid = LocalSteady.current.surface2
    val line = Tints.weight; val photoTint = Tints.photo; val goalTint = Tints.supplement
    val onSurface = MaterialTheme.colorScheme.onSurface
    fun nearest(fraction: Float): LocalDate? {
        val day = start.toEpochDay() + (fraction.coerceIn(0f, 1f) * span).toLong()
        return points.minByOrNull { kotlin.math.abs(it.date.toEpochDay() - day) }?.date
    }
    Canvas(Modifier.fillMaxWidth().height(200.dp)
        .semantics { contentDescription = "Weight from ${points.firstOrNull()?.weight?.let { Units.weight(it) }} to ${points.lastOrNull()?.weight?.let { Units.weight(it) }}; selected ${selected}" }
        .pointerInput(points) { detectTapGestures { o -> nearest(o.x / size.width)?.let(onSelect) } }
        .pointerInput(points) { detectHorizontalDragGestures { change, _ -> nearest(change.position.x / size.width)?.let(onSelect) } }) {
        val padTop = 14f
        fun x(d: LocalDate) = ((d.toEpochDay() - start.toEpochDay()) / span * size.width).coerceIn(0f, size.width)
        fun y(v: Double) = (padTop + (size.height - padTop) * (1 - (v - lo) / (hi - lo))).toFloat()
        for (k in 0..3) drawLine(grid, Offset(0f, padTop + (size.height - padTop) * k / 3), Offset(size.width, padTop + (size.height - padTop) * k / 3), 1f)
        goal?.takeIf { it in lo..hi }?.let { drawLine(goalTint, Offset(0f, y(it)), Offset(size.width, y(it)), 3f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 10f))) }
        photoDays.forEach { d -> drawLine(photoTint, Offset(x(d), 0f), Offset(x(d), 10f), 6f) }
        points.forEach { p -> p.weight?.let { drawCircle(line.copy(alpha = 0.45f), 5f, Offset(x(p.date), y(it))) } }
        val path = Path()
        points.filter { it.trend != null }.forEachIndexed { i, p -> if (i == 0) path.moveTo(x(p.date), y(p.trend!!)) else path.lineTo(x(p.date), y(p.trend!!)) }
        drawPath(path, line, style = Stroke(4f))
        points.firstOrNull { it.date == selected }?.let { p ->
            drawLine(onSurface.copy(alpha = 0.35f), Offset(x(p.date), padTop), Offset(x(p.date), size.height), 2f)
            p.weight?.let { drawCircle(onSurface, 9f, Offset(x(p.date), y(it))); drawCircle(line, 6f, Offset(x(p.date), y(it))) }
        }
    }
    Row { Dim("${Units.weightValue(lo, 0..0)}–${Units.weight(hi, 0..0)}") }
}
