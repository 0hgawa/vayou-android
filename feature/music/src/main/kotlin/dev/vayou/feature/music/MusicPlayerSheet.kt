package dev.vayou.feature.music

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.util.lerp as lerpFloat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import dev.vayou.core.media.Lyrics
import dev.vayou.core.media.Song
import dev.vayou.core.player.ui.musicMediaItem
import dev.vayou.core.player.ui.rememberMusicController
import dev.vayou.core.ui.designsystem.components.VayouArtwork
import dev.vayou.core.ui.designsystem.components.VayouArtworkRole
import dev.vayou.core.ui.theme.VayouTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * The audio player, as the bar above the navigation grown to the whole screen.
 *
 * The bar and the open player are one thing, collapsed and open: [fraction] runs from 0 (the bar) to
 * 1 (the whole screen), follows the finger while it is dragged, and settles at one end when it is let
 * go. Opening stretches the bar's own rectangle up to the edges of the screen -- its words fade as the
 * player's appear, its corners straighten -- and closing shrinks it back into the same place. Nothing
 * is created to open it: the session is already connected and the library stays where it was.
 */
@Stable
class MusicPlayerSheetState internal constructor(private val scope: CoroutineScope, initialFraction: Float = 0f) {

    private val progress = Animatable(initialFraction)

    /** 0 is the bar alone, 1 the whole screen. */
    val fraction: Float get() = progress.value

    val isOpen: Boolean get() = progress.targetValue > 0f || progress.value > 0f

    internal val targetFraction: Float get() = if (progress.isRunning) progress.targetValue else progress.value

    /**
     * Where the bar stands on the screen, which is where the player grows from and shrinks back to.
     * Null while there is no bar -- a first song, tapped before anything was playing -- and then the
     * player rises from the foot of the screen instead.
     */
    var barBounds by mutableStateOf<Rect?>(null)

    /** Where the bar's picture stands, which the cover grows out of and shrinks back into. */
    var barArtworkBounds by mutableStateOf<Rect?>(null)

    /** The last thing asked to play, and the screen picks it up once the session answers. */
    internal var request by mutableStateOf<MusicPlayRequest?>(null)
        private set

    fun expand() {
        scope.launch { progress.animateTo(1f, Settle) }
    }

    fun collapse() {
        scope.launch { progress.animateTo(0f, Settle) }
    }

    /**
     * Plays [uri] with [queue] after it. The player stays as it is: a tap in a list is a choice of
     * what to hear, not a request to look at it, and the bar already says what changed.
     */
    fun play(uri: String, queue: List<String>) {
        request = MusicPlayRequest(uri, queue.ifEmpty { listOf(uri) }, streamTitle = null)
    }

    /** A track from a share, which the library has never seen: it plays alone, under the file's name. */
    fun playStream(uri: String, title: String) {
        request = MusicPlayRequest(uri, listOf(uri), streamTitle = title)
    }

    internal fun consumed(handled: MusicPlayRequest) {
        if (request === handled) request = null
    }

    /** A drag of [deltaPx] over a screen [heightPx] tall: up opens, down closes. */
    fun dragBy(deltaPx: Float, heightPx: Float) {
        if (heightPx <= 0f) return
        scope.launch { progress.snapTo((progress.value - deltaPx / heightPx).coerceIn(0f, 1f)) }
    }

    /**
     * Where to rest once the finger lets go: a flick decides on its own, otherwise whichever end is
     * nearer. The threshold is generous on purpose -- a player that snaps back after a deliberate
     * half-drag feels like it refused.
     */
    fun settle(velocityPxPerSecond: Float) {
        val open = when {
            velocityPxPerSecond < -FlingVelocity -> true
            velocityPxPerSecond > FlingVelocity -> false
            else -> progress.value > 0.5f
        }
        if (open) expand() else collapse()
    }
}

