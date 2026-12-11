package com.macedonga.visor.core.skynet

import java.net.URI

/** Skynet's speech rules: it speaks Bulgarian and English only, and ElevenLabs can be its voice. */
object Speech {
    /** The languages Skynet hears and speaks, first the one it falls back to. */
    val LANGUAGES = listOf("bg", "en")

    /**
     * The language [text] is in: "bg" when most of its letters are Cyrillic, else "en". A Bulgarian answer that names
     * a brand stays Bulgarian; an English one with a Bulgarian word stays English. Null without any letter.
     */
    fun language(text: String): String? {
        var cyrillic = 0
        var latin = 0
        text.codePoints().forEach { c ->
            if (!Character.isLetter(c)) return@forEach
            when (Character.UnicodeScript.of(c)) {
                Character.UnicodeScript.CYRILLIC -> cyrillic++
                Character.UnicodeScript.LATIN -> latin++
                else -> Unit
            }
        }
        return when {
            cyrillic == 0 && latin == 0 -> null
            cyrillic >= latin -> "bg"
            else -> "en"
        }
    }

    /** The BCP 47 tag the phone's voice takes for one of [LANGUAGES]. */
    fun localeTag(language: String): String = when (language) {
        "bg" -> "bg-BG"
        "en" -> "en-US"
        else -> throw IllegalArgumentException("Skynet speaks only ${LANGUAGES.joinToString()}, not $language")
    }

    const val ELEVENLABS_BASE_URL = "https://api.elevenlabs.io/v1"
    const val ELEVENLABS_RATE = 24_000

    /** The speech address is ElevenLabs', which has its own API, not OpenAI's. */
    fun isElevenLabs(baseUrl: String): Boolean {
        val host = runCatching { URI(baseUrl.trim()).host }.getOrNull()?.lowercase() ?: return false
        return host == "elevenlabs.io" || host.endsWith(".elevenlabs.io")
    }

    /** POST address for [voiceId]'s speech as raw 16-bit PCM at [ELEVENLABS_RATE]. */
    fun elevenLabsSpeechUrl(baseUrl: String, voiceId: String): String {
        val voice = java.net.URLEncoder.encode(voiceId.trim(), "UTF-8").replace("+", "%20")
        return "${baseUrl.trim().trimEnd('/')}/text-to-speech/$voice?output_format=pcm_$ELEVENLABS_RATE"
    }

    /** Whether [model] takes language_code: multilingual_v2 refuses it, the others take it. */
    fun takesLanguageCode(model: String): Boolean = !model.contains("multilingual_v2")

    /** At most this many pages of 100 voices are listed. */
    const val VOICE_PAGES = 10

    /** GET address for a page of the account's voices: v2, since v1's list is deprecated and stops at 500 voices. */
    fun elevenLabsVoicesUrl(baseUrl: String, pageToken: String? = null): String {
        val uri = URI(baseUrl.trim())
        val page = pageToken?.takeIf { it.isNotBlank() }?.let { "&next_page_token=" + java.net.URLEncoder.encode(it, "UTF-8") }.orEmpty()
        return "${uri.scheme}://${uri.rawAuthority}/v2/voices?page_size=100$page"
    }

    /** A voice to pick: [languages] as ISO 639-1 codes, [traits] such as its accent, gender and kind. */
    data class Voice(val id: String, val name: String, val languages: Set<String> = emptySet(), val traits: List<String> = emptyList())

    /** A language as ElevenLabs names it ("bg", "bul", "Bulgarian", or a locale such as "bg-BG"), as ISO 639-1. */
    fun languageCode(language: String?, locale: String? = null): String? {
        val words = listOfNotNull(language, locale).map { it.trim().lowercase() }.filter { it.isNotEmpty() }
        if (words.any { it == "bulgarian" || it == "bul" || it.substringBefore('-').substringBefore('_') == "bg" }) return "bg"
        if (words.any { it == "english" || it == "eng" || it.substringBefore('-').substringBefore('_') == "en" }) return "en"
        return words.firstOrNull()?.substringBefore('-')?.substringBefore('_')?.takeIf { it.length == 2 }
    }

    /** The picker's order: voices that speak Bulgarian first, then by name; each voice once. */
    fun voiceOrder(voices: List<Voice>): List<Voice> = voices.filter { it.id.isNotBlank() }.distinctBy { it.id }
        .sortedWith(compareByDescending<Voice> { "bg" in it.languages }.thenBy { it.name.lowercase() }.thenBy { it.id })

    /** The line under a voice's name: "Bulgarian · female · premade". */
    fun voiceDetail(voice: Voice): String =
        (listOfNotNull("Bulgarian".takeIf { "bg" in voice.languages }) + voice.traits.map { it.trim() }.filter { it.isNotEmpty() })
            .distinctBy { it.lowercase() }.joinToString(" · ")

