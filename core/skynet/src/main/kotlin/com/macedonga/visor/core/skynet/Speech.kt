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

    /** Little-endian 16-bit PCM as samples; an odd last byte is dropped. */
    fun pcm16le(bytes: ByteArray): ShortArray =
        ShortArray(bytes.size / 2) { i -> ((bytes[2 * i].toInt() and 0xff) or (bytes[2 * i + 1].toInt() shl 8)).toShort() }
}
