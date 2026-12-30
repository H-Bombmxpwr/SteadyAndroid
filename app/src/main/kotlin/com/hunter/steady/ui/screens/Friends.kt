package com.hunter.steady.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.hunter.steady.domain.SteadyGraph
import com.hunter.steady.platform.SocialConfig
import com.hunter.steady.ui.AppViewModel
import com.hunter.steady.ui.components.*

/**
 * Friends is opt-in and needs the Steady Friends backend (backend/ — Firebase Auth + Firestore + Functions).
 * This build has no Firebase project configured, so the screen says exactly that instead of faking a friends list.
 * Core tracking never needs an account.
 */
@Composable
fun FriendsScreen(vm: AppViewModel, g: SteadyGraph, close: () -> Unit) {
    SkyScaffold(topBar = { BackTopBar("Friends", close) }) { pad ->
        LazyColumn(Modifier.padding(pad), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                SteadyCard {
                    SectionHeader("See each other's rings and streaks", Icons.Default.Group)
                    Text("Invite friends who use Steady, cheer and nudge each other, and compete on a weekly leaderboard or in challenges — goal points, perfect days, workout minutes or count, lifting volume, or a single lift.")
                    Dim("Shared: your goal-completion ratios, streak (if you allow it) and 35 days of daily scores. Never weight, food, amounts, photos, cycle or health records. Workout numbers are shared only inside a workout challenge you join, and are deleted a week after it ends.")
                }
            }
            item {
                SteadyCard {
                    if (!SocialConfig.isConfigured) {
                        Text("Friends isn't available in this build", fontWeight = FontWeight.Bold)
                        Dim("Friends runs on an opt-in server that hasn't been set up for this copy of the app yet. Everything else in Steady works fully without it.")
                        Dim("Friendships with Steady for iPhone need a separate iPhone update; they can't carry over from iCloud sharing.")
                    } else {
                        Text("Sign in to start", fontWeight = FontWeight.Bold)
                        Dim("Create a Friends account with your email. Signing out never touches your journal.")
                    }
                }
            }
        }
    }
}
