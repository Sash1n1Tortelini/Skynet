package com.macedonga.visor.core.skynet

import com.macedonga.visor.core.skynet.Talks.Last
import com.macedonga.visor.core.skynet.Talks.Past
import com.macedonga.visor.core.skynet.Talks.Pointer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TalksTest {

    private val minute = 60_000L
    private val window = 10 * minute

    @Test fun nothingAskedYetStartsNew() = assertNull(Talks.open(null, null, 1_000, window))

    @Test fun aQuestionWithinTheWindowContinues() =
        assertEquals("a", Talks.open(Last("a", 0), null, 9 * minute, window))

    @Test fun aQuestionAfterTheWindowStartsNew() = assertNull(Talks.open(Last("a", 0), null, 11 * minute, window))

    @Test fun closingStartsTheNextOneClean() =
        assertNull(Talks.open(Last("a", 0), Pointer(null, 30_000), minute, window))

    @Test fun aQuestionAfterTheCleanOneContinuesIt() =
        // Closed at 0:30; the next question (1:00) started "b"; a third at 2:00 continues "b".
        assertEquals("b", Talks.open(Last("b", minute), Pointer(null, 30_000), 2 * minute, window))

    @Test fun pickingAnEarlierOneContinuesIt() =
        assertEquals("old", Talks.open(Last("a", 0), Pointer("old", minute), 5 * minute, window))

    @Test fun aPickLapsesWithTheWindow() =
        assertNull(Talks.open(Last("a", 0), Pointer("old", minute), 12 * minute, window))

    @Test fun aPickOnTheFirstEverQuestionCounts() =
        assertEquals("old", Talks.open(null, Pointer("old", 0), minute, window))

    private val past = listOf(
        Past("weather", 3 * minute, "Как е времето днес? Слънчево, 12 градуса."),
        Past("pizza", 2 * minute, "Where can I get pizza near here? Try Pizza Lab on Vitosha."),
        Past("bike", 1 * minute, "Колко струва ремонт на колело? Около 40 лева."),
    )

    @Test fun blankMeansTheNewestOther() = assertEquals("pizza", Talks.pick(past, "", except = "weather"))

    @Test fun blankWithNothingElseIsNull() = assertNull(Talks.pick(listOf(past[0]), "", except = "weather"))

    @Test fun onlyConversationWordsMeanTheNewest() =
        assertEquals("weather", Talks.pick(past, "продължи предишния разговор", except = null))

    @Test fun findsBulgarianInAnotherForm() = assertEquals("bike", Talks.pick(past, "разговора за колелото", except = null))

    @Test fun findsEnglish() = assertEquals("pizza", Talks.pick(past, "the conversation about pizza", except = null))

    @Test fun weatherByAnotherEnding() = assertEquals("weather", Talks.pick(past, "за времето", except = null))

    @Test fun neverTheCurrentOne() = assertNull(Talks.pick(past, "pizza", except = "pizza"))

    @Test fun noMatchIsNull() = assertNull(Talks.pick(past, "football", except = null))

    @Test fun moreWordsWin() {
        val two = past + Past("pizza-price", 0, "How much is a pizza margherita at Pizza Lab?")
        assertEquals("pizza-price", Talks.pick(two, "pizza margherita", except = null))
    }

    @Test fun equalsGoToTheNewest() {
        val two = past + Past("pizza-old", 0, "Pizza dough recipe")
        assertEquals("pizza", Talks.pick(two, "pizza", except = null))
    }

    @Test fun stemsDropLittleWords() = assertEquals(setOf("врем", "днес"), Talks.stems("Как е времето днес?"))

    @Test fun digestKeepsTheLatestOldestFirst() {
        val text = Talks.digest(listOf("one" to "1", "two" to "2", "three" to "3"), maxChars = 30)
        assertEquals("Q: two\nA: 2\nQ: three\nA: 3", text)
    }

    @Test fun digestKeepsAtLeastTheLastOne() {
        val text = Talks.digest(listOf("q" to "a".repeat(100)), maxChars = 20)
        assertEquals(20, text.length)
        assertTrue(text.startsWith("Q: q"))
    }

    @Test fun titleIsShortened() {
        assertEquals("Как е времето?", Talks.title("  Как е   времето? "))
        val long = Talks.title("x".repeat(100))
        assertEquals(61, long.length)
        assertTrue(long.endsWith("…"))
    }
}
