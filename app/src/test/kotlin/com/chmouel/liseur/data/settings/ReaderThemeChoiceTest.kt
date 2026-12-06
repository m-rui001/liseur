package com.chmouel.liseur.data.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/**
 * What the reader stored, and what the page ends up being painted in.
 *
 * The two are no longer the same thing: "follow the app" has no colours
 * of its own, and the ids in DataStore predate it. Both facts are load
 * bearing, so both are asserted here.
 */
class ReaderThemeChoiceTest {

    @Test
    fun `a stated theme is that theme, whatever the app is doing`() {
        for (dark in listOf(false, true)) {
            assertEquals(ReaderTheme.LIGHT, ReaderThemeChoice.LIGHT.resolve(dark))
            assertEquals(ReaderTheme.SEPIA, ReaderThemeChoice.SEPIA.resolve(dark))
            assertEquals(ReaderTheme.LEMON, ReaderThemeChoice.LEMON.resolve(dark))
            assertEquals(ReaderTheme.PINE, ReaderThemeChoice.PINE.resolve(dark))
            assertEquals(ReaderTheme.SKY, ReaderThemeChoice.SKY.resolve(dark))
            assertEquals(ReaderTheme.DARK, ReaderThemeChoice.DARK.resolve(dark))
            assertEquals(ReaderTheme.BLACK, ReaderThemeChoice.BLACK.resolve(dark))
        }
    }

    @Test
    fun `following the app means following it both ways`() {
        assertEquals(ReaderTheme.LIGHT, ReaderThemeChoice.FOLLOW_APP.resolve(false))
        assertEquals(ReaderTheme.DARK, ReaderThemeChoice.FOLLOW_APP.resolve(true))
    }

    @Test
    fun `following the app never lands on a tinted paper`() {
        // Dark is a lighting condition and the app theme can be read as
        // asking for it. Sepia and the three tinted papers are a taste,
        // and they cannot be — so "follow the app" has exactly two
        // answers, however many papers are added to the list.
        for (dark in listOf(false, true)) {
            val resolved = ReaderThemeChoice.FOLLOW_APP.resolve(dark)
            for (tinted in listOf(
                ReaderTheme.SEPIA,
                ReaderTheme.LEMON,
                ReaderTheme.PINE,
                ReaderTheme.SKY,
            )) {
                assertNotEquals(tinted, resolved)
            }
            assertEquals(
                if (dark) ReaderTheme.DARK else ReaderTheme.LIGHT,
                resolved,
            )
        }
    }

    @Test
    fun `everything already stored still reads back as itself`() {
        // These four ids are what earlier versions wrote. Losing any of
        // them would silently reset a reader to Auto on upgrade.
        assertEquals(ReaderThemeChoice.LIGHT, ReaderThemeChoice.fromId("light"))
        assertEquals(ReaderThemeChoice.SEPIA, ReaderThemeChoice.fromId("sepia"))
        assertEquals(ReaderThemeChoice.DARK, ReaderThemeChoice.fromId("dark"))
        assertEquals(ReaderThemeChoice.BLACK, ReaderThemeChoice.fromId("black"))
    }

    @Test
    fun `the tinted papers read back from the ids they are stored under`() {
        assertEquals(ReaderThemeChoice.LEMON, ReaderThemeChoice.fromId("lemon"))
        assertEquals(ReaderThemeChoice.PINE, ReaderThemeChoice.fromId("pine"))
        assertEquals(ReaderThemeChoice.SKY, ReaderThemeChoice.fromId("sky"))
        // Every palette has a choice that names it, or a paper would be
        // reachable in the enum and unreachable in the picker.
        for (palette in ReaderTheme.entries) {
            assertEquals(palette, ReaderThemeChoice.fromId(palette.id).palette)
        }
    }

    @Test
    fun `every palette is a page a reader would call light or dark`() {
        // readingColorScheme picks a whole accent palette from this
        // answer, and the swatch row draws it. A tinted paper is light.
        for (palette in ReaderTheme.entries) {
            val expected = palette == ReaderTheme.DARK || palette == ReaderTheme.BLACK
            assertEquals("$palette", expected, palette.isDarkPage)
        }
    }

    @Test
    fun `a reader who never chose gets the app's answer`() {
        assertEquals(ReaderThemeChoice.FOLLOW_APP, ReaderThemeChoice.fromId(null))
        assertEquals(ReaderThemeChoice.FOLLOW_APP, ReaderThemeChoice.fromId("a-theme-we-removed"))
        assertEquals(ReaderThemeChoice.FOLLOW_APP, ReaderThemeChoice.Default)
    }

    @Test
    fun `every choice has an id of its own`() {
        val ids = ReaderThemeChoice.entries.map { it.id }
        assertEquals(ids.size, ids.toSet().size)
    }
}
