package com.hunter.steady.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.hunter.steady.ui.theme.LocalSteady
import androidx.compose.ui.text.drawText

data class Series(val points: List<Pair<Int, Double>>, val color: Color, val dots: Boolean = false, val dashed: Boolean = false, val fill: Boolean = false)

/** x = day index; every chart carries a spoken summary (spec §11). */
@Composable
fun LineChart(series: List<Series>, xCount: Int, summary: String, modifier: Modifier = Modifier, goal: Double? = null, goalColor: Color = Color.Gray, bars: Boolean = false,
              height: androidx.compose.ui.unit.Dp = 180.dp, zero: Boolean = false) {
    val all = series.flatMap { it.points.map { p -> p.second } } + listOfNotNull(goal)
    if (all.isEmpty() || xCount <= 0) { Dim("No data in this range yet."); return }
    val min = all.min(); val max = all.max(); val pad = ((max - min) * 0.1).coerceAtLeast(1.0)
    val lo = if (bars || zero) 0.0 else min - pad; val hi = max + pad
    val grid = LocalSteady.current.surface2
    Column(modifier) {
        Canvas(Modifier.fillMaxWidth().height(height).semantics { contentDescription = summary }) {
            fun x(i: Int) = if (xCount == 1) size.width / 2 else size.width * i / (xCount - 1)
            fun y(v: Double) = (size.height - (v - lo) / (hi - lo) * size.height).toFloat()
            for (k in 0..3) drawLine(grid, Offset(0f, size.height * k / 3), Offset(size.width, size.height * k / 3), 1f)
            goal?.let { drawLine(goalColor, Offset(0f, y(it)), Offset(size.width, y(it)), 3f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 10f))) }
            series.forEach { s ->
                if (bars) {
                    val w = (size.width / xCount.coerceAtLeast(1)) * 0.7f
                    s.points.forEach { (i, v) -> drawRect(s.color, Offset(x(i) - w / 2, y(v)), Size(w, size.height - y(v))) }
                } else {
                    val path = Path()
                    s.points.sortedBy { it.first }.forEachIndexed { n, (i, v) -> if (n == 0) path.moveTo(x(i), y(v)) else path.lineTo(x(i), y(v)) }
                    if (s.fill && s.points.size > 1) {
                        val area = Path().apply { addPath(path); lineTo(x(s.points.maxOf { it.first }), size.height); lineTo(x(s.points.minOf { it.first }), size.height); close() }
                        drawPath(area, androidx.compose.ui.graphics.Brush.verticalGradient(listOf(s.color.copy(alpha = .28f), s.color.copy(alpha = 0f))))
                    }
                    drawPath(path, s.color, style = Stroke(4f, pathEffect = if (s.dashed) PathEffect.dashPathEffect(floatArrayOf(10f, 8f)) else null))
                    if (s.dots) s.points.forEach { (i, v) -> drawCircle(s.color.copy(alpha = 0.6f), 5f, Offset(x(i), y(v))) }
                }
            }
        }
        Row { Dim("${"%.0f".format(lo)}–${"%.0f".format(hi)}") }
    }
}

/** The weight trend as a line, with the weigh-ins behind it as faint dots. [minSpan] stops a flat month looking like a cliff. */
@Composable
fun Sparkline(points: List<com.hunter.steady.domain.TrendPoint>, color: Color, modifier: Modifier = Modifier, minSpan: Double = 1.0) {
    if (points.size < 2) return
    val first = points.first().date.toEpochDay(); val days = (points.last().date.toEpochDay() - first).coerceAtLeast(1)
    val all = points.flatMap { listOfNotNull(it.trend, it.raw) }; val mid = (all.min() + all.max()) / 2; val span = maxOf(minSpan, all.max() - all.min()) * 1.1
    val words = "Weight trend from ${com.hunter.steady.domain.Units.weight(points.first().trend)} to ${com.hunter.steady.domain.Units.weight(points.last().trend)}"
    Canvas(modifier.semantics { contentDescription = words }) {
        fun at(p: com.hunter.steady.domain.TrendPoint, v: Double) = Offset(size.width * (p.date.toEpochDay() - first) / days, (size.height * (1 - (v - (mid - span / 2)) / span)).toFloat())
        points.forEach { p -> p.raw?.let { drawCircle(color.copy(alpha = .3f), 2.dp.toPx(), at(p, it)) } }
        val path = Path(); points.forEachIndexed { i, p -> at(p, p.trend).let { if (i == 0) path.moveTo(it.x, it.y) else path.lineTo(it.x, it.y) } }
        drawPath(path, color, style = Stroke(2.5.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round))
    }
}

/** One day's bar, bottom part first. */
data class DayBar(val date: java.time.LocalDate, val parts: List<Pair<Double, Color>>) {
    constructor(date: java.time.LocalDate, value: Double, color: Color) : this(date, listOf(value to color))
    val total get() = parts.sumOf { it.first }
}

/** 0, 50, 100: three or four round numbers that cover the range. */
internal fun niceTicks(lo: Double, hi: Double): List<Double> {
    val raw = (hi - lo).coerceAtLeast(1e-6) / 3; val mag = Math.pow(10.0, Math.floor(Math.log10(raw)))
    val step = listOf(1.0, 2.0, 2.5, 5.0, 10.0).first { it * mag >= raw * .999 } * mag
    val from = Math.floor(lo / step + 1e-9) * step; val out = mutableListOf(from)
    while (out.last() < hi - 1e-9) out.add(from + step * out.size)
    return out
}

