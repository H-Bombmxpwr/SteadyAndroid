package com.hunter.steady.ui.components

import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import com.hunter.steady.domain.Units
import com.hunter.steady.domain.roundToIntSwift
import kotlinx.coroutines.delay
import kotlin.math.abs

/** A number typed in the unit on screen and handed back in the one that's stored. */
@Composable
fun UnitField(label: String, stored: Double?, toShown: (Double) -> Double, toStored: (Double) -> Double, unit: String, onChange: (Double?) -> Unit, modifier: Modifier = Modifier, decimals: Boolean = true) {
    fun show(v: Double?) = v?.let { Math.round(toShown(it) * 100) / 100.0 }
    var shown by remember { mutableStateOf(show(stored)) }
    val mine = shown?.let(toStored)
    // Set from outside (not by the typing that just happened): take it on.
    if ((stored == null) != (mine == null) || (stored != null && mine != null && abs(stored - mine) > 0.02)) shown = show(stored)
    NumberField(label, shown, { shown = it; onChange(it?.let(toStored)) }, modifier, unit, decimals)
}

@Composable
fun WeightField(label: String, pounds: Double?, onChange: (Double?) -> Unit, modifier: Modifier = Modifier) =
    UnitField(label, pounds, Units::shownWeight, Units::storedWeight, Units.weightUnit, onChange, modifier)

@Composable
fun LengthField(label: String, inches: Double?, onChange: (Double?) -> Unit, modifier: Modifier = Modifier) =
    UnitField(label, inches, Units::shownLength, Units::storedLength, Units.lengthUnit, onChange, modifier)

/** Ounces or milliliters. */
@Composable
fun FluidField(label: String, ounces: Double?, onChange: (Double?) -> Unit, modifier: Modifier = Modifier) =
    UnitField(label, ounces, Units::shownSmall, Units::storedSmall, Units.waterSmallUnit, onChange, modifier)

@Composable
fun TemperatureField(label: String, fahrenheit: Double?, onChange: (Double?) -> Unit, modifier: Modifier = Modifier) =
    UnitField(label, fahrenheit, Units::shownTemperature, Units::storedTemperature, Units.temperatureUnit, onChange, modifier)

/** Holds what's typed and saves it once the typing pauses, so a half-typed number never fights with the saved one. */
@Composable
fun Typed(value: Double?, save: (Double?) -> Unit, field: @Composable (Double?, (Double?) -> Unit) -> Unit) {
    var draft by remember { mutableStateOf(value) }; var edited by remember { mutableStateOf(false) }
    val commit by rememberUpdatedState(save)
    LaunchedEffect(draft) { if (edited) { delay(600); commit(draft); edited = false } }
    LaunchedEffect(value) { if (!edited) draft = value }
    DisposableEffect(Unit) { onDispose { if (edited) commit(draft) } }
    field(draft) { draft = it; edited = true }
}

/** The daily water goal, a round step at a time in whichever unit is on. */
fun steppedWaterGoal(ounces: Int, up: Boolean): Int = if (Units.isMetricWater) Units.goalOunces((Units.goalML(ounces) + if (up) 250 else -250).coerceIn(1000, 7500)) else (ounces + if (up) 8 else -8).coerceIn(32, 256)

/** The size of one tap on the water button. */
fun steppedWaterStep(ounces: Double, up: Boolean): Double {
    if (!Units.isMetricWater) return (ounces.roundToIntSwift() + if (up) 1 else -1).coerceIn(1, 64).toDouble()
    return Units.storedWater((Math.round(Units.shownSmall(ounces) / 50) * 50 + if (up) 50 else -50).coerceIn(50, 2000).toDouble())
}
/** The same tap after the unit changes, rounded to something you'd actually pour. */
fun roundedWaterStep(ounces: Double): Double = if (Units.isMetricWater) Units.storedWater(maxOf(50.0, Math.round(Units.shownSmall(ounces) / 50) * 50.0)) else maxOf(1.0, Math.round(ounces).toDouble())
