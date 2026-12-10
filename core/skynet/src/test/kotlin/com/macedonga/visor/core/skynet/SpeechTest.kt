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
    fun pcmIsLittleEndian() {
        val bytes = byteArrayOf(0x01, 0x00, 0xff.toByte(), 0x7f, 0x00, 0x80.toByte(), 0xff.toByte(), 0xff.toByte(), 0x42)
        assertArrayEquals(shortArrayOf(1, Short.MAX_VALUE, Short.MIN_VALUE, -1), Speech.pcm16le(bytes))
        assertEquals(0, Speech.pcm16le(ByteArray(0)).size)
    }
}
