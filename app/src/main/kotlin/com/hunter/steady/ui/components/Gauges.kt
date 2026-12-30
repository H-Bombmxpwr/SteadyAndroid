package com.hunter.steady.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.hunter.steady.domain.WorkoutIntensity
import com.hunter.steady.ui.theme.LocalSteady
import com.hunter.steady.ui.theme.Tints
import com.hunter.steady.ui.theme.readout
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/** A dial: tick marks around three quarters of a circle, lit up to the value. */
@Composable
fun TickGauge(value: Double, tint: Color, modifier: Modifier = Modifier, ticks: Int = 41) {
    val lit by animateFloatAsState(value.toFloat().coerceIn(0f, 1f), spring(dampingRatio = 0.8f, stiffness = 110f), label = "gauge")
    val dim = LocalSteady.current.primary
    Canvas(modifier) {
        val side = size.minDimension; val outer = side / 2 - 1.dp.toPx()
        fun point(deg: Double, r: Float) = Offset(center.x + cos(deg * PI / 180).toFloat() * r, center.y + sin(deg * PI / 180).toFloat() * r)
        for (i in 0 until ticks) {
            val f = i.toDouble() / (ticks - 1); val angle = 135 + 270 * f; val major = i % 10 == 0
            val on = lit > 0 && f <= lit + 0.001
            drawLine(if (on) tint else dim.copy(alpha = if (major) .26f else .14f), point(angle, outer), point(angle, outer - side * (if (major) .125f else .085f)),
                (if (major) 2.2f else 1.6f).dp.toPx(), StrokeCap.Round)
        }
        // The needle's tip, riding just inside the scale.
        if (lit > 0) drawCircle(tint, 2.5f.dp.toPx(), point(135.0 + 270 * lit, outer - side * .175f))
    }
}

data class DialArc(val label: String, val have: Double, val goal: Double, val haveText: String, val goalText: String, val tint: Color) {
    val share get() = have / maxOf(1.0, goal)
    val met get() = have >= goal
}

/** One big calorie dial. What rides along with it is a thin arc inside, named and counted beside it. */
@Composable
fun HeroDial(eaten: Int, budget: Int, arcs: List<DialArc>, modifier: Modifier = Modifier, size: Dp = 178.dp) {
    val left = budget - eaten; val tint = if (left < 0) Tints.danger else Tints.food; val s = LocalSteady.current
    val fontScale = androidx.compose.ui.platform.LocalDensity.current.fontScale
    @Composable fun dial() = Box(Modifier.size(size).semantics(mergeDescendants = true) { contentDescription = "Calories, ${abs(left)} ${if (left < 0) "over" else "left"}" }, contentAlignment = Alignment.Center) {
        TickGauge(eaten.toDouble() / maxOf(1, budget), tint, Modifier.fillMaxSize(), 61)
        arcs.forEachIndexed { i, a ->
            val share by animateFloatAsState(a.share.toFloat().coerceIn(0f, 1f), spring(dampingRatio = .8f, stiffness = 110f), label = a.label)
            Canvas(Modifier.fillMaxSize().padding(size * .225f + (7 * i).dp)) {
                val st = Stroke(3.5f.dp.toPx(), cap = StrokeCap.Round)
                drawArc(a.tint.copy(alpha = .16f), 135f, 270f, false, style = st)
                if (share > 0) drawArc(a.tint, 135f, 270f * share, false, style = st)
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("%,d".format(abs(left)), style = readout(if (arcs.size > 2) 27 else 32), color = if (left < 0) Tints.danger else s.primary, maxLines = 1)
            Text(if (left < 0) "cal over" else "cal left", style = MaterialTheme.typography.labelSmall, color = s.textDim)
        }
    }
    @Composable fun legend() = Column(verticalArrangement = Arrangement.spacedBy(11.dp)) {
        arcs.forEach { a ->
            Column(Modifier.semantics(mergeDescendants = true) {}) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(6.dp).background(a.tint, CircleShape)); Spacer(Modifier.width(5.dp))
                    Text(a.label, style = MaterialTheme.typography.labelMedium, color = s.textDim)
                    if (a.met) { Spacer(Modifier.width(4.dp)); Icon(Icons.Default.Check, "Met", Modifier.size(13.dp), tint = a.tint) }
                }
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(a.haveText, style = readout(20), maxLines = 1); Spacer(Modifier.width(3.dp))
                    Text("/ ${a.goalText}", style = MaterialTheme.typography.labelMedium, color = s.textDim, maxLines = 1, modifier = Modifier.padding(bottom = 2.dp))
                }
            }
        }
    }
    if (fontScale > 1.3f) Column(modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) { dial(); legend() }
    else Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(18.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically) { dial(); legend() }
}

