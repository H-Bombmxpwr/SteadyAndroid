package com.hunter.steady.ui.components

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.hunter.steady.domain.*
import com.hunter.steady.ui.theme.LocalSteady
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.sin
import kotlin.random.Random

/**
 * The app's backdrop: the view from low orbit (75/App/Sky.swift). Sky above, the dark curve of a planet below, and the
 * cards sitting over the planet's face. The sky follows the real time of day, the stars barely move, and the planet's
 * edge lights up as today's goals close, so the one bright thing on the screen is something you did.
 */
object SkyState {
    /** Today's goals, 0…1. Lights the planet's edge. */
    var progress by mutableFloatStateOf(0f); private set
    /** Goes up once each time a star should cross. */
    var crossings by mutableIntStateOf(0); private set

    fun update(progress: Float) { this.progress = progress.coerceIn(0f, 1f) }
    /** The day's one quiet moment. Once per day, however many times the last goal is undone and redone. */
    fun celebrate(ctx: Context, today: LocalDate): Boolean {
        val prefs = ctx.getSharedPreferences("sky", Context.MODE_PRIVATE)
        if (prefs.getString("celebrated", null) == today.toString()) return false
        prefs.edit().putString("celebrated", today.toString()).apply()
        return true
    }
    fun cross() { crossings += 1 }
}

/** Watches today's goals for the sky. */
@Composable
fun SkyGoalWatcher(day: DayLog?, plan: Plan, targets: DailyTargets, tc: TimeContext) {
    val goals = day?.let { CalorieEngine.goalProgress(it, plan, targets, tc) }.orEmpty()
    val done = if (goals.isEmpty()) 0.0 else goals.sumOf { minOf(1.0, it.progress) } / goals.size
    val closed = goals.isNotEmpty() && goals.all { it.met } && day?.hasActivity == true
    // Calories "progress" can sit at a full bar without counting as met.
    val shown = if (closed) 1f else minOf(done, 0.96).toFloat()
    var settled by remember { mutableStateOf(false) }
    val ctx = LocalContext.current; val haptic = LocalHapticFeedback.current
    LaunchedEffect(Unit) { delay(2500); settled = true } // not over the launch screen
    LaunchedEffect(shown, settled) {
        SkyState.update(shown)
        if (settled && closed && SkyState.celebrate(ctx, tc.today())) { delay(900); SkyState.cross(); haptic.performHapticFeedback(HapticFeedbackType.LongPress) }
    }
}

