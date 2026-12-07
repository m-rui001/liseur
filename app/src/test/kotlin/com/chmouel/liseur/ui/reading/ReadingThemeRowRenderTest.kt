package com.chmouel.liseur.ui.reading

import android.graphics.Bitmap
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import com.chmouel.liseur.data.settings.ReaderTheme
import com.chmouel.liseur.data.settings.ReaderThemeChoice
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
 * The Automatic swatch has to answer "what would tapping this give me",
 * not "what am I on now".
 *
 * Both are the same colour while Automatic is selected, which is exactly
 * why the bug this guards against survived: it only shows once the reader
 * has picked something else, and by then they are looking at a swatch that
 * claims Automatic means the paper they are already reading on.
 *
 * Drawn for real rather than asserted on the source, because the wrong
 * answer is a perfectly reasonable-looking swatch.
 */
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = android.app.Application::class)
@RunWith(RobolectricTestRunner::class)
class ReadingThemeRowRenderTest {
    @get:Rule val rule = createComposeRule()

    @Test
    fun automaticShowsWhatFollowingTheAppWouldGive() {
        var selected by mutableStateOf(ReaderThemeChoice.LEMON)
        var appIsDark by mutableStateOf(true)
        rule.setContent {
            LiseurTheme(darkTheme = appIsDark) {
                ReadingThemeRow(
                    selected = selected,
                    appIsDark = appIsDark,
                    onSelected = { selected = it },
                )
            }
        }

        // The case the bug was reported in: a tinted paper chosen outright
        // while the app is dark. Automatic must be the dark page, and not
        // the lemon one that is on screen everywhere else.
        selected = ReaderThemeChoice.LEMON
        appIsDark = true
        rule.waitForIdle()
        assertSwatchIs("lemon selected, app dark", ReaderTheme.DARK)

        // And the mirror image: a night paper chosen outright while the app
        // is light. Automatic must be the white page.
        selected = ReaderThemeChoice.DARK
        appIsDark = false
        rule.waitForIdle()
        assertSwatchIs("dark selected, app light", ReaderTheme.LIGHT)

        // While Automatic is what is selected the two answers coincide, so
        // this pins the case that was already right.
        selected = ReaderThemeChoice.FOLLOW_APP
        appIsDark = true
        rule.waitForIdle()
        assertSwatchIs("automatic selected, app dark", ReaderTheme.DARK)
    }

    /**
     * The Automatic swatch is a disc of [expected]'s paper. Counted rather
     * than min/maxed, and against both the paper it should be and the one
     * it must not be, so a swatch painted in some third colour cannot pass.
     */
    private fun assertSwatchIs(what: String, expected: ReaderTheme) {
        val pixels = rule.onNodeWithContentDescription(AUTOMATIC)
            .captureToImage().asAndroidBitmap().readLuminances()
        val want = expected.background.luminance()
        val onPaper = pixels.count { abs(it - want) < TOLERANCE }

        assertTrue(
            "$what: the Automatic swatch should be ${expected.id} " +
                "(${expected.background}), found $onPaper of ${pixels.size} px",
            onPaper > pixels.size / 2,
        )
        for (other in ReaderTheme.entries) {
            // Two papers closer together than the tolerance are the same
            // question asked twice — Dark and Black differ by 0.014 of
            // luminance and nothing else here tells them apart.
            if (abs(other.background.luminance() - want) < 2 * TOLERANCE) continue
            val stray = pixels.count { abs(it - other.background.luminance()) < TOLERANCE }
            assertTrue(
                "$what: the Automatic swatch must not be ${other.id}, found $stray px of it",
                stray < pixels.size / 4,
            )
        }
    }

    private fun Bitmap.readLuminances(): List<Float> {
        val out = ArrayList<Float>(width * height)
        val row = IntArray(width)
        for (y in 0 until height) {
            getPixels(row, 0, width, 0, y, width, 1)
            for (argb in row) {
                // The swatch is a disc in a square node: the corners are not
                // part of it.
                if (((argb ushr 24) and 0xFF) < 0x40) continue
                out.add(Color(argb).luminance())
            }
        }
        return out
    }

    private companion object {
        /** The English `reader_theme_auto`, which is what the node carries. */
        const val AUTOMATIC = "Automatic"
        const val TOLERANCE = 0.04f
    }
}
