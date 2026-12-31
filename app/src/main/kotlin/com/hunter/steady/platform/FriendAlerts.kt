package com.hunter.steady.platform

import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.Person
import androidx.core.app.RemoteInput
import androidx.work.*
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import com.hunter.steady.BuildConfig
import com.hunter.steady.R
import com.hunter.steady.SteadyActivity
import com.hunter.steady.SteadyApp
import com.hunter.steady.friends.Chat
import com.hunter.steady.friends.Item
import com.hunter.steady.friends.NewsBody
import com.hunter.steady.friends.Snapshot
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.TimeUnit

/** Google's side of waking the phone. Set up here rather than by a plugin, so the app builds without the file. */
object Firebase {
    @Synchronized fun ready(context: Context): Boolean {
        if (BuildConfig.FIREBASE_APP.isEmpty()) return false
        if (FirebaseApp.getApps(context).isEmpty()) FirebaseApp.initializeApp(context, FirebaseOptions.Builder().setProjectId(BuildConfig.FIREBASE_PROJECT).setGcmSenderId(BuildConfig.FIREBASE_SENDER)
            .setApplicationId(BuildConfig.FIREBASE_APP).setApiKey(BuildConfig.FIREBASE_KEY).build())
        return true
    }
}

/** Google passes on what's still sealed; it's opened here. */
class PushService : FirebaseMessagingService() {
    private val social get() = (application as SteadyApp).container.social
    override fun onNewToken(token: String) = social.newToken(token)
    // The phone may sleep again as soon as this returns.
    override fun onMessageReceived(message: RemoteMessage) { runBlocking { runCatching { withTimeoutOrNull(9500) { social.pushed(message.data) } } } }
    override fun onDeletedMessages() = FriendsWork.sendSoon(this)
}

/** Sends and fetches when Steady is closed: every 15 minutes where Google can't wake the phone, and after leaving the app. */
class FriendsWork(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result { val social = (applicationContext as SteadyApp).container.social; social.engine.load()
        return if (social.refreshQuietly() && runAttemptCount < 5) Result.retry() else Result.success() }
    companion object {
        private val online = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
        fun schedule(c: Context) { val often = if (BuildConfig.FIREBASE_APP.isEmpty() || (c.applicationContext as SteadyApp).container.social.prefs.value.token == null) 15L else 360L
            WorkManager.getInstance(c).enqueueUniquePeriodicWork("friends", ExistingPeriodicWorkPolicy.UPDATE, PeriodicWorkRequestBuilder<FriendsWork>(often, TimeUnit.MINUTES).setConstraints(online).build()) }
        fun sendSoon(c: Context) { WorkManager.getInstance(c).enqueueUniqueWork("friends-now", ExistingWorkPolicy.REPLACE, OneTimeWorkRequestBuilder<FriendsWork>().setInitialDelay(20, TimeUnit.SECONDS).setConstraints(online).setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 1, TimeUnit.MINUTES).build()) }
        fun cancel(c: Context) { WorkManager.getInstance(c).run { cancelUniqueWork("friends"); cancelUniqueWork("friends-now") } }
    }
}

/** Friends' notifications. One per conversation, with the last few messages in it. */
@SuppressLint("MissingPermission") // Every way in goes through post().
object FriendAlerts {
    private const val MESSAGES = "friend-messages"; private const val NUDGES = "friend-nudges"
    const val REPLY = "com.hunter.steady.REPLY"; const val READ = "com.hunter.steady.READ"; const val TEXT = "text"
    private const val ID = 5000