/** No motion with animations switched off, or while saving battery. */
private fun motionAllowed(ctx: Context) =
    Settings.Global.getFloat(ctx.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f &&
        !ctx.getSystemService(PowerManager::class.java).isPowerSaveMode

private class Star(val x: Float, val y: Float, val r: Float, val alpha: Float)
private class Depth(val count: Int, val sizes: ClosedFloatingPointRange<Float>, val alpha: Float, val tilt: Float, val drift: Float)
private val depths = listOf(Depth(70, .5f..0.9f, .45f, 12f, 6f), Depth(34, .8f..1.3f, .7f, 27f, 12f), Depth(12, 1.3f..2f, .95f, 48f, 20f))
private fun Random.within(r: ClosedFloatingPointRange<Float>) = r.start + nextFloat() * (r.endInclusive - r.start)

@Composable
fun SkyBackdrop(horizon: Dp, movement: StarMovement, visitors: Boolean) {
    val s = LocalSteady.current; val ctx = LocalContext.current
    val owner = LocalLifecycleOwner.current
    var now by remember { mutableStateOf(Instant.now()) }
    val phase = SkyPhase.at(now, ZoneId.systemDefault())
    // The same sky every launch.
    val stars = remember { val rng = Random(75); depths.map { d -> List(d.count) { Star(rng.nextFloat(), rng.nextFloat(), rng.within(d.sizes) * 0.8f, d.alpha * (0.6f + 0.4f * rng.nextFloat())) } } }
    val twinklers = remember { val rng = Random(11); List(5) { Star(0.06f + rng.nextFloat() * 0.88f, 0.06f + rng.nextFloat() * 0.6f, 1.1f, 1f) } }
    val seconds = remember { mutableFloatStateOf(0f) }
    val tilt = remember { mutableStateOf(Offset.Zero) }
    val moving = remember { mutableStateOf(true) }

    LaunchedEffect(owner, movement) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            moving.value = motionAllowed(ctx); now = Instant.now()
            val started = System.nanoTime() - (seconds.floatValue * 1e9f).toLong()
            var ticks = 0
            while (true) {
                // The drift covers a few points in a minute and a half; a dozen steps a second is as smooth as every frame.
                delay(if (moving.value) 80 else 5000)
                if (moving.value) seconds.floatValue = (System.nanoTime() - started) / 1e9f
                if (++ticks % 750 == 0) { now = Instant.now(); moving.value = motionAllowed(ctx) }
            }
        }
    }
    if (movement != StarMovement.STILL) DisposableEffect(owner) {
        val sm = ctx.getSystemService(SensorManager::class.java); val gyro = sm.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
        val tracker = TiltTracker(); var last = 0L
        val listener = object : SensorEventListener {
            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
            override fun onSensorChanged(e: SensorEvent) {
                if (!moving.value) return
                val dt = if (last == 0L) 0.0 else ((e.timestamp - last) / 1e9).coerceAtMost(0.1); last = e.timestamp
                val (x, y) = tracker.step(e.values[0].toDouble(), e.values[1].toDouble(), dt)
                // Lying on a table, nothing needs redrawing.
                if (kotlin.math.abs(x - tilt.value.x) + kotlin.math.abs(y - tilt.value.y) > 0.0008) tilt.value = Offset(x.toFloat(), y.toFloat())
            }
        }
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) gyro?.let { last = 0L; sm.registerListener(listener, it, SensorManager.SENSOR_DELAY_GAME) }
            if (event == Lifecycle.Event.ON_PAUSE) sm.unregisterListener(listener)
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer); sm.unregisterListener(listener) }
    }

    val crest by animateDpAsState(horizon, tween(500), label = "horizon")
    val pair = phase.colors(s.dark)
    val top by androidx.compose.animation.animateColorAsState(Color(0xFF000000 or pair.first.toLong()), tween(1500), label = "sky")
    val low by androidx.compose.animation.animateColorAsState(Color(0xFF000000 or pair.second.toLong()), tween(1500), label = "sky")
    val lit by animateFloatAsState(SkyState.progress, tween(900, easing = FastOutSlowInEasing), label = "edge")
    val strength = (phase.starStrength * if (s.dark) 1.0 else 0.55).toFloat()
    val starColor = if (s.dark) Color(0xFFEAF1FF) else Color(0xFF4A5B7C)

    Box(Modifier.fillMaxSize()) {
        Canvas(Modifier.fillMaxSize()) {
            drawRect(s.background)
            val h = (crest + 60.dp).toPx()
            drawRect(Brush.verticalGradient(listOf(top, low), 0f, h), size = Size(size.width, h))
        }
        depths.forEachIndexed { i, d ->
            Canvas(Modifier.fillMaxSize().graphicsLayer {
                val k = movement.scale * density
                val sway = sin(seconds.floatValue / 90f * PI.toFloat())
                translationX = (tilt.value.x * d.tilt + sway * d.drift) * k
                translationY = (tilt.value.y * d.tilt + sway * d.drift * 0.4f) * k
            }) {
                val h = (crest + 50.dp).toPx(); val m = 60.dp.toPx()
                stars[i].forEach { st -> drawCircle(starColor, st.r * 1.0f.dp.toPx(), Offset(st.x * (size.width + 2 * m) - m, st.y * (h + 2 * m) - m), alpha = st.alpha * strength) }
            }
        }
        Canvas(Modifier.fillMaxSize()) {
            val h = (crest + 50.dp).toPx(); val t = seconds.floatValue
            twinklers.forEachIndexed { i, st ->
                val period = 7f + 2.3f * i
                val a = 0.3f + 0.7f * (0.5f + 0.5f * sin(2 * PI.toFloat() * (t / period + i * 0.21f)))
                drawCircle(starColor, st.r.dp.toPx(), Offset(st.x * size.width, st.y * h), alpha = a * strength)
            }
        }
        Crossing(crest, starColor, moving)
        // Behind the planet, so a launch rises from its edge.
        if (visitors) Visitors(crest + 50.dp, phase, s.dark, moving)
        Canvas(Modifier.fillMaxSize()) {
            val hz = crest.toPx(); val r = size.width * 1.55f; val c = Offset(size.width / 2, hz + r)
            val half = asin(((size.width / 2 + 24.dp.toPx()) / r).coerceAtMost(1f)); val deg = (half * 180 / PI).toFloat()
            // Atmosphere: a breath of the accent above the edge.
            val glow = 34.dp.toPx(); val a = (if (s.dark) .16f else .22f) + .22f * lit; val edge = r / (r + glow)
            drawCircle(Brush.radialGradient(0f to Color.Transparent, edge to s.accent.copy(alpha = a * .8f), edge + (1 - edge) * .35f to s.accent.copy(alpha = a * .38f), 1f to Color.Transparent, center = c, radius = r + glow), r + glow, c)
            drawCircle(s.background, r, c)
            drawRect(s.background, Offset(0f, hz + r * (1 - kotlin.math.cos(half))), Size(size.width, size.height))
            val box = Offset(c.x - r, c.y - r); val dia = Size(2 * r, 2 * r)
            drawArc(s.primary.copy(alpha = if (s.dark) .12f else .10f), -90 - deg, 2 * deg, false, box, dia, style = Stroke(1.dp.toPx()))
            // Lights outward from the crest as the day's goals close.
            if (lit > 0) drawArc(Brush.horizontalGradient(listOf(s.accent.copy(alpha = .15f), s.accent, s.accent2, s.accent2.copy(alpha = .15f)), 0f, size.width),
                -90 - deg * lit, 2 * deg * lit, false, box, dia, style = Stroke(1.8f.dp.toPx(), cap = StrokeCap.Round))
        }
    }
}

