package com.macedonga.visor.core.skynet

/**
 * Skynet: conversations the wearer steers. One stays open while questions come within the memory window of each
 * other, whether they start with "Hey Meta" or follow an answer. The wearer can close it, start a clean one, or go
 * back to an earlier one, by voice or from the phone.
 */
object Talks {

    /** Where the wearer last pointed, at [at]: back to [conversation], or (null) to a clean start. */
    data class Pointer(val conversation: String?, val at: Long)

    /** The last question asked outside Live AI: its [conversation] and when. */
    data class Last(val conversation: String, val at: Long)

    /** An earlier conversation, for finding the one the wearer means: its [id], its last question's time and its words. */
    data class Past(val id: String, val lastAt: Long, val text: String)

    /**
     * The conversation a question asked [at] continues, or null for a new one. A pointer set since the last question
     * decides: a clean start, or the conversation picked while [at] is within [windowMs] of when it was picked.
     * Otherwise the last conversation, while [at] is within [windowMs] of its last question.
     */
    fun open(last: Last?, pointer: Pointer?, at: Long, windowMs: Long): String? {
        if (pointer != null && (last == null || pointer.at >= last.at)) {
            return pointer.conversation?.takeIf { at - pointer.at <= windowMs }
        }
        if (last == null) return null
        return last.conversation.takeIf { at - last.at in 0..windowMs }
    }

    /**
     * The earlier conversation the wearer means by [about], words from it in any form: the one with the most of them,
     * the newest of those. With [about] blank (or only words like "conversation"), the newest. Never [except], the one
     * they are in. Null when none matches.
     */
    fun pick(past: List<Past>, about: String, except: String?): String? {
        val others = past.filter { it.id != except }.sortedByDescending { it.lastAt }
        val wanted = stems(about)
        if (wanted.isEmpty()) return others.firstOrNull()?.id
        // maxByOrNull keeps the first of equals: the newest.
        return others.map { it to (stems(it.text) intersect wanted).size }.filter { it.second > 0 }.maxByOrNull { it.second }?.first?.id
    }

    /**
     * The words of [text] that tell conversations apart, cut to their first four letters so that Bulgarian and
     * English endings do not matter ("времето" and "време" are both "врем").
     */
    fun stems(text: String): Set<String> = text.lowercase()
        .split(Regex("[^\\p{L}\\p{N}]+"))
        .filter { it.length >= 3 && it !in COMMON }
        .map { it.take(STEM) }
        .toSet()

    /**
     * [exchanges] (question to answer, oldest first) as text for the model, the latest of them within [maxChars]:
     * what it is told of a conversation it goes back to.
     */
    fun digest(exchanges: List<Pair<String, String>>, maxChars: Int = DIGEST_CHARS): String {
        val kept = ArrayDeque<String>()
        var size = 0
        for ((q, a) in exchanges.asReversed()) {
            val one = "Q: ${q.trim()}\nA: ${a.trim()}"
            if (kept.isNotEmpty() && size + one.length > maxChars) break
            kept.addFirst(one.take(maxChars))
            size += one.length
        }
        return kept.joinToString("\n")
    }

    /** A conversation's first question, short enough to name it by. */
    fun title(question: String): String {
        val q = question.trim().replace(Regex("\\s+"), " ")
        return if (q.length <= TITLE_CHARS) q else q.take(TITLE_CHARS).trimEnd() + "…"
    }

    private const val STEM = 4
    private const val DIGEST_CHARS = 2_500
    private const val TITLE_CHARS = 60

    // Words that name a conversation rather than what it was about, and the most common little words.
    private val COMMON = setOf(
        "the", "and", "for", "with", "about", "that", "this", "what", "was", "were", "our", "your", "you", "from",
        "last", "previous", "earlier", "before", "conversation", "conversations", "chat", "talk", "talked", "continue",
        "back", "where", "left", "off", "one", "had", "have", "let", "lets", "again",
        "за", "на", "от", "по", "как", "какво", "което", "който", "това", "тази", "този", "беше", "бяха", "със", "към",
        "разговор", "разговора", "разговорът", "разговори", "предишния", "предишният", "последния", "последният",
        "продължи", "продължим", "продължаваме", "върни", "върнем", "отново", "пак", "където", "спряхме", "говорихме",
        "нашия", "нашият", "моля", "хайде", "нека",
    )
}