@Composable
fun rememberMusicPlayerSheetState(): MusicPlayerSheetState {
    val scope = rememberCoroutineScope()
    // Saved across the activity being rebuilt -- turning the phone does that -- or the open player
    // folded back into the bar on every rotation. Saved as the end it is heading for, since a
    // rotation in the middle of a drag should land somewhere rather than half open.
    return rememberSaveable(
        saver = Saver(
            save = { if (it.targetFraction >= 0.5f) 1f else 0f },
            restore = { MusicPlayerSheetState(scope, initialFraction = it) },
        ),
    ) { MusicPlayerSheetState(scope) }
}

internal data class MusicPlayRequest(val uri: String, val queue: List<String>, val streamTitle: String?)

/**
 * The player growing out of the bar, drawn over everything while [state] is not fully collapsed.
 *
 * The real bar underneath is hidden while this is drawn (see [MusicPlayerSheetState.fraction]), so on
 * the first frame of a drag this is exactly the bar, in the bar's place, and it grows from there.
 * Dragged down anywhere a list inside it does not claim the gesture, it shrinks back; so does the
 * system's back and the chevron at its top.
 */
@Composable
fun MusicPlayerSheet(state: MusicPlayerSheetState, modifier: Modifier = Modifier) {
    val viewModel: MusicPlayerViewModel = hiltViewModel()
    val player = rememberMusicController()

    // Started here and not in the screen, which may not be composed yet: a song tapped in the
    // library has to begin playing whether or not the player has grown far enough to draw.
    val request = state.request
    LaunchedEffect(player, request) {
        val controller = player ?: return@LaunchedEffect
        val asked = request ?: return@LaunchedEffect
        val queue = if (asked.streamTitle == null) {
            viewModel.resolve(asked.queue).map(::musicMediaItem)
        } else {
            listOf(musicMediaItem(uri = asked.uri, title = asked.streamTitle))
        }
        if (queue.isNotEmpty()) {
            controller.setMediaItems(queue, queue.indexOfFirst { it.mediaId == asked.uri }.coerceAtLeast(0), 0L)
            controller.prepare()
            controller.play()
        }
        // Last, and not first: the request is one of this effect's keys, so clearing it restarts the
        // effect -- cleared before the queue was resolved, it cancelled itself and nothing played.
        state.consumed(asked)
    }

    BackHandler(enabled = state.isOpen) { state.collapse() }

    // Read in composition only as two yes/no answers, so a frame of the animation re-runs nothing
    // but layout and drawing: the rectangle, its corners and its fades all read the fraction there.
    val isShown by remember(state) { derivedStateOf { state.fraction > 0f } }
    val isMoving by remember(state) { derivedStateOf { state.fraction > 0f && state.fraction < 1f } }

    // The cover travels on its own, from the bar's picture to its place in the player, over both:
    // the one thing the eye follows from the small end to the big one. Both real pictures are
    // hidden while it moves. Where the cover sits is kept in the player's own frame, which is the
    // screen's once the player is open.
    var playerFrame by remember { mutableStateOf<LayoutCoordinates?>(null) }
    var coverInPlayer by remember { mutableStateOf<Rect?>(null) }
    var coverModel by remember { mutableStateOf<Any?>(null) }
    if (!isShown) return
    val travels = coverInPlayer != null

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val screenWidthDp = maxWidth
        val screenHeightDp = maxHeight
        val surface = VayouTheme.colors.surface
        val fallbackBarHeight = with(LocalDensity.current) { FallbackBarHeight.toPx() }
        val drag = rememberDraggableState { delta -> state.dragBy(-delta, constraints.maxHeight.toFloat()) }

        Box(
            modifier = Modifier
                // Placed and sized by hand: the rectangle is the bar's at 0 and the screen's at 1.
                .layout { measurable, constraints ->
                    val width = constraints.maxWidth.toFloat()
                    val height = constraints.maxHeight.toFloat()
                    val fraction = state.fraction
                    // Without a bar to grow from, a strip at the foot of the screen stands in for it.
                    val bar = state.barBounds ?: Rect(0f, height - fallbackBarHeight, width, height)
                    val left = lerpFloat(bar.left, 0f, fraction)
                    val top = lerpFloat(bar.top, 0f, fraction)
                    val right = lerpFloat(bar.right, width, fraction)
                    val bottom = lerpFloat(bar.bottom, height, fraction)
                    val placeable = measurable.measure(
                        Constraints.fixed((right - left).roundToInt().coerceAtLeast(0), (bottom - top).roundToInt().coerceAtLeast(0)),
                    )
                    layout(width.roundToInt(), height.roundToInt()) {
                        placeable.place(left.roundToInt(), top.roundToInt())
                    }
                }
                .graphicsLayer {
                    clip = true
                    shape = RoundedCornerShape(lerp(BarCorner, 0.dp, state.fraction))
                }
                // Clear at first: the bar's face draws its own card, and the screen's ground comes in
                // under it as the rectangle leaves the bar's size.
                .drawBehind { drawRect(surface.copy(alpha = (state.fraction / BarFadeEnd).coerceIn(0f, 1f))) }
                .draggable(
                    state = drag,
                    orientation = Orientation.Vertical,
                    onDragStopped = { velocity -> state.settle(velocity) },
                ),
        ) {
            // The player is laid out at the size of the screen and shown through the growing
            // rectangle, so nothing in it reflows while it opens -- it is uncovered, not squeezed.
            Box(
                modifier = Modifier
                    .requiredSize(screenWidthDp, screenHeightDp)
                    .align(Alignment.TopStart)
                    .onPlaced { playerFrame = it }
                    .graphicsLayer {
                        alpha = ((state.fraction - PlayerFadeStart) / (PlayerFadeEnd - PlayerFadeStart)).coerceIn(0f, 1f)
                    },
            ) {
                MusicNowPlaying(
                    player = player,
                    viewModel = viewModel,
                    onBack = state::collapse,
                    coverModifier = Modifier.graphicsLayer {
                        alpha = if (travels && state.fraction < 1f) 0f else 1f
                    },
                    onCoverPlaced = { cover ->
                        coverInPlayer = cover?.let { playerFrame?.takeIf { it.isAttached }?.localBoundingBoxOf(it, false) }
                    },
                    onCoverChange = { coverModel = it },
                )
            }
            // The bar's own face, on top while the rectangle is still bar-sized, fading as it grows.
            // Kept for as long as the player is, so it is already there when the player closes
            // again; but not placed once it has faded -- invisible, it would still sit over the top
            // of the open player and take the taps meant for its buttons.
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .layout { measurable, constraints ->
                        val placeable = measurable.measure(constraints)
                        layout(placeable.width, placeable.height) {
                            if (state.fraction < BarFadeEnd) placeable.place(0, 0)
                        }
                    }
                    .graphicsLayer { alpha = (1f - state.fraction / BarFadeEnd).coerceIn(0f, 1f) },
            ) {
                MusicMiniController(onExpand = state::expand, showsArtwork = !travels, slidesIn = false)
            }
        }
        val target = coverInPlayer
        if (isMoving && target != null) {
            val fallbackArtwork = with(LocalDensity.current) { FallbackArtworkSize.toPx() }
            VayouArtwork(
                model = coverModel,
                iconTint = VayouTheme.colors.onSurfaceVariant,
                role = VayouArtworkRole.Ghost,
                shape = RectangleShape,
                modifier = Modifier
                    .layout { measurable, constraints ->
                        val fraction = state.fraction
                        val height = constraints.maxHeight.toFloat()
                        val start = state.barArtworkBounds?.takeIf { state.barBounds != null }
                            ?: Rect(
                                left = fallbackArtwork / 2,
                                top = height - fallbackBarHeight / 2 - fallbackArtwork / 2,
                                right = fallbackArtwork * 1.5f,
                                bottom = height - fallbackBarHeight / 2 + fallbackArtwork / 2,
                            )
                        val left = lerpFloat(start.left, target.left, fraction)
                        val top = lerpFloat(start.top, target.top, fraction)
                        val size = lerpFloat(start.width, target.width, fraction).roundToInt().coerceAtLeast(0)
                        val placeable = measurable.measure(Constraints.fixed(size, size))
                        layout(constraints.maxWidth, constraints.maxHeight) {
                            placeable.place(left.roundToInt(), top.roundToInt())
                        }
                    }
                    .graphicsLayer {
                        clip = true
                        shape = RoundedCornerShape(lerp(MiniCorner, CoverCorner, state.fraction))
                    },
            )
        }
    }
}