/**
 * A chart over real dates: bars, lines, or both, with dates along the bottom and round numbers up the side.
 * [target] is that day's goal, drawn dashed; days differ, so the line can step.
 */
@Composable
fun DayChart(start: java.time.LocalDate, end: java.time.LocalDate, summary: String, bars: List<DayBar> = emptyList(), lines: List<Series> = emptyList(),
             target: ((java.time.LocalDate) -> Double?)? = null, goal: Double? = null, goalColor: Color = com.hunter.steady.ui.theme.Tints.warn, height: androidx.compose.ui.unit.Dp = 170.dp) {
    val look = LocalSteady.current; val measure = androidx.compose.ui.text.rememberTextMeasurer(); val small = MaterialTheme.typography.labelSmall.copy(color = look.textDim)
    val n = (end.toEpochDay() - start.toEpochDay()).toInt() + 1; val targets = if (target == null) emptyList() else bars.mapNotNull { b -> target(b.date)?.let { b.date to it } }
    val values = bars.map { it.total } + lines.flatMap { l -> l.points.map { it.second } } + targets.map { it.second } + listOfNotNull(goal)
    if (values.isEmpty() || n < 1) return
    val ticks = if (bars.isNotEmpty()) niceTicks(0.0, values.max()) else { val pad = maxOf(.5, (values.max() - values.min()) * .08); niceTicks(values.min() - pad, values.max() + pad) }
    val lo = ticks.first(); val hi = ticks.last(); val whole = ticks.all { it == Math.rint(it) }
    val dates = if (n <= 4) (0 until n).toList() else (0..3).map { (n - 1) * it / 3 }
    val day = java.time.format.DateTimeFormatter.ofPattern(if (n > 400) "MMM yyyy" else "MMM d")
    Canvas(Modifier.fillMaxWidth().height(height).semantics { contentDescription = summary }) {
        val texts = ticks.map { measure.measure(if (whole) "%,d".format(it.toLong()) else "%.1f".format(it), small) }
        val gutter = texts.maxOf { it.size.width } + 8.dp.toPx(); val foot = texts.first().size.height + 6.dp.toPx(); val top = texts.first().size.height / 2f
        val w = size.width - gutter; val h = size.height - foot - top; val slot = w / n
        fun x(i: Int) = slot * (i + .5f)
        fun y(v: Double) = (top + h * (1 - (v - lo) / (hi - lo))).toFloat()
        ticks.forEachIndexed { i, t -> drawLine(look.hairline, Offset(0f, y(t)), Offset(w, y(t)), 1f); drawText(texts[i], topLeft = Offset(size.width - texts[i].size.width, y(t) - texts[i].size.height / 2f)) }
        dates.forEach { i -> val t = measure.measure(start.plusDays(i.toLong()).format(day), small); drawText(t, topLeft = Offset((x(i) - t.size.width / 2f).coerceIn(0f, maxOf(0f, w - t.size.width)), size.height - t.size.height)) }
        fun index(d: java.time.LocalDate) = (d.toEpochDay() - start.toEpochDay()).toInt()
        val bar = minOf(slot * .72f, 26.dp.toPx())
        bars.forEach { b -> var base = 0.0
            b.parts.filter { it.first > 0 }.forEachIndexed { i, (v, c) -> val t = y(base + v); val bottom = y(base); val last = i == b.parts.count { it.first > 0 } - 1; val r = if (last) minOf(bar / 2, 3.dp.toPx(), bottom - t) else 0f
                if (r > 0) drawPath(Path().apply { addRoundRect(androidx.compose.ui.geometry.RoundRect(x(index(b.date)) - bar / 2, t, x(index(b.date)) + bar / 2, bottom, topLeftCornerRadius = androidx.compose.ui.geometry.CornerRadius(r), topRightCornerRadius = androidx.compose.ui.geometry.CornerRadius(r))) }, c)
                else drawRect(c, Offset(x(index(b.date)) - bar / 2, t), Size(bar, bottom - t))
                base += v } }
        val dash = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx()))
        if (targets.isNotEmpty()) { val p = Path(); targets.sortedBy { it.first }.forEachIndexed { i, (d, v) -> val l = if (i == 0) 0f else x(index(d)) - slot / 2; if (i == 0) p.moveTo(l, y(v)) else p.lineTo(l, y(v)); p.lineTo(if (i == targets.size - 1) w else x(index(d)) + slot / 2, y(v)) }
            drawPath(p, goalColor.copy(alpha = .75f), style = Stroke(1.5.dp.toPx(), pathEffect = dash)) }
        goal?.let { drawLine(goalColor.copy(alpha = .75f), Offset(0f, y(it)), Offset(w, y(it)), 1.5.dp.toPx(), pathEffect = dash) }
        lines.forEach { l -> val pts = l.points.sortedBy { it.first }; val p = Path(); pts.forEachIndexed { i, (d, v) -> if (i == 0) p.moveTo(x(d), y(v)) else p.lineTo(x(d), y(v)) }
            drawPath(p, l.color, style = Stroke((if (l.dots) 1.5.dp else 2.5.dp).toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round, pathEffect = if (l.dashed) dash else null))
            if (l.dots) pts.forEach { (d, v) -> drawCircle(l.color.copy(alpha = 1f), 2.5.dp.toPx(), Offset(x(d), y(v))) } }
    }
}

/** What each color stands for. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun Legend(entries: List<Pair<String, Color>>) = FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
    entries.forEach { (label, color) -> Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) { Canvas(Modifier.size(8.dp)) { drawCircle(color) }; Dim(label, Modifier.padding(start = 5.dp)) } }
}
