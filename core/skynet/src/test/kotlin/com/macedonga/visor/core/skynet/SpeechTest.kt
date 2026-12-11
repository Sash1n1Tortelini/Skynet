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
    fun hearsOnlyWithElevenLabsAndAKey() {
        assertTrue(Speech.hears(true, "https://api.elevenlabs.io/v1", "key"))
        assertFalse(Speech.hears(false, "https://api.elevenlabs.io/v1", "key"))
        assertFalse(Speech.hears(true, "https://api.elevenlabs.io/v1", " "))
        assertFalse(Speech.hears(true, "https://api.openai.com/v1", "key"))
        assertEquals("https://api.elevenlabs.io/v1/speech-to-text", Speech.elevenLabsHearUrl("https://api.elevenlabs.io/v1/"))
    }

    @Test
    fun onlyBulgarianAndEnglishAreHeard() {
        assertEquals("bg", Speech.heardLanguage("bul"))
        assertEquals("bg", Speech.heardLanguage("bg"))
        assertEquals("en", Speech.heardLanguage("eng"))
        assertEquals("en", Speech.heardLanguage("en"))
        assertNull(Speech.heardLanguage("rus"))
        assertNull(Speech.heardLanguage("deu"))
        assertNull(Speech.heardLanguage(null))
    }

    @Test
    fun anythingElseIsHeardAgainAsBulgarianOrEnglish() {
        // Bulgarian taken for Russian or Macedonian comes back in Cyrillic: Bulgarian.
        assertEquals("bg", Speech.retryLanguage("rus", "Какво виждам пред себе си?"))
        assertEquals("bg", Speech.retryLanguage("mkd", ""))
        // English with an accent taken for German comes back in Latin letters: English.
        assertEquals("en", Speech.retryLanguage("deu", "What am I looking at?"))
        assertEquals("en", Speech.retryLanguage(null, ""))
    }

    @Test
    fun bulgarianPhotoQuestions() {
        assertTrue(Speech.soundsVisual("Хей, Мета, какво виждам?"))
        assertTrue(Speech.soundsVisual("Прочети ми какво пише тук"))
        assertTrue(Speech.soundsVisual("Какво е това пред мен?"))
        assertTrue(Speech.soundsVisual("Опиши сцената"))
        assertFalse(Speech.soundsVisual("Колко е часът?"))
        // Whole words only, and no photo for an ordinary question.
        assertFalse(Speech.soundsVisual("Каква е прогнозата за времето утре?"))
        assertFalse(Speech.soundsVisual("What am I looking at?"))
    }

    @Test
    fun pcmIsLittleEndian() {
        val bytes = byteArrayOf(0x01, 0x00, 0xff.toByte(), 0x7f, 0x00, 0x80.toByte(), 0xff.toByte(), 0xff.toByte(), 0x42)
        assertArrayEquals(shortArrayOf(1, Short.MAX_VALUE, Short.MIN_VALUE, -1), Speech.pcm16le(bytes))
        assertEquals(0, Speech.pcm16le(ByteArray(0)).size)
    }

    @Test
    fun longerQuestionsGetLongerToBeHeard() {
        assertEquals(5_500L, Speech.hearWaitMs(1_000))
        assertEquals(8_000L, Speech.hearWaitMs(6_000))
        assertEquals(10_000L, Speech.hearWaitMs(30_000))
        assertEquals(5_000L, Speech.hearWaitMs(-5))
        assertEquals(1_000L, Speech.wavMs(44 + 32_000))
        assertEquals(0L, Speech.wavMs(10))
    }

    @Test
    fun theModelIsNeverToldOfALanguageSetting() {
        val bg = Speech.languagePrompt("bg")
        val en = Speech.languagePrompt("en")
        assertTrue(bg.contains("heard as Bulgarian"))
        assertTrue(en.contains("heard as English"))
        assertTrue(bg.startsWith(" ") && bg.endsWith("."))
        assertFalse(en.contains("set to"))
    }

    @Test
    fun theMicrophoneComesOutAt16kWhateverTheDecoderGives() {
        val at16 = shortArrayOf(1, 2, 3, 4)
        assertArrayEquals(at16, Speech.to16k(at16, 16_000))
        // 48 kHz, as most decoders give it: every three samples become one.
        assertArrayEquals(shortArrayOf(2, 5), Speech.to16k(shortArrayOf(1, 2, 3, 4, 5, 6), 48_000))
        // Stereo is averaged to mono first.
        assertArrayEquals(shortArrayOf(15, 35), Speech.to16k(shortArrayOf(10, 20, 30, 40), 16_000, 2))
        // 24 kHz is interpolated: two samples out of every three.
        val at24 = Speech.to16k(shortArrayOf(0, 300, 600, 900, 1200, 1500), 24_000)
        assertEquals(4, at24.size)
        assertEquals(450, at24[1].toInt())
        assertEquals(0, Speech.to16k(ShortArray(0), 48_000).size)
        assertEquals(32_768, Speech.peak(shortArrayOf(5, Short.MIN_VALUE, 7)))
        assertEquals(0, Speech.peak(ShortArray(0)))
    }

    @Test
    fun theGlassesAndSkynetAgreeOnlyWhenTheyHeardTheSameWords() {
        assertTrue(Speech.sameQuestion("hey meta what is the weather like today", "What is the weather like today?"))
        assertTrue(Speech.sameQuestion("what's the time", "What's the time?"))
        assertTrue(Speech.sameQuestion("play some music", "Play some music, please."))
        assertFalse(Speech.sameQuestion("text", "Thanks."))
        assertFalse(Speech.sameQuestion("sofia", "Какво е времето в София днес?"))
        // Nothing to compare: the glasses' words stand.
        assertTrue(Speech.sameQuestion("", "Thanks."))
        assertTrue(Speech.sameQuestion("hey meta", "Thanks."))
    }

    @Test
    fun everyWakePhraseAtTheStartIsLeftOut() {
        assertEquals("Как е времето днес?", Speech.withoutWake("Хей, Мета! Хей, Мета! Как е времето днес?"))
        assertEquals("Как е времето днес?", Speech.withoutWake("Хей, бета. Как е времето днес?"))
        assertEquals("What is the weather like today?", Speech.withoutWake("Hey, Meta. What is the weather like today?"))
        assertEquals("Metallica songs", Speech.withoutWake("Metallica songs"))
        assertEquals("Бетон ли е това?", Speech.withoutWake("Бетон ли е това?"))
        assertEquals("", Speech.withoutWake("Hey Meta."))
    }

    @Test
    fun aLongerThinkIsAskedForInEitherLanguage() {
        assertTrue(Speech.thinkHarder("hey meta think harder, what's the best way to learn chess"))
        assertTrue(Speech.thinkHarder("Take your time: is this a good deal?"))
        assertTrue(Speech.thinkHarder("Think it through, should I take the train or the car?"))
        assertTrue(Speech.thinkHarder("Помисли добре, кой е най-добрият път до Пловдив?"))
        assertTrue(Speech.thinkHarder("Помисли си внимателно: кое е по-изгодно?"))
        assertTrue(Speech.thinkHarder("Не бързай, сметни колко ще ми струва."))
        assertFalse(Speech.thinkHarder("What do you think about this?"))
        assertFalse(Speech.thinkHarder("I think it's hard to say"))
        assertFalse(Speech.thinkHarder("Помисли за подарък за майка ми"))
        assertFalse(Speech.thinkHarder("Как е времето днес?"))
    }
}
