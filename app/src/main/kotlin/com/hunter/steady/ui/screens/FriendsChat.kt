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
import androidx.compose.ui.draw.alpha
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
import kotlinx.coroutines.launch

// Conversations: with one friend, or a group.

class Thread(val chat: Chat, val last: Item, val unread: Int)
fun threads(s: Snapshot): List<Thread> = (s.friends.map { Chat(it.id) } + s.lists.groups.map { Chat(group = it.id) }).mapNotNull { c -> s.messages(c).lastOrNull { !it.scheduled }?.let { Thread(c, it, s.unread(c)) } }.sortedByDescending { it.last.at }
fun FriendsUi.chatName(c: Chat) = c.group?.let { social.engine.groupName(it) ?: "Group" } ?: s.name(c.person!!)
/** Something the app said for you, about a workout or a challenge. */
private val MessageBody.isNote get() = kind == "challenge" || topic in setOf("workout", "session", "coach", "post")
private fun Item.words() = body?.let { it.text.ifBlank { "Photo 📷" } } ?: if (why == null) "" else "Can't be opened on this phone"

@Composable
private fun ChatFace(ui: FriendsUi, c: Chat, size: Int = 42) { if (c.person != null) ui.Face(c.person!!, size.dp) else Box(Modifier.size(size.dp).clip(CircleShape).background(LocalSteady.current.surface2), contentAlignment = Alignment.Center) { Icon(Icons.Default.Groups, null) } }

@Composable
fun ThreadRow(ui: FriendsUi, t: Thread) { with(ui) { val look = LocalSteady.current; val muted = t.chat.group?.let { s.group(it)?.muted } ?: s.friends.firstOrNull { it.id == t.chat.person }?.muted ?: false
    Row(Modifier.fillMaxWidth().clickable { go("chat/${t.chat.key}") }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) { ChatFace(ui, t.chat); Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) { Row(verticalAlignment = Alignment.CenterVertically) { Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) { Text(chatName(t.chat), Modifier.weight(1f, false), fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis); if (muted) Icon(Icons.Default.NotificationsOff, "Muted", Modifier.padding(start = 6.dp).size(13.dp), tint = look.textDim) }; Dim(ago(t.last.time)) }
            Text((if (t.last.owner == me) "You: " else if (t.chat.group != null) "${s.name(t.last.owner)}: " else "") + t.last.words(), maxLines = 1, overflow = TextOverflow.Ellipsis, color = if (t.unread > 0) look.primary else look.textDim, style = MaterialTheme.typography.bodyMedium) }
        if (t.unread > 0) Badge(Modifier.padding(start = 8.dp), containerColor = look.accent, contentColor = look.onAccent) { Text("${t.unread}") } }
} }

@Composable
fun MessagesScreen(ui: FriendsUi) { with(ui) { val all = remember(s) { threads(s) }; val talking = all.map { it.chat }.toSet(); val rest = s.lists.groups.map { Chat(group = it.id) }.filter { it !in talking } + s.friends.map { Chat(it.id) }.filter { it !in talking }
    FriendsPage("Messages", back, actions = { if (s.friends.isNotEmpty()) IconButton({ go("newgroup") }) { Icon(Icons.Default.GroupAdd, "New group") } }) {
        if (all.isNotEmpty()) item { SteadyCard { all.forEach { ThreadRow(ui, it) } } }
        if (rest.isNotEmpty()) item { SteadyCard { SectionHeader("Start a conversation"); rest.forEach { c -> Row(Modifier.fillMaxWidth().clickable { go("chat/${c.key}") }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) { ChatFace(ui, c); Spacer(Modifier.width(12.dp)); Text(chatName(c)) } } } }
        if (s.friends.isEmpty()) item { SteadyCard { Dim("Once you've added a friend, you can message them here.") } }
    }
} }

@Composable
fun Composer(text: String, onText: (String) -> Unit, hint: String, photo: (() -> Unit)? = null, later: (() -> Unit)? = null, ready: Boolean = text.isNotBlank(), send: () -> Unit) { val look = LocalSteady.current
    Row(Modifier.fillMaxWidth().background(look.background).navigationBarsPadding().padding(8.dp), verticalAlignment = Alignment.Bottom) { if (photo != null) IconButton(photo) { Icon(Icons.Default.Image, "Add a photo") }
        OutlinedTextField(text, { onText(it.take(4000)) }, Modifier.weight(1f), placeholder = { Text(hint) }, maxLines = 5, shape = RoundedCornerShape(20.dp)); if (later != null) IconButton(later, enabled = ready) { Icon(Icons.Default.Schedule, "Send later") }
        IconButton(send, enabled = ready) { Icon(Icons.AutoMirrored.Filled.Send, "Send", tint = if (ready) look.accent else look.textDim) } } }

