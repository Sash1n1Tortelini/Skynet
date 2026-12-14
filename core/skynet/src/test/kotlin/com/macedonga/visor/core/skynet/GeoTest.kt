package com.macedonga.visor.core.skynet

import com.macedonga.visor.core.skynet.Geo.Point
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GeoTest {

    @Test fun aDegreeOfLatitude() = assertEquals(111_195.0, Geo.distance(Point(0.0, 0.0), Point(1.0, 0.0)), 1.0)

    @Test fun bearings() {
        assertEquals(0.0, Geo.bearing(Point(42.69, 23.32), Point(42.70, 23.32)), 0.01)
        assertEquals(90.0, Geo.bearing(Point(0.0, 0.0), Point(0.0, 1.0)), 0.01)
        assertEquals(180.0, Geo.bearing(Point(42.70, 23.32), Point(42.69, 23.32)), 0.01)
    }

    @Test fun aCurrentPositionNeedsNoWord() {
        assertEquals("", Geo.aged(1_000_000L, 1_000_000L))
        assertEquals("", Geo.aged(1_000_000L, 1_000_000L + 119_000L))
        // A clock that ran back is not an old position.
        assertEquals("", Geo.aged(1_000_000L, 990_000L))
    }

    @Test fun anOldPositionSaysHowOld() {
        val note = Geo.aged(1_000_000L, 1_000_000L + 7 * 60_000L + 30_000L)
        assertTrue(note.contains("from 7 min ago"))
        assertTrue(note.contains("could not take a position just now"))
        assertTrue(Geo.aged(0L, Geo.CURRENT_MS).contains("from 2 min ago"))
    }

    @Test fun turns() {
        assertEquals(20.0, Geo.turn(350.0, 10.0), 1e-9)
        assertEquals(-20.0, Geo.turn(10.0, 350.0), 1e-9)
        assertEquals(180.0, Geo.turn(0.0, 180.0), 1e-9)
        assertTrue(Geo.opposed(0.0, 170.0))
        assertFalse(Geo.opposed(0.0, 100.0))
    }

    @Test fun compassPoints() {
        assertEquals("north-east", Geo.compass(44.0, "en"))
        assertEquals("север", Geo.compass(359.0, "bg"))
        assertEquals("изток", Geo.compass(90.0, "bg"))
        assertEquals("north-west", Geo.compass(-45.0, "en"))
    }

    @Test fun relativeToHeading() {
        assertEquals("to the right", Geo.relative(90.0, 0.0, "en"))
        assertEquals("behind", Geo.relative(0.0, 180.0, "en"))
        assertEquals("напред вляво", Geo.relative(315.0, 0.0, "bg"))
        assertEquals("напред", Geo.relative(5.0, 355.0, "bg"))
    }

    @Test fun spokenDistances() {
        assertEquals("40 m", Geo.spoken(37.0, "en"))
        assertEquals("10 m", Geo.spoken(4.0, "en"))
        assertEquals("1.2 km", Geo.spoken(1234.0, "en"))
        assertEquals("1,2 км", Geo.spoken(1234.0, "bg"))
        assertEquals("2 km", Geo.spoken(2000.0, "en"))
        assertEquals("350 м", Geo.spoken(347.0, "bg"))
    }

    @Test fun decodesGooglesExample() {
        val points = Geo.decode("_p~iF~ps|U_ulLnnqC_mqNvxq`@")
        assertEquals(listOf(Point(38.5, -120.2), Point(40.7, -120.95), Point(43.252, -126.453)), points)
    }

    @Test fun nearestSegment() {
        val line = listOf(Point(42.6900, 23.3200), Point(42.6950, 23.3200), Point(42.6950, 23.3260))
        // About 50 m east of the first segment.
        val n = Geo.nearest(Point(42.6920, 23.32061), line)
        assertEquals(0, n.segment)
        assertEquals(50.0, n.meters, 2.0)
        // On the second.
        assertEquals(1, Geo.nearest(Point(42.6951, 23.3230), line).segment)
        assertEquals(0.0, Geo.along(line, 0), 0.01)
        assertEquals(90.0, Geo.along(line, 1), 0.5)
    }

    @Test fun walkedNeedsDistance() {
        assertEquals(null, Geo.walked(Point(42.69, 23.32), Point(42.69002, 23.32)))
        assertEquals(0.0, Geo.walked(Point(42.69, 23.32), Point(42.6901, 23.32))!!, 0.01)
    }
}
