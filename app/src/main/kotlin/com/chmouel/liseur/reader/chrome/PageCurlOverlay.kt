package com.chmouel.liseur.reader.chrome

import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * A page being curled off the book by a finger, and finished or put
 * back when the finger lifts.
 *
 * The book underneath has already turned: `PageTurner` jumps the
 * navigator and hands the snapshot of the departing page here, the way
 * it does for the lifted turn. What differs is that the snapshot goes
 * where the finger says rather than where a tween does, and that it
 * can be pulled back flat, at which point the navigator is sent back
 * to where it was.
 *
 * All of this runs on the main thread from the pointer loop and the
 * composition; nothing here is shared with another thread.
 */
@Stable
class PageCurlState(private val scope: CoroutineScope) {

    var page by mutableStateOf<ImageBitmap?>(null)
        private set

    /** Where the finger took hold, down the page. */
    var grabY by mutableFloatStateOf(0f)
        private set

    var tilt by mutableFloatStateOf(0f)
        private set

    var movesLeft by mutableStateOf(true)
        private set

    var paper by mutableIntStateOf(0)
        private set

    /** How far in the leading edge has come, in pixels. */
    var travel by mutableFloatStateOf(0f)
        private set

    /**
     * Held flat after the navigator has jumped, with the snapshot drawn
     * over the web view, so the curl does not begin — and pull back a
     * sheet to reveal what lies under it — until the page the reader
     * turned to has actually arrived.
     *
     * This is deliberately not a fixed number of frames. The jump the
     * snapshot stands over is asynchronous: `goForward` orders a scroll
     * of the columns on the web view's own queue and returns long before
     * they have moved. A fixed frame count is a guess about when that
     * scroll has landed and painted, and on a page with mathematics to
     * lay out the guess is regularly wrong — which is exactly the
     * "the animation plays but the screen stays on the old page, then
     * lurches over" the reader sees, because revealing early shows the
     * very page they were already on.
     *
     * So the caller hands over [pageReady], a suspending wait that
     * returns the moment the turn is known to have arrived (or after a
     * bounded timeout, which is the old guess and no worse). The finger
     * is free to move and keep updating [travel] meanwhile — the snapshot
     * just lies flat until then — so nothing about the drag feels slower;
     * only the moment of revealing is placed on the real page instead of
     * a bet on timing.
     */
    private var settled by mutableStateOf(false)
    private var running: Job? = null

    /**
     * The wait [begin] armed for the page to arrive, kept separately
     * from [running] so that letting go does not throw it away.
     *
     * A finger that flicks — down and up again before the navigator has
     * answered — used to cancel this and settle at once, which is the
     * very case the gate was added for: the snapshot peels off a page
     * that has not turned yet, the reader watches the old page, and then
     * it lurches over. [settle] joins this instead of cancelling it.
     */
    private var arrival: Job? = null
    private var settleToken = 0L

    val isRunning: Boolean get() = page != null

    /** Whether the finger still has the page. */
    var held = false
        private set

    fun begin(
        bitmap: ImageBitmap,
        grabY: Float,
        movesLeft: Boolean,
        paper: Int,
        pageReady: suspend () -> Unit = {},
    ) {
        running?.cancel()
        arrival?.cancel()
        val token = ++settleToken
        this.grabY = grabY
        this.movesLeft = movesLeft
        this.paper = paper
        tilt = 0f
        travel = 0f
        settled = false
        held = true
        page = bitmap
        arrival = scope.launch {
            // A begin the reader has already abandoned, or a newer turn,
            // must not settle the snapshot it no longer owns; every begin
            // bumps the token and a superseded one leaves [settled] alone.
            pageReady()
            if (token == settleToken) settled = true
        }
    }

    /** The finger has moved: the edge is [travel] pixels in, and the finger [dy] down. */
    fun follow(travel: Float, dy: Float, height: Float) {
        if (!held) return
        tilt = PageCurl.tilt(grabY, dy, height)
        this.travel = travel.coerceAtLeast(0f)
    }

    /** The finger has let go and the page is to leave; [onDone] once it has. */
    fun finish(width: Float, height: Float, radius: Float, velocity: Float, onDone: () -> Unit) {
        if (!held) return
        held = false
        val clear = PageCurl.travelToClear(width, height, grabY, tilt, radius)
        settle(to = clear, velocity = velocity) {
            page = null
            onDone()
        }
    }

    /** The finger has let go and the page is to lie back down; [onFlat] once it has. */
    fun restore(velocity: Float, onFlat: () -> Unit) {
        if (!held) return
        held = false
        settle(to = 0f, velocity = velocity, then = onFlat)
    }

    /** The book has gone back to where it was; nothing more to draw. */
    fun drop() {
        held = false
        running?.cancel()
        arrival?.cancel()
        page = null
    }

    private fun settle(to: Float, velocity: Float, then: () -> Unit) {
        // Joined, not cancelled: the finger letting go early must not be
        // what decides the page has arrived. Bounded all the same, so a
        // caller whose [pageReady] never answers cannot hold the sheet
        // flat for ever — the bound is the old frame-count guess, which
        // is no worse than the behaviour this replaced, and a [pageReady]
        // that answers at once costs nothing here.
        val pending = arrival
        running?.cancel()
        running = scope.launch {
            withTimeoutOrNull(ARRIVAL_JOIN_MS) { pending?.join() }
            settled = true
            Animatable(travel).animateTo(
                targetValue = to,
                animationSpec = spring(stiffness = SETTLE_STIFFNESS),
                initialVelocity = velocity,
            ) {
                travel = value
            }
            then()
        }
    }

