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

data class Series(val points: List<Pair<Int, Double>>, val color: Color, val dots: Boolean = false, val dashed: Boolean = false)

/** x = day index; every chart carries a spoken summary (spec §11). */
@Composable
fun LineChart(series: List<Series>, xCount: Int, summary: String, modifier: Modifier = Modifier, goal: Double? = null, goalColor: Color = Color.Gray, bars: Boolean = false) {
    val all = series.flatMap { it.points.map { p -> p.second } } + listOfNotNull(goal)
    if (all.isEmpty() || xCount <= 0) { Dim("No data in this range yet."); return }
    val min = all.min(); val max = all.max(); val pad = ((max - min) * 0.1).coerceAtLeast(1.0)
    val lo = if (bars) 0.0 else min - pad; val hi = max + pad
    val grid = LocalSteady.current.surface2
    Column(modifier) {
        Canvas(Modifier.fillMaxWidth().height(180.dp).semantics { contentDescription = summary }) {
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
                    drawPath(path, s.color, style = Stroke(4f, pathEffect = if (s.dashed) PathEffect.dashPathEffect(floatArrayOf(10f, 8f)) else null))
                    if (s.dots) s.points.forEach { (i, v) -> drawCircle(s.color.copy(alpha = 0.6f), 5f, Offset(x(i), y(v))) }
                }
            }
        }
        Row { Dim("${"%.0f".format(lo)}–${"%.0f".format(hi)}") }
    }
}
