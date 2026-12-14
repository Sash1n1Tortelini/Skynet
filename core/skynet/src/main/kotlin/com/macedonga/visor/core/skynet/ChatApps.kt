package com.macedonga.visor.core.skynet

/**
 * Skynet: the chat apps the wearer can call or write someone in. Android has no call or message API for them; each app
 * adds its own rows to the people it knows in the phone's contacts ("Free call", "Message"), and opening such a row
 * starts that call or opens that chat, as tapping it in the Contacts app does.
 */
enum class ChatApp(val label: String, private val said: List<String>, private val marks: List<String>) {
    WHATSAPP("WhatsApp", listOf("whatsapp", "whats app", "uatsap", "vatsap", "уатсап", "ватсап", "уотсап"), listOf("whatsapp")),
    VIBER("Viber", listOf("viber", "vayber", "вайбър", "вайбер"), listOf("viber")),
    MESSENGER("Messenger", listOf("messenger", "mesindzhar", "месинджър", "месенджър", "facebook", "фейсбук"), listOf("messenger", "orca", "mlite")),
    TELEGRAM("Telegram", listOf("telegram", "телеграм"), listOf("telegram")),
    SIGNAL("Signal", listOf("signal", "сигнал"), listOf("securesms", "signal")),
    ;

    /** Whether a contact row with this MIME type and account type is this app's. */
    fun owns(mime: String, account: String): Boolean {
        val m = mime.lowercase()
        val a = account.lowercase()
        // Telegram's package has "messenger" in it too: Messenger's rows are Facebook's.
        if (this == MESSENGER && "facebook" !in m && "facebook" !in a) return false
        return marks.any { it in m || it in a }
    }

    /** Whether the app installed as [pkg] and shown as [label] is this chat app. */
    fun runs(pkg: String, label: String): Boolean = owns(pkg, pkg) || of(label) == this

    companion object {
        /** The app the wearer or the model named, in English or Bulgarian; null for none of these. */
        fun of(name: String): ChatApp? {
            val n = name.trim().lowercase()
            if (n.isEmpty()) return null
            return entries.firstOrNull { app -> app.said.any { it in n } }
        }

        val names: List<String> get() = entries.map { it.label.lowercase() }
    }
}

/** What opening one of an app's contact rows does. */
enum class ChatRowKind { VOICE_CALL, VIDEO_CALL, MESSAGE }

/** One row an app added to a contact: its id in the contacts' data, its MIME type, account type, and the number or id it is for. */
data class ChatRow(val id: Long, val mime: String, val account: String, val target: String)

object ChatRows {
    /**
     * What [mime] opens, by the words apps use in their MIME types; null when it says nothing known. Not "voip": that
     * is in Viber's package name, and so in its message row too.
     */
    fun kind(mime: String): ChatRowKind? {
        val m = mime.lowercase().substringAfterLast('/')
        return when {
            "video" in m -> ChatRowKind.VIDEO_CALL
            "call" in m -> ChatRowKind.VOICE_CALL
            "message" in m || "chat" in m || "profile" in m || "contact" in m -> ChatRowKind.MESSAGE
            else -> null
        }
    }

    /**
     * The row of [app] among a contact's [rows] that does [kind]: the one for [number] when the contact has several
     * numbers in the app, and a free call before a paid one (Viber Out).
     */
    fun pick(app: ChatApp, kind: ChatRowKind, rows: List<ChatRow>, number: String): ChatRow? {
        val mine = rows.filter { app.owns(it.mime, it.account) && kind(it.mime) == kind }
        if (mine.isEmpty()) return null
        val wanted = tail(number)
        return mine.sortedWith(
            compareBy<ChatRow> { if (paid(it.mime)) 1 else 0 }
                .thenBy { if (wanted.isNotEmpty() && tail(it.target) == wanted) 0 else 1 },
        ).first()
    }

    /** The MIME types of [app]'s rows among [rows], for the log when none does what was asked. */
    fun seen(app: ChatApp, rows: List<ChatRow>): String =
        rows.filter { app.owns(it.mime, it.account) }.map { it.mime.substringAfterLast('/') }.distinct().joinToString(", ").ifEmpty { "none" }

    // Viber Out calls a phone line for money.
    private fun paid(mime: String) = "_out_" in mime.lowercase() || mime.lowercase().endsWith("_out")

    /** A number's last digits, which are the same however it is written. */
    fun tail(number: String): String = number.filter { it.isDigit() }.takeLast(9)
}

/**
 * A conversation a message can be sent into with the phone left alone: one in the phone's notifications, or one whose
 * reply was kept after its notification went. [ref] is the phone's own handle for it.
 */
data class ChatTarget<T>(val name: String, val app: String, val pkg: String, val group: Boolean, val ref: T)

object ChatTargets {
    /** What a name the wearer said finds among the conversations. */
    sealed interface Found<out T> {
        data class One<T>(val target: ChatTarget<T>) : Found<T>

        /** Several fit equally, or the name only sounds like these ([bySound]): the wearer says which, nothing is sent. */
        data class Ask<T>(val targets: List<ChatTarget<T>>, val bySound: Boolean) : Found<T>

        data object None : Found<Nothing>
    }

    /** Whether the app shown as [label], installed as [pkg], is the one the wearer called [said]; any app when they named none. */
    fun inApp(said: String, label: String, pkg: String): Boolean {
        if (said.isBlank()) return true
        ChatApp.of(said)?.let { return it.runs(pkg, label) }
        val s = Names.latin(said)
        return s.isNotEmpty() && s in Names.latin(label)
    }

    /**
     * The conversation [to] names among [all], in the app the wearer called [app] when they named one. A message goes
     * to a person, so nothing is picked on a name that only sounds alike, and the wearer chooses between two that fit.
     */
    fun <T> find(to: String, app: String, all: List<ChatTarget<T>>): Found<T> {
        val (fit, fits) = Names.best(to, all.filter { inApp(app, it.app, it.pkg) }) { it.name }
        if (fit == null) return Found.None
        if (fit == Names.Fit.SOUNDS) return Found.Ask(fits, bySound = true)
        fits.singleOrNull()?.let { return Found.One(it) }
        // "Ivan" is the person before a group named after him.
        fits.singleOrNull { !it.group }?.let { return Found.One(it) }
        return Found.Ask(fits, bySound = false)
    }
}