@Composable
fun ConversationScreen(ui: FriendsUi, chat: Chat) { with(ui) {
    val look = LocalSteady.current; val lines = remember(s, chat) { s.messages(chat) }; val waiting = s.outbox.filter { it.category != "update" && it.to == chat.person && it.group == chat.group }; val name = chatName(chat)
    // Not saved: coming back to a conversation starts at the newest message, not wherever it was left.
    val list = remember(chat) { LazyListState() }; val scope = rememberCoroutineScope()
    var text by rememberSaveable { mutableStateOf("") }; var photo by remember { mutableStateOf<Picked?>(null) }; var held by remember { mutableStateOf<String?>(null) }; var editing by remember { mutableStateOf<Item?>(null) }; var later by remember { mutableStateOf(false) }; var reporting by remember { mutableStateOf<Item?>(null) }
    val pick = rememberPhotoPicker(onError = { vm.messages.post(it) }) { photo = it }; val typing by social.engine.typing.collectAsState(); val there = chat.group?.let { s.group(it) != null } ?: s.friends.any { it.id == chat.person }
    val reactions = remember(s) { s.records("r-", ReactionRecord.serializer()).groupBy({ it.second.on }, { it.first to it.second.emoji }) }
    DisposableEffect(chat) { social.reading = chat.key; onDispose { if (social.reading == chat.key) social.reading = null } }
    val ctx = LocalContext.current; LaunchedEffect(lines.lastOrNull()?.id) { social.engine.markRead(chat); FriendAlerts.read(ctx, chat, social.state.value) }
    // Drops off by itself when they stop.
    var clock by remember { mutableStateOf(Instant.now()) }; LaunchedEffect(typing) { clock = Instant.now(); kotlinx.coroutines.delay(6000); clock = Instant.now() }
    val nowTyping = typing.filter { (k, at) -> k.endsWith("|${chat.key}") && at > clock.minusSeconds(5) && lines.lastOrNull()?.let { it.owner == k.substringBefore('|') && it.time > at } != true }.keys.map { s.name(it.substringBefore('|')) }
    val rows = remember(lines, waiting) { lines.filter { !it.scheduled }.reversed() }; val scheduled = lines.filter { it.scheduled }
    LaunchedEffect(rows.firstOrNull()?.id, waiting.size) { if (list.firstVisibleItemIndex < 4) list.animateScrollToItem(0) }
    LaunchedEffect(nowTyping.isNotEmpty()) { if (nowTyping.isNotEmpty() && list.firstVisibleItemIndex <= 1) list.animateScrollToItem(0) }
    fun send(at: Instant? = null) { social.engine.send(chat, text.trim(), social.engine.myName, topic = if (lines.lastOrNull { it.body?.isNote == false }?.let { it.owner != me } == true) "reply" else null, photo = photo?.jpeg, size = photo?.size, at = at); text = ""; photo = null; scope.launch { list.scrollToItem(0) } }
    /** Opens at the message it's about. */
    @Composable fun Options(m: Item) { val mine = m.owner == me; val my = reactions[m.id].orEmpty().firstOrNull { it.first == me }?.second; val clip = androidx.compose.ui.platform.LocalClipboard.current; val fresh = m.scheduled || m.at > System.currentTimeMillis() - 15 * 60_000
        DropdownMenu(held == m.id, { held = null }, shape = RoundedCornerShape(18.dp), containerColor = look.surface2) {
            if (!m.scheduled) { Row(Modifier.padding(horizontal = 8.dp)) { ReactionRecord.CHOICES.forEach { e -> Text(e, Modifier.clip(CircleShape).background(if (my == e) look.accent.copy(alpha = .35f) else Color.Transparent).clickable { social.engine.react(m, if (my == e) null else e); held = null }.padding(9.dp).semantics { contentDescription = if (my == e) "Remove $e" else "React $e" }, style = MaterialTheme.typography.titleLarge) } }
                HorizontalDivider(Modifier.padding(vertical = 6.dp), color = look.hairline) }
            @Composable fun choice(words: String, danger: Boolean = false, go: () -> Unit) = Text(words, Modifier.fillMaxWidth().clickable { held = null; go() }.padding(horizontal = 16.dp, vertical = 12.dp), color = if (danger) MaterialTheme.colorScheme.error else look.primary)
            if (!m.body?.text.isNullOrBlank()) choice("Copy") { vm.launch { clip.setClipEntry(androidx.compose.ui.platform.ClipEntry(android.content.ClipData.newPlainText("Message", m.body!!.text))) } }
            if (mine && fresh && m.body != null) choice("Edit") { editing = m }; if (mine && m.scheduled) choice("Send now") { act { val b = m.body!!; social.engine.unsend(m.id); social.engine.send(chat, b.text, social.engine.myName, b.kind, b.topic, b.photo?.let { social.engine.photo(it) }, b.photo?.let { it.width to it.height }) } }
            if (mine) choice(if (m.scheduled) "Don't send" else "Unsend for everyone", true) { act { social.engine.unsend(m.id) } } else choice("Report", true) { reporting = m }
            Dim((if (m.scheduled) "Goes ${dayInWords(m.time.localDay())}" else dayWords(m.time.localDay())) + ", ${m.time.clock()}" + if (m.edited != null) ", edited" else "", Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) } }
    SkyScaffold(topBar = { BackTopBar(name, back) { IconButton({ go(if (chat.group != null) "group/${chat.group}" else "friend/${chat.person}") }) { Icon(Icons.Default.Info, "About $name") } } },
        bottomBar = { if (there) Column(Modifier.background(look.background)) {
            photo?.let { Box(Modifier.padding(8.dp)) { Image(it.preview.asImageBitmap(), "Photo to send", Modifier.height(120.dp).clip(RoundedCornerShape(12.dp))); IconButton({ photo = null }, Modifier.align(Alignment.TopEnd)) { Icon(Icons.Default.Cancel, "Remove photo", tint = Color.White) } } }
            Composer(text, { text = it; if (it.isNotEmpty()) social.engine.typing(chat) }, "Message $name", pick, { later = true }, text.isNotBlank() || photo != null) { send() } }
        else Dim("You can't write here any more.", Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp)) }) { pad ->
        LazyColumn(Modifier.padding(pad).fillMaxSize(), list, contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp), reverseLayout = true, verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.Bottom)) {
            if (nowTyping.isNotEmpty()) item("typing") { Dim("${joined(nowTyping)} ${if (nowTyping.size == 1) "is" else "are"} typing…") }
            items(scheduled.reversed(), key = { it.id }) { m -> Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.End) { Bubble(ui, m, true, emptyList(), faded = true, menu = { Options(m) }) { held = m.id }; Dim("Goes ${dayInWords(m.time.localDay())} at ${m.time.clock()}") } }
            items(waiting.reversed(), key = { it.id }) { o -> val b = remember(o.content) { Item(o.id, "message", me, at = o.made, content = o.content) }
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.End) { Bubble(ui, b, true, emptyList(), faded = true) {}
                    if (o.failed != null) Row(verticalAlignment = Alignment.CenterVertically) { Text(o.failed!!, Modifier.weight(1f, false), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall); TextButton({ social.engine.tryAgain(o.id) }) { Text("Try again") }; TextButton({ social.engine.discard(o.id) }) { Text("Discard") } } else Dim("Sending…") } }
            items(rows.size, key = { rows[it].id }) { n -> val m = rows[n]; val before = rows.getOrNull(n + 1); val mine = m.owner == me; val body = m.body
                Column(Modifier.fillMaxWidth(), horizontalAlignment = if (body?.isNote == true) Alignment.CenterHorizontally else if (mine) Alignment.End else Alignment.Start) {
                    if (before == null || before.time.localDay() != m.time.localDay()) Dim(dayWords(m.time.localDay()), Modifier.align(Alignment.CenterHorizontally).padding(top = 14.dp, bottom = 4.dp))
                    if (body?.isNote == true) Dim((if (mine) "You: " else "${s.name(m.owner)}: ") + body.text, Modifier.padding(vertical = 4.dp))
                    else { if (chat.group != null && !mine && before?.owner != m.owner) Dim(s.name(m.owner), Modifier.padding(start = 6.dp)); Bubble(ui, m, mine, reactions[m.id].orEmpty(), menu = { Options(m) }) { held = m.id }
                        if (mine && n == rows.indexOfFirst { it.owner == me && it.body?.isNote != true }) seenBy(ui, chat, m)?.let { Dim(it) } } } }
            item("privacy") { Dim("🔒 Only the people in this conversation can read it. Messages are kept for 90 days.", Modifier.fillMaxWidth().padding(vertical = 14.dp)) }
        } }
    editing?.let { m -> var words by remember { mutableStateOf(m.body?.text.orEmpty().let { androidx.compose.ui.text.input.TextFieldValue(it, androidx.compose.ui.text.TextRange(it.length)) }) }; AlertDialog({ editing = null }, title = { Text("Edit message") }, text = { OutlinedTextField(words, { if (it.text.length <= 4000) words = it }, Modifier.fillMaxWidth()) }, confirmButton = { TextButton({ editing = null; act { social.engine.edit(m, words.text.trim()) } }, enabled = words.text.isNotBlank() || m.body?.photo != null) { Text("Save") } }, dismissButton = { TextButton({ editing = null }) { Text("Cancel") } }) }
    if (later) { val soon = remember { java.time.ZonedDateTime.now().plusHours(1) }; var day by remember { mutableStateOf(soon.toLocalDate()) }; var at by remember { mutableIntStateOf(soon.hour * 60 + soon.minute) }; val whenAt = day.atTime(at / 60, at % 60).atZone(ZoneId.systemDefault()).toInstant()
        AlertDialog({ later = false }, title = { Text("Send later") }, text = { Column { WhenRow(day, at, label = false) { d, t -> day = d; at = t }; Dim("It goes at that time even if your phone is off. You can change or stop it until then.") } }, confirmButton = { TextButton({ later = false; send(whenAt) }, enabled = whenAt > Instant.now().plusSeconds(60)) { Text("Schedule") } }, dismissButton = { TextButton({ later = false }) { Text("Cancel") } }) }
    reporting?.let { m -> ReportDialog(ui, m.owner, "Message ${m.id} at ${m.time}:\n${m.words()}", { reporting = null }) {} }
} }

