package com.hunter.steady.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.hunter.steady.domain.*
import com.hunter.steady.ui.AppViewModel
import com.hunter.steady.ui.Overlay
import com.hunter.steady.ui.components.*
import com.hunter.steady.ui.theme.Tints
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

/** Port of 75/Views/Calendar/CalendarScreen.swift. Photos hang off here (spec §1.3). Backfill up to 2 years. */
@Composable
fun CalendarScreen(vm: AppViewModel, g: SteadyGraph, open: (Overlay) -> Unit) {
    val plan = g.plan!!; val today = vm.today
    var month by rememberSaveable { mutableStateOf(YearMonth.from(today)) }
    val earliest = YearMonth.from(today.minusYears(Plan.BACKFILL_YEARS.toLong()))
    val t = vm.targets(g, today) ?: return
    val first = vm.tc.firstDayOfWeek
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Calendar", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                FilledTonalButton(onClick = { open(Overlay.Photos) }) { Icon(Icons.Default.PhotoLibrary, null); Text(" Photos") }
            }
        }
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { if (month > earliest) month = month.minusMonths(1) }) { Icon(Icons.Default.ChevronLeft, "Previous month") }
                Text(month.format(DateTimeFormatter.ofPattern("MMMM yyyy")), Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                IconButton(onClick = { if (month < YearMonth.from(today)) month = month.plusMonths(1) }) { Icon(Icons.Default.ChevronRight, "Next month") }
            }
        }
        item {
            SteadyCard {
                Row { (0 until 7).forEach { i -> Text(first.plus(i.toLong()).getDisplayName(TextStyle.NARROW, Locale.getDefault()), Modifier.weight(1f), style = MaterialTheme.typography.labelSmall) } }
                val firstDay = month.atDay(1)
                val lead = ((firstDay.dayOfWeek.value - first.value) + 7) % 7
                val cells = (0 until lead).map { null } + (1..month.lengthOfMonth()).map { month.atDay(it) }
                cells.chunked(7).forEach { week ->
                    Row {
                        (0 until 7).forEach { i ->
                            val d = week.getOrNull(i)
                            Box(Modifier.weight(1f).aspectRatio(1f).padding(2.dp), contentAlignment = Alignment.Center) {
                                if (d != null) {
                                    val log = plan.dayLog(d)
                                    val frac = log?.let { CalorieEngine.completionFraction(it, plan, vm.targets(g, d) ?: t, vm.tc) }
                                    val counts = log?.let { CalorieEngine.dayCounts(it, plan, t, vm.tc) } ?: false
                                    val future = d > today
                                    Box(Modifier.fillMaxSize().clip(CircleShape)
                                        .background(if (counts) Tints.supplement.copy(alpha = 0.35f) else androidx.compose.ui.graphics.Color.Transparent)
                                        .then(if (d == today) Modifier.border(2.dp, MaterialTheme.colorScheme.primary, CircleShape) else Modifier)
                                        .clickable(enabled = !future) { open(Overlay.Day(d)) }
                                        .semantics { contentDescription = "$d" + (frac?.let { ", ${(it * 100).roundToIntSwift()} percent of goals" } ?: ", nothing logged") + if (counts) ", counts toward streak" else "" },
                                        contentAlignment = Alignment.Center) {
                                        Text("${d.dayOfMonth}", color = if (future) MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.onSurface)
                                    }
                                }
                            }
                        }
                    }
                }
                Dim("Filled days kept the streak (${plan.streakMode.shortLabel}). Tap any past day to view or backfill it.")
            }
        }
        item { StreakCard(plan, t, vm.tc) }
    }
}
