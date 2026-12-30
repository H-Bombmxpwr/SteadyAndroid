package com.hunter.steady.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hunter.steady.ui.theme.LocalSteady
import com.hunter.steady.ui.theme.SteadyIcons
import com.hunter.steady.ui.theme.readout
import androidx.compose.foundation.border
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.outlined.Info
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.semantics.heading

/** The panel behind a card: matte face, hairline edge, and a short index mark in the card's own hue on the top edge. */
@Composable
fun Modifier.panel(tint: Color? = null, radius: Dp = 16.dp): Modifier {
    val s = LocalSteady.current; val shape = RoundedCornerShape(radius)
    return this.clip(shape).background(s.surface).border(1.dp, s.hairline, shape).drawBehind {
        if (tint != null) drawRoundRect(tint, Offset(radius.toPx(), 0f), Size(22.dp.toPx(), 2.dp.toPx()), androidx.compose.ui.geometry.CornerRadius(1.dp.toPx()))
    }
}

@Composable
fun SteadyCard(modifier: Modifier = Modifier, tint: Color? = null, onClick: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    val base = modifier.fillMaxWidth().panel(tint ?: LocalSteady.current.accent)
    Column((if (onClick != null) base.clickable(onClick = onClick) else base).padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp), content = content)
}

/** One of Steady's icons with its second part in the accent. A Material symbol nothing stands in for takes [tint]. */
@Composable
fun TwoToneIcon(icon: ImageVector, modifier: Modifier = Modifier, tint: Color? = null, description: String? = null) {
    val s = LocalSteady.current; val name = SteadyIcons.standing(icon)
    if (name != null) Icon(SteadyIcons.twoTone(name, s.primary, s.accent), description, modifier, tint = Color.Unspecified)
    else Icon(icon, description, modifier, tint = tint ?: s.accent)
}

@Composable
fun SteadyIcon(name: String, modifier: Modifier = Modifier, description: String? = null) = TwoToneIcon(SteadyIcons.get(name), modifier, description = description)

/**
 * A card's title row: two-tone icon and small capitals. [opens] adds a chevron, for a card that opens something; [info]
 * puts what the card means behind an info button instead of under every chart.
 */
@Composable
fun SectionHeader(text: String, icon: ImageVector? = null, tint: Color? = null, opens: Boolean = false, info: String? = null, trailing: @Composable (() -> Unit)? = null) {
    val s = LocalSteady.current; var showInfo by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().padding(bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) { TwoToneIcon(icon, Modifier.size(17.dp), tint); Spacer(Modifier.width(7.dp)) }
        Text(text.uppercase(), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, letterSpacing = 1.4.sp, color = s.textDim,
            modifier = Modifier.weight(1f).semantics { heading(); contentDescription = text })
        trailing?.invoke()
        if (info != null) Box {
            Icon(Icons.Outlined.Info, "About $text", Modifier.clip(CircleShape).clickable { showInfo = true }.padding(6.dp).size(18.dp), tint = s.textDim)
            DropdownMenu(showInfo, { showInfo = false }) { Text(info, Modifier.width(280.dp).padding(16.dp), style = MaterialTheme.typography.bodySmall) }
        }
        if (opens) Icon(Icons.Default.ChevronRight, null, Modifier.size(16.dp), tint = s.textDim)
    }
}

/** A gauge with its reading in the middle. */
@Composable
fun Ring(progress: Double, color: Color, size: Dp = 64.dp, stroke: Dp = 8.dp, label: String, center: @Composable () -> Unit = {}) {
    Box(Modifier.size(size).semantics { contentDescription = label }, contentAlignment = Alignment.Center) {
        TickGauge(progress, color, Modifier.fillMaxSize(), if (size < 70.dp) 25 else 41)
        center()
    }
}

@Composable
fun Bar(fraction: Double, color: Color, modifier: Modifier = Modifier, height: Dp = 6.dp) {
    val s = LocalSteady.current
    Box(modifier.fillMaxWidth().height(height).clip(RoundedCornerShape(height)).background(s.surface2)) {
        Box(Modifier.fillMaxWidth(fraction.toFloat().coerceIn(0f, 1f)).fillMaxHeight().clip(RoundedCornerShape(height)).background(color))
    }
}

@Composable
fun StatTile(label: String, value: String, modifier: Modifier = Modifier, tint: Color = MaterialTheme.colorScheme.primary, sub: String? = null) {
    Column(modifier.clip(RoundedCornerShape(12.dp)).background(LocalSteady.current.surface2.copy(alpha = 0.6f)).padding(12.dp)) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = LocalSteady.current.textDim)
        Text(value, style = readout(22), maxLines = 1)
        if (sub != null) Text(sub, style = MaterialTheme.typography.labelSmall, color = LocalSteady.current.textDim)
    }
}

