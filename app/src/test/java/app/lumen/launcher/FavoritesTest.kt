package app.lumen.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class FavoritesTest {

    @Test
    fun keyMatchesTheShortComponentName() {
        assertEquals("tv.app/.Main", AppEntry("tv.app", "tv.app.Main", "App", true).key)
        assertEquals("tv.app/other.Start", AppEntry("tv.app", "other.Start", "App", true).key)
    }

    @Test
    fun swapMovesOneStep() {
        assertEquals(listOf("b", "a", "c"), FavoriteList.swap(listOf("a", "b", "c"), "a", "b"))
        assertEquals(listOf("a", "c", "b"), FavoriteList.swap(listOf("a", "b", "c"), "c", "b"))
    }

    @Test
    fun swapWithAnUnknownAppChangesNothing() {
        val list = listOf("a", "b")
        assertSame(list, FavoriteList.swap(list, "a", "x"))
    }

    @Test
    fun toggleAddsAtTheEndAndRemoves() {
        val (added, wasAdded) = FavoriteList.toggle(listOf("a"), "b")
        assertEquals(listOf("a", "b"), added)
        assertTrue(wasAdded)
        val (removed, wasAddedAgain) = FavoriteList.toggle(added, "a")
        assertEquals(listOf("b"), removed)
        assertFalse(wasAddedAgain)
    }

    private fun app(pkg: String, tv: Boolean = true) = AppEntry(pkg, "$pkg.Main", pkg, tv)

    @Test
    fun seedPrefersKnownAppsAndSkipsTools() {
        val all = listOf(app("tv.a"), app("com.tools.settings"), app("known.video"), app("phone.app", tv = false), app("tv.b"))
        val seeded = FavoriteList.seed(all, preferred = listOf("known.video", "not.installed"), excluded = setOf("com.tools.settings"))
        assertEquals(listOf("known.video", "tv.a", "tv.b"), seeded)
    }
}