/** Read receipts, when both people have them on. */
@Composable
private fun seenBy(ui: FriendsUi, chat: Chat, m: Item): String? { with(ui) { if (chat.person != null) return if (s.readUpTo(chat, chat.person) >= m.at) "Read" else null
    val seen = social.engine.peopleIn(chat).filter { s.readUpTo(chat, it) >= m.at }; return if (seen.isEmpty()) null else "Read by " + if (seen.size == social.engine.peopleIn(chat).size) "everyone" else joined(seen.map(s::name)) } }

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Bubble(ui: FriendsUi, m: Item, mine: Boolean, reactions: List<Pair<String, String>>, faded: Boolean = false, menu: @Composable () -> Unit = {}, onHold: () -> Unit) { val look = LocalSteady.current; val b = m.body
    Row(verticalAlignment = Alignment.CenterVertically) { Column(Modifier.weight(1f, false).widthIn(max = 300.dp), horizontalAlignment = if (mine) Alignment.End else Alignment.Start) {
        Box { menu(); Column(Modifier.alpha(if (faded) .6f else 1f).clip(RoundedCornerShape(18.dp)).background(if (mine) look.accent else look.surface).combinedClickable(onClickLabel = "React or more", onLongClick = onHold, onClick = onHold)) {
            b?.photo?.let { SealedPicture(ui, it, 320, onHold = onHold) }
            if (b == null) Row(Modifier.padding(14.dp, 9.dp), verticalAlignment = Alignment.CenterVertically) { Icon(Icons.Default.Lock, null, Modifier.size(14.dp), tint = look.textDim); Text(" " + m.words(), color = look.textDim, fontStyle = androidx.compose.ui.text.font.FontStyle.Italic) }
            else if (b.text.isNotBlank()) Text(b.text, Modifier.padding(horizontal = 14.dp, vertical = 9.dp), color = if (mine) look.onAccent else look.primary) } }
        val note = listOfNotNull("nudge".takeIf { b?.kind == "nudge" }, "edited".takeIf { m.edited != null }); if (note.isNotEmpty()) Dim(note.joinToString(" · "))
        if (reactions.isNotEmpty()) Text(reactions.map { it.second }.distinct().joinToString(" ") + if (reactions.size > 1) " ${reactions.size}" else "", Modifier.offset(y = (-6).dp).clip(CircleShape).background(look.surface2).clickable(onClickLabel = "React or more", onClick = onHold).padding(horizontal = 8.dp, vertical = 3.dp).semantics { contentDescription = reactions.joinToString { "${ui.nameOf(it.first)} reacted ${it.second}" } }, style = MaterialTheme.typography.bodySmall)
    }
        // On what others wrote, until I've reacted. Holding any message does the same.
        if (!mine && reactions.none { it.first == ui.me }) IconButton(onHold, Modifier.size(40.dp)) { Icon(Icons.Default.AddReaction, "React", Modifier.size(18.dp), tint = look.textDim) }
    } }

