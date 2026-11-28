package app.lumen.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

class GreeterTest {
    private fun pick(t: String, name: String = "Alex", recent: List<String> = emptyList()) =
        Greeter.pick(LocalDateTime.parse(t), null, name, null, recent)

    @Test
    fun specialDaysWin() {
        assertEquals("Frohes neues Jahr, Alex.", pick("2027-01-01T11:00").title)
        assertEquals("Frohe Weihnachten, Alex.", pick("2026-12-24T18:00").title)
        assertEquals("Schönen 1. Advent, Alex.", pick("2026-11-29T10:00").title)
    }

    @Test
    fun withoutANameThereIsNoComma() {
        val g = pick("2026-07-01T08:00", name = "")
        assertFalse(g.title, g.title.contains(","))
        assertTrue(g.title, g.title.endsWith("."))
    }

    @Test
    fun theNameIsAlwaysThere() {
        repeat(20) {
            val g = pick("2026-07-01T20:30")
            assertTrue(g.title, g.title.contains(", Alex."))
        }
    }

    @Test
    fun recentGreetingsAreAvoided() {
        val first = pick("2026-07-01T08:00")
        repeat(10) {
            val next = pick("2026-07-01T08:00", recent = listOf(first.key))
            assertTrue(next.key != first.key)
        }
    }
}