@Composable
fun Stepper(label: String, value: String, onMinus: () -> Unit, onPlus: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        IconButton(onClick = onMinus) { Icon(Icons.Default.Remove, "Decrease $label") }
        Text(value, fontWeight = FontWeight.SemiBold, modifier = Modifier.widthIn(min = 56.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        IconButton(onClick = onPlus) { Icon(Icons.Default.Add, "Increase $label") }
    }
}

/** Numeric text field that keeps the user's typing (empty stays empty — unknown is not zero). */
@Composable
fun NumberField(label: String, value: Double?, onChange: (Double?) -> Unit, modifier: Modifier = Modifier, suffix: String? = null, decimals: Boolean = true) {
    // What you're typing stays as typed ("0.", "1.50") while it means the current value; a value set from outside
    // (a chip, ×2, a unit switch) replaces it, rounded so floating-point noise like 59.400000000000006 never shows.
    var text by remember { mutableStateOf(numberText(value, decimals)) }
    fun parse(t: String) = t.replace(',', '.').toDoubleOrNull()
    val shown = if (parse(text) == value) text else numberText(value, decimals)
    OutlinedTextField(shown, { t -> text = t; onChange(parse(t)) }, modifier.fillMaxWidth(), label = { Text(label) },
        singleLine = true, suffix = suffix?.let { { Text(it) } },
        keyboardOptions = KeyboardOptions(keyboardType = if (decimals) KeyboardType.Decimal else KeyboardType.Number))
}

/** 59.400000000000006 → "59.4", 0.3333 → "0.33", 12.0 → "12"; whole numbers only when [decimals] is false. */
fun numberText(value: Double?, decimals: Boolean = true): String {
    val v = value ?: return ""
    if (!decimals) return Math.round(v).toString()
    return java.math.BigDecimal(v).setScale(2, java.math.RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()
}

@Composable
fun LabeledSwitch(label: String, checked: Boolean, onChange: (Boolean) -> Unit, detail: String? = null) {
    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable { onChange(!checked) }, verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(label)
            if (detail != null) Text(detail, style = MaterialTheme.typography.bodySmall, color = LocalSteady.current.textDim)
        }
        Switch(checked, onChange)
    }
}

@Composable
fun <T> ChoiceChips(options: List<T>, selected: T?, label: (T) -> String, onSelect: (T) -> Unit) {
    @OptIn(ExperimentalLayoutApi::class)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        options.forEach { o -> FilterChip(selected = o == selected, onClick = { onSelect(o) }, label = { Text(label(o)) }, shape = RoundedCornerShape(10.dp),
            colors = FilterChipDefaults.filterChipColors(selectedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.18f), selectedLabelColor = MaterialTheme.colorScheme.onSurface),
            border = FilterChipDefaults.filterChipBorder(true, o == selected, borderColor = LocalSteady.current.hairline, selectedBorderColor = MaterialTheme.colorScheme.primary, selectedBorderWidth = 1.dp)) }
    }
}

@Composable
fun Dim(text: String, modifier: Modifier = Modifier) = Text(text, modifier, style = MaterialTheme.typography.bodySmall, color = LocalSteady.current.textDim)

@Composable
fun EmptyState(title: String, detail: String, action: Pair<String, () -> Unit>? = null) {
    Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(4.dp))
        Dim(detail)
        if (action != null) { Spacer(Modifier.height(12.dp)); Button(onClick = action.second) { Text(action.first) } }
    }
}

fun fmt(v: Double, digits: Int = 1): String = if (v == v.toLong().toDouble()) v.toLong().toString() else "%.${digits}f".format(v)

/** The main thing to do on a screen: accent fill, dark ink, full width. */
@Composable
fun PrimaryButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    val s = LocalSteady.current; val shape = RoundedCornerShape(14.dp)
    Box(modifier.fillMaxWidth().clip(shape).then(if (enabled) Modifier.background(s.gradient) else Modifier.background(s.surface2)).clickable(enabled, onClick = onClick).padding(vertical = 15.dp), contentAlignment = Alignment.Center) {
        Text(text, fontWeight = FontWeight.SemiBold, color = if (enabled) s.onAccent else s.textDim)
    }
}

/** A screen over the sky: the backdrop is drawn once, behind everything, so screens leave their background out. */
@Composable
fun SkyScaffold(topBar: @Composable () -> Unit = {}, bottomBar: @Composable () -> Unit = {}, snackbarHost: @Composable () -> Unit = {}, content: @Composable (PaddingValues) -> Unit) =
    Scaffold(topBar = topBar, bottomBar = bottomBar, snackbarHost = snackbarHost, containerColor = Color.Transparent, contentColor = MaterialTheme.colorScheme.onSurface, content = content)
