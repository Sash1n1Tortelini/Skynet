package com.macedonga.visor.core.skynet

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeechTest {
    @Test
    fun bulgarianIsBulgarian() {
        assertEquals("bg", Speech.language("Пред теб има табела с надпис „Изход“."))
        assertEquals("bg", Speech.language("Къде е най-близката аптека? Щом завиеш наляво, ще я видиш."))
        assertEquals("bg", Speech.language("Да"))
    }

    @Test
    fun anyCyrillicIsBulgarianNeverRussian() {
        // Visor spoke these with the Russian voice. Skynet has no Russian: Cyrillic is Bulgarian.
        assertEquals("bg", Speech.language("Это вывеска магазина."))
    }

    @Test
    fun englishIsEnglish() {
        assertEquals("en", Speech.language("The sign says Exit."))
        assertEquals("en", Speech.language("ok"))
    }

    @Test
    fun mixedTextGoesByMostLetters() {
        assertEquals("bg", Speech.language("Пише Coca-Cola на етикета."))
        assertEquals("en", Speech.language("The street is called Витоша in Sofia."))
    }

    @Test
    fun noLettersIsNull() {
        assertNull(Speech.language(""))
        assertNull(Speech.language("12:45 — 3 €"))
    }

    @Test
    fun localeTags() {
        assertEquals("bg-BG", Speech.localeTag("bg"))
        assertEquals("en-US", Speech.localeTag("en"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun otherLanguagesAreRefused() {
        Speech.localeTag("ru")
    }

    @Test
    fun elevenLabsAddressIsRecognised() {
        assertTrue(Speech.isElevenLabs("https://api.elevenlabs.io/v1"))
        assertTrue(Speech.isElevenLabs(" https://api.elevenlabs.io/v1/ "))
        assertTrue(Speech.isElevenLabs("https://api.us.elevenlabs.io/v1"))
        assertFalse(Speech.isElevenLabs("https://api.openai.com/v1"))
        assertFalse(Speech.isElevenLabs("https://elevenlabs.io.evil.example/v1"))
        assertFalse(Speech.isElevenLabs("https://notelevenlabs.io/v1"))
        assertFalse(Speech.isElevenLabs("not a url"))
        assertFalse(Speech.isElevenLabs(""))
    }

    @Test
    fun elevenLabsSpeechUrl() {
        assertEquals(
            "https://api.elevenlabs.io/v1/text-to-speech/abc123?output_format=pcm_24000",
            Speech.elevenLabsSpeechUrl("https://api.elevenlabs.io/v1/", " abc123 "),
        )
        assertEquals(
            "https://api.elevenlabs.io/v1/text-to-speech/a%2Fb%20c?output_format=pcm_24000",
            Speech.elevenLabsSpeechUrl("https://api.elevenlabs.io/v1", "a/b c"),
        )
    }

    @Test
    fun languageCodeOnlyWhereTaken() {
        assertTrue(Speech.takesLanguageCode("eleven_flash_v2_5"))
        assertTrue(Speech.takesLanguageCode("eleven_v3"))
        assertFalse(Speech.takesLanguageCode("eleven_multilingual_v2"))
    }

    @Test
    fun voicesUrlIsV2() {
        assertEquals("https://api.elevenlabs.io/v2/voices?page_size=100", Speech.elevenLabsVoicesUrl("https://api.elevenlabs.io/v1"))
        assertEquals("https://api.elevenlabs.io/v2/voices?page_size=100", Speech.elevenLabsVoicesUrl(" https://api.elevenlabs.io/v1/ ", ""))
        assertEquals(
            "https://api.eu.residency.elevenlabs.io/v2/voices?page_size=100&next_page_token=a%2Bb%3D",
            Speech.elevenLabsVoicesUrl("https://api.eu.residency.elevenlabs.io/v1", "a+b="),
        )
    }

    @Test
    fun languagesAsElevenLabsNamesThem() {
        assertEquals("bg", Speech.languageCode("bg"))
        assertEquals("bg", Speech.languageCode("Bulgarian"))
        assertEquals("bg", Speech.languageCode(null, "bg-BG"))
        assertEquals("bg", Speech.languageCode("bul", "BG_bg"))
        assertEquals("en", Speech.languageCode("en", "en-US"))
        assertEquals("en", Speech.languageCode("English"))
        assertEquals("de", Speech.languageCode("de", "de-DE"))
        assertNull(Speech.languageCode(null, null))
        assertNull(Speech.languageCode("  "))
    }

    @Test
    fun bulgarianVoicesComeFirst() {
        val voices = listOf(
            Speech.Voice("1", "Adam", setOf("en")),
            Speech.Voice("2", "Мария", setOf("bg", "en")),
            Speech.Voice("3", "bella", setOf("en")),
            Speech.Voice("4", "Георги", setOf("bg")),
            Speech.Voice("2", "Мария again", setOf("bg")),
            Speech.Voice("", "no id"),
        )
        assertEquals(listOf("4", "2", "1", "3"), Speech.voiceOrder(voices).map { it.id })
    }

    @Test
    fun voiceDetailAndSearch() {
        val voice = Speech.Voice("xyz", "Maria", setOf("bg", "en"), listOf("bulgarian", "female", " ", "premade"))
        assertEquals("Bulgarian · female · premade", Speech.voiceDetail(voice))
        assertEquals("", Speech.voiceDetail(Speech.Voice("a", "A")))
        assertTrue(Speech.voiceMatches(voice, "bulg"))
        assertTrue(Speech.voiceMatches(voice, " MAR "))
        assertTrue(Speech.voiceMatches(voice, "xy"))
        assertTrue(Speech.voiceMatches(voice, ""))
        assertFalse(Speech.voiceMatches(voice, "german"))
    }

    @Test
    fun pcmIsLittleEndian() {
        val bytes = byteArrayOf(0x01, 0x00, 0xff.toByte(), 0x7f, 0x00, 0x80.toByte(), 0xff.toByte(), 0xff.toByte(), 0x42)
        assertArrayEquals(shortArrayOf(1, Short.MAX_VALUE, Short.MIN_VALUE, -1), Speech.pcm16le(bytes))
        assertEquals(0, Speech.pcm16le(ByteArray(0)).size)
    }
}