    /** The travel to draw this frame: none until the frames after the jump have passed. */
    internal fun drawnTravel(): Float = if (settled) travel else 0f

    private companion object {
        const val SETTLE_STIFFNESS = 600f

        /**
         * How long a released curl waits for the arrival answer before
         * revealing anyway.
         *
         * The caller's own wait is already bounded and normally resolves
         * well inside this; it is here so that `settle` cannot be left
         * hanging by a wait that is not.
         */
        const val ARRIVAL_JOIN_MS = 500L
    }
}

/**
 * Draws the curled snapshot over the live navigator: the fold's shadow
 * on the page underneath, the ink side of the sheet bent over the roll,
 * and paper over the part that has turned face down.
 */
@Composable
fun PageCurlOverlay(state: PageCurlState, modifier: Modifier = Modifier) {
    val page = state.page ?: return
    val bitmap = page.asAndroidBitmap()
    val mesh = remember { PageCurl.Mesh(PageCurl.COLUMNS, PageCurl.ROWS) }
    val paint = remember { Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG) }
    val shadowPaint = remember { Paint(Paint.ANTI_ALIAS_FLAG) }
    val shadow = remember { Path() }
    // The shadow's gradient runs along the fold's normal, which turns
    // and stretches every frame while its colours do not. Built once and
    // moved with a matrix, so that holding a curl still allocates
    // nothing on the drawing path.
    val shadowShader = remember {
        android.graphics.LinearGradient(
            0f, 0f, 1f, 0f,
            intArrayOf(android.graphics.Color.BLACK, android.graphics.Color.TRANSPARENT),
            null,
            android.graphics.Shader.TileMode.CLAMP,
        )
    }
    val shadowMatrix = remember { Matrix() }
    // Vertex colours already carry the paper tint, so the tile is plain.
    val paperTile = remember {
        Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
            .apply { eraseColor(android.graphics.Color.WHITE) }
    }
    Canvas(modifier.fillMaxSize()) {
        val width = size.width
        val height = size.height
        if (width <= 0f || height <= 0f) return@Canvas
        val radius = PageCurl.RADIUS_DP.dp.toPx()
        PageCurl.mesh(
            width = width,
            height = height,
            travel = state.drawnTravel(),
            grabY = state.grabY,
            tilt = state.tilt,
            movesLeft = state.movesLeft,
            radius = radius,
            paper = state.paper,
            out = mesh,
        )
        drawIntoCanvas { canvas ->
            val native = canvas.nativeCanvas
            if (mesh.curled && mesh.lift > 0f) {
                drawFoldShadow(
                    native, mesh, width, height, mesh.radius,
                    shadow, shadowPaint, shadowShader, shadowMatrix,
                )
            }
            native.drawBitmapMesh(bitmap, mesh.cols, mesh.rows, mesh.vertices, 0, mesh.front, 0, paint)
            if (mesh.curled) {
                native.drawBitmapMesh(bitmap, mesh.cols, mesh.rows, mesh.vertices, 0, mesh.back, 0, paint)
                native.drawBitmapMesh(paperTile, mesh.cols, mesh.rows, mesh.vertices, 0, mesh.paper, 0, paint)
                native.drawBitmapMesh(paperTile, mesh.cols, mesh.rows, mesh.vertices, 0, mesh.highlight, 0, paint)
            }
        }
    }
}

/**
 * A soft band of shadow on the page being revealed, along the roll's
 * silhouette, fading away from it. Drawn as a strip the width of the
 * roll's reach, tinted by how upright the roll is.
 */
private fun drawFoldShadow(
    canvas: android.graphics.Canvas,
    mesh: PageCurl.Mesh,
    width: Float,
    height: Float,
    radius: Float,
    path: Path,
    paint: Paint,
    shader: android.graphics.LinearGradient,
    matrix: Matrix,
) {
    val reach = mesh.silhouette + radius * SHADOW_REACH
    if (reach <= 0f) return
    val diag = width + height
    // The strip lies along the fold line (perpendicular to the normal),
    // from the silhouette outwards along the normal by the reach.
    val nx = mesh.normalX
    val ny = mesh.normalY
    val tx = -ny
    val ty = nx
    val sx = mesh.foldX + nx * mesh.silhouette
    val sy = mesh.foldY + ny * mesh.silhouette
    path.rewind()
    path.moveTo(sx + tx * diag, sy + ty * diag)
    path.lineTo(sx - tx * diag, sy - ty * diag)
    path.lineTo(sx - tx * diag + nx * reach, sy - ty * diag + ny * reach)
    path.lineTo(sx + tx * diag + nx * reach, sy + ty * diag + ny * reach)
    path.close()
    // The unit gradient runs (0,0) to (1,0); turn it onto the normal,
    // stretch it to the reach, and put its start on the silhouette.
    matrix.setSinCos(ny, nx)
    matrix.preScale(reach, reach)
    matrix.postTranslate(sx, sy)
    shader.setLocalMatrix(matrix)
    paint.shader = shader
    // How dark the band is rides on the paint, since the shader's
    // colours are fixed: the roll standing further up casts more.
    paint.alpha = ((SHADOW_ALPHA * mesh.lift).coerceIn(0f, 1f) * 255f + 0.5f).toInt()
    canvas.drawPath(path, paint)
}

private const val SHADOW_ALPHA = 0.28f
private const val SHADOW_REACH = 0.6f
