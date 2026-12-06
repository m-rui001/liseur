package com.chmouel.liseur.reader.chrome

import android.graphics.Bitmap
import androidx.compose.runtime.MonotonicFrameClock
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * When the snapshot lying over the book may be peeled off.
 *
 * The page underneath has already been ordered to turn, and that order
 * lands asynchronously. Revealing before it has landed shows the reader
 * the page they were already on, which is the bug this gate exists for —
 * so the gate has to survive the finger letting go, which is exactly when
 * a fast flick releases it.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@Config(sdk = [35], application = android.app.Application::class)
@RunWith(RobolectricTestRunner::class)
class PageCurlStateTest {

    /**
     * A frame clock that ticks on the test scheduler's virtual time.
     *
     * `settle` animates with `Animatable`, which asks its context for a
     * `MonotonicFrameClock`; there is none in a plain test scope, and a
     * real one would take real time. This hands out the virtual clock, so
     * a settle that does run finishes instantly — and, more to the point,
     * so a settle that runs when it should not is reported as a wrong
     * answer rather than as a missing clock.
     */
    private class VirtualFrameClock(
        private val scheduler: TestCoroutineScheduler,
    ) : MonotonicFrameClock {
        override suspend fun <R> withFrameNanos(onFrame: (Long) -> R): R {
            delay(FRAME_MS)
            return onFrame(scheduler.currentTime * NANOS_PER_MILLI)
        }

        private companion object {
            const val FRAME_MS = 16L
            const val NANOS_PER_MILLI = 1_000_000L
        }
    }

    private fun scopeOf(scheduler: TestCoroutineScheduler) =
        CoroutineScope(UnconfinedTestDispatcher(scheduler) + VirtualFrameClock(scheduler) + Job())

    private fun snapshot() =
        Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888).asImageBitmap()

    @Test
    fun `a released curl does not reveal a page that has not arrived`() = runTest {
        val gate = CompletableDeferred<Unit>()
        val scope = scopeOf(testScheduler)
        val curl = PageCurlState(scope)
        try {
            curl.begin(snapshot(), grabY = 900f, movesLeft = true, paper = 0) { gate.await() }
            curl.follow(travel = 300f, dy = 0f, height = 1800f)
            // The finger is down and the page has not answered: flat.
            assertEquals(0f, curl.drawnTravel(), 0f)

            curl.finish(width = 1000f, height = 1800f, radius = 100f, velocity = 0f) {}
            // Letting go early must not be what decides the page arrived.
            assertEquals(0f, curl.drawnTravel(), 0f)
        } finally {
            curl.drop()
            scope.cancel()
        }
    }

    @Test
    fun `a page that has arrived is revealed at once`() = runTest {
        val scope = scopeOf(testScheduler)
        val curl = PageCurlState(scope)
        try {
            // An arrival wait that answers immediately, which is the
            // ordinary case: the gate is open and the finger draws.
            curl.begin(snapshot(), grabY = 900f, movesLeft = true, paper = 0) {}
            curl.follow(travel = 300f, dy = 0f, height = 1800f)
            assertEquals(300f, curl.drawnTravel(), 0f)
        } finally {
            curl.drop()
            scope.cancel()
        }
    }
}
