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

/**
 * Friends: faces and today across the top, then what's new, how everyone's doing, and training. Off until turned on.
 * [link] is what a notification or an invite was for. Screens inside are named by short paths, so they survive rotation.
 */
@Composable
fun FriendsScreen(vm: AppViewModel, g: SteadyGraph, close: () -> Unit, link: String? = null) {
    val s by vm.social.state.collectAsState(); val p by vm.social.prefs.collectAsState()
    var path by rememberSaveable { mutableStateOf(listOf<String>()) }; var page by rememberSaveable { mutableStateOf("Feed") }
    fun follow(to: String) { when (to) { "feed" -> { path = emptyList(); page = "Feed" }; "compete" -> { path = emptyList(); page = "Compete" }; "train" -> { path = emptyList(); page = "Train" }; "" -> {}; else -> path = listOf(to) } }
    var followed by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(link) { if (link != null && link != followed) { followed = link; follow(link.substringBefore('?')) } }
    val ui = FriendsUi(vm, g, s, p, { path = path + it }, { if (path.isEmpty() || path.singleOrNull()?.startsWith("send/") == true) close() else path = path.dropLast(1) })
    val now = path.lastOrNull(); val id = now?.substringAfter('/', "").orEmpty(); val keep = rememberSaveableStateHolderCompat()
    if (!s.on) { when (now) { "scan" -> ScanScreen(ui); "addphone" -> TakeOverScreen(ui); else -> FriendsSetup(ui, close) }; return }
    keep.SaveableStateProvider("${path.size}-$now") { when (now?.substringBefore('/')) {
        "messages" -> MessagesScreen(ui); "chat" -> ConversationScreen(ui, if (id.startsWith("g:")) Chat(group = id.drop(2)) else Chat(id.drop(2)))
        "group" -> GroupScreen(ui, id); "newgroup" -> NewGroupScreen(ui); "friend" -> FriendScreen(ui, id); "preview" -> FriendScreen(ui, s.me!!)
        "settings" -> FriendsSettings(ui); "devices" -> DevicesScreen(ui); "news" -> NewsScreen(ui); "invite" -> InviteScreen(ui); "scan" -> ScanScreen(ui)
        "challenge" -> NewChallengeScreen(ui, id); "session" -> TrainTogetherScreen(ui, id); "workout" -> ReceivedWorkoutScreen(ui, id); "send" -> SendWorkoutScreen(ui, id)
        "coach" -> CoachCalendarScreen(ui, id); "agree" -> AgreeToCoachScreen(ui, id); "item" -> FeedItemScreen(ui, java.net.URLDecoder.decode(id, "UTF-8")); "post" -> NewPostScreen(ui)
        else -> FriendsHome(ui, page) { page = it }
    } }
}
@Composable private fun rememberSaveableStateHolderCompat() = androidx.compose.runtime.saveable.rememberSaveableStateHolder()

