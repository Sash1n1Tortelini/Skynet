package com.macedonga.visor.core.skynet

import com.macedonga.visor.core.skynet.Geo.Point
import com.macedonga.visor.core.skynet.Walk.Cue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WalkTest {

    // North up a street for ~560 m, then right (east) for ~490 m.
    private val corner = Point(42.6950, 23.3200)
    private val end = Point(42.6950, 23.3260)
    private fun walk() = Walk(
        listOf(
            Walk.Step(Point(42.6900, 23.3200), listOf(Point(42.6900, 23.3200), corner), "Head north on Shishman St", 556),
            Walk.Step(corner, listOf(corner, end), "Turn right onto Vitosha Blvd", 491),
        ),
        end,
    )

    @Test fun nothingToSayOnTheWay() = assertEquals(emptyList<Cue>(), walk().update(Point(42.6910, 23.3200), 5.0, 0.0, 0))

    @Test fun theTurnIsCalledOutOnceNearIt() {
        val w = walk()
        val cues = w.update(Point(42.6947, 23.3200), 5.0, 0.0, 0)
        assertEquals(1, cues.size)
        val turn = cues[0] as Cue.Turn
        assertEquals(1, turn.index)
        assertEquals(33.0, turn.meters, 2.0)
        assertEquals("In 30 m: Turn right onto Vitosha Blvd", Walk.words(turn, "en", "Vitosha"))
        assertEquals(emptyList<Cue>(), w.update(Point(42.6948, 23.3200), 5.0, 0.0, 5_000))
    }

    @Test fun offTheRouteTwiceInARow() {
        val w = walk()
        val away = Point(42.6920, 23.3212)
        assertEquals(emptyList<Cue>(), w.update(away, 5.0, null, 0))
        assertEquals(listOf<Cue>(Cue.OffRoute), w.update(away, 5.0, null, 5_000))
    }

    @Test fun backOnTheRouteForgetsBeingOff() {
        val w = walk()
        w.update(Point(42.6920, 23.3212), 5.0, null, 0)
        w.update(Point(42.6921, 23.3200), 5.0, null, 5_000)
        assertEquals(emptyList<Cue>(), w.update(Point(42.6920, 23.3212), 5.0, null, 10_000))
    }

    @Test fun poorAccuracyIsNotOffTheRoute() {
        val w = walk()
        // ~50 m off, known within 25 m: 35 + 25 = 60 m of slack.
        val p = Point(42.6920, 23.32061)
        assertEquals(emptyList<Cue>(), w.update(p, 25.0, null, 0))
        assertEquals(emptyList<Cue>(), w.update(p, 25.0, null, 5_000))
    }

    @Test fun theWrongWayIsSaidOnceAMinute() {
        val w = walk()
        val p = Point(42.6920, 23.3200)
        assertEquals(emptyList<Cue>(), w.update(p, 5.0, 180.0, 0))
        assertEquals(listOf<Cue>(Cue.WrongWay), w.update(p, 5.0, 180.0, 5_000))
        assertEquals(emptyList<Cue>(), w.update(p, 5.0, 180.0, 10_000))
        assertEquals(emptyList<Cue>(), w.update(p, 5.0, 180.0, 15_000))
        assertEquals(listOf<Cue>(Cue.WrongWay), w.update(p, 5.0, 180.0, 70_000))
    }

    @Test fun rightAfterATurnTheOldHeadingDoesNotCount() {
        val w = walk()
        w.update(Point(42.6947, 23.3200), 5.0, 0.0, 0)
        // Round the corner, still "heading north" from the last fixes: not the wrong way yet.
        val east = Point(42.6950, 23.3210)
        assertEquals(emptyList<Cue>(), w.update(east, 5.0, 270.0, 5_000))
        assertEquals(emptyList<Cue>(), w.update(east, 5.0, 270.0, 10_000))
        assertEquals(1, w.step)
    }

    @Test fun arrives() {
        val w = walk()
        assertEquals(listOf<Cue>(Cue.Arrived), w.update(Point(42.6950, 23.3259), 5.0, 90.0, 0))
        assertTrue(w.arrived)
        assertEquals(emptyList<Cue>(), w.update(Point(42.6950, 23.3259), 5.0, 90.0, 5_000))
    }

    @Test fun bulgarianWords() {
        assertEquals("Изглежда вървиш в грешна посока. Обърни се.", Walk.words(Cue.WrongWay, "bg", "x"))
        assertEquals("Пристигна: НДК.", Walk.words(Cue.Arrived, "bg", "НДК"))
        assertEquals(
            "Към НДК, 1,2 км, около 15 мин. Първо: Тръгнете на север",
            Walk.opening("НДК", 1_200, 15, "Тръгнете на север", "bg"),
        )
        val near = Cue.Turn(1, Walk.Step(corner, listOf(corner, end), "Завийте надясно", 491), 8.0)
        assertEquals("Завийте надясно", Walk.words(near, "bg", "x"))
    }
}
