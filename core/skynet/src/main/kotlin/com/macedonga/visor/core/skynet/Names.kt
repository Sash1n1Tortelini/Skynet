package com.macedonga.visor.core.skynet

import java.text.Normalizer

/**
 * Skynet: a contact's name as the wearer says it against the name as it is saved. The glasses hear English, so
 * "Георги Иванов" reaches the phone as "Georgi Ivanov" or "George Ivanov", and a Bulgarian question names in Cyrillic
 * a contact saved in Latin letters. Both sides are brought to one plain Latin spelling and compared word by word.
 */
object Names {
    /** How well a said name fits a saved one, best first. */
    enum class Fit {
        /** The same words, in any order. */
        SAME,
        /** Every said word is a word of the saved name: "Ivan" for "Иван Петров". */
        WORDS,
        /** Every said word starts a word of the saved name: "Alex" for "Александър". */
        STARTS,
        /** Every said word sounds like a word of the saved name: "George" for "Георги", "Alexander" for "Александър". */
        SOUNDS,
    }

    // The Bulgarian streamlined system, with the other Cyrillic letters a phone's contacts may hold.
    private val CYRILLIC: Map<Char, String> = mapOf(
        'а' to "a", 'б' to "b", 'в' to "v", 'г' to "g", 'д' to "d", 'е' to "e", 'ж' to "zh", 'з' to "z", 'и' to "i",
        'й' to "y", 'к' to "k", 'л' to "l", 'м' to "m", 'н' to "n", 'о' to "o", 'п' to "p", 'р' to "r", 'с' to "s",
        'т' to "t", 'у' to "u", 'ф' to "f", 'х' to "h", 'ц' to "ts", 'ч' to "ch", 'ш' to "sh", 'щ' to "sht", 'ъ' to "a",
        'ь' to "y", 'ю' to "yu", 'я' to "ya", 'ѝ' to "i", 'ё' to "yo", 'ы' to "y", 'э' to "e", 'і' to "i", 'ї' to "yi",
        'є' to "ye", 'ґ' to "g", 'ј' to "y", 'љ' to "ly", 'њ' to "ny", 'ћ' to "ch", 'ђ' to "dzh", 'џ' to "dzh",
        'ѓ' to "g", 'ќ' to "k", 'ѕ' to "dz",
    )

    /** [s] in plain Latin letters: Cyrillic spelled out, accents off, lower case, anything else a space. */
    fun latin(s: String): String {
        val out = StringBuilder()
        for (ch in s.lowercase()) out.append(CYRILLIC[ch] ?: ch.toString())
        return Normalizer.normalize(out, Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "")
            .replace(Regex("[^a-z0-9]+"), " ").trim()
    }

    /**
     * One word of [latin] as it sounds, so English and Bulgarian spellings of a name meet: "x" is "ks", "w" is "v",
     * "c" is "s" or "k", "y" and "j" are "i", and a letter written twice counts once.
     */
    fun sound(word: String): String {
        var w = word
        for ((from, to) in SPELLINGS) w = w.replace(from, to)
        w = w.replace(Regex("c(?=[eiy])"), "s").replace(Regex("c(?!h)"), "k")
        w = w.replace('y', 'i').replace('j', 'i')
        return w.replace(Regex("(.)\\1+"), "$1")
    }

    private val SPELLINGS = listOf(
        "tch" to "ch", "ph" to "f", "ck" to "k", "qu" to "kv", "q" to "k", "x" to "ks", "w" to "v", "th" to "t",
        "tz" to "ts", "kh" to "h", "dj" to "dzh", "ou" to "u", "ee" to "i", "oo" to "u",
    )

    /** The said or saved name as its words, by sound. */
    fun words(name: String): List<String> = latin(name).split(' ').filter { it.isNotEmpty() }.map(::sound)

    /** How [said] fits [saved], or null when it does not. */
    fun fit(said: String, saved: String): Fit? = fit(words(said), words(saved))

    private fun fit(said: List<String>, saved: List<String>): Fit? {
        if (said.isEmpty() || saved.isEmpty()) return null
        if (said.sorted() == saved.sorted()) return Fit.SAME
        if (pair(said, saved) { a, b -> a == b }) return Fit.WORDS
        if (pair(said, saved) { a, b -> a == b || (a.length >= MIN_START && b.startsWith(a)) }) return Fit.STARTS
        if (pair(said, saved) { a, b -> a == b || (a.length >= MIN_START && b.startsWith(a)) || alike(a, b) }) return Fit.SOUNDS
        return null
    }

    /** Whether each said word has a saved word of its own that [fits]. Names are a few words, so every pairing is tried. */
    private fun pair(said: List<String>, saved: List<String>, fits: (String, String) -> Boolean): Boolean {
        if (said.size > saved.size) return false
        fun go(i: Int, used: Set<Int>): Boolean {
            if (i == said.size) return true
            return saved.indices.any { j -> j !in used && fits(said[i], saved[j]) && go(i + 1, used + j) }
        }
        return go(0, emptySet())
    }

    /** Two words that could be one name heard or written differently: a letter or two apart, or the same but for vowels. */
    internal fun alike(a: String, b: String): Boolean {
        if (a.length < MIN_ALIKE || b.length < MIN_ALIKE || a[0] != b[0]) return false
        val far = if (maxOf(a.length, b.length) <= SHORT) 1 else 2
        if (distance(a, b, far) <= far) return true
        val x = bones(a)
        return x.length >= MIN_START && x == bones(b)
    }

    private fun bones(word: String) = word.first() + word.drop(1).filter { it !in "aeiou" }

    /** The letters to change, add or drop to make [a] into [b]; more than [cap] counts as [cap] + 1. */
    internal fun distance(a: String, b: String, cap: Int): Int {
        if (kotlin.math.abs(a.length - b.length) > cap) return cap + 1
        var row = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            val next = IntArray(b.length + 1)
            next[0] = i
            for (j in 1..b.length) {
                next[j] = minOf(row[j] + 1, next[j - 1] + 1, row[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
            }
            row = next
        }
        return minOf(row[b.length], cap + 1)
    }

    /**
     * Of [saved], the ones [said] names best: all at the best [Fit] any of them reaches, in their order, with that fit.
     * Empty when none fits.
     */
    fun <T> best(said: String, saved: List<T>, name: (T) -> String): Pair<Fit?, List<T>> {
        val words = words(said)
        if (words.isEmpty()) return null to emptyList()
        val fits = saved.mapNotNull { item -> fit(words, words(name(item)))?.let { it to item } }
        val top = fits.minOfOrNull { it.first } ?: return null to emptyList()
        return top to fits.filter { it.first == top }.map { it.second }
    }

    private const val MIN_START = 3
    private const val MIN_ALIKE = 4
    private const val SHORT = 5
}