@Composable
private fun FriendsHome(ui: FriendsUi, page: String, setPage: (String) -> Unit) { with(ui) {
    val problem by social.problem.collectAsState(); val syncing by social.syncing.collectAsState(); val waitingInvite by com.hunter.steady.DeepLinks.invite.collectAsState()
    val mine = remember(g, s.me, p.steps) { social.myStatus(g) }
    LaunchedEffect(Unit) { social.refresh() }
    var news by remember { mutableStateOf<Announcement?>(null) }; LaunchedEffect(Unit) { news = runCatching { social.engine.announcements() }.getOrNull()?.firstOrNull() }
    // Once, when there's someone to hear from.
    val ctx = LocalContext.current; val ask = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) {}
    LaunchedEffect(s.friends.isEmpty()) { if (s.friends.isNotEmpty() && !p.askedAlerts) { social.update { it.copy(askedAlerts = true) }; if (android.os.Build.VERSION.SDK_INT >= 33 && !Reminders.canPost(ctx)) ask.launch(android.Manifest.permission.POST_NOTIFICATIONS) } }
    LaunchedEffect(waitingInvite) { if (waitingInvite != null) go("invite") }
    val unread = remember(s) { (s.friends.filter { !it.muted }.map { Chat(it.id) } + s.lists.groups.filter { !it.muted }.map { Chat(group = it.id) }).sumOf(s::unread) }
    var limit by rememberSaveable { mutableIntStateOf(25) }; var confirmEnd by remember { mutableStateOf(false) }
    val coaching = remember(s) { Coaching(s) }; val feed = remember(s, p, today) { social.feed(s, p, vm.tc) }
    FriendsPage("Friends", back, actions = {
        IconButton({ go("messages") }) { BadgedBox({ if (unread > 0) Badge { Text(if (unread > 99) "99+" else "$unread") } }) { Icon(Icons.AutoMirrored.Filled.Chat, if (unread > 0) "Messages, $unread new" else "Messages") } }
        IconButton({ go("settings") }) { Icon(Icons.Default.Settings, "Friends settings") }
    }) {
        item("strip") { Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            mine?.let { Column(Modifier.width(66.dp).clickable { go("preview") }, horizontalAlignment = Alignment.CenterHorizontally) { Face(me, 60.dp, it.todayFraction(today)); Text("You", style = MaterialTheme.typography.labelMedium) } }
            s.friends.forEach { f -> Column(Modifier.width(66.dp).clickable { go("friend/${f.id}") }, horizontalAlignment = Alignment.CenterHorizontally) { Face(f.id, 60.dp, s.status(f.id)?.todayFraction(today) ?: 0.0); Text(s.name(f.id), style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis) } }
            Column(Modifier.width(66.dp).clickable { go("invite") }, horizontalAlignment = Alignment.CenterHorizontally) { Box(Modifier.size(60.dp).clip(CircleShape).background(LocalSteady.current.surface2), contentAlignment = Alignment.Center) { Icon(Icons.Default.PersonAdd, null) }; Text("Invite", style = MaterialTheme.typography.labelMedium) }
        } }
        item("tabs") { Pages(listOf("Feed", "Compete", "Train"), page, { it }, setPage) }
        s.notice?.let { item("notice") { SteadyCard(tint = Tints.warn) { Text(it); TextButton({ social.engine.noticeRead() }) { Text("OK") } } } }
        problem?.let { item("problem") { SteadyCard(tint = Tints.warn) { Text(it, style = MaterialTheme.typography.bodySmall); TextButton({ vm.launch { social.refresh() } }, enabled = !syncing) { Text(if (syncing) "Trying…" else "Try again") } } } }
        news?.takeIf { it.id.toString() != p.seenAnnouncement }?.let { a -> item("news") { SteadyCard(tint = Tints.sleep, onClick = { go("news") }) { Dim("News from Steady"); Text(a.title, fontWeight = FontWeight.SemiBold); Text(a.body, maxLines = 3, overflow = TextOverflow.Ellipsis) } } }
        when (page) {
            "Feed" -> {
                if (waitsForMe(ui, coaching)) item("waiting") { SteadyCard { SectionHeader("Waiting for you"); CoachAttention(ui, coaching) { confirmEnd = true }; TrainingRows(ui, unansweredOnly = true) } }
                val threads = threads(s); if (threads.isNotEmpty()) item("messages") { SteadyCard { SectionHeader("Messages", SteadyIcons.get("friends")); threads.take(3).forEach { ThreadRow(ui, it) }; if (threads.size > 3) TextButton({ go("messages") }) { Text("Show all ${threads.size}") } } }
                if (s.friends.isEmpty()) item("none") { SteadyCard { EmptyState("Add your first friend", "Send them a link. It works on iPhone and Android, and they'll see you as soon as they open it.", "Invite a friend" to { go("invite") }) } }
                else {
                    item("post") { SteadyCard(onClick = { go("post") }) { Row(verticalAlignment = Alignment.CenterVertically) { Face(me, 34.dp); Spacer(Modifier.width(12.dp)); Text("Share something…", Modifier.weight(1f), color = LocalSteady.current.textDim); Icon(Icons.Default.Image, null, tint = LocalSteady.current.accent) } } }
                    if (feed.isEmpty()) item("quiet") { SteadyCard { Dim("Closed goals, streaks, badges, and challenge wins show up here, along with anything you or your friends post.") } }
                    items(feed.take(limit), key = { "feed-${it.id}" }) { FeedCard(ui, it) { go("item/" + java.net.URLEncoder.encode(it.id, "UTF-8")) } }
                    if (feed.size > limit) item("more") { TextButton({ limit += 25 }) { Text("Show more") } }
                }
            }
            "Compete" -> {
                if (s.friends.isEmpty()) item("none") { SteadyCard { EmptyState("Nobody to race yet", "Once a friend joins, you'll see how today and the week are going for both of you.", "Invite a friend" to { go("invite") }) } }
                else {
                    item("today") { SteadyCard { SectionHeader("Today"); s.friends.forEach { FriendTodayRow(ui, it.id) } } }
                    if (mine != null) { item("week") { WeekRace(ui, mine) }; item("challenges") { ChallengesCard(ui, mine) } }
                    mine?.let { m -> WeeklyRecap.build(listOf(Person(me, m)) + s.friends.mapNotNull { f -> s.status(f.id)?.let { Person(f.id, it) } }, p.results, vm.today) }?.let { r -> item("recap") { RecapCard(ui, r) } }
                }
            }
            else -> {
                if (s.friends.isEmpty()) item("none") { SteadyCard { EmptyState("Train with someone", "Plan a session together, send each other workouts, or coach a friend.", "Invite a friend" to { go("invite") }) } }
                else { item("coaching") { CoachingCard(ui, coaching) { confirmEnd = true } }
                    item("train") { SteadyCard { SectionHeader("Train with friends"); TrainingRows(ui); TextButton({ go("session/") }) { Icon(Icons.Default.Event, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Plan a session together") } } } }
            }
        }
    }
    if (confirmEnd) EndCoaching(ui, coaching) { confirmEnd = false }
} }

// MARK: Turning it on

@Composable
private fun FriendsSetup(ui: FriendsUi, close: () -> Unit) { with(ui) {
    var name by rememberSaveable { mutableStateOf("") }; var photo by remember { mutableStateOf<Picked?>(null) }; var working by remember { mutableStateOf(false) }
    val invite by com.hunter.steady.DeepLinks.invite.collectAsState(); val pick = rememberPhotoPicker(256, square = true, onError = { vm.messages.post(it) }) { photo = it }
    FriendsPage("Friends", { if (s.removed) close() else back() }) {
        if (s.removed) item { SteadyCard(tint = Tints.warn) { Text("Friends was turned off on this phone", fontWeight = FontWeight.Bold); Dim("That was done from another of your phones, or your account was removed. Your journal isn't affected.")
            TextButton({ act { social.forget() } }) { Text("Start again") } } }
        else item { SteadyCard {
            SectionHeader("See each other's days", SteadyIcons.get("friends"))
            invite?.let { Text("${it.name.ifBlank { "Someone" }} invited you. Add your name and you'll be friends.", fontWeight = FontWeight.SemiBold) }
            Text("Share how your goals are going, cheer each other on, race through the week, and train together, with friends on iPhone or Android.")
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(72.dp).clip(CircleShape).background(LocalSteady.current.surface2).clickable(onClickLabel = "Choose a photo", onClick = pick), contentAlignment = Alignment.Center) { photo?.let { Image(it.preview.asImageBitmap(), "Your photo", Modifier.fillMaxSize(), contentScale = ContentScale.Crop) } ?: Icon(Icons.Default.AddAPhoto, "Choose a photo") }
                Spacer(Modifier.width(12.dp)); OutlinedTextField(name, { name = it.take(40) }, Modifier.weight(1f), label = { Text("Your name") }, singleLine = true)
            }
            PrimaryButton(if (working) "Setting up…" else "Turn on Friends", enabled = name.isNotBlank() && !working) { working = true; vm.launch { try { social.turnOn(name, photo?.jpeg)
                // They were told this makes them friends.
                invite?.let { i -> try { social.engine.accept(i, social.engine.myName); social.shareSoon() } finally { com.hunter.steady.DeepLinks.invite.value = null } } } catch (e: Exception) { vm.messages.post(Social.words(e)) } finally { working = false } } }
            Dim("No account or email. A key made on this phone is what makes it you.")
        } }
        item { SteadyCard {
            SectionHeader("What friends see")
            Text("Your name and photo, which goals you've closed today, your streak, and a daily score for the last five weeks. You can turn goals and the streak off.")
            Text("Never your weight, food, calories, amounts, progress photos, cycle, or health records.", Modifier.padding(top = 6.dp))
            Dim("It's encrypted on your phone. Only the friends it's for can open it, not the server it goes through.", Modifier.padding(top = 6.dp))
        } }
        item { SteadyCard { SectionHeader("Already have Friends on another phone?"); Dim("If that phone runs Steady for Android, add this one to it and your friends come along."); TextButton({ go("addphone") }) { Text("Add this phone") }
            Dim("Or bring back a password-protected backup under Settings, Privacy & Data. Friends comes with it.") } }
    }
} }

// MARK: The feed

@Composable
fun FeedCard(ui: FriendsUi, item: FeedItem, full: Boolean = false, onOpen: () -> Unit = {}) { with(ui) {
    val look = LocalSteady.current; val mine = item.ownerID == s.me; var menu by remember { mutableStateOf(false) }; var reacting by remember { mutableStateOf(false) }; var who by remember { mutableStateOf(false) }; var deleting by remember { mutableStateOf(false) }; var reporting by remember { mutableStateOf(false) }
    val people = listOf(me) + s.friends.map { it.id }; val reactions = people.mapNotNull { id -> s.feedAnswers(id).feedAnswers[item.id]?.emoji?.let { id to it } }; val comments = people.sumOf { s.feedAnswers(it).feedAnswers[item.id]?.comments?.size ?: 0 }; val my = s.feedAnswers(me).feedAnswers[item.id]?.emoji
    SteadyCard {
        Row(verticalAlignment = Alignment.CenterVertically) { Face(item.ownerID, 36.dp); Spacer(Modifier.width(10.dp)); Column(Modifier.weight(1f)) { Text(nameOf(item.ownerID), fontWeight = FontWeight.SemiBold); Dim(if (item.dayOnly) dayWords(item.at.localDay()) else ago(item.at)) }
            Box { IconButton({ menu = true }) { Icon(Icons.Default.MoreHoriz, "More", tint = look.textDim) }; DropdownMenu(menu, { menu = false }) {
                val post = item.kind as? FeedItem.Kind.Post
                if (mine && post != null) DropdownMenuItem({ Text("Delete") }, { menu = false; deleting = true }) else DropdownMenuItem({ Text(if (mine) "Hide from my feed" else "Hide this") }, { menu = false; social.hide(item) })
                if (!mine && post != null) DropdownMenuItem({ Text("Report") }, { menu = false; reporting = true }) } } }
        when (val k = item.kind) {
            FeedItem.Kind.Goals -> NoteRow("target", look.accent, "Closed every goal")
            is FeedItem.Kind.Streak -> NoteRow("flame", Tints.warn, "Reached a ${k.days}-day streak")
            is FeedItem.Kind.Badge -> Milestone.badge(k.id)?.let { val (icon, tint) = badgeLook(it); NoteRow(icon, tint, "Earned a badge: ${it.label}") }
            is FeedItem.Kind.Win -> NoteRow("trophy", Tints.warn, "Won ${k.title.lowercase()}", k.score)
            is FeedItem.Kind.Workout -> { val c = WorkoutCategory.from(k.category); NoteRow(c.icon, c.tint, k.name, if (k.minutes > 0) "${c.label}, ${k.minutes} min" else c.label) }
            is FeedItem.Kind.Post -> { if (k.post.text.isNotEmpty()) Text(k.post.text)
                if (k.photo != null) SealedPicture(ui, k.photo!!, 440) }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box { TextButton({ if (my == null) reacting = true else social.reactTo(item, null) }) { if (my != null) Text(my) else { Icon(SteadyIcons.get("heart"), null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("React") } }
                DropdownMenu(reacting, { reacting = false }) { Row { FeedAnswers.EMOJI.forEach { e -> Text(e, Modifier.clickable { reacting = false; social.reactTo(item, e) }.padding(12.dp), style = MaterialTheme.typography.titleLarge) } } } }
            if (!full) TextButton(onOpen) { Icon(Icons.Default.ChatBubbleOutline, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(if (comments == 0) "Comment" else "$comments") }
            Spacer(Modifier.weight(1f))
            if (reactions.isNotEmpty()) TextButton({ who = true }) { Text(reactions.map { it.second }.distinct().joinToString("") + " ${reactions.size}", color = look.textDim) }
        }
    }
    if (who) AlertDialog({ who = false }, confirmButton = { TextButton({ who = false }) { Text("Done") } }, title = { Text("Reactions") }, text = { Column { reactions.forEach { (id, e) -> Row(Modifier.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) { Face(id, 32.dp); Spacer(Modifier.width(10.dp)); Text(nameOf(id), Modifier.weight(1f)); Text(e) } } } })
    val post = (item.kind as? FeedItem.Kind.Post)?.post
    if (deleting && post != null) Confirm("Delete this post?", "It goes from your friends' phones too.", "Delete", onNo = { deleting = false }) { social.deletePost(post) }
    if (reporting && post != null) ReportDialog(ui, item.ownerID, "Post ${post.postID}:\n${post.text}", { reporting = false }) { social.hide(item) }
} }

@Composable
fun SealedPicture(ui: FriendsUi, ref: PhotoRef, maxHeight: Int, modifier: Modifier = Modifier) { val look = LocalSteady.current; val image = sealedPhoto(ui.social, ref, 1440); val shape = if (ref.width > 0 && ref.height > 0) ref.width.toFloat() / ref.height else 1.3f
    var big by remember { mutableStateOf(false) }
    Box(modifier.heightIn(max = maxHeight.dp).aspectRatio(shape.coerceIn(.45f, 2.4f)).clip(RoundedCornerShape(14.dp)).background(look.surface2).clickable(image != null) { big = true }, contentAlignment = Alignment.Center) {
        if (image != null) Image(image.asImageBitmap(), "Photo", Modifier.fillMaxSize(), contentScale = ContentScale.Crop) else Icon(Icons.Default.Image, "Photo, loading", tint = look.textDim) }
    if (big && image != null) androidx.compose.ui.window.Dialog({ big = false }, androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) { Box(Modifier.fillMaxSize().background(Color.Black).clickable { big = false }, contentAlignment = Alignment.Center) { Image(image.asImageBitmap(), "Photo", Modifier.fillMaxSize(), contentScale = ContentScale.Fit) } }
}

@Composable
fun ReportDialog(ui: FriendsUi, person: String, content: String, close: () -> Unit, after: () -> Unit) { var why by remember { mutableStateOf("Harassment") }; var words by remember { mutableStateOf("") }
    AlertDialog(close, title = { Text("Report to Steady") }, text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { ChoiceChips(listOf("Harassment", "Spam", "Sexual content", "Self-harm", "Something else"), why, { it }) { why = it }; OutlinedTextField(words, { words = it.take(1000) }, Modifier.fillMaxWidth(), label = { Text("Anything to add?") })
        Dim("What you're reporting is sent with this, since the server can't read it otherwise. ${ui.s.name(person)} isn't told.") } },
        confirmButton = { TextButton({ close(); ui.act({ ui.vm.messages.post("Thanks. It's been reported."); after() }) { ui.social.engine.report(person, why, listOf(words, content).filter { it.isNotBlank() }.joinToString("\n\n")) } }) { Text("Report") } }, dismissButton = { TextButton(close) { Text("Cancel") } }) }

@Composable
private fun FeedItemScreen(ui: FriendsUi, id: String) { with(ui) {
    val item = remember(s, p) { social.feed(s, p.copy(hidden = emptyList()), vm.tc).firstOrNull { it.id == id } }; var text by rememberSaveable { mutableStateOf("") }
    val comments = (listOf(me) + s.friends.map { it.id }).flatMap { w -> s.feedAnswers(w).feedAnswers[id]?.comments.orEmpty().map { w to it } }.sortedBy { it.second.at }
    FriendsPage("Comments", back, bottom = { if (item != null) Composer(text, { text = it }, "Add a comment") { social.commentOn(item, text.trim()); text = "" } }) {
        if (item == null) item { Dim("This isn't here any more.") } else {
            item { FeedCard(ui, item, full = true) }
            items(comments, key = { it.second.id }) { (w, c) -> Row { Face(w, 32.dp); Spacer(Modifier.width(10.dp)); Column(Modifier.weight(1f)) { Row { Text(nameOf(w), fontWeight = FontWeight.SemiBold); Spacer(Modifier.width(8.dp)); Dim(ago(c.at)) }; Text(c.text) }; if (w == me) IconButton({ social.removeComment(item, c.id) }) { Icon(Icons.Default.Close, "Remove comment", Modifier.size(16.dp)) } } }
            item { Dim("You see comments from people who are your friends too.") }
        }
    }
} }

@Composable
private fun NewPostScreen(ui: FriendsUi) { with(ui) {
    var text by rememberSaveable { mutableStateOf("") }; var photo by remember { mutableStateOf<Picked?>(null) }; val pick = rememberPhotoPicker(onError = { vm.messages.post(it) }) { photo = it }
    FriendsPage("New post", back) { item { SteadyCard {
        OutlinedTextField(text, { text = it.take(1000) }, Modifier.fillMaxWidth(), placeholder = { Text("What's going on?") }, minLines = 3)
        photo?.let { Box { Image(it.preview.asImageBitmap(), "Your photo", Modifier.fillMaxWidth().heightIn(max = 360.dp).clip(RoundedCornerShape(14.dp)), contentScale = ContentScale.Fit); IconButton({ photo = null }, Modifier.align(Alignment.TopEnd)) { Icon(Icons.Default.Cancel, "Remove photo") } } }
        TextButton(pick) { Icon(Icons.Default.Image, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(if (photo == null) "Add a photo" else "Change the photo") }
        PrimaryButton("Post", enabled = text.isNotBlank() || photo != null) { social.post(text.trim(), photo?.jpeg, photo?.size); back() }
        Dim("All your friends see it, for 90 days or until you delete it. Where and when a photo was taken is left out.")
    } } }
} }

// MARK: How everyone's doing

@Composable
private fun FriendTodayRow(ui: FriendsUi, id: String) { with(ui) { val st = s.status(id)
    Row(Modifier.fillMaxWidth().clickable { go("friend/$id") }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) { Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) { Text(s.name(id), fontWeight = FontWeight.SemiBold)
            if (st?.closedAllGoals(today) == true) Icon(Icons.Default.Verified, "All goals closed", Modifier.size(16.dp), tint = LocalSteady.current.accent)
            st?.streak?.takeIf { it > 0 }?.let { SmallCount("flame", it, Tints.warn, "$it day streak") }; p.pairs[id]?.days?.takeIf { it > 1 }?.let { SmallCount("friends", it, LocalSteady.current.accent, "$it perfect days in a row together") } }
        if (st == null) Dim("Hasn't shared anything yet") else if (st.day != today) Dim("Not checked in today") else if (st.goals.isNotEmpty()) GoalDots(st.goals)
    }; Icon(Icons.Default.ChevronRight, null, Modifier.size(18.dp), tint = LocalSteady.current.textDim) }
} }

/** Everyone's bar against what a perfect week so far is worth, so you see the gap and not just the order. */
@Composable
private fun WeekRace(ui: FriendsUi, mine: FriendStatus) { with(ui) { val week = DayKey.thisWeek(vm.tc)
    val ranked = Leaderboard.rank(listOf(Person(me, mine)) + s.friends.mapNotNull { f -> s.status(f.id)?.let { Person(f.id, it) } }, week)
    SteadyCard { SectionHeader("This week", info = "Each day is worth up to 100 points: the share of your own goals you hit. Someone with three goals and someone with seven both get 100 for a perfect day, and a day with nothing logged scores nothing.\n\nThe week starts over on ${vm.tc.weekStart(vm.today).dayOfWeek.getDisplayName(java.time.format.TextStyle.FULL, java.util.Locale.getDefault())}.")
        ranked.forEach { RaceBar(nameOf(it.id), "${it.points} pts", it.points / (100.0 * maxOf(1, week.size)), it.id == me, it.rank == 1 && it.points > 0) } }
} }
@Composable
fun RaceBar(name: String, score: String, fraction: Double, isMe: Boolean, leads: Boolean) { val look = LocalSteady.current
    Column(Modifier.padding(vertical = 5.dp).semantics(mergeDescendants = true) {}) { Row(verticalAlignment = Alignment.CenterVertically) { Text(name, fontWeight = if (isMe) FontWeight.Bold else FontWeight.Normal); if (leads) { Spacer(Modifier.width(6.dp)); Icon(SteadyIcons.get("trophy"), "Leading", Modifier.size(15.dp), tint = Tints.warn) }; Spacer(Modifier.weight(1f)); Text(score, style = readout(16)) }
        Spacer(Modifier.height(4.dp)); Bar(fraction, if (isMe) look.accent else look.textDim, height = 8.dp) } }

@Composable
private fun RecapCard(ui: FriendsUi, r: WeeklyRecap) { with(ui) { SteadyCard(tint = Tints.warn) { SectionHeader("Last week")
    @Composable fun line(icon: String, text: String, value: String) = Row(Modifier.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) { Icon(SteadyIcons.get(icon), null, Modifier.size(20.dp), tint = Tints.warn); Spacer(Modifier.width(10.dp)); Text(text, Modifier.weight(1f)); Text(value, color = LocalSteady.current.textDim, fontWeight = FontWeight.SemiBold) }
    line("trophy", "${nameOf(r.top.id)} led the week", "${r.top.value} pts"); r.improved?.let { line("trend", "${nameOf(it.id)} improved most", "+${it.value} pts") }; r.streak?.let { line("flame", "Longest streak: ${nameOf(it.id)}", "${it.value} days") }
    r.results.forEach { line("trophy", "${it.winners(s.me)} won ${it.title.lowercase()}", it.score) }
} } }

@Composable
private fun ChallengesCard(ui: FriendsUi, mine: FriendStatus) { with(ui) { val all = challenges(s).map { it to it.roundOn(today) }.filter { (_, r) -> (DayKey.date(r.end) ?: vm.today) >= vm.today.minusDays(7) }
    val people = listOf(Person(me, mine)) + s.friends.mapNotNull { f -> s.status(f.id)?.let { Person(f.id, it) } }; var ending by remember { mutableStateOf<Challenge?>(null) }
    SteadyCard { SectionHeader("Challenges", SteadyIcons.get("trophy")); if (all.isEmpty()) Dim("Pick what to race on and who with. It can run once, or start over every week or month.")
        all.forEach { (c, r) -> Column(Modifier.padding(vertical = 6.dp)) { Row(verticalAlignment = Alignment.CenterVertically) { Column(Modifier.weight(1f)) { Text(c.title, fontWeight = FontWeight.SemiBold)
                val left = vm.today.daysTo(DayKey.date(r.end) ?: vm.today) + 1; Dim(if (r.isOver(today)) "Finished ${dayWords(DayKey.date(r.end)!!)}" else (if (left == 1) "Last day" else "$left days left") + (c.repeats?.let { ", " + it.label.lowercase() } ?: "")) }
                TextButton({ ending = c }) { Text(if (c.creatorID == me) "Delete" else "Leave") } }
            if (s.mustJoin(c)) { Dim("${s.name(c.creatorID)} invited you. Joining shares your daily ${if (c.kind == Challenge.Kind.STEPS) "steps" else "distance"} with everyone in it, for the days of the challenge."); Button({ social.reply(c.id, true); social.shareSoon() }) { Text("Join") } }
            else { val st = r.standings(people); val top = maxOf(1, st.firstOrNull()?.score ?: 1); st.forEach { RaceBar(nameOf(it.id), "${c.kind.scoreText(it.score)} ${c.kind.unit}", it.score.toDouble() / top, it.id == me, it.score == top && it.score > 0) }
                c.participantIDs.filter { id -> id != me && s.friends.none { it.id == id } }.size.takeIf { it > 0 }?.let { Dim("$it more in this aren't your friends, so you don't see their numbers.") } } } }
        TextButton({ go("challenge/") }) { Icon(Icons.Default.Add, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Start a challenge") } }
    ending?.let { c -> if (c.creatorID == me) Confirm("Delete ${c.title}?", "It goes for everyone in it.", "Delete", onNo = { ending = null }) { social.deleteChallenge(c) } else Confirm("Leave ${c.title}?", "Your numbers stop counting. The others carry on.", "Leave", onNo = { ending = null }) { social.reply(c.id, false) } }
} }

private enum class Length(val label: String, val days: Long?) { WEEK("Rest of this week", null), SEVEN("7 days from today", 7), FOURTEEN("14 days from today", 14), THIRTY("30 days from today", 30) }
/** [with] is a friend to start with, or "again:" and a finished challenge's ID. */
@Composable
private fun NewChallengeScreen(ui: FriendsUi, with: String) { with(ui) {
    val again = if (with.startsWith("again:")) p.results.firstOrNull { it.id == java.net.URLDecoder.decode(with.drop(6), "UTF-8") } else null
    var kind by rememberSaveable { mutableStateOf(again?.kind ?: Challenge.Kind.POINTS) }; var exercise by rememberSaveable { mutableStateOf(again?.exercise ?: "") }; var length by rememberSaveable { mutableStateOf(Length.SEVEN) }; var repeats by rememberSaveable { mutableStateOf<Challenge.Repeat?>(null) }
    var who by rememberSaveable { mutableStateOf((again?.participantIDs?.filter { id -> s.friends.any { it.id == id } } ?: listOf(with).filter { it.isNotBlank() && !it.startsWith("again:") })) }
    val lifts = remember(g) { (plan.presets.flatMap { it.exercises.map { e -> e.name } } + plan.days.flatMap { d -> d.workouts.flatMap { w -> w.sets.map { it.exerciseName } } }).groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.map { it.key }.distinctBy { it.lowercase() }.take(12) }; val settings by vm.settings.collectAsState()
    FriendsPage("New challenge", back) {
        item { SteadyCard { SectionHeader("What counts"); ChoiceRows(Challenge.Kind.entries, kind, { it.label }, { if (it == kind) it.detail else null }) { kind = it }
            if (kind == Challenge.Kind.LIFT_PR) { if (lifts.isNotEmpty()) ChoiceChips(lifts, lifts.firstOrNull { it.equals(exercise, true) }, { it }) { exercise = it }; OutlinedTextField(exercise, { exercise = it.take(60) }, Modifier.fillMaxWidth(), label = { Text("Exercise") }, singleLine = true) }
            if (kind.isWorkout) Dim(if (kind.asksToJoin) "Starting it shares your daily ${if (kind == Challenge.Kind.STEPS) "steps" else "distance"} with everyone in it, for the days of the challenge. Friends share theirs only if they join." else if (kind == Challenge.Kind.LIFT_PR) "While it runs, everyone in it sees each other's heaviest sets of this exercise, and no other workout numbers." else "While it runs, everyone in it sees each other's daily workout totals: minutes, workouts, and weight lifted.")
            if (kind == Challenge.Kind.STEPS && !settings.healthConnectEnabled) Text("Steps come from Health Connect. Turn it on in Settings, Connections first.", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) } }
        item { SteadyCard { SectionHeader("How long"); ChoiceChips(listOf<Challenge.Repeat?>(null) + Challenge.Repeat.entries, repeats, { it?.label ?: "Once" }) { repeats = it }
            if (repeats == null) ChoiceChips(Length.entries, length, { it.label }) { length = it } else Dim("Starts today and again each ${if (repeats == Challenge.Repeat.WEEKLY) "week" else "month"} on this day, until you delete it. Anyone can leave.") } }
        item { SteadyCard { SectionHeader("Who"); PickFriends(who.toSet()) { who = it.toList() } } }
        item { PrimaryButton("Start", enabled = who.isNotEmpty() && (kind != Challenge.Kind.LIFT_PR || exercise.isNotBlank()) && (kind != Challenge.Kind.STEPS || settings.healthConnectEnabled)) { val t = vm.today
            val end = when (repeats) { Challenge.Repeat.WEEKLY -> t.plusDays(6); Challenge.Repeat.MONTHLY -> t.plusMonths(1).minusDays(1); null -> length.days?.let { t.plusDays(it - 1) } ?: vm.tc.weekStart(t).plusDays(6) }
            social.startChallenge(kind, exercise.trim().ifEmpty { null }, who, t, end, repeats); back() } }
    }
} }

// MARK: One friend

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FriendScreen(ui: FriendsUi, id: String) { with(ui) { val self = id == me; val f = s.friends.firstOrNull { it.id == id }; val st = s.status(id); val name = if (self) social.engine.myName else s.name(id); val look = LocalSteady.current
    var removing by remember { mutableStateOf(false) }; var blocking by remember { mutableStateOf(false) }; var reporting by remember { mutableStateOf(false) }; var nudging by remember { mutableStateOf(false) }
    FriendsPage(if (self) "As friends see you" else name, back) {
        item { Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) { Face(id, 96.dp, st?.todayFraction(today) ?: 0.0); Text(name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            st?.streak?.takeIf { it > 0 }?.let { Text("$it-day streak", color = Tints.warn) }; p.pairs[id]?.days?.takeIf { it > 1 && !self }?.let { Text("$it perfect days in a row together", color = look.accent) }; Dim(st?.let { "Updated ${ago(it.updatedAt)}" } ?: "Nothing shared yet. This fills in when their app next opens.") } }
        if (!self && f == null) { item { SteadyCard { Dim("You aren't friends with $name any more.") } }; return@FriendsPage }
        item { SteadyCard { SectionHeader("Today"); when { st == null -> Dim("Waiting for $name's first update."); st.day != today -> Dim("$name hasn't checked in today yet."); st.goals.isEmpty() -> Dim("$name keeps their goals private.")
            else -> st.goals.forEach { x -> goalOf(x.goal)?.let { goal -> Row(Modifier.padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) { Box(Modifier.size(10.dp).clip(CircleShape).background(goal.friendTint)); Spacer(Modifier.width(10.dp)); Text(goal.label, Modifier.weight(1f)); if (x.met) Icon(Icons.Default.CheckCircle, "Done", tint = look.accent) else Text("${(x.progress.coerceAtMost(1.0) * 100).toInt()}%", color = look.textDim) } } } } } }
        if (!self) item { SteadyCard { val now = Instant.now().minusSeconds(86400).toEpochMilli(); val used = s.items.values.count { it.owner == me && it.to == id && it.category == "nudge" && it.at > now } + s.outbox.count { it.to == id && it.category == "nudge" }
            NoteRow("friends", look.accent, "Message", onClick = { go("chat/p:$id") }); if (st?.closedAllGoals(today) != true) NoteRow("bell", Tints.warn, "Nudge", if (used >= 5) "That's five today. More tomorrow." else null, onClick = { if (used < 5) nudging = true })
            NoteRow("calendar", Tints.sleep, "Train together", onClick = { go("session/$id") }); NoteRow("trophy", Tints.warn, "Challenge $name", onClick = { go("challenge/$id") }) } }
        if (!self) { val h = HeadToHead.between(me, id, p.results, challenges(s)); if (h.results.isNotEmpty()) item { SteadyCard { SectionHeader("You and $name")
            Row(Modifier.semantics(mergeDescendants = true) { contentDescription = "Challenges won: you ${h.mine}, $name ${h.theirs}" + if (h.ties > 0) ", ${h.ties} tied" else "" }, verticalAlignment = Alignment.CenterVertically) { listOf("You" to h.mine, null to 0, name to h.theirs).forEach { (n, v) -> if (n == null) Dim(if (h.ties > 0) "${h.ties} tied" else "–") else Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) { Text("$v", style = readout(30)); Dim(n) } } }
            h.results.take(5).forEach { r -> Row(verticalAlignment = Alignment.CenterVertically) { Column(Modifier.weight(1f)) { Text(r.title); Dim("${r.winners(me)} won, ${r.score}") }; if (r.kind != null) TextButton({ go("challenge/again:" + java.net.URLEncoder.encode(r.id, "UTF-8")) }) { Text("Rematch") } } } } } }
        val badges = Milestone.highlights(st?.milestones.orEmpty().mapNotNull(Milestone::badge)); if (badges.isNotEmpty()) item { SteadyCard { SectionHeader("Badges"); FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { badges.forEach { Medal(it) } } } }
        item { SteadyCard { SectionHeader("Last 5 weeks"); Column(verticalArrangement = Arrangement.spacedBy(6.dp)) { (34 downTo 0).map { vm.today.minusDays(it.toLong()) }.chunked(7).forEach { w -> Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { w.forEach { d -> val v = st?.history?.get(d.toString())
            Box(Modifier.weight(1f).aspectRatio(1.4f).clip(RoundedCornerShape(4.dp)).background(v?.let { look.accent.copy(alpha = (.15 + .85 * it).toFloat()) } ?: look.surface2).semantics { contentDescription = "${dayWords(d)}: ${v?.let { "${(it * 100).toInt()} percent" } ?: "nothing shared"}" }) } } } } } }
        if (self) item { SteadyCard { SectionHeader("Also in your profile"); val more = listOfNotNull(st?.workouts?.let { "Daily workout totals, for a challenge" }, st?.lifts?.let { "Your heaviest ${it.keys.joinToString(", ")}, for a challenge" }, st?.miles?.let { "Daily distance, for a challenge" }, st?.steps?.let { "Daily steps, for a challenge" }, st?.moments?.count { it.kind == FeedMoment.WORKOUT }?.takeIf { it > 0 }?.let { "$it finished workouts, by name and length" })
            if (more.isEmpty()) Dim("Nothing else") else more.forEach { Text(it) }; Dim("Posts, workouts you send, and what a coach sees are separate.") } }
        if (!self && f != null) item { SteadyCard { LabeledSwitch("Mute", f.muted, { on -> act { social.engine.mute(Chat(id), on) } }, "No notifications from $name. They aren't told."); TextButton({ removing = true }) { Text("Remove friend", color = MaterialTheme.colorScheme.error) }
            TextButton({ blocking = true }) { Text("Block", color = MaterialTheme.colorScheme.error) }; TextButton({ reporting = true }) { Text("Report", color = MaterialTheme.colorScheme.error) } } }
    }
    if (nudging) NudgeDialog(name, { nudging = false }) { social.say(id, it, "nudge"); vm.messages.post("Nudged $name") }
    if (removing) Confirm("Remove $name?", "You'll stop seeing each other's goals. You can invite them again any time.", "Remove", onNo = { removing = false }) { act(back) { social.engine.removeFriend(id) } }
    if (blocking) Confirm("Block $name?", "You stop being friends, and they can't add you again. They aren't told. You can unblock them in Friends settings.", "Block", onNo = { blocking = false }) { act(back) { social.engine.block(id) } }
    if (reporting) ReportDialog(ui, id, "About the person, not one message.", { reporting = false }) {}
} }
@Composable private fun NudgeDialog(name: String, close: () -> Unit, send: (String) -> Unit) { var text by remember { mutableStateOf("") }
    AlertDialog(close, title = { Text("Nudge $name") }, text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { ChoiceChips(listOf("Water. Now. 💧", "Finish strong 💪", "Log it! 📝", "Time to move 🏃"), null, { it }) { send(it); close() }; OutlinedTextField(text, { text = it.take(140) }, Modifier.fillMaxWidth(), label = { Text("Or in your words") }) } },
        confirmButton = { TextButton({ send(text.trim()); close() }, enabled = text.isNotBlank()) { Text("Send") } }, dismissButton = { TextButton(close) { Text("Cancel") } }) }
