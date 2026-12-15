package com.macedonga.visor.core.skynet

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Skynet's dictaphone, the parts free of Android: the headers that keep a recording playable up to its last frame, and
 * the transcript and notes made of it afterwards.
 */
object Meeting {
    /** The rate a meeting is recorded at: what the glasses' microphone gives as a Bluetooth headset. */
    const val RATE = 16_000

    /**
     * The longest one recording runs. The glasses' microphones reach the phone as a Bluetooth headset in a call, which
     * empties the glasses in a few hours: a recording nobody stops would otherwise run until they are flat.
     */
    const val MAX_MS = 2 * 60 * 60_000L

    /** Notes are written in Bulgarian for a meeting in Bulgarian, else in English. */
    fun language(detected: String?): String = if (Speech.languageCode(detected) == "bg") "bg" else "en"

    // ADTS's sampling frequency indexes, in order.
    private val RATES = intArrayOf(96_000, 88_200, 64_000, 48_000, 44_100, 32_000, 24_000, 22_050, 16_000, 12_000, 11_025, 8_000, 7_350)

    /**
     * The 7-byte ADTS header of one AAC-LC frame of [payload] bytes at [rate] Hz and [channels] channels, without a
     * CRC. Each frame carries its own, so a recording cut short by a crash still plays up to its last whole frame.
     */
    fun adts(payload: Int, rate: Int = RATE, channels: Int = 1): ByteArray {
        val index = RATES.indexOf(rate)
        require(index >= 0) { "ADTS has no index for $rate Hz" }
        require(channels in 1..7) { "ADTS holds 1 to 7 channels, not $channels" }
        val length = payload + ADTS_HEADER
        require(payload >= 0 && length < 1 shl 13) { "an ADTS frame holds at most ${(1 shl 13) - 1 - ADTS_HEADER} bytes, not $payload" }
        // AAC LC is audio object type 2; ADTS writes it less one.
        val profile = 1
        return byteArrayOf(
            0xFF.toByte(),
            // The rest of the sync word, MPEG-4, layer 0, no CRC.
            0xF1.toByte(),
            ((profile shl 6) or (index shl 2) or (channels shr 2)).toByte(),
            (((channels and 3) shl 6) or (length shr 11)).toByte(),
            ((length shr 3) and 0xFF).toByte(),
            (((length and 7) shl 5) or 0x1F).toByte(),
            // The buffer fullness's last bits (variable rate), and one raw data block.
            0xFC.toByte(),
        )
    }

    const val ADTS_HEADER = 7

    /** One item of speech-to-text's words: a word, a space or a sound, when it starts in seconds, and whose voice it is. */
    data class Word(val text: String, val start: Double?, val speaker: String?, val type: String = "word")

    /** What one voice said with no other between, from [start] seconds into the recording; [speaker] counts from 1. */
    data class Said(val speaker: Int?, val start: Double, val text: String)

    /**
     * [words] as turns of speech: a new one where the voice changes, and where one voice has gone on for a while and
     * ends a sentence, so a long stretch reads in paragraphs. Sounds such as (laughter) are left out.
     */
    fun turns(words: List<Word>): List<Said> {
        val out = ArrayList<Said>()
        val text = StringBuilder()
        var speaker: Int? = null
        var start = 0.0
        var open = false
        fun close() {
            val said = text.toString().replace(SPACES, " ").trim()
            if (open && said.isNotEmpty()) out += Said(speaker, start, said)
            text.setLength(0)
            open = false
        }
        for (word in words) {
            when (word.type) {
                "audio_event" -> continue
                "spacing" -> {
                    if (open) text.append(word.text)
                    continue
                }
            }
            val who = speakerNumber(word.speaker)
            val at = word.start
            if (open && who != speaker) close()
            if (open && at != null && at - start >= PARAGRAPH_S && text.trimEnd().lastOrNull() in SENTENCE_ENDS) close()
            if (!open) {
                speaker = who
                start = at ?: start
                open = true
            }
            text.append(word.text)
        }
        close()
        return out
    }

    /** "speaker_0" as 1, "speaker_1" as 2; null for none. */
    fun speakerNumber(id: String?): Int? = id?.substringAfterLast('_')?.toIntOrNull()?.takeIf { it >= 0 }?.plus(1)