/**
 * What the open player shows: the screen itself, and the three things it is told about the track
 * playing -- the menu, the star and the words -- followed from the session as the queue moves on.
 *
 * In the app's own theme, light or dark: it is a part of the app that grew, not a separate window.
 */
@Composable
private fun MusicNowPlaying(
    player: MediaController?,
    viewModel: MusicPlayerViewModel,
    onBack: () -> Unit,
    coverModifier: Modifier,
    onCoverPlaced: (LayoutCoordinates?) -> Unit,
    onCoverChange: (Any?) -> Unit,
) {
    val preferences by viewModel.preferences.collectAsStateWithLifecycle()

    // Which track the menu is about. Followed from the session: the queue moves on by itself, and a
    // menu still pointing at the track before this one would edit the wrong file.
    var playingUri by remember { mutableStateOf<String?>(null) }
    DisposableEffect(player) {
        val controller = player ?: return@DisposableEffect onDispose {}
        playingUri = controller.currentMediaItem?.mediaId
        val listener = object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                playingUri = mediaItem?.mediaId
            }
        }
        controller.addListener(listener)
        onDispose { controller.removeListener(listener) }
    }
    // Null for a track from a share, which the library has never seen: there is nothing to tag, star
    // or delete, so the key is not drawn at all.
    var playingSong by remember { mutableStateOf<Song?>(null) }
    LaunchedEffect(playingUri) {
        playingSong = playingUri?.let { viewModel.resolve(listOf(it)).firstOrNull() }
    }
    val library: MusicViewModel = hiltViewModel()
    val playlists by library.playlists.collectAsStateWithLifecycle()

    var lyrics by remember { mutableStateOf<Lyrics?>(null) }
    LaunchedEffect(playingSong) {
        lyrics = playingSong?.let { viewModel.lyricsFor(it) }
    }

    NowPlayingScreen(
        player = player,
        preferences = preferences,
        onSavePreferences = viewModel::updatePreferences,
        onBack = onBack,
        menu = { playingSong?.let { NowPlayingMenu(song = it, viewModel = library, playlists = playlists) } },
        lyrics = lyrics,
        coverModifier = coverModifier,
        onCoverPlaced = onCoverPlaced,
        onCoverChange = onCoverChange,
        favourite = {
            playingSong?.let {
                NowPlayingStar(song = it, viewModel = library, favouriteUris = playlists.favouriteUris)
            }
        },
    )
}

/** Material's emphasized curve at the length it gives a container growing to the whole screen: quick off the mark, unhurried into place. */
private val Settle = tween<Float>(durationMillis = 400, easing = CubicBezierEasing(0.2f, 0f, 0f, 1f))

/** Pixels a second: past this a let-go is a flick, and the direction alone decides. */
private const val FlingVelocity = 1200f

/** The bar's corner, which the growing rectangle starts from and straightens out of. */
private val BarCorner = 16.dp

/** How far open the bar's face is gone by, and how far before the player's starts to show. */
private const val BarFadeEnd = 0.25f

private const val PlayerFadeStart = 0.2f

/** Opaque by here: past it the rest of the way is the cover settling, not the screen arriving. */
private const val PlayerFadeEnd = 0.7f

/** The picture's corners at each end: the bar's small tile and the player's cover. */
private val MiniCorner = 8.dp
private val CoverCorner = 20.dp

/** The bar's picture, when there is no bar to measure it from. */
private val FallbackArtworkSize = 40.dp

/** The strip the player rises from when there is no bar on screen yet. */
private val FallbackBarHeight = 72.dp
