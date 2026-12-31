package com.hunter.steady.ui.screens

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.*
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.hunter.steady.domain.*
import com.hunter.steady.friends.*
import com.hunter.steady.platform.*
import com.hunter.steady.ui.AppViewModel
import com.hunter.steady.ui.components.*
import com.hunter.steady.ui.theme.*
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

// Training with friends: sessions together, workouts sent, and coaching.

private fun FriendOffer.whenText(): String { val at = startsAt!!; return "${dayWords(at.localDay())} at ${at.clock()}" }

fun waitsForMe(ui: FriendsUi, c: Coaching): Boolean = with(ui) { c.offers.isNotEmpty() || c.formerCoach != null || social.openWorkouts(s, p).isNotEmpty() || invitations(this).any { s.answer(it.id, me) == null } }
private fun invitations(ui: FriendsUi) = with(ui) { offers(s).filter { it.isSession && it.fromID != me && it.isCurrent(Instant.now()) && (!it.isCancelled || s.answer(it.id, me) == true) } }

@Composable
fun TrainingRows(ui: FriendsUi, unansweredOnly: Boolean = false) { with(ui) {
    var ending by remember { mutableStateOf<FriendOffer?>(null) }; val sent = if (unansweredOnly) emptyList() else offers(s).filter { it.fromID == me && it.isCurrent(Instant.now()) }
    val open = social.openWorkouts(s, p); val invites = invitations(ui).filter { !unansweredOnly || s.answer(it.id, me) == null }
    if (!unansweredOnly && open.isEmpty() && invites.isEmpty() && sent.isEmpty()) Dim("Plan a session with a friend and it goes on both your Day Plans. Send a workout from the Workouts tab.")
    open.forEach { o -> val c = WorkoutCategory.from(o.category); NoteRow(c.icon, c.tint, o.name, "${s.name(o.fromID)} sent you a workout", "${o.minutes} min · ${o.workout?.exercises?.size ?: 0} exercises", onClick = { go("workout/${o.id}") }) }
    invites.forEach { o -> val c = WorkoutCategory.from(o.category); val said = s.answer(o.id, me); Column { NoteRow(c.icon, c.tint, o.name, if (o.isCancelled) "${s.name(o.fromID)} called this off" else "With ${s.name(o.fromID)}", "${o.whenText()} · ${o.minutes} min")
        if (o.isCancelled) { if (plan.plannedSession(o.id) != null) TextButton({ act { social.unplan(o, change) } }) { Text("Take it off my Day Plan") } }
        else { Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Button({ act { social.answerSession(o, true, change) } }, enabled = said != true) { Text(if (said == true) "You're in" else "I'm in") }; OutlinedButton({ act { social.answerSession(o, false, change) } }, enabled = said != false) { Text("Can't make it") } }; if (said == true) Dim("It's on your Day Plan.") } } }
    sent.forEach { o -> val c = WorkoutCategory.from(o.category); val standing = o.to.filter { id -> s.friends.any { it.id == id } }.joinToString(" · ") { id -> "${s.name(id)}: " + when (s.answer(o.id, id)) { true -> if (o.isSession) "in" else "added it"; false -> if (o.isSession) "can't" else "passed"; null -> "no answer yet" } }
        NoteRow(c.icon, c.tint, o.name, if (o.isCancelled) "You called this off" else if (o.isSession) o.whenText() else "Workout you sent", standing) { if (!o.isCancelled) TextButton({ ending = o }) { Text(if (o.isSession) "Call off" else "Take back") } } }
    ending?.let { o -> if (o.isSession) Confirm("Call off ${o.name}?", "Everyone who hasn't said no is told, and it comes off your Day Plan.", "Call off", onNo = { ending = null }) { act { social.callOff(o, change) } } else Confirm("Take back ${o.name}?", "Anyone who's added it already keeps it.", "Take back", onNo = { ending = null }) { social.withdraw(o) } }
} }

@Composable
private fun Exercises(w: SharedWorkout) = w.exercises.forEach { e -> Value(e.name, "${e.sets}×${e.reps}" + (e.weightLbs?.takeIf { it > 0 }?.let { " @ ${Units.lift(it)}" } ?: "")) }