/** A card whose goal is met folds to one line with a check. A tap opens it. */
@Composable
fun Folding(done: Boolean, title: String, line: String, tint: Color, full: @Composable () -> Unit) {
    var open by remember { mutableStateOf(false) }
    val s = LocalSteady.current; val haptic = LocalHapticFeedback.current
    AnimatedContent(done && !open, label = "fold") { folded ->
        if (folded) Row(Modifier.fillMaxWidth().panel().clickable(onClickLabel = "Show the whole card") { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); open = true }
            .padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(Icons.Default.CheckCircle, "Done", Modifier.size(20.dp), tint = tint)
            Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            Text(line, style = MaterialTheme.typography.bodyMedium, color = s.textDim, maxLines = 1)
            Icon(Icons.Default.ExpandMore, null, Modifier.size(16.dp), tint = s.textDim)
        } else full()
    }
}

/** What the greeting shrinks to once you scroll. */
@Composable
fun CaloriesLeftPill(eaten: Int, budget: Int) {
    val left = budget - eaten
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        TickGauge(eaten.toDouble() / maxOf(1, budget), if (left < 0) Tints.danger else Tints.food, Modifier.size(22.dp), 17)
        Text("%,d".format(abs(left)), style = readout(18)); Text(if (left < 0) "over" else "left", style = MaterialTheme.typography.bodyMedium, color = LocalSteady.current.textDim)
    }
}

/** Switches what's shown below it: plain words with a thin line under the chosen one. */
@Composable
fun <T> TextTabs(options: List<T>, selected: T, label: (T) -> String, modifier: Modifier = Modifier, spread: Boolean = false, onSelect: (T) -> Unit) {
    val s = LocalSteady.current; val haptic = LocalHapticFeedback.current
    val line = modifier.fillMaxWidth().drawBehind { drawRect(s.hairline, Offset(0f, size.height - 1.dp.toPx()), Size(size.width, 1.dp.toPx())) }
    Row(if (spread) line else line.horizontalScroll(rememberScrollState()), horizontalArrangement = if (spread) Arrangement.Start else Arrangement.spacedBy(24.dp)) {
        options.forEach { o ->
            val chosen = o == selected
            Box((if (spread) Modifier.weight(1f) else Modifier).heightIn(min = 44.dp).clickable(role = Role.Tab) { if (!chosen) { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); onSelect(o) } }
                .semantics { this.selected = chosen }, contentAlignment = Alignment.Center) {
                Text(label(o), Modifier.drawBehind { if (chosen) drawRect(s.accent, Offset(0f, size.height - 2.dp.toPx()), Size(size.width, 2.dp.toPx())) }.padding(vertical = 12.dp),
                    style = MaterialTheme.typography.bodyMedium, fontWeight = if (chosen) FontWeight.SemiBold else FontWeight.Normal, color = if (chosen) s.primary else s.textDim, maxLines = 1)
            }
        }
    }
}

/** Sets something: one short row each, ticked when chosen. */
@Composable
fun <T> ChoiceRows(options: List<T>, selected: T?, label: (T) -> String, detail: (T) -> String? = { null }, onSelect: (T) -> Unit) {
    val s = LocalSteady.current; val haptic = LocalHapticFeedback.current
    Column { options.forEach { o ->
        val chosen = o == selected
        Row(Modifier.fillMaxWidth().heightIn(min = 46.dp).clickable(role = Role.RadioButton) { if (!chosen) { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); onSelect(o) } }
            .semantics { this.selected = chosen }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) { Text(label(o)); detail(o)?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = s.textDim) } }
            if (chosen) Icon(Icons.Default.Check, null, tint = s.accent)
        }
    } }
}

/** Easy, moderate or hard, each with what it feels like. */
@Composable
fun IntensityRows(selected: WorkoutIntensity, onSelect: (WorkoutIntensity) -> Unit) = ChoiceRows(WorkoutIntensity.entries, selected, { it.label }, { it.cue }, onSelect)
