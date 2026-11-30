package za.lc79.dash

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import za.lc79.dash.nav.NavHolder
import za.lc79.dash.nav.NavParser

class NavParserTest {
    @Test fun instructionInTitleDetailsInText() {
        val n = NavParser.parse(listOf("Turn left onto Jan Smuts Ave", "400 m • 12 min (6.2 km) • ETA 18:32"))
        assertTrue(n.active)
        assertEquals("400 m", n.distance)
        assertEquals("Turn left onto Jan Smuts Ave", n.instruction)
        assertEquals("18:32", n.eta)
        assertEquals("12 min  ·  6.2 km", n.remaining)
    }

    @Test fun distanceInTitleAndSeparateFields() {
        val n = NavParser.parse(listOf("400 m", "Turn right onto N1", "12 min · 6.2 km · 18:32"))
        assertEquals("400 m", n.distance)
        assertEquals("Turn right onto N1", n.instruction)
        assertEquals("18:32", n.eta)
        assertEquals("12 min  ·  6.2 km", n.remaining)
    }

    @Test fun inDistanceFormAndAStreetNameKeptWithTheManoeuvre() {
        val n = NavParser.parse(listOf("In 200 m, turn right", "Jan Smuts Ave", "9 min (4.1 km)", "ETA 7:05 PM"))
        assertEquals("200 m", n.distance)
        assertTrue(n.instruction, n.instruction.startsWith("turn right"))
        assertTrue(n.instruction, n.instruction.contains("Jan Smuts Ave"))
        assertEquals("7:05 PM", n.eta)
        assertEquals("9 min  ·  4.1 km", n.remaining)
    }

    @Test fun kilometreDistancesAndLongTrips() {
        val n = NavParser.parse(listOf("2.4 km", "Continue straight", "1 h 25 min · 131 km"))
        assertEquals("2.4 km", n.distance)
        assertEquals("Continue straight", n.instruction)
        assertEquals("1 h 25 min  ·  131 km", n.remaining)
    }

    @Test fun arrivalClearsTheDistance() {
        val n = NavParser.parse(listOf("You have arrived", "Your destination is on the right"))
        assertTrue(n.active)
        assertEquals("", n.distance)
        assertTrue(n.instruction.contains("arrived"))
    }

    @Test fun nothingToParseMeansNoNavigation() {
        assertFalse(NavParser.parse(emptyList()).active)
        assertFalse(NavParser.parse(listOf("  ", "")).active)
    }

    @Test fun holderLogsOnlyChangesAndClearsWhenTheRouteEnds() {
        val h = NavHolder(clock = { 5L })
        h.update(listOf("400 m", "Turn left"), null)
        h.update(listOf("400 m", "Turn left"), null)               // same text again: not logged twice
        h.update(listOf("300 m", "Turn left"), null)
        assertEquals(2, h.log.lines().count { it.contains("maps:") })
        assertTrue(h.info.value.active); assertEquals("300 m", h.info.value.distance)
        h.clear("test")
        assertFalse(h.info.value.active)
        assertTrue(h.log.lines().any { it.contains("navigation ended") })
    }
}
