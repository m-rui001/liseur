package com.chmouel.liseur.ui.settings

import android.graphics.Bitmap
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import com.chmouel.liseur.data.settings.ReaderPrefs
import com.chmouel.liseur.data.settings.ReaderTheme
import com.chmouel.liseur.ui.theme.LiseurTheme
import kotlin.math.abs
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The reading-appearance preview has to be *readable*, not merely painted.
 *
 * The whole point of the card is that a reader can see what a paper looks
 * like before choosing it, and a card that shows the paper with no ink on
 * it says the opposite of what it means. Nothing about that is reachable
 * from a pure-JVM test — the colours are right in the source either way —
 * so this draws the real composable with Robolectric's native graphics and
 * looks at the pixels.
 *
 * Both colours are counted rather than min/maxed. A darkest-pixel check
 * passes on a night paper by accident (the paper *is* the darkest thing
 * there) and a brightest-pixel check passes on a day paper for the same
 * reason, so each of them is only half a test. What cannot happen by
 * accident is a card holding a real population of both.
 */
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = android.app.Application::class)
@RunWith(RobolectricTestRunner::class)
class ReadingPreviewRenderTest {
    @get:Rule val rule = createComposeRule()

    @Test
    fun everyThemePaintsItsPaperAndItsInk() {
        var theme by mutableStateOf(ReaderTheme.LIGHT)
        rule.setContent {
            LiseurTheme(darkTheme = theme.isDarkPage) {
                ReadingPreview(prefs = ReaderPrefs(), theme = theme, imported = emptyList())
            }
        }
        for (candidate in ReaderTheme.entries) {
            theme = candidate
            rule.waitForIdle()
            val pixels = rule.onNodeWithTag(READING_PREVIEW_TAG)
                .captureToImage().asAndroidBitmap().readLuminances()

            val paper = candidate.background.luminance()
            val ink = candidate.foreground.luminance()
            val onPaper = pixels.count { abs(it - paper) < TOLERANCE }
            val onInk = pixels.count { abs(it - ink) < TOLERANCE }

            assertTrue(
                "$candidate: the card should be its own paper, found $onPaper px",
                onPaper > 20_000,
            )
            assertTrue(
                "$candidate: the card should carry its own ink, found $onInk px",
                onInk > 500,
            )
        }
    }

    /**
     * Every opaque pixel's relative luminance, so the assertions talk about
     * contrast rather than about channel values that mean different things
     * on different papers.
     */
    private fun Bitmap.readLuminances(): List<Float> {
        val out = ArrayList<Float>(width * height)
        val row = IntArray(width)
        for (y in 0 until height) {
            getPixels(row, 0, width, 0, y, width, 1)
            for (argb in row) {
                if (((argb ushr 24) and 0xFF) < 0x40) continue
                out.add(Color(argb).luminance())
            }
        }
        return out
    }

    private companion object {
        /**
         * How far from a colour a pixel may land and still be counted as
         * it. Glyph edges are anti-aliased, and a stroke narrower than a
         * pixel never reaches its own colour at all, so the exact value is
         * never hit everywhere — but the solid interior of a stem is, and
         * that is what is being counted.
         */
        const val TOLERANCE = 0.06f
    }
}
