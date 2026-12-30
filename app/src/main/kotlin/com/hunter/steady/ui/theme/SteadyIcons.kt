package com.hunter.steady.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/** The hand-drawn icons, one color (tint them like any icon) or two: an outline and a part in the accent. */
object SteadyIcons {
    private data class Art(val outline: String, val accent: String)
    private val art: Map<String, Art> by lazy {
        iconData.lines().filter { '|' in it }.associate { l -> val p = l.split('|').map { it.trim() }; p[0] to Art(p[1], p.getOrElse(2) { "" }) }
    }
    private val cache = ConcurrentHashMap<Triple<String, Color, Color>, ImageVector>()
    val names: Set<String> get() = art.keys

    fun get(name: String): ImageVector = twoTone(name, Color.Black, Color.Black)

    fun twoTone(name: String, main: Color, accent: Color): ImageVector = cache.getOrPut(Triple(name, main, accent)) {
        val a = art.getValue(name)
        ImageVector.Builder("Steady.$name", 24.dp, 24.dp, 24f, 24f).apply {
            draw(a.outline, main); draw(a.accent, accent)
        }.build()
    }

    private fun ImageVector.Builder.draw(source: String, color: Color) {
        val (strokes, dots) = parse(source)
        if (strokes.isNotEmpty()) path(stroke = SolidColor(color), strokeLineWidth = 1.75f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) { strokes.forEach { it() } }
        if (dots.isNotEmpty()) path(fill = SolidColor(color)) { dots.forEach { it() } }
    }

    private fun parse(source: String): Pair<List<PathBuilder.() -> Unit>, List<PathBuilder.() -> Unit>> {
        val t = source.split(' ').filter { it.isNotEmpty() }; var i = 0
        val strokes = mutableListOf<PathBuilder.() -> Unit>(); val dots = mutableListOf<PathBuilder.() -> Unit>()
        fun n() = t[i++].toFloat()
        while (i < t.size) when (val c = t[i++]) {
            "M" -> { val x = n(); val y = n(); strokes.add { moveTo(x, y) } }
            "L" -> { val x = n(); val y = n(); strokes.add { lineTo(x, y) } }
            "C" -> { val a = n(); val b = n(); val p = n(); val q = n(); val x = n(); val y = n(); strokes.add { curveTo(a, b, p, q, x, y) } }
            "Z" -> strokes.add { close() }
            "O", "D" -> { val x = n(); val y = n(); val r = n(); (if (c == "O") strokes else dots).add { circle(x, y, r) } }
            "R" -> { val x = n(); val y = n(); val w = n(); val h = n(); val r = n(); strokes.add { roundRect(x, y, w, h, r) } }
            "A" -> {
                val x = n(); val y = n(); val r = n(); val from = n(); val to = n()
                fun px(d: Float) = x + r * cos(d * PI / 180).toFloat()
                fun py(d: Float) = y + r * sin(d * PI / 180).toFloat()
                strokes.add { moveTo(px(from), py(from)); arcTo(r, r, 0f, abs(to - from) > 180, to > from, px(to), py(to)) }
            }
            else -> error("Unknown icon command $c")
        }
        return strokes to dots
    }

    private fun PathBuilder.circle(x: Float, y: Float, r: Float) {
        moveTo(x - r, y); arcTo(r, r, 0f, false, true, x + r, y); arcTo(r, r, 0f, false, true, x - r, y); close()
    }
    private fun PathBuilder.roundRect(x: Float, y: Float, w: Float, h: Float, r: Float) {
        moveTo(x + r, y); lineTo(x + w - r, y); arcTo(r, r, 0f, false, true, x + w, y + r)
        lineTo(x + w, y + h - r); arcTo(r, r, 0f, false, true, x + w - r, y + h)
        lineTo(x + r, y + h); arcTo(r, r, 0f, false, true, x, y + h - r)
        lineTo(x, y + r); arcTo(r, r, 0f, false, true, x + r, y); close()
    }

    /** Which drawing stands in for a Material symbol, as 75/Shared/Icons.swift does for Apple's. Others are left as they are. */
    private val stands = mapOf(
        "Home" to "home", "Assignment" to "plan", "ShowChart" to "stats", "CalendarMonth" to "calendar", "DateRange" to "calendar", "FitnessCenter" to "lifting",
        "WbSunny" to "sun", "Spa" to "leaf", "Bedtime" to "moon", "Cake" to "cake", "Celebration" to "party", "Restaurant" to "food", "RestaurantMenu" to "food",
        "ShoppingCart" to "cart", "ShoppingBasket" to "basket", "Kitchen" to "fridge", "Store" to "store", "MenuBook" to "recipe", "Bookmark" to "bookmark",
        "Medication" to "pill", "LocalBar" to "wine", "WaterDrop" to "water", "AcUnit" to "snow", "MonitorWeight" to "weight", "Straighten" to "ruler",
        "Favorite" to "heart", "HealthAndSafety" to "health", "Science" to "lab", "Bloodtype" to "lab", "MonitorHeart" to "pulse", "Hotel" to "sleep",
        "Group" to "friends", "People" to "friends", "Person" to "person", "DirectionsRun" to "run", "DirectionsWalk" to "walk", "DirectionsBike" to "ride",
        "SelfImprovement" to "mobility", "Sports" to "coach", "SportsSoccer" to "sports", "Timer" to "timer", "Bolt" to "fuel", "Whatshot" to "flame",
        "LocalFireDepartment" to "flame", "EmojiEvents" to "trophy", "Flag" to "flag", "TaskAlt" to "target", "PhotoCamera" to "camera", "CameraAlt" to "camera",
        "PhotoLibrary" to "camera", "BarChart" to "bars", "PieChart" to "pie", "Assessment" to "report", "Thermostat" to "heat", "Insights" to "stats",
        "Schedule" to "recent", "History" to "recent", "List" to "list", "Layers" to "layers", "Link" to "link", "Watch" to "watch", "Notifications" to "bell",
        "Palette" to "palette", "Lightbulb" to "patterns", "Speed" to "budget",
    )
    fun standing(vector: ImageVector): String? =
        if (vector.name.startsWith("Steady.")) vector.name.removePrefix("Steady.") else stands[vector.name.substringAfterLast('.')]
}