    /** [seconds] as m:ss, or as h:mm:ss from an hour on. */
    fun clock(seconds: Double): String {
        val s = seconds.toLong().coerceAtLeast(0)
        val h = s / 3600
        val m = s % 3600 / 60
        val r = s % 60
        return if (h > 0) String.format(Locale.ROOT, "%d:%02d:%02d", h, m, r) else String.format(Locale.ROOT, "%d:%02d", m, r)
    }

    /**
     * [said] as the transcript's text: a paragraph to each turn, "[m:ss] Speaker 2: words", the speaker named in
     * [language] ("bg" or "en"), and only when speech-to-text told more than one voice apart.
     */
    fun transcript(said: List<Said>, language: String): String {
        val who = if (language == "bg") "Говорител" else "Speaker"
        val voices = said.mapNotNull { it.speaker }.distinct().size
        return said.joinToString("\n\n") { s ->
            val name = if (voices > 1 && s.speaker != null) "$who ${s.speaker}: " else ""
            "[${clock(s.start)}] $name${s.text}"
        }
    }

    /** What the model is told to make of a meeting's transcript, the user message, in [language] ("bg" or "en"). */
    fun notesPrompt(language: String): String {
        val name = if (language == "bg") "Bulgarian" else "English"
        return "You take the notes of a meeting that the wearer of smart glasses recorded. The user message is its " +
            "transcript, made by speech-to-text: each paragraph starts with its time from the start of the recording and, " +
            "when voices were told apart, a speaker number. A number stands for a voice, not a person, and one person can " +
            "get two; use the names people call each other instead when it is clear who is who. Write the notes in $name, " +
            "headings too. The first line is a title for the meeting of at most eight words, alone on its line. Then, each " +
            "under its heading on a line of its own: a summary of three to six sentences, the decisions, the action items " +
            "(who does what, and by when when that was said), and the open questions. Leave out a heading with nothing " +
            "under it. Use only what the transcript says, and say \"unclear\" rather than guess at a word speech-to-text " +
            "got wrong. Plain text: \"- \" before each point, no other markup. If the recording holds no conversation, say " +
            "that in one line instead."
    }

    /** The notes' title, their first line without markup; null when they have none. */
    fun titleOf(notes: String): String? =
        notes.lineSequence().map { it.trim().trim('#', '*', '_', ' ').trim() }.firstOrNull { it.isNotEmpty() }?.take(TITLE_MAX)

    /** The notes below their title. */
    fun bodyOf(notes: String): String {
        val lines = notes.trim().lines()
        val first = lines.indexOfFirst { it.isNotBlank() }
        return if (first < 0) "" else lines.drop(first + 1).joinToString("\n").trim()
    }

    /** "2026-12-11 19-45", for a file's name; the time the recording started, in [zone]. */
    fun stamp(startMs: Long, zone: ZoneId): String = STAMP.format(Instant.ofEpochMilli(startMs).atZone(zone))

    /**
     * One text file of a meeting, to keep or send: its [title], when it was and how long, the [notes], then the
     * [transcript]. Headings in [language].
     */
    fun document(title: String, startMs: Long, durationMs: Long, zone: ZoneId, language: String, notes: String, transcript: String): String {
        val bg = language == "bg"
        val whenText = WHEN.format(Instant.ofEpochMilli(startMs).atZone(zone)) + " · " + clock(durationMs / 1000.0)
        return buildString {
            append(title.ifBlank { if (bg) "Среща" else "Meeting" }).append('\n')
            append(whenText).append("\n\n")
            if (notes.isNotBlank()) append(notes.trim()).append("\n\n")
            if (transcript.isNotBlank()) {
                append(if (bg) "Запис" else "Transcript").append("\n\n")
                append(transcript.trim()).append('\n')
            }
        }
    }

    // A long stretch of one voice gets a new paragraph at the end of a sentence after this many seconds.
    private const val PARAGRAPH_S = 60.0
    private const val TITLE_MAX = 80
    private val SENTENCE_ENDS = setOf('.', '?', '!', '…')
    private val SPACES = Regex("\\s+")
    private val STAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd HH-mm", Locale.ROOT)
    private val WHEN = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.ROOT)
}