@Composable
fun ReceivedWorkoutScreen(ui: FriendsUi, id: String) { with(ui) { val o = offers(s).firstOrNull { it.id == id }; val w = o?.workout; var schedule by rememberSaveable { mutableStateOf(false) }; var day by remember { mutableStateOf(vm.today.plusDays(1)) }; var at by rememberSaveable { mutableIntStateOf(7 * 60) }
    FriendsPage(o?.name ?: "Workout", back) { if (o == null || w == null) { item { Dim("This workout was taken back.") }; return@FriendsPage }
        item { SteadyCard { Value("From", s.name(o.fromID)); Value("Length", "${w.minutes} min"); if (w.exercises.isNotEmpty()) { Spacer(Modifier.height(8.dp)); SectionHeader("Exercises"); Exercises(w) }; w.notes?.takeIf { it.isNotBlank() }?.let { Dim(it, Modifier.padding(top = 8.dp)) } } }
        item { SteadyCard { LabeledSwitch("Also put it on my Day Plan", schedule, { schedule = it }); if (schedule) WhenRow(day, at) { d, t -> day = d; at = t }; Dim("It goes in your workouts, yours to edit.") } }
        item { PrimaryButton("Add") { act(back) { change { p -> val made = p.addSharedWorkout(w, s.name(o.fromID), vm.tc.now()); if (schedule) p.planSession(o, day.atTime(at / 60, at % 60).atZone(ZoneId.systemDefault()).toInstant(), vm.tc, made.name, "From ${s.name(o.fromID)}") }; social.settleWorkout(o, true) } } }
        item { TextButton({ social.settleWorkout(o, false); back() }) { Text("No thanks") } } }
} }

@Composable
fun SendWorkoutScreen(ui: FriendsUi, id: String) { with(ui) { val w = plan.presets.firstOrNull { it.id == id }; var who by rememberSaveable { mutableStateOf(listOf<String>()) }; var weights by rememberSaveable { mutableStateOf(false) }; var notes by rememberSaveable { mutableStateOf(false) }
    FriendsPage("Send workout", back) { if (w == null) { item { Dim("That workout isn't in your library any more.") }; return@FriendsPage }
        item { SteadyCard { SectionHeader("Send to"); PickFriends(who.toSet()) { who = it.toList() } } }
        item { SteadyCard { SectionHeader("What they get"); Value(w.name, "${w.defaultMinutes} min"); if (w.exercises.isNotEmpty()) Value("Exercises, sets, and reps", "${w.exercises.size}")
            if (w.exercises.any { (it.weightLbs ?: 0.0) > 0 }) LabeledSwitch("Include my weights", weights, { weights = it }); if (!w.notes.isNullOrBlank()) LabeledSwitch("Include notes", notes, { notes = it }) } }
        item { PrimaryButton("Send", enabled = who.isNotEmpty()) { social.sendOffer(w.name, w.defaultMinutes, w.category, WorkoutIntensity.MODERATE, SharedWorkout.of(w, weights, notes), null, who); vm.messages.post("Sent ${w.name}"); back() } } }
} }