@Composable
fun NewGroupScreen(ui: FriendsUi) { with(ui) { var name by rememberSaveable { mutableStateOf("") }; var who by rememberSaveable { mutableStateOf(listOf<String>()) }; var working by remember { mutableStateOf(false) }
    FriendsPage("New group", back) { item { SteadyCard { OutlinedTextField(name, { name = it.take(60) }, Modifier.fillMaxWidth(), label = { Text("Name") }, singleLine = true); PickFriends(who.toSet()) { if (it.size < 20) who = it.toList() }
        PrimaryButton(if (working) "Making it…" else "Make group", enabled = name.isNotBlank() && who.isNotEmpty() && !working) { working = true; vm.launch { try { val id = social.engine.makeGroup(name.trim(), who); back(); go("chat/g:$id") } catch (e: Exception) { vm.messages.post(Social.words(e)) } finally { working = false } } }
        Dim("Up to 20 people. They don't have to be friends with each other. Anyone in it can add their own friends, and new people see messages from when they joined.") } } }
} }

@Composable
fun GroupScreen(ui: FriendsUi, id: String) { with(ui) { val group = s.group(id); var renaming by remember { mutableStateOf(false) }; var adding by remember { mutableStateOf(false) }; var leaving by remember { mutableStateOf(false) }; var removing by remember { mutableStateOf<String?>(null) }
    val name = social.engine.groupName(id) ?: "Group"
    FriendsPage(name, back) { if (group == null) { item { Dim("You're not in this group any more.") }; return@FriendsPage }
        item { SteadyCard { SectionHeader("${group.members.size} people"); group.members.forEach { m -> Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) { Face(m, 36.dp); Spacer(Modifier.width(12.dp)); Text(nameOf(m), Modifier.weight(1f)); if (group.creator == me && m != me) TextButton({ removing = m }) { Text("Remove") } } }
            if (group.members.size < 20) TextButton({ adding = true }) { Icon(Icons.Default.PersonAdd, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Add friends") } } }
        item { SteadyCard { LabeledSwitch("Mute", group.muted, { on -> act { social.engine.mute(Chat(group = id), on) } }, "No notifications from this group."); TextButton({ renaming = true }) { Text("Change the name") }; TextButton({ leaving = true }) { Text("Leave group", color = MaterialTheme.colorScheme.error) } } } }
    if (renaming) { var n by remember { mutableStateOf(name) }; AlertDialog({ renaming = false }, title = { Text("Group name") }, text = { OutlinedTextField(n, { n = it.take(60) }, singleLine = true) }, confirmButton = { TextButton({ renaming = false; act { social.engine.changeGroup(id, n.trim()) } }, enabled = n.isNotBlank()) { Text("Save") } }, dismissButton = { TextButton({ renaming = false }) { Text("Cancel") } }) }
    if (adding && group != null) { var who by remember { mutableStateOf(setOf<String>()) }; AlertDialog({ adding = false }, title = { Text("Add friends") }, text = { Column(Modifier.verticalScroll(rememberScrollState())) { PickFriends(who, s.friends.map { it.id }.filter { it !in group.members }) { if (it.size + group.members.size <= 20) who = it } } }, confirmButton = { TextButton({ adding = false; act { social.engine.changeGroup(id, add = who) } }, enabled = who.isNotEmpty()) { Text("Add") } }, dismissButton = { TextButton({ adding = false }) { Text("Cancel") } }) }
    if (leaving) Confirm("Leave $name?", "You won't get its messages any more. Someone in it can add you back.", "Leave", onNo = { leaving = false }) { act({ back(); back() }) { social.engine.leaveGroup(id) } }
    removing?.let { m -> Confirm("Remove ${s.name(m)}?", "They keep what they've already read, and don't get anything new.", "Remove", onNo = { removing = null }) { act { social.engine.leaveGroup(id, m) } } }
} }
