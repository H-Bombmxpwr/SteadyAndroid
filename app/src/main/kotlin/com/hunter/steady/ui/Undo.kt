package com.hunter.steady.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.hunter.steady.domain.SteadyGraph
import com.hunter.steady.domain.Units
import com.hunter.steady.ui.theme.LocalSteady
import kotlinx.coroutines.delay

/**
 * The last thing logged, and how to take it back (75/App/UndoBar.swift). Logging several foods or glasses of water in a
 * row is one offer: three glasses, one Undo.
 */
class UndoCenter {
    enum class Kind { FOOD, WATER, WORKOUT, PLAN }
    data class Offer(val id: Long, val kind: Kind, val amount: Double, val name: String, val undo: List<(SteadyGraph) -> Unit>, val changes: Int = 1) {
        val text get() = when (kind) {
            Kind.WATER -> "Added ${Units.water(amount)} of water"
            Kind.WORKOUT -> "Logged $name"
            Kind.PLAN -> name
            Kind.FOOD -> if (amount == 1.0) "Logged $name" else "Logged ${amount.toInt()} foods"
        }
    }

    var offer by mutableStateOf<Offer?>(null); private set

    fun add(kind: Kind, amount: Double = 1.0, name: String = "", undo: (SteadyGraph) -> Unit) {
        val same = offer?.takeIf { it.kind == kind && (kind == Kind.FOOD || kind == Kind.WATER) }
        offer = same?.copy(amount = same.amount + amount, name = name, undo = same.undo + undo, changes = same.changes + 1)
            ?: Offer(System.nanoTime(), kind, amount, name, listOf(undo))
    }
    fun clear() { offer = null }
}

/** Floats above the tab bar. The six seconds start once whatever covered it is out of the way. */
@Composable
fun UndoBar(vm: AppViewModel, modifier: Modifier = Modifier) {
    val center = vm.undo; val s = LocalSteady.current; val offer = center.offer
    LaunchedEffect(offer?.id, offer?.changes) { if (offer != null) { delay(6000); center.clear() } }
    // Kept while it slides away.
    var last by remember { mutableStateOf(offer) }
    if (offer != null) last = offer
    AnimatedVisibility(offer != null, modifier, enter = slideInVertically { it } + fadeIn(), exit = slideOutVertically { it } + fadeOut()) {
        val o = last ?: return@AnimatedVisibility
        Row(Modifier.padding(horizontal = 22.dp, vertical = 10.dp).fillMaxWidth().shadow(12.dp, CircleShape).clip(CircleShape).background(s.surface2).border(1.dp, s.hairline, CircleShape)
            .clickable(enabled = false) {}, verticalAlignment = Alignment.CenterVertically) {
            Text(o.text, Modifier.weight(1f).padding(start = 18.dp, top = 14.dp, bottom = 14.dp), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, maxLines = 1)
            Text("Undo", Modifier.clickable { val steps = o.undo; center.clear(); vm.mutate { g -> steps.asReversed().forEach { it(g) } } }.padding(start = 14.dp, end = 18.dp, top = 14.dp, bottom = 14.dp),
                style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold, color = s.accent)
        }
    }
}