@Composable
fun TrainTogetherScreen(ui: FriendsUi, with: String) { with(ui) { val soon = remember { java.time.ZonedDateTime.now().plusHours(2) }
    var name by rememberSaveable { mutableStateOf("") }; var preset by rememberSaveable { mutableStateOf<String?>(null) }; var cat by rememberSaveable { mutableStateOf(WorkoutCategory.CARDIO) }; var hard by rememberSaveable { mutableStateOf(WorkoutIntensity.MODERATE) }; var minutes by rememberSaveable { mutableIntStateOf(45) }
    var day by remember { mutableStateOf(soon.toLocalDate()) }; var at by rememberSaveable { mutableIntStateOf(soon.hour * 60) }; var who by rememberSaveable { mutableStateOf(listOf(with).filter { it.isNotBlank() }) }
    val built = plan.presets.filter { !it.isRestDay }.sortedBy { it.name.lowercase() }; val start = day.atTime(at / 60, at % 60).atZone(ZoneId.systemDefault()).toInstant()
    FriendsPage("Train together", back) {
        item { SteadyCard { if (built.isNotEmpty()) { Text("Use one of my workouts"); ChoiceChips(built, built.firstOrNull { it.id == preset }, { it.name }) { p -> preset = p.id; name = p.name; minutes = p.defaultMinutes.coerceAtLeast(5); cat = p.category } }
            OutlinedTextField(name, { name = it.take(60) }, Modifier.fillMaxWidth(), label = { Text("Name") }, placeholder = { Text("Saturday Ride") }, singleLine = true); WhenRow(day, at) { d, t -> day = d; at = t }
            Stepper("Length", "$minutes min", { minutes = maxOf(5, minutes - 5) }, { minutes = minOf(480, minutes + 5) }); ChoiceChips(WorkoutCategory.entries, cat, { it.label }) { cat = it }; IntensityRows(hard) { hard = it }
            if (preset != null) Dim("They get its exercises, sets, and reps, without your weights or notes.") } }
        item { SteadyCard { SectionHeader("Invite"); PickFriends(who.toSet()) { who = it.toList() }; Dim("It goes on your Day Plan as soon as someone says yes, and on theirs when they do.") } }
        item { PrimaryButton("Invite", enabled = name.isNotBlank() && who.isNotEmpty() && start > Instant.now()) { val n = name.trim()
            // Under the session's name, so opening it finds these exercises on their side too.
            social.sendOffer(n, minutes, cat, hard, built.firstOrNull { it.id == preset }?.let { SharedWorkout.of(it, false, false).copy(name = n) }, start, who); vm.messages.post("Invited ${joined(who.map(s::name))}"); back() } }
    }
} }

// MARK: Coaching

@Composable
fun CoachAttention(ui: FriendsUi, c: Coaching, end: () -> Unit) { with(ui) {
    c.offers.forEach { id -> Column { Row(verticalAlignment = Alignment.CenterVertically) { Face(id, 40.dp); Spacer(Modifier.width(12.dp)); Column { Text("${s.name(id)} wants to coach you", fontWeight = FontWeight.SemiBold); Dim("They'd plan workouts on your calendar.") } }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Button({ go("agree/$id") }) { Text("See what that means") }; OutlinedButton({ social.passOnCoach(id) }) { Text("No thanks") } } } }
    if (c.formerCoach != null) Column { Text("${p.coachName ?: "Your coach"} isn't coaching you any more", fontWeight = FontWeight.SemiBold); OutlinedButton(end) { Text("Choose what happens to their workouts") } }
} }

@Composable
fun EndCoaching(ui: FriendsUi, c: Coaching, close: () -> Unit) { with(ui) { val name = p.coachName ?: c.coach?.let(s::name) ?: "your coach"
    AlertDialog(close, title = { Text("End coaching with $name?") }, text = { Text("They stop seeing your training. Workouts you've done stay either way.") }, confirmButton = { Column(horizontalAlignment = Alignment.End) {
        TextButton({ close(); act { social.endMyCoaching(true, change) } }) { Text("Keep the upcoming workouts") }; TextButton({ close(); act { social.endMyCoaching(false, change) } }) { Text("Remove the upcoming workouts", color = MaterialTheme.colorScheme.error) }; TextButton(close) { Text("Cancel") } } })
} }

@Composable
private fun SharesSwitches(shares: CoachShares, set: (CoachShares) -> Unit) { LabeledSwitch("Planned meals", shares.meals, { set(shares.copy(meals = it)) }, "What's on your meal plan for the next two weeks.")
    LabeledSwitch("Food eaten", shares.food, { set(shares.copy(food = it)) }, "Foods, calories, and macros for the last two weeks, against your goals."); LabeledSwitch("Sleep", shares.sleep, { set(shares.copy(sleep = it)) }, "Hours each night for the last two weeks, from Health Connect.") }