    // --- Hearing: ElevenLabs speech-to-text ---------------------------------------------------------------------

    /** Speech-to-text models, best first; a refused one gives way to the next. */
    val SCRIBE_MODELS = listOf("scribe_v3", "scribe_v2", "scribe_v1")

    /**
     * How long a question's transcription may take before the glasses' own words are used: 5 s, and half a second more
     * for each second of the question, up to 10 s. A sentence can need a second pass, when Bulgarian is taken for
     * Russian or Macedonian, and its upload takes longer on mobile data.
     */
    fun hearWaitMs(audioMs: Long): Long = (5_000L + audioMs.coerceAtLeast(0) / 2).coerceAtMost(10_000L)

    /** A 16 kHz, 16-bit mono WAV's length in milliseconds, past its 44-byte header. */
    fun wavMs(bytes: Int): Long = ((bytes - 44).coerceAtLeast(0) / 32).toLong()

    /**
     * The model's note on the wearer's languages, in place of Visor's "The glasses are set to ...": Skynet hears Bulgarian
     * and English whatever the glasses are set to, so an answer never sends the wearer to a language setting. [heard] is
     * the question's language, "bg" or "en".
     */
    fun languagePrompt(heard: String): String =
        " The wearer speaks Bulgarian and English; this question was heard as ${if (heard == "bg") "Bulgarian" else "English"}." +
            " Answer in the language of the question. Words that make no sense were most likely Bulgarian misheard as" +
            " English: say in one short Bulgarian sentence that you did not catch it and ask them to say it again." +
            " Never mention a language setting."

    /** Skynet hears the questions itself while it is on and the speech service is ElevenLabs with a key. */
    fun hears(enabled: Boolean, baseUrl: String, apiKey: String): Boolean = enabled && apiKey.isNotBlank() && isElevenLabs(baseUrl)

    /** POST address for speech-to-text. */
    fun elevenLabsHearUrl(baseUrl: String): String = "${baseUrl.trim().trimEnd('/')}/speech-to-text"

    /** The language ElevenLabs detected ("bul", "eng", "bg"...), when it is one of [LANGUAGES]; else null. */
    fun heardLanguage(detected: String?): String? = languageCode(detected)?.takeIf { it in LANGUAGES }

    // Languages Bulgarian is taken for, written in Cyrillic as it is.
    private val CYRILLIC_LANGUAGES = setOf("ru", "rus", "uk", "ukr", "mk", "mkd", "sr", "srp", "be", "bel")

    /**
     * Detected as neither Bulgarian nor English: the language to transcribe it again in. The words' script says it
     * (Cyrillic is Bulgarian here, Latin English), else the detected language's own script.
     */
    fun retryLanguage(detected: String?, text: String): String =
        language(text) ?: if (detected?.trim()?.lowercase() in CYRILLIC_LANGUAGES) "bg" else "en"

    // Bulgarian ways of asking about what the wearer sees; the English ones are Visor's.
    private val VISUAL_BG = listOf(
        "виж", "виждаш", "виждам", "гледам", "погледни", "погледнете", "прочети", "прочетете", "какво пише",
        "опиши", "опишете", "какво е това", "какво е онова", "какво е тук", "пред мен", "пред себе си", "снимай",
        "снимка", "снимката", "преведи това", "колко струва това", "какво държа", "разпознай",
    )
    private val VISUAL_BG_RE = Regex("(?<!\\p{L})(" + VISUAL_BG.joinToString("|") { Regex.escape(it) } + ")(?!\\p{L})")

    /** A Bulgarian question about what the wearer is looking at. */
    fun soundsVisual(text: String): Boolean = VISUAL_BG_RE.containsMatchIn(text.lowercase())

    /** Whether [query] finds [voice] by name, id or detail. */
    fun voiceMatches(voice: Voice, query: String): Boolean {
        val needle = query.trim().lowercase()
        return needle.isEmpty() || needle in voice.name.lowercase() || needle in voice.id.lowercase() || needle in voiceDetail(voice).lowercase()
    }

    /** Little-endian 16-bit PCM as samples; an odd last byte is dropped. */
    fun pcm16le(bytes: ByteArray): ShortArray =
        ShortArray(bytes.size / 2) { i -> ((bytes[2 * i].toInt() and 0xff) or (bytes[2 * i + 1].toInt() shl 8)).toShort() }

