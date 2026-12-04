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

@Composable
fun SteadyCard(modifier: Modifier = Modifier, tint: Color? = null, onClick: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    val s = LocalSteady.current
    val base = modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp))
        .background(if (tint != null) tint.copy(alpha = if (s.dark) 0.14f else 0.10f) else s.surface)
    Column((if (onClick != null) base.clickable(onClick = onClick) else base).padding(16.dp), content = content)
}

@Composable
fun SectionHeader(text: String, icon: ImageVector? = null, tint: Color? = null, trailing: @Composable (() -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) {
            Box(Modifier.size(26.dp).clip(CircleShape).background((tint ?: MaterialTheme.colorScheme.primary).copy(alpha = 0.18f)), contentAlignment = Alignment.Center) {
                Icon(icon, null, Modifier.size(16.dp), tint = tint ?: MaterialTheme.colorScheme.primary)
            }
            Spacer(Modifier.width(8.dp))
        }
        Text(text, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        trailing?.invoke()
    }
}

/** Progress ring; keeps filling past 1 (calorie ring over budget) but draws an over-mark. */
@Composable
fun Ring(progress: Double, color: Color, size: Dp = 64.dp, stroke: Dp = 8.dp, label: String, center: @Composable () -> Unit = {}) {
    val p by animateFloatAsState(progress.toFloat().coerceIn(0f, 1f), label = "ring")
    val track = LocalSteady.current.surface2
    Box(Modifier.size(size).semantics { contentDescription = label }, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val sw = stroke.toPx(); val inset = sw / 2
            val arcSize = Size(this.size.width - sw, this.size.height - sw)
            drawArc(track, 0f, 360f, false, Offset(inset, inset), arcSize, style = Stroke(sw))
            drawArc(color, -90f, 360f * p, false, Offset(inset, inset), arcSize, style = Stroke(sw, cap = StrokeCap.Round))
            if (progress > 1.0) drawArc(Color(0xFFE11D48), -90f, 360f * ((progress - 1).toFloat().coerceIn(0f, 1f)), false, Offset(inset, inset), arcSize, style = Stroke(sw / 2, cap = StrokeCap.Round))
        }
        center()
    }
}

@Composable
fun Bar(fraction: Double, color: Color, modifier: Modifier = Modifier, height: Dp = 8.dp) {
    val s = LocalSteady.current
    Box(modifier.fillMaxWidth().height(height).clip(RoundedCornerShape(height)).background(s.surface2)) {
        Box(Modifier.fillMaxWidth(fraction.toFloat().coerceIn(0f, 1f)).fillMaxHeight().clip(RoundedCornerShape(height)).background(color))
    }
}

@Composable
fun StatTile(label: String, value: String, modifier: Modifier = Modifier, tint: Color = MaterialTheme.colorScheme.primary, sub: String? = null) {
    Column(modifier.clip(RoundedCornerShape(16.dp)).background(tint.copy(alpha = 0.12f)).padding(12.dp)) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = LocalSteady.current.textDim)
        Text(value, fontSize = 22.sp, fontWeight = FontWeight.Bold)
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
        options.forEach { o -> FilterChip(selected = o == selected, onClick = { onSelect(o) }, label = { Text(label(o)) }) }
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