@Composable
fun CoachingCard(ui: FriendsUi, c: Coaching, end: () -> Unit) { with(ui) { var starting by remember { mutableStateOf(false) }
    SteadyCard { SectionHeader("Coaching", SteadyIcons.get("coach")); CoachAttention(ui, c, end)
        c.coach?.let { id -> Row(Modifier.fillMaxWidth().clickable { go("friend/$id") }, verticalAlignment = Alignment.CenterVertically) { Face(id, 40.dp); Spacer(Modifier.width(12.dp)); Column(Modifier.weight(1f)) { Text("${s.name(id)} is your coach", fontWeight = FontWeight.SemiBold); Dim("Their workouts are on your calendar") }; TextButton(end) { Text("End") } }
            Dim("${s.name(id)} always sees your training calendar. These are up to you:"); SharesSwitches(c.grant?.shares ?: CoachShares()) { social.setShares(it) } }
        c.coached.forEach { id -> Row(Modifier.fillMaxWidth().clickable { go("coach/$id") }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) { Face(id, 40.dp); Spacer(Modifier.width(12.dp)); Column(Modifier.weight(1f)) { Text(s.name(id), fontWeight = FontWeight.SemiBold); Dim(weekWords(c, id, vm.today)) }; Icon(Icons.Default.ChevronRight, null, tint = LocalSteady.current.textDim) } }
        s.friends.map { it.id }.filter(c::isWaiting).forEach { id -> Row(verticalAlignment = Alignment.CenterVertically) { Face(id, 32.dp); Spacer(Modifier.width(12.dp)); Text("Waiting for ${s.name(id)} to agree", Modifier.weight(1f)); TextButton({ social.stopCoaching(id) }) { Text("Take back") } } }
        if (c.coach == null && c.coached.isEmpty()) Dim("A coach plans workouts on a friend's calendar and sees how they went. It starts only when the person being coached agrees, and either of you can end it.")
        TextButton({ starting = true }) { Text("Coach a friend, or be coached") } }
    if (starting) { val free = s.friends.map { it.id }.filter { !c.coaches(it) && !c.isWaiting(it) && it != c.coach }; AlertDialog({ starting = false }, title = { Text("Coaching") }, confirmButton = { TextButton({ starting = false }) { Text("Cancel") } }, text = { Column(Modifier.verticalScroll(rememberScrollState())) {
        if (free.isEmpty()) Dim("There's nobody free to start with.") else { SectionHeader("Plan theirs"); free.forEach { id -> TextButton({ starting = false; social.offerCoaching(id); vm.messages.post("Asked ${s.name(id)}") }) { Text("Offer to coach ${s.name(id)}") } }
            if (c.coach == null) { SectionHeader("Have them plan yours"); free.forEach { id -> TextButton({ starting = false; go("agree/$id") }) { Text("Make ${s.name(id)} my coach") } } } } } }) }
} }
private fun weekWords(c: Coaching, id: String, today: LocalDate): String { val r = c.report(id) ?: return "Their calendar will show when their app next opens"; val from = today.minusDays(7).toString(); val week = r.days.filter { it.day >= from && it.day < today.toString() }.flatMap { it.sessions }
    return if (week.isEmpty()) "Nothing in the last week" else "${week.count { it.state == "done" }} of ${week.size} done in the last 7 days" }

/** The one time you're asked: exactly what a coach can do and see. */
@Composable
fun AgreeToCoachScreen(ui: FriendsUi, id: String) { with(ui) { val name = s.name(id); val c = Coaching(s); var shares by remember { mutableStateOf(CoachShares()) }; val look = LocalSteady.current
    @Composable fun line(icon: String, text: String) = Row(Modifier.padding(vertical = 6.dp)) { Icon(SteadyIcons.get(icon), null, Modifier.size(20.dp), tint = look.accent); Spacer(Modifier.width(12.dp)); Text(text, style = MaterialTheme.typography.bodyMedium) }
    FriendsPage("Coaching", back) {
        item { Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) { Face(id, 84.dp); Text("$name as your coach", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold) } }
        item { SteadyCard { SectionHeader("What $name can do"); line("calendar", "Add, change, move, and remove the workouts they plan for you. They show on your calendar with $name's name."); line("flag", "They can't change workouts you or anyone else put there, or anything you've logged.") } }
        item { SteadyCard { SectionHeader("What $name can see"); line("list", "Your training calendar: every workout's name, type, time, and length, whether it was done or skipped, and your rest days, from four weeks back to six weeks ahead."); line("bars", "For workouts they set: your sets, reps, and weights, your time and distance, and how hard it felt if you say.")
            Dim("Not your weight, heart rate, photos, or anything else. Only the two of you can read it.") } }
        item { SteadyCard { SectionHeader("Also show them"); SharesSwitches(shares) { shares = it }; Dim("All off unless you turn them on. You can change these, or end this, any time under Friends, Train.") } }
        if (c.coach != null && c.coach != id) item { SteadyCard(tint = Tints.warn) { Text("This replaces ${s.name(c.coach!!)} as your coach. Their upcoming workouts come off your calendar.") } }
        item { PrimaryButton("Agree") { act(back) { social.agreeToCoach(id, shares, change) } } }; item { TextButton(back) { Text("Not now") } }
    }
} }

