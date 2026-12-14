package com.macedonga.visor.core.skynet

import com.macedonga.visor.core.skynet.Names.Fit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NamesTest {
    @Test
    fun cyrillicIsSpelledTheBulgarianWay() {
        assertEquals("georgi ivanov", Names.latin("Георги Иванов"))
        assertEquals("tsvetan zhivkov", Names.latin("Цветан Живков"))
        assertEquals("aleksandar", Names.latin("Александър"))
        assertEquals("shteryu yankov", Names.latin("Щерю Янков"))
    }

    @Test
    fun accentsAndPunctuationGo() {
        assertEquals("jose o neil", Names.latin("José O'Neil"))
        assertEquals("ivan petrov", Names.latin("  Ivan-Petrov, "))
    }

    @Test
    fun aNameHeardInLatinFindsItsCyrillicContact() {
        assertEquals(Fit.SAME, Names.fit("Georgi Ivanov", "Георги Иванов"))
        assertEquals(Fit.SAME, Names.fit("Ivanov Georgi", "Георги Иванов"))
        assertEquals(Fit.WORDS, Names.fit("Georgi", "Георги Иванов"))
        assertEquals(Fit.WORDS, Names.fit("Iliyana", "Илияна Попова"))
        assertEquals(Fit.WORDS, Names.fit("Iliana", "Илияна Попова"))
    }

    @Test
    fun aNameSaidInBulgarianFindsItsLatinContact() {
        assertEquals(Fit.SAME, Names.fit("Георги Иванов", "Georgi Ivanov"))
        assertEquals(Fit.WORDS, Names.fit("Мария", "Maria Petrova"))
        assertEquals(Fit.WORDS, Names.fit("Цветков", "Sasho Tzvetkov"))
        assertEquals(Fit.WORDS, Names.fit("Йордан", "Jordan Yovchev"))
    }

    @Test
    fun englishSpellingsOfTheSameSoundsMeet() {
        assertEquals(Fit.WORDS, Names.fit("Anna", "Ана Николова"))
        assertEquals(Fit.WORDS, Names.fit("Nikolay", "Николай Димов"))
        assertEquals(Fit.WORDS, Names.fit("Ivanow", "Петър Иванов"))
    }

    @Test
    fun aShortNameStartsALongOne() {
        assertEquals(Fit.STARTS, Names.fit("Alex", "Александър Тодоров"))
        assertEquals(Fit.STARTS, Names.fit("Ivan", "Ивана Колева"))
        // Two letters start too many names.
        assertNull(Names.fit("Iv", "Ивана Колева"))
    }

    @Test
    fun theEnglishFormOfANameOnlySoundsLikeIt() {
        assertEquals(Fit.SOUNDS, Names.fit("George", "Георги Иванов"))
        assertEquals(Fit.SOUNDS, Names.fit("Alexander", "Александър Тодоров"))
        assertEquals(Fit.SOUNDS, Names.fit("Peter", "Петър Стоянов"))
        assertEquals(Fit.SOUNDS, Names.fit("Stephen", "Стефан Колев"))
        assertEquals(Fit.SOUNDS, Names.fit("Dimiter", "Димитър Савов"))
    }

    @Test
    fun differentNamesDoNotFit() {
        assertNull(Names.fit("Maria", "Георги Иванов"))
        assertNull(Names.fit("Ana", "Ани Петрова"))
        assertNull(Names.fit("Georgi Petrov", "Георги Иванов"))
        assertNull(Names.fit("", "Георги Иванов"))
        assertNull(Names.fit("Georgi", "+359 88 123"))
    }

    @Test
    fun wordsThatSoundAlikeAreALetterOrTwoApart() {
        assertTrue(Names.alike("georgi", "george"))
        assertTrue(Names.alike("aleksandar", "aleksander"))
        assertFalse(Names.alike("ana", "ani"))
        assertFalse(Names.alike("maria", "daria"))
        assertFalse(Names.alike("petar", "pavel"))
        assertEquals(1, Names.distance("petar", "peter", 2))
        assertEquals(3, Names.distance("ivan", "georgi", 2))
    }

    @Test
    fun theBestFitWinsAndKeepsEveryoneAtIt() {
        val saved = listOf("Иван Петров", "Ивана Колева", "Ivan Auto Service", "Георги Иванов")
        val (fit, found) = Names.best("Ivan", saved) { it }
        assertEquals(Fit.WORDS, fit)
        assertEquals(listOf("Иван Петров", "Ivan Auto Service"), found)
        val (exact, one) = Names.best("Иван Петров", saved) { it }
        assertEquals(Fit.SAME, exact)
        assertEquals(listOf("Иван Петров"), one)
    }

    @Test
    fun noFitGivesNoOne() {
        val (fit, found) = Names.best("Maria", listOf("Иван Петров", "Георги Иванов")) { it }
        assertNull(fit)
        assertTrue(found.isEmpty())
    }

    @Test
    fun aSoundAlikeIsFoundWhenNothingBetterIs() {
        val (fit, found) = Names.best("George", listOf("Иван Петров", "Георги Иванов")) { it }
        assertEquals(Fit.SOUNDS, fit)
        assertEquals(listOf("Георги Иванов"), found)
    }
}