    private fun channels(c: Context) { val nm = c.getSystemService(NotificationManager::class.java); Reminders.channels(c)
        for ((id, name) in listOf(MESSAGES to "Messages from friends", NUDGES to "Nudges")) nm.createNotificationChannel(NotificationChannel(id, name, NotificationManager.IMPORTANCE_HIGH).apply { lockscreenVisibility = android.app.Notification.VISIBILITY_PRIVATE }) }
    private fun post(c: Context, tag: String, b: NotificationCompat.Builder) { if (Reminders.canPost(c)) runCatching { NotificationManagerCompat.from(c).notify(tag, ID, b.build()) } }
    private fun base(c: Context, channel: String, link: String): NotificationCompat.Builder { channels(c)
        val open = PendingIntent.getActivity(c, 0, Intent(c, SteadyActivity::class.java).setData(Uri.parse("steady://friends/$link")), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        return NotificationCompat.Builder(c, channel).setSmallIcon(R.drawable.ic_stat_steady).setContentIntent(open).setAutoCancel(true).setVisibility(NotificationCompat.VISIBILITY_PRIVATE) }
    private fun action(c: Context, what: String, chat: Chat) = Intent(c, FriendReplyReceiver::class.java).setAction(what).setData(Uri.parse("steady-chat://${chat.key}")).putExtra("person", chat.person).putExtra("group", chat.group)

    fun message(c: Context, chat: Chat, i: Item, name: String, group: String?, hide: Boolean, link: String) {
        val body = i.body ?: return; val nudge = i.category == "nudge"
        val words = if (hide) (if (nudge) "New nudge" else "New message") else body.text.ifBlank { "Photo 📷" }
        val before = NotificationManagerCompat.from(c).activeNotifications.firstOrNull { it.tag == chat.key }?.notification?.let(NotificationCompat.MessagingStyle::extractMessagingStyleFromNotification)
        // The push and the sync after it bring the same one.
        if (before?.messages?.any { it.timestamp == i.at && it.text == words || it.extras.getString("id") == i.id } == true) return
        val style = NotificationCompat.MessagingStyle(Person.Builder().setName("You").build()); before?.messages?.takeLast(6)?.forEach(style::addMessage)
        style.addMessage(NotificationCompat.MessagingStyle.Message(words, i.at, Person.Builder().setName(name).setKey(i.owner).build()).also { it.extras.putString("id", i.id) })
        if (group != null) style.setConversationTitle(group).setGroupConversation(true)
        val mutable = if (android.os.Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
        val b = base(c, if (nudge) NUDGES else MESSAGES, link).setStyle(style).setCategory(NotificationCompat.CATEGORY_MESSAGE).setWhen(i.at)
        // Someone else holding the phone shouldn't be able to answer from the lock screen.
        b.addAction(NotificationCompat.Action.Builder(0, "Reply", PendingIntent.getBroadcast(c, 0, action(c, REPLY, chat), mutable or PendingIntent.FLAG_UPDATE_CURRENT)).addRemoteInput(RemoteInput.Builder(TEXT).setLabel("Reply").build()).setAuthenticationRequired(true)
            .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_REPLY).setShowsUserInterface(false).build())
        b.addAction(NotificationCompat.Action.Builder(0, "Mark as read", PendingIntent.getBroadcast(c, 0, action(c, READ, chat), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)).setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_MARK_AS_READ).setShowsUserInterface(false).build())
        post(c, chat.key, b)
    }
    /** It came, but this phone couldn't open or fetch it yet. */
    fun unopened(c: Context, category: String, name: String?, item: String) = post(c, "item-$item", base(c, if (category == "nudge") NUDGES else MESSAGES, "messages").setContentTitle(name?.takeIf { it != "Someone" } ?: "Steady").setContentText(if (category == "nudge") "New nudge" else "New message"))
    fun news(c: Context, person: String, n: NewsBody) = post(c, "news-$person-${n.event}", base(c, Reminders.CH_FRIENDS, "friend/$person").setContentTitle(n.title).setContentText(n.body))
    fun friend(c: Context, person: String, name: String) = post(c, "friend-$person", base(c, Reminders.CH_FRIENDS, "friend/$person").setContentTitle("New friend").setContentText("You and $name are friends on Steady 🎉"))
    fun feedback(c: Context) = post(c, "feedback", base(c, Reminders.CH_FRIENDS, "news").setContentTitle("A reply to your feedback").setContentText("Tap to read it."))

    /** Take down a conversation's notification once it's been read, here or on another device. */
    fun read(c: Context, chat: Chat, s: Snapshot) { if (s.unread(chat) == 0) NotificationManagerCompat.from(c).cancel(chat.key, ID) }
    fun clear(c: Context) { NotificationManagerCompat.from(c).run { activeNotifications.filter { it.id == ID }.forEach { cancel(it.tag, ID) } } }
}

/** Answering, or marking as read, from the notification itself. */
class FriendReplyReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, intent: Intent) {
        val social = (c.applicationContext as SteadyApp).container.social; val chat = Chat(intent.getStringExtra("person"), intent.getStringExtra("group")); if (chat.person == null && chat.group == null) return
        val text = RemoteInput.getResultsFromIntent(intent)?.getCharSequence(FriendAlerts.TEXT)?.toString()?.trim(); val pending = goAsync()
        (c.applicationContext as SteadyApp).container.scope.launch { try {
            social.engine.load(); if (intent.action == FriendAlerts.REPLY && !text.isNullOrEmpty()) social.engine.send(chat, text, social.engine.myName, topic = "reply")
            social.engine.markRead(chat); FriendAlerts.read(c, chat, social.state.value)
            if (withTimeoutOrNull(8000) { social.refreshQuietly() } != false) FriendsWork.sendSoon(c)
        } finally { pending.finish() } }
    }
}