/** Someone's calendar, for the friend who coaches them. */
@Composable
fun CoachCalendarScreen(ui: FriendsUi, id: String) { with(ui) { val c = Coaching(s); val name = s.name(id); val report = c.report(id); val look = LocalSteady.current
    var week by rememberSaveable { mutableIntStateOf(0) }; var editing by remember { mutableStateOf<Pair<LocalDate, CoachSession?>?>(null) }; var viewing by remember { mutableStateOf<CoachedDay.Item?>(null) }; var stopping by remember { mutableStateOf(false) }; var tab by rememberSaveable { mutableStateOf("Training") }
    // One message about everything changed, when they leave.
    val before = remember { c.sessions(id) }; DisposableEffect(Unit) { onDispose { social.finishedPlanning(id, before) } }
    val start = vm.tc.weekStart(vm.today).plusWeeks(week.toLong()); val days = remember(s, start) { CoachedDay.build((0L..6L).map { start.plusDays(it) }, report, c.sessions(id)) }; val fmt = DateTimeFormatter.ofPattern("MMM d")
    val tabs = listOfNotNull("Training", "Food".takeIf { report?.eaten != null || report?.planned != null }, "Sleep".takeIf { report?.sleep != null })
    editing?.let { (d, was) -> CoachSessionEditor(ui, name, d, was, { editing = null }, was?.let { { social.setSessions(id) { all -> all.filter { x -> x.id != it.id } }; editing = null } }, was?.let { { social.setSessions(id) { all -> all + it.copy(id = newId(), rev = 1, day = LocalDate.parse(it.day).plusDays(7).toString()) }; editing = null; vm.messages.post("Copied to next week") } }) { made -> social.setSessions(id) { all -> all.filter { it.id != made.id } + made }; editing = null }; return }
    FriendsPage(name, back) {
        if (!c.coaches(id)) { item { SteadyCard { Dim("You aren't coaching $name any more.") } }; return@FriendsPage }
        if (tabs.size > 1) item { Pages(tabs, tab, { it }) { tab = it } }
        if (report == null) item { SteadyCard { Dim("$name's calendar will show here when their app next opens. You can plan ahead meanwhile.") } }
        when (tab) {
            "Food" -> {
                report?.planned?.let { all -> item { SteadyCard { SectionHeader("Planned meals"); if (all.isEmpty()) Dim("Nothing planned in the next two weeks."); all.groupBy { it.day }.forEach { (d, meals) -> Text(dayWords(LocalDate.parse(d)), fontWeight = FontWeight.SemiBold); meals.forEach { Value(it.meal, it.name) } } } } }
                report?.eaten?.let { all -> if (all.isEmpty()) item { SteadyCard { Dim("Nothing logged in the last two weeks.") } }; items(all.reversed(), key = { "ate-${it.day}" }) { d -> var full by remember { mutableStateOf(false) }; SteadyCard(onClick = { full = !full }) { Text(dayWords(LocalDate.parse(d.day)), fontWeight = FontWeight.SemiBold)
                    Text("${d.calories} of ${d.goalCalories} cal · ${d.protein} of ${d.goalProtein} g protein"); Dim("${d.carbs.toInt()} g carbs · ${d.fat.toInt()} g fat"); if (full) d.foods.forEach { Value(it.name + (it.meal?.let { m -> " ($m)" } ?: ""), "${it.calories} cal, ${it.protein} g") } else Dim("${d.foods.size} foods. Tap to see them.") } } } }
            "Sleep" -> item { SteadyCard { SectionHeader("Sleep"); val nights = report?.sleep.orEmpty().entries.sortedByDescending { it.key }; if (nights.isEmpty()) Dim("No nights recorded in the last two weeks."); nights.forEach { (d, h) -> Value(dayWords(LocalDate.parse(d)), "${h.toInt()} h ${((h % 1) * 60).toInt()} m") } } }
            else -> {
                item { Row(verticalAlignment = Alignment.CenterVertically) { IconButton({ week-- }, enabled = start > vm.today.minusDays(TrainingReport.DAYS_BACK)) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Week before") }; Text("${start.format(fmt)} – ${start.plusDays(6).format(fmt)}", Modifier.weight(1f), textAlign = TextAlign.Center, fontWeight = FontWeight.SemiBold); IconButton({ week++ }, enabled = start.plusDays(6) < vm.today.plusDays(TrainingReport.DAYS_AHEAD)) { Icon(Icons.AutoMirrored.Filled.ArrowForward, "Week after") } } }
                items(days, key = { it.date.toString() }) { d -> SteadyCard { Row(verticalAlignment = Alignment.CenterVertically) { Text(dayWords(d.date), Modifier.weight(1f), fontWeight = FontWeight.SemiBold, color = if (d.date == vm.today) look.accent else look.primary); if (d.rest) Dim("Rest day"); if (d.date >= vm.today) IconButton({ editing = d.date to null }) { Icon(Icons.Default.Add, "Plan a workout on ${dayWords(d.date)}") } }
                    d.items.forEach { i -> val x = i.session; val cat = WorkoutCategory.from(x.category); val detail = listOfNotNull("${ClockText.format(x.hour * 60 + x.minute)}, ${x.minutes} min", WorkoutIntensity.from(x.intensity).label.lowercase(), "not done".takeIf { x.state == "missed" }, "skipped".takeIf { x.state == "skipped" }, x.result?.effort?.let { "felt $it/10" }).joinToString(" · ")
                        NoteRow(cat.icon, cat.tint, x.name, null, detail, onClick = { if (i.mine != null) editing = LocalDate.parse(i.mine!!.day) to i.mine else viewing = i }) { if (x.state == "done") Icon(Icons.Default.CheckCircle, "Done", tint = look.accent) else if (i.pending) Dim("on its way") else if (x.coachID == null) Dim("theirs") } }
                    if (d.items.isEmpty() && !d.rest) Dim("Nothing planned") } }
                item { Dim("Workouts you set can be changed until they're done. “On its way” means $name's phone hasn't picked up your last change yet.") }
            }
        }
        if (report != null && tabs.size < 3) item { TextButton({ social.askForMeals(id); vm.messages.post("Asked $name") }) { Text("Ask to see their meals and sleep") } }
        item { TextButton({ stopping = true }) { Text("Stop coaching $name", color = MaterialTheme.colorScheme.error) } }
    }
    viewing?.let { i -> val x = i.session; val r = x.result; AlertDialog({ viewing = null }, confirmButton = { TextButton({ viewing = null }) { Text("Done") } }, title = { Text(x.name) }, text = { Column(Modifier.verticalScroll(rememberScrollState())) { Value("Planned", "${x.minutes} min, ${WorkoutIntensity.from(x.intensity).label.lowercase()}"); Value("Status", when (x.state) { "done" -> "Done"; "skipped" -> "Skipped"; "missed" -> "Not done"; else -> "Planned" })
        if (r != null) { Value("Time", "${r.minutes} min"); r.miles?.let { Value("Distance", Units.distance(it, 0..2)) }; r.liftLines.forEach { Text(it, Modifier.padding(vertical = 2.dp)) }; r.effort?.let { Value("Effort", "$it out of 10, ${Effort.word(it).lowercase()}") }; r.note?.takeIf { it.isNotBlank() }?.let { Text("“$it”") } } else if (x.coachID == null) Dim("$name planned this one, so you see that it's there and whether it was done.") } }) }
    if (stopping) Confirm("Stop coaching $name?", "You'll stop seeing their training. They choose whether to keep the workouts you'd planned.", "Stop coaching", onNo = { stopping = false }) { social.stopCoaching(id); back() }
} }

@Composable
private fun CoachSessionEditor(ui: FriendsUi, person: String, date: LocalDate, was: CoachSession?, cancel: () -> Unit, remove: (() -> Unit)?, copy: (() -> Unit)?, save: (CoachSession) -> Unit) { with(ui) {
    var name by rememberSaveable { mutableStateOf(was?.name ?: "") }; var day by remember { mutableStateOf(date) }; val later = remember { java.time.ZonedDateTime.now().plusHours(1) }; var at by rememberSaveable { mutableIntStateOf(was?.let { it.hour * 60 + it.minute } ?: if (date == vm.today && later.hour > 7) later.hour * 60 else 7 * 60) }; var minutes by rememberSaveable { mutableIntStateOf(was?.minutes ?: 45) }
    var cat by rememberSaveable { mutableStateOf(WorkoutCategory.from(was?.category, WorkoutCategory.CARDIO)) }; var hard by rememberSaveable { mutableStateOf(WorkoutIntensity.from(was?.intensity)) }; var notes by rememberSaveable { mutableStateOf(was?.notes ?: "") }; var workout by remember { mutableStateOf(was?.workout) }; var preset by rememberSaveable { mutableStateOf<String?>(null) }; var weights by rememberSaveable { mutableStateOf(false) }
    val built = plan.presets.filter { !it.isRestDay }.sortedBy { it.name.lowercase() }; val from = built.firstOrNull { it.id == preset }
    FriendsPage(if (was == null) "Plan a workout" else "Change workout", cancel) {
        item { SteadyCard { if (built.isNotEmpty()) { Text("Use one of my workouts"); ChoiceChips(built, from, { it.name }) { p -> preset = p.id; name = p.name; minutes = p.defaultMinutes.coerceAtLeast(5); cat = p.category; workout = SharedWorkout.of(p, weights, false) } }
            OutlinedTextField(name, { name = it.take(60) }, Modifier.fillMaxWidth(), label = { Text("Name") }, placeholder = { Text("Easy Run") }, singleLine = true); WhenRow(day, at) { d, t -> day = d; at = t }; Stepper("Length", "$minutes min", { minutes = maxOf(5, minutes - 5) }, { minutes = minOf(480, minutes + 5) }); ChoiceChips(WorkoutCategory.entries, cat, { it.label }) { cat = it }; IntensityRows(hard) { hard = it } } }
        workout?.takeIf { it.exercises.isNotEmpty() }?.let { w -> item { SteadyCard { SectionHeader("Exercises"); Exercises(w); if (from != null && from.exercises.any { (it.weightLbs ?: 0.0) > 0 }) LabeledSwitch("Include my weights", weights, { weights = it; workout = SharedWorkout.of(from, it, false) }) } } }
        item { SteadyCard { OutlinedTextField(notes, { notes = it.take(1000) }, Modifier.fillMaxWidth(), label = { Text("Notes for $person") }, placeholder = { Text("Warm up 10 min, then…") }, minLines = 3) } }
        item { PrimaryButton(if (was == null) "Add" else "Save", enabled = name.isNotBlank()) { val n = name.trim(); save(CoachSession(was?.id ?: newId(), day.toString(), n, minutes, at / 60, at % 60, cat.raw, hard.raw, notes.trim().ifEmpty { null }, workout?.copy(name = n), was?.rev ?: 1)) } }
        if (copy != null) item { TextButton(copy) { Text("Copy to next week") } }; if (remove != null) item { TextButton(remove) { Text("Remove", color = MaterialTheme.colorScheme.error) } }
    }
} }

/** How hard a finished workout felt, and a line about it, for the coach who set it. */
@Composable
fun EffortDialog(coach: String, effort: Int?, note: String?, close: () -> Unit, save: (Int, String?) -> Unit) { var n by remember { mutableFloatStateOf((effort ?: 5).toFloat()) }; var words by remember { mutableStateOf(note.orEmpty()) }
    AlertDialog(close, title = { Text("How did it feel?") }, text = { Column(horizontalAlignment = Alignment.CenterHorizontally) { Text("${n.toInt()}", style = readout(44)); Dim(Effort.word(n.toInt())); Slider(n, { n = it }, valueRange = 1f..10f, steps = 8, modifier = Modifier.semantics { contentDescription = "Effort" }); OutlinedTextField(words, { words = it.take(500) }, Modifier.fillMaxWidth(), label = { Text("Anything to tell $coach?") }) } },
        confirmButton = { TextButton({ save(n.toInt(), words.trim().ifEmpty { null }); close() }) { Text("Save") } }, dismissButton = { TextButton(close) { Text("Skip") } }) }
