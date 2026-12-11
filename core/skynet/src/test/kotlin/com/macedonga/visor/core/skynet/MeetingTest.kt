package com.macedonga.visor.core.skynet

import com.macedonga.visor.core.skynet.Meeting.Said
import com.macedonga.visor.core.skynet.Meeting.Word
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MeetingTest {
    private fun hex(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(it) }

    // Headers ffmpeg wrote for 16 kHz mono AAC-LC frames of these sizes.
    @Test
    fun adtsMatchesFfmpeg() {
        assertEquals("fff16040289ffc", hex(Meeting.adts(317)))
        assertEquals("fff160402cbffc", hex(Meeting.adts(350)))
        assertEquals("fff16040219ffc", hex(Meeting.adts(261)))
        assertEquals("fff160401dbffc", hex(Meeting.adts(230)))
        assertEquals("fff16040019ffc", hex(Meeting.adts(5)))
    }

    @Test
    fun adtsHoldsTheWholeLength() {
        val h = Meeting.adts(8_000)
        val length = ((h[3].toInt() and 3) shl 11) or ((h[4].toInt() and 0xFF) shl 3) or ((h[5].toInt() and 0xFF) ushr 5)
        assertEquals(8_007, length)
    }

    @Test(expected = IllegalArgumentException::class)
    fun adtsRefusesAnOddRate() {
        Meeting.adts(100, rate = 15_000)
    }

    @Test(expected = IllegalArgumentException::class)
    fun adtsRefusesTooLong() {
        Meeting.adts(8_190)
    }

    @Test
    fun speakersCountFromOne() {
        assertEquals(1, Meeting.speakerNumber("speaker_0"))
        assertEquals(3, Meeting.speakerNumber("speaker_2"))
        assertNull(Meeting.speakerNumber(null))
        assertNull(Meeting.speakerNumber("someone"))
    }

    @Test
    fun clockReadsMinutesThenHours() {
        assertEquals("0:00", Meeting.clock(0.4))
        assertEquals("1:05", Meeting.clock(65.9))
        assertEquals("59:59", Meeting.clock(3_599.0))
        assertEquals("1:00:00", Meeting.clock(3_600.0))
        assertEquals("2:03:04", Meeting.clock(7_384.0))
    }

    private fun words(vararg items: Triple<String, Double, String?>): List<Word> = items.flatMapIndexed { i, (text, at, who) ->
        listOfNotNull(if (i > 0) Word(" ", at, who, "spacing") else null, Word(text, at, who))
    }

    @Test
    fun aNewTurnWhereTheVoiceChanges() {
        val said = Meeting.turns(
            words(
                Triple("Добро", 0.5, "speaker_0"), Triple("утро.", 0.9, "speaker_0"),
                Triple("Здравей.", 2.0, "speaker_1"),
                Triple("Да", 3.0, "speaker_0"), Triple("започваме.", 3.4, "speaker_0"),
            ),
        )
        assertEquals(
            listOf(Said(1, 0.5, "Добро утро."), Said(2, 2.0, "Здравей."), Said(1, 3.0, "Да започваме.")),
            said,
        )
    }

    @Test
    fun soundsAreLeftOut() {
        val said = Meeting.turns(
            listOf(
                Word("Hello", 0.0, "speaker_0"), Word(" ", 0.3, "speaker_0", "spacing"),
                Word("(laughter)", 0.4, "speaker_0", "audio_event"), Word(" ", 0.6, "speaker_0", "spacing"),
                Word("there.", 0.7, "speaker_0"),
            ),
        )
        assertEquals(listOf(Said(1, 0.0, "Hello there.")), said)
    }

    @Test
    fun aLongStretchBreaksAtASentenceEnd() {
        val said = Meeting.turns(
            words(
                Triple("One.", 0.0, "speaker_0"), Triple("Two", 61.0, "speaker_0"), Triple("three.", 62.0, "speaker_0"),
                Triple("Four.", 63.0, "speaker_0"),
            ),
        )
        // "Two" comes a minute in but after a sentence's end, so it opens the second paragraph; "Four." stays with it.
        assertEquals(listOf(Said(1, 0.0, "One."), Said(1, 61.0, "Two three. Four.")), said)
    }

    @Test
    fun noBreakInTheMiddleOfASentence() {
        val said = Meeting.turns(words(Triple("One", 0.0, null), Triple("two", 70.0, null), Triple("three.", 71.0, null)))
        assertEquals(listOf(Said(null, 0.0, "One two three.")), said)
    }

    @Test
    fun noWordsNoTurns() {
        assertTrue(Meeting.turns(emptyList()).isEmpty())
        assertTrue(Meeting.turns(listOf(Word(" ", 0.0, null, "spacing"))).isEmpty())
    }

    @Test
    fun transcriptNamesVoicesInTheMeetingsLanguage() {
        val said = listOf(Said(1, 0.5, "Добро утро."), Said(2, 65.0, "Здравей."))
        assertEquals("[0:00] Говорител 1: Добро утро.\n\n[1:05] Говорител 2: Здравей.", Meeting.transcript(said, "bg"))
        assertEquals("[0:00] Speaker 1: Добро утро.\n\n[1:05] Speaker 2: Здравей.", Meeting.transcript(said, "en"))
    }

    @Test
    fun oneVoiceIsNotNamed() {
        val said = listOf(Said(1, 0.0, "Notes to self."), Said(1, 61.0, "More."))
        assertEquals("[0:00] Notes to self.\n\n[1:01] More.", Meeting.transcript(said, "en"))
    }

    @Test
    fun notesInTheMeetingsLanguage() {
        assertEquals("bg", Meeting.language("bul"))
        assertEquals("bg", Meeting.language("bg"))
        assertEquals("en", Meeting.language("eng"))
        assertEquals("en", Meeting.language("deu"))
        assertEquals("en", Meeting.language(null))
        assertTrue("Bulgarian" in Meeting.notesPrompt("bg"))
        assertTrue("English" in Meeting.notesPrompt("en"))
    }

    @Test
    fun titleAndBody() {
        val notes = "\n## **Бюджет за 2027**\n\nОбобщение\n- Говорихме за бюджета.\n"
        assertEquals("Бюджет за 2027", Meeting.titleOf(notes))
        assertEquals("Обобщение\n- Говорихме за бюджета.", Meeting.bodyOf(notes))
        assertNull(Meeting.titleOf("  \n "))
        assertEquals("", Meeting.bodyOf(""))
    }

    @Test
    fun stampForAFileName() {
        // 2026-12-11 17:45 UTC is 19:45 in Sofia.
        assertEquals("2026-12-11 19-45", Meeting.stamp(1_797_011_100_000, ZoneId.of("Europe/Sofia")))
    }

    @Test
    fun documentHasNotesThenTranscript() {
        val text = Meeting.document("Budget", 1_797_011_100_000, 125_000, ZoneId.of("Europe/Sofia"), "en", "Summary\n- Done.", "[0:00] Hi.")
        assertEquals("Budget\n2026-12-11 19:45 · 2:05\n\nSummary\n- Done.\n\nTranscript\n\n[0:00] Hi.\n", text)
        val bare = Meeting.document("", 1_797_011_100_000, 0, ZoneId.of("Europe/Sofia"), "bg", "", "[0:00] Здравей.")
        assertEquals("Среща\n2026-12-11 19:45 · 0:00\n\nЗапис\n\n[0:00] Здравей.\n", bare)
    }
}