/** The shooting star. */
@Composable private fun Crossing(crest: Dp, color: Color, moving: State<Boolean>) {
    val run = remember { Animatable(1f) }; val seen = remember { mutableIntStateOf(SkyState.crossings) }
    LaunchedEffect(SkyState.crossings) {
        if (SkyState.crossings == seen.intValue || !moving.value) return@LaunchedEffect
        seen.intValue = SkyState.crossings; run.snapTo(0f); run.animateTo(1f, tween(1300, easing = LinearEasing))
    }
    Canvas(Modifier.fillMaxSize()) {
        val p = run.value; if (p >= 1f) return@Canvas
        val h = (crest + 50.dp).toPx(); val from = Offset(-60.dp.toPx(), .22f * h); val to = Offset(size.width + 80.dp.toPx(), .62f * h)
        val at = from + (to - from) * p; val dir = (to - from) / (to - from).getDistance(); val tail = at - dir * 90.dp.toPx()
        val fade = if (p < .15f) p / .15f else if (p > .7f) (1 - p) / .3f else 1f
        drawLine(Brush.linearGradient(listOf(color.copy(alpha = 0f), color.copy(alpha = fade)), tail, at), tail, at, 1.8f.dp.toPx(), StrokeCap.Round)
    }
}

// Visitors -----------------------------------------------------------------------------------------------------------

private object Flights { var last = 0L; val suit = SkyVisitor.options(SkyPhase.NIGHT).random() }

@Composable private fun Visitors(height: Dp, phase: SkyPhase, dark: Boolean, moving: State<Boolean>) {
    val owner = LocalLifecycleOwner.current; val current by rememberUpdatedState(phase)
    var visitor by remember { mutableStateOf<SkyVisitor?>(null) }
    val run = remember { Animatable(0f) }
    LaunchedEffect(owner) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            try {
                var wait = SkyVisitor.delay(Random.nextDouble(), (System.currentTimeMillis() - Flights.last) / 1000.0)
                while (true) {
                    if (wait != null) {
                        delay((wait * 1000).toLong())
                        if (moving.value) {
                            val o = SkyVisitor.options(current); val v = if (Flights.suit in o) Flights.suit else o.random()
                            Flights.last = System.currentTimeMillis(); run.snapTo(0f); visitor = v
                            run.animateTo(1f, tween(when (v) { SkyVisitor.LAUNCH -> 6500; SkyVisitor.FLYBY -> 8000; else -> 24000 }, easing = if (v == SkyVisitor.LAUNCH) androidx.compose.animation.core.FastOutLinearInEasing else LinearEasing))
                            visitor = null
                        }
                    }
                    // For someone who stays on the dashboard.
                    val quiet = SkyVisitor.QUIET_SECONDS; val next = Random.nextDouble(quiet, quiet * 2)
                    if (wait == null) delay((next * 1000).toLong()).also { wait = 0.0 } else wait = next
                }
            } finally { visitor = null }
        }
    }
    val v = visitor ?: return
    Canvas(Modifier.fillMaxSize()) {
        val h = height.toPx(); val w = size.width; val d = density; val p = run.value
        clipRect(0f, 0f, w, h) {
            when (v) {
                SkyVisitor.LAUNCH -> rocket(Path().apply { moveTo(w * .6f, h + 10 * d); cubicTo(w * .6f, h * .5f, w * .72f, h * .24f, w + 60 * d, 10 * d) }, p, 6.5f, dark)
                SkyVisitor.FLYBY -> rocket(Path().apply { moveTo(-50 * d, h * .66f); quadraticTo(w * .5f, h * .3f, w + 60 * d, h * .4f) }, p, 8f, dark)
                else -> {
                    val path = Path().apply { moveTo(w + 40 * d, h * .66f); cubicTo(w * .66f, h * .42f, w * .36f, h * .6f, -40 * d, h * .44f) }
                    val m = PathMeasure().apply { setPath(path, false) }; val at = m.getPosition(m.length * p)
                    withTransform({ translate(at.x, at.y); rotate(Math.toDegrees((-0.35 + 0.75 * p)).toFloat(), Offset.Zero); scale(d, d, Offset.Zero); translate(-22f, -28f) }) {
                        SkyArt.astronaut(this, v == SkyVisitor.ORION, wave(p))
                    }
                }
            }
        }
    }
}