    /**
     * Interleaved 16-bit PCM at [rate] Hz in [channels] channels as 16 kHz mono: the channels averaged, then a whole
     * multiple of 16 kHz averaged in groups and any other rate interpolated. A phone's Opus decoder may give 48 kHz,
     * as asked, or the stream's own 16 kHz; taking one for the other makes the voice three times too fast or slow.
     */
    fun to16k(pcm: ShortArray, rate: Int, channels: Int = 1): ShortArray {
        val ch = channels.coerceAtLeast(1)
        val mono = if (ch == 1) pcm else ShortArray(pcm.size / ch) { i -> ((0 until ch).sumOf { pcm[i * ch + it].toInt() } / ch).toShort() }
        if (rate <= 0 || rate == HEAR_RATE) return mono
        if (rate % HEAR_RATE == 0) {
            val k = rate / HEAR_RATE
            return ShortArray(mono.size / k) { i -> ((0 until k).sumOf { mono[i * k + it].toInt() } / k).toShort() }
        }
        val n = (mono.size.toLong() * HEAR_RATE / rate).toInt()
        return ShortArray(n) { i ->
            val at = i.toDouble() * rate / HEAR_RATE
            val j = at.toInt().coerceAtMost(mono.size - 1)
            val next = mono[(j + 1).coerceAtMost(mono.size - 1)]
            (mono[j] + (next - mono[j]) * (at - j)).toInt().toShort()
        }
    }

    /** The rate questions are heard at, and sent to speech-to-text at. */
    const val HEAR_RATE = 16_000

    /** A question's loudest sample, 0 to 32768: near 0 is silence, which speech-to-text hears as nothing. */
    fun peak(pcm: ShortArray): Int = pcm.maxOfOrNull { kotlin.math.abs(it.toInt()) } ?: 0

    // Words that only wake the glasses, in either language and as speech-to-text spells them, misheard ones included.
    private val WAKE_WORDS = setOf(
        "hey", "hi", "ok", "okay", "meta", "mata", "metta", "matta", "meda", "beta",
        "хей", "хэй", "хай", "эй", "мета", "мэта", "метта", "мэтта", "вета", "бета", "бэта", "меда",
    )

    // A wake phrase at the start of what speech-to-text heard, with the punctuation after it.
    private val WAKE_START = Regex(
        "^((hey|hi|ok|okay)[ ,]+)?(meta|mata|metta|matta|meda|beta)[ ,.!?]+|^(хей|хэй|хай|эй)([ ,]+(мета|мэта|метта|мэтта|вета|бета|бэта|меда))?[ ,.!?]+|" +
            "^(мета|мэта|метта|мэтта|вета|бета|бэта)[ ,.!?]+",
        RegexOption.IGNORE_CASE,
    )

    /** [text] without the wake phrases it starts with, however many times it was said: "Хей, Мета! Хей, Мета! Как е..." */
    fun withoutWake(text: String): String {
        var rest = text.trim()
        while (true) {
            val next = rest.replaceFirst(WAKE_START, "").trim()
            if (next == rest) return rest
            rest = next
        }
    }

    private fun words(text: String): List<String> =
        text.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() && it !in WAKE_WORDS }

    /**
     * Whether the glasses' own transcript and what speech-to-text heard are the same question: most of their words
     * shared, wake words left out. True when either has no words to compare. "hey meta what is the weather like today"
     * and "What is the weather like today?" are; "text" and "Thanks." are not.
     */
    fun sameQuestion(glasses: String, heard: String): Boolean {
        val a = words(glasses)
        val b = words(heard)
        if (a.isEmpty() || b.isEmpty()) return true
        val left = b.toMutableList()
        val shared = a.count { left.remove(it) }
        return shared * 2 >= maxOf(a.size, b.size)
    }

    // Asking for a longer think, in either language, anywhere in the question.
    private val THINK_HARDER = Regex(
        "\\b(think (a bit )?(harder|hard|carefully|deeply|longer|it through|it over)|take your time)\\b|" +
            "(помисли|помислете|обмисли|обмислете)( си)?( малко)?( по)? (добре|внимателно|повече|по-дълго|по-добре|сериозно|хубаво|задълбочено)|" +
            "не бързай|отдели си време",
        RegexOption.IGNORE_CASE,
    )

    /**
     * Whether the wearer asks for a longer think on this question: "think harder", "take your time", "помисли добре",
     * "не бързай". The words stay in the question; the model reads them too.
     */
    fun thinkHarder(question: String): Boolean = THINK_HARDER.containsMatchIn(question.lowercase())

    /**
     * How loud audio is, for the event log: its peak, the share of samples at full scale, and its average loudness.
     * Speech close to a microphone sits around -30 to -15 dBFS and is almost never at full scale.
     */
    fun level(pcm: ShortArray): String {
        if (pcm.isEmpty()) return "no samples"
        val clipped = pcm.count { it >= Short.MAX_VALUE || it <= -Short.MAX_VALUE }
        val rms = kotlin.math.sqrt(pcm.sumOf { it.toDouble() * it } / pcm.size)
        val dbfs = if (rms < 1) -96.0 else 20 * kotlin.math.log10(rms / 32768.0)
        return "peak ${peak(pcm)} of 32768, %.1f%% at full scale, loudness %.0f dBFS".format(java.util.Locale.ROOT, clipped * 100.0 / pcm.size, dbfs)
    }
}
