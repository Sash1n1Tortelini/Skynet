package com.macedonga.visor.core.assistant

import com.macedonga.visor.core.assistant.mcp.ToolAction
import com.macedonga.visor.core.assistant.mcp.ToolResult
import com.macedonga.visor.core.skynet.Talks
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID
import org.json.JSONObject

/**
 * Skynet: the wearer's say over their conversation, for the question [turnId]: start a clean one, close it, or go back
 * to an earlier one. [log] tells the event log what was done.
 */
class TalkTools internal constructor(
    private val diary: Diary,
    private val turnId: String,
    private val log: (String) -> Unit,
) {

    val tools: List<Triple<String, String, JSONObject>> = listOf(
        Triple(
            NEW,
            "Start a new, clean conversation from this question on: the earlier exchanges no longer count, and the " +
                "next questions continue the new one. Use it when the wearer asks for a new conversation, to start " +
                "over, or to change the subject completely (\"нов разговор\", \"започни отначало\").",
            empty(),
        ),
        Triple(
            CLOSE,
            "Close this conversation: the wearer's next question starts a clean one, and the glasses stop listening " +
                "after your answer. Use it when they ask to stop, end or close the conversation (\"спри разговора\", " +
                "\"край на разговора\"). A plain thanks or goodbye is not this. They can come back to it later.",
            empty(),
        ),
        Triple(
            CONTINUE,
            "Go back to an earlier conversation and carry on with it: this question and the next ones join it, and " +
                "its last exchanges come back to you. Use it when the wearer asks to continue the last or previous " +
                "conversation, or the one about something (\"продължи разговора\", \"върни се на разговора за ...\").",
            JSONObject().put("type", "object").put(
                "properties",
                JSONObject().put(
                    "about",
                    JSONObject().put("type", "string").put(
                        "description",
                        "Words the wearer used for that conversation, in their language, e.g. \"пицата\"; empty for the last one.",
                    ),
                ),
            ),
        ),
    )

    /** Runs [name] when it is one of these tools; null for another. */
    fun run(name: String, input: JSONObject): Pair<ToolResult, ToolAction?>? = when (name) {
        NEW -> {
            val id = UUID.randomUUID().toString()
            diary.update(turnId) { it.copy(conversation = id) }
            diary.point(id)
            log("Skynet: a new conversation starts with this question")
            ToolResult("This question now starts a new conversation. Answer it as if nothing was said before.", false) to
                ToolAction(SERVER, "New conversation", true, kind = NEW)
        }
        CLOSE -> {
            diary.point(null)
            log("Skynet: conversation closed; the next question starts a new one")
            ToolResult(
                "Closed. The next question starts a new conversation; the wearer can say \"continue the last " +
                    "conversation\" to come back to this one. Say so in a few words.",
                false,
            ) to ToolAction(SERVER, "Close conversation", true, kind = CLOSE)
        }
        CONTINUE -> goBack(input.optString("about").trim())
        else -> null
    }

    private fun goBack(about: String): Pair<ToolResult, ToolAction?> {
        val here = diary.turn(turnId)?.conversation?.takeIf { it.isNotEmpty() }
        // "Carry on where we stopped" while this conversation is still open: nothing to go back to.
        if (about.isEmpty() && here != null && diary.past(here, before = turnId).isNotEmpty()) {
            return ToolResult("This question is already in the ongoing conversation, whose exchanges you have. Carry on with it.", false) to null
        }
        val earlier = earlier()
        val picked = Talks.pick(earlier.map { it.past }, about, except = here)
            ?: return ToolResult(
                (if (about.isEmpty()) "There is no earlier conversation." else "No earlier conversation matches \"$about\".") +
                    (earlier.filter { it.past.id != here }.take(LIST).takeIf { it.isNotEmpty() }
                        ?.joinToString("; ", " The latest are: ") { "${it.whenSaid} \"${it.title}\"" } ?: "") +
                    " Ask which one they mean.",
                true,
            ) to null
        val chosen = earlier.first { it.past.id == picked }
        diary.update(turnId) { it.copy(conversation = picked) }
        diary.point(picked)
        log("Skynet: back to the conversation of ${chosen.whenSaid}, \"${chosen.title}\"")
        val exchanges = diary.past(picked, before = turnId).map { it.question to it.answer }
        return ToolResult(
            "This question now continues the conversation of ${chosen.whenSaid} that began with \"${chosen.title}\". " +
                "Its last exchanges, oldest first:\n" + Talks.digest(exchanges),
            false,
        ) to ToolAction(SERVER, "Continue conversation", true, kind = CONTINUE, subject = chosen.title)
    }

    private class Earlier(val past: Talks.Past, val title: String, val whenSaid: String)

    /** The answered conversations outside Live AI, newest first. */
    private fun earlier(): List<Earlier> {
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        return diary.turns.value
            .filter { it.conversation.isNotEmpty() && it.source != TurnSource.LIVE_AI && it.answer.isNotBlank() && it.problem.isEmpty() }
            .groupBy { it.conversation }
            .map { (id, turns) ->
                val last = turns.maxOf { it.at }
                val time = Instant.ofEpochMilli(turns.minOf { it.at }).atZone(zone)
                val day = if (time.toLocalDate() == today) "" else time.format(DAY) + " "
                Earlier(
                    Talks.Past(id, last, turns.joinToString(" ") { it.question + " " + it.answer }),
                    Talks.title(turns.minBy { it.at }.question),
                    day + time.format(TIME),
                )
            }
            .sortedByDescending { it.past.lastAt }
    }

    internal companion object {
        const val NEW = "new_conversation"
        const val CLOSE = "close_conversation"
        const val CONTINUE = "continue_conversation"
        const val SERVER = "Conversation"
        const val LIST = 3

        // What the model is told of conversations, with these tools.
        const val PROMPT = " The earlier exchanges you are given are this conversation so far: it stays open while the " +
            "wearer keeps asking, also after a new \"Hey Meta\". They can start a clean one (new_conversation), close it " +
            "(close_conversation) or go back to an earlier one (continue_conversation)."

        private val TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm", Locale.ENGLISH)
        private val DAY: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)

        fun empty(): JSONObject = JSONObject().put("type", "object").put("properties", JSONObject())
    }
}