/** The near arm's angle: held out, then two waves in the middle of the crossing. */
private fun wave(p: Float): Float {
    val t = floatArrayOf(0f, .36f, .42f, .47f, .52f, .57f, .65f, 1f); val v = floatArrayOf(.95f, .95f, .25f, .7f, .25f, .7f, .95f, .95f)
    val i = (1 until t.size).first { p <= t[it] }; val f = (p - t[i - 1]) / (t[i] - t[i - 1]); val e = f * f * (3 - 2 * f)
    return v[i - 1] + (v[i] - v[i - 1]) * e
}

private fun DrawScope.rocket(path: Path, p: Float, seconds: Float, dark: Boolean) {
    val m = PathMeasure().apply { setPath(path, false) }; val d = density
    // Exhaust that stops short of the engines. Overlapping lengths, so it thins out behind.
    for (i in 1..8) {
        val end = p - .09f; val start = p - .09f - .045f * i; if (end <= 0f) continue
        val seg = Path(); m.getSegment(m.length * start.coerceAtLeast(0f), m.length * end, seg, true)
        drawPath(seg, Color.White.copy(alpha = if (dark) .06f else .22f), style = Stroke((5.5f - i * .4f) * d))
    }
    val at = m.getPosition(m.length * p); val t = m.getTangent(m.length * p.coerceAtMost(.999f))
    val angle = Math.toDegrees(atan2(t.y.toDouble(), t.x.toDouble())).toFloat() + 90
    withTransform({ translate(at.x, at.y); rotate(angle, Offset.Zero); scale(d, d, Offset.Zero); translate(-10f, -26f) }) {
        withTransform({ translate(3f, 50f); scale(1f, .94f + .16f * sin(p * seconds * 28f), Offset(7f, 0f)) }) { SkyArt.flame(this) }
        SkyArt.rocket(this)
    }
}

