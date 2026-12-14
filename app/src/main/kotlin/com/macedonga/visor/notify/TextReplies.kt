package com.macedonga.visor.notify

import android.app.Notification
import android.app.RemoteInput
import android.content.Context
import android.content.Intent
import android.os.Bundle
import com.macedonga.visor.log.EventLog
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject
import javax.inject.Singleton

/** Each chat's reply action, by the thread the glasses answer with, while its notification is up. */
@Singleton
class TextReplies @Inject constructor(private val log: EventLog) {
    private val byThread = ConcurrentHashMap<String, Pair<String, Notification.Action>>()
    // A reply sent and not yet seen taken: the app updates or removes its notification when it takes one.
    private val awaiting = ConcurrentHashMap<String, CompletableDeferred<Unit>>()

    /** Skynet: a chat's reply kept after its notification went, by that notification's [key]. */
    class Kept(
        val key: String, val pkg: String, val app: String, val name: String, val group: Boolean,
        val action: Notification.Action, val at: Long,
    )

    // Skynet: in memory only, oldest first. Which chat a reply writes into is inside the app's own PendingIntent,
    // which Visor cannot read: the name is the one its notification showed.
    private val kept = LinkedHashMap<String, Kept>()

    fun put(thread: String, key: String, action: Notification.Action) {
        byThread[thread] = key to action
    }

    /** The notification [key] is gone, and its reply with it. */
    fun remove(key: String) {
        touched(key)
        byThread.values.removeIf { it.first == key }
    }

    /** The app posted the notification [key] again. */
    fun touched(key: String) {
        byThread.forEach { (thread, entry) -> if (entry.first == key) awaiting.remove(thread)?.complete(Unit) }
    }

    /** Whether the app took the last reply sent in [thread] within [ms]. Firing its reply says nothing about that (#105). */
    suspend fun taken(thread: String, ms: Long): Boolean {
        val wait = awaiting[thread] ?: return true
        return withTimeoutOrNull(ms) { wait.await() } != null
    }

    fun has(thread: String) = byThread.containsKey(thread)

    /**
     * Skynet: a reply [action] on the notification [key]. An app may use one PendingIntent again for the next chat it
     * announces; a kept reply that shares it would then write to that other person, so it is dropped.
     */
    fun seen(key: String, action: Notification.Action) {
        val dropped = synchronized(kept) {
            val shared = kept.values.filter { it.key != key && it.action.actionIntent == action.actionIntent }
            shared.forEach { kept.remove(it.key) }
            shared
        }
        dropped.forEach { log.add("Messages: ${it.app} uses the reply kept for ${it.name} for another chat now; it is dropped") }
    }

    /** Skynet: keeps [action] as the way to write to [name] in [app] once the notification [key] has gone. */
    fun keep(key: String, pkg: String, app: String, name: String, group: Boolean, action: Notification.Action, now: Long) = synchronized(kept) {
        kept.remove(key)
        kept[key] = Kept(key, pkg, app, name, group, action, now)
        while (kept.size > MAX_KEPT) kept.remove(kept.keys.first())
    }

    /** Skynet: the kept replies not older than [KEEP_MS], newest first. */
    fun kept(now: Long): List<Kept> = synchronized(kept) {
        kept.values.removeIf { now - it.at > KEEP_MS }
        kept.values.toList().asReversed()
    }

    /** Skynet: forgets every kept reply: notifications were missed, so a kept one may have changed hands unseen. */
    fun forget() = synchronized(kept) { kept.clear() }

    /**
     * Skynet: sends [text] through the reply kept for the notification [key]; null when the app was handed it, else why
     * not. A reply that fails is forgotten: the app has closed it.
     */
    fun sendKept(context: Context, key: String, text: String, now: Long): String? {
        val entry = kept(now).firstOrNull { it.key == key } ?: return "that notification is gone"
        val age = (now - entry.at) / 60_000
        val why = send(context, entry.action, text)
        if (why == null) {
            log.add("Messages: handed a message for ${entry.name} to ${entry.app} through the reply kept from its notification, $age min old")
            return null
        }
        synchronized(kept) { kept.remove(key) }
        log.add("Messages: the reply ${entry.app} gave for ${entry.name}, kept $age min, no longer works: $why")
        return "${entry.app} has closed the reply it gave ($why)"
    }

    /** The reply action of the notification [key], while it is up. */
    fun byKey(key: String): Notification.Action? = byThread.values.firstOrNull { it.first == key }?.second

    /** Sends [text] in [thread] through the app's reply; null when it went, else why not. */
    fun reply(context: Context, thread: String, text: String): String? {
        val action = byThread[thread]?.second ?: return "No reply in that conversation"
        awaiting[thread] = CompletableDeferred()
        return send(context, action, text)
    }

    /** Sends [text] through [action]; null when it went, else why not. */
    fun send(context: Context, action: Notification.Action, text: String): String? {
        val inputs = action.remoteInputs ?: return "The app gives no reply field"
        val results = Bundle().apply { inputs.forEach { putCharSequence(it.resultKey, text) } }
        val fill = Intent()
        RemoteInput.addResultsToIntent(inputs, fill, results)
        return runCatching { action.actionIntent.send(context, 0, fill) }.exceptionOrNull()?.let { it.message ?: it.toString() }
    }

    private companion object {
        // Skynet: the chats kept, and for how long: an old reply is more likely closed by its app.
        const val MAX_KEPT = 60
        const val KEEP_MS = 3 * 24 * 60 * 60 * 1000L
    }
}