/** Drawn in code, in points, from SkyArt in 75/App/SkyVisitors.swift. */
private object SkyArt {
    private val line = Color(0xFF2A3346).copy(alpha = .55f)
    private val blue = Color(0xFF2456B8)
    private fun DrawScope.fill(p: Path, c: Color, outline: Boolean = true) { drawPath(p, c); if (outline) drawPath(p, line, style = Stroke(.6f)) }
    private fun rect(x: Float, y: Float, w: Float, h: Float) = Path().apply { addRect(androidx.compose.ui.geometry.Rect(x, y, x + w, y + h)) }
    private fun round(x: Float, y: Float, w: Float, h: Float, r: Float) = Path().apply { addRoundRect(androidx.compose.ui.geometry.RoundRect(x, y, x + w, y + h, r, r)) }
    private fun oval(x: Float, y: Float, w: Float, h: Float) = Path().apply { addOval(androidx.compose.ui.geometry.Rect(x, y, x + w, y + h)) }
    /** A sleeve or a leg: a thick rounded line with an outline. */
    private fun DrawScope.limb(width: Float, c: Color, vararg pts: Pair<Float, Float>) {
        val p = Path().apply { moveTo(pts[0].first, pts[0].second); pts.drop(1).forEach { lineTo(it.first, it.second) } }
        drawPath(p, line, style = Stroke(width + 1.1f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        drawPath(p, c, style = Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }

    fun astronaut(s: DrawScope, orion: Boolean, armAngle: Float) = with(s) {
        val main = if (orion) Color(0xFFF26A1B) else Color(0xFFF3F5F8); val dark = if (orion) Color(0xFFC64E0C) else Color(0xFFC3CAD6)
        val boots = if (orion) Color(0xFF23262E) else Color(0xFF8D97A8); val gloves = if (orion) Color(0xFF3A3F4A) else Color(0xFF9AA4B5)
        if (!orion) fill(round(9f, 15f, 24f, 23f, 5f), Color(0xFFD9DEE7)) // the moonwalk suit carries its life support
        limb(7f, dark, 18f to 38f, 15f to 45f, 10f to 50f); limb(6.5f, boots, 9.5f to 50.5f, 7f to 51f)
        limb(7.4f, main, 25f to 38f, 28f to 44f, 26f to 50f); limb(6.5f, boots, 26f to 51f, 28.5f to 52f)
        limb(6f, dark, 13f to 24f, 7f to 29f, 5f to 33f); limb(5f, gloves, 4.8f to 34f, 4.6f to 35f)
        fill(round(12f, 19f, 20f, 21f, 7f), main)
        fill(round(12.3f, 22f, 3.4f, 15f, 1.7f), dark, false)
        if (orion) {
            fill(rect(15.6f, 19.4f, 1.6f, 20.2f), blue, false); fill(rect(26.8f, 19.4f, 1.6f, 20.2f), blue, false); fill(rect(12.4f, 34f, 19.2f, 1.8f), Color(0xFF23262E), false)
        } else {
            fill(round(17.5f, 27f, 10f, 6.5f, 1.4f), Color(0xFF9AA4B5)); fill(rect(19f, 28.6f, 3f, 1.4f), Color(0xFFE0483C), false); fill(rect(23f, 28.6f, 3f, 1.4f), blue, false)
        }
        fill(round(14.5f, 17.6f, 15f, 3.4f, 1.7f), if (orion) blue else Color(0xFF9AA4B5))
        fill(oval(12.5f, 2f, 19f, 18f), Color(0xFFF7F8FA))
        fill(if (orion) round(14.6f, 6f, 14.4f, 9.6f, 5f) else round(14f, 4.8f, 15.6f, 12f, 5f), if (orion) Color(0xFF18233A) else Color(0xFFC98A2B))
        fill(oval(16.2f, 6.8f, 5.4f, 3f), Color.White.copy(alpha = if (orion) .5f else .65f), false)
        // The near arm, waving from the shoulder.
        withTransform({ rotate(Math.toDegrees(armAngle.toDouble()).toFloat(), Offset(31f, 24f)); translate(25f, 24f - 22f * .88f) }) {
            limb(6f, main, 6f to 18f, 6f to 7f)
            if (orion) fill(rect(3f, 10.5f, 6f, 1.6f), blue, false)
            limb(5f, gloves, 6f to 5f, 6f to 4f)
        }
    }

    /** The Artemis stack: orange core, white boosters, Orion on top. */
    fun rocket(s: DrawScope) = with(s) {
        val white = Color(0xFFF5F7FA)
        listOf(7.6f, 10.4f).forEach { fill(rect(it, 47f, 2f, 3f), Color(0xFF4A5160), false) }
        fill(round(6.4f, 17f, 7.2f, 31f, 1f), Color(0xFFE8742A)); fill(rect(6.7f, 17.5f, 1.8f, 30f), Color(0xFFC75A17), false)
        listOf(2.4f, 14f).forEach { x ->
            fill(Path().apply { moveTo(x, 49f); lineTo(x, 24f); quadraticTo(x + 1.8f, 16.5f, x + 3.6f, 24f); lineTo(x + 3.6f, 49f); close() }, white)
            fill(rect(x + .3f, 27f, 3f, 1.4f), Color(0xFF39404E), false)
        }
        fill(Path().apply {
            moveTo(6.4f, 17f); lineTo(7.4f, 12.5f); lineTo(7.4f, 9.5f); lineTo(9.4f, 5f); lineTo(9.6f, 1f); lineTo(10.4f, 1f)
            lineTo(10.6f, 5f); lineTo(12.6f, 9.5f); lineTo(12.6f, 12.5f); lineTo(13.6f, 17f); close()
        }, white)
    }

    fun flame(s: DrawScope) = with(s) {
        listOf(Triple(0f, 20f, Color(0xFFFF7A1F)), Triple(2.6f, 15f, Color(0xFFFFC247)), Triple(4.6f, 9f, Color(0xFFFFF6D8))).forEach { (inset, tip, c) ->
            fill(Path().apply { moveTo(inset, 0f); quadraticTo(inset, tip * .6f, 7f, tip); quadraticTo(14 - inset, tip * .6f, 14 - inset, 0f); close() }, c.copy(alpha = .92f), false)
        }
    }
}
