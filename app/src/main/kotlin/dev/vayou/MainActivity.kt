package dev.vayou

import android.content.Intent
import android.graphics.Color.TRANSPARENT
import android.os.Build
import android.os.Bundle
import androidx.activity.SystemBarStyle
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material3.windowsizeclass.ExperimentalMaterial3WindowSizeClassApi
import androidx.compose.material3.windowsizeclass.WindowWidthSizeClass
import androidx.compose.material3.windowsizeclass.calculateWindowSizeClass
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.google.accompanist.permissions.ExperimentalPermissionsApi
import com.google.accompanist.permissions.isGranted
import com.google.accompanist.permissions.rememberPermissionState
import dagger.hilt.android.AndroidEntryPoint
import dev.vayou.core.common.storagePermission
import dev.vayou.core.data.repository.PreferencesRepository
import dev.vayou.core.media.sync.MediaSynchronizer
import dev.vayou.core.model.ThemeConfig
import dev.vayou.core.ui.designsystem.components.LocalShowsPlayedProgress
import dev.vayou.core.ui.designsystem.components.LocalVayouMessages
import dev.vayou.core.ui.designsystem.components.VayouMessageHost
import dev.vayou.core.ui.designsystem.components.VayouNavBar
import dev.vayou.core.ui.designsystem.components.VayouNavBarItem
import dev.vayou.core.ui.designsystem.components.VayouNavRail
import dev.vayou.core.ui.designsystem.components.VayouScaffold
import dev.vayou.core.ui.designsystem.components.rememberVayouMessages
import dev.vayou.core.ui.theme.VayouDynamicColor
import dev.vayou.core.ui.theme.VayouTheme
import dev.vayou.feature.library.LibraryScreen
import dev.vayou.feature.music.MusicMiniController
import dev.vayou.feature.music.MusicPlayerSheet
import dev.vayou.feature.music.MusicScreen
import dev.vayou.feature.music.rememberMusicPlayerSheetState
import dev.vayou.feature.network.NetworkScreen
import dev.vayou.feature.player.PlayerActivity
import dev.vayou.feature.player.VideoMiniController
import dev.vayou.feature.settings.SettingsScreen
import javax.inject.Inject

/**
 * A [FragmentActivity] and not a plain ComponentActivity, for one reason: the system's own lock
 * prompt is a fragment, and the private folder asks for it. Everything else here is the same.
 */
@AndroidEntryPoint
class MainActivity : FragmentActivity() {

    @Inject
    lateinit var synchronizer: MediaSynchronizer

    @Inject
    lateinit var preferencesRepository: PreferencesRepository

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val preferences by preferencesRepository.applicationPreferences.collectAsStateWithLifecycle()
            val playerPreferences by preferencesRepository.playerPreferences.collectAsStateWithLifecycle()
            val isDark = when (preferences.themeConfig) {
                ThemeConfig.SYSTEM -> isSystemInDarkTheme()
                ThemeConfig.OFF -> false
                ThemeConfig.ON -> true
            }

            // Transparent on both, following whichever scheme the app is drawing in. The bare call
            // lays a nine-tenths white plate under the navigation bar, and edge-to-edge with an
            // opaque strip at the bottom is not edge-to-edge.
            //
            // Reapplied when the scheme changes, so picking a theme turns the system bars' icons
            // with everything else rather than leaving them dark on a dark bar.
            LaunchedEffect(isDark) {
                enableEdgeToEdge(
                    statusBarStyle = SystemBarStyle.auto(TRANSPARENT, TRANSPARENT) { isDark },
                    navigationBarStyle = SystemBarStyle.auto(TRANSPARENT, TRANSPARENT) { isDark },
                )
                // Android would otherwise put its own translucent plate behind a transparent bar.
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    window.isNavigationBarContrastEnforced = false
                }
            }

            VayouTheme(
                darkTheme = isDark,
                // Only for a dark theme that was asked for, never one inherited from the system:
                // black is the fourth choice in the settings, and "follow the system" is a
                // different one. An older build could store the pair that means both.
                highContrastDarkTheme = preferences.useHighContrastDarkTheme &&
                    preferences.themeConfig == ThemeConfig.ON,
                dynamicColor = if (preferences.useDynamicColors) {
                    VayouDynamicColor.Full
                } else {
                    VayouDynamicColor.None
                },
            ) {
                CompositionLocalProvider(
                    LocalShowsPlayedProgress provides preferences.markLastPlayedMedia,
                ) {
                    VayouApp(
                        onPermissionGranted = synchronizer::startSync,
                        isBackgroundPlay = playerPreferences.autoBackgroundPlay,
                        onPlayVideo = { request ->
                            startActivity(
                                PlayerActivity.intentFor(
                                    context = this,
                                    uri = request.uri,
                                    title = request.title,
                                    subtitles = request.subtitles,
                                    startAtBeginning = request.startAtBeginning,
                                    queue = request.queue,
                                    queueTitles = request.queueTitles,
                                    isLive = request.isLive,
                                ),
                            )
                        },
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalPermissionsApi::class, ExperimentalMaterial3WindowSizeClassApi::class)
@Composable
private fun VayouApp(
    onPermissionGranted: () -> Unit,
    /** Whether a film could still be running with the player closed, which is what decides whether
     *  the bar below binds to the session at all. */
    isBackgroundPlay: Boolean,
    onPlayVideo: (PlaybackTarget) -> Unit,
) {
    // Whether the system has answered at all, which is not the same as having said no. A first
    // composition has no permission and no refusal either, and a screen that reads the first for
    // the second tells the viewer it was turned down before it has finished asking.
    var answered by remember { mutableStateOf(false) }
    val permission = rememberPermissionState(storagePermission) { answered = true }
    val granted = permission.status.isGranted

    // Asked for on arrival rather than behind a button: there is nothing to show without it, and a
    // screen whose only content is a request for the thing it needs is a worse way to ask.
    LaunchedEffect(Unit) {
        if (!granted) permission.launchPermissionRequest()
    }

    // The scan runs once the answer is yes, and again on a later yes if the first was no.
    LaunchedEffect(granted) {
        if (granted) onPermissionGranted()
    }

    val context = LocalContext.current
    var destination by rememberSaveable { mutableStateOf(TopLevelDestination.Video) }
    val items = TopLevelDestination.entries.map {
        VayouNavBarItem(icon = it.icon, selectedIcon = it.selectedIcon, label = stringResource(it.label))
    }
    val onSelect: (Int) -> Unit = { destination = TopLevelDestination.entries[it] }

    // Material puts navigation on a side rail once the window is Medium wide. On a phone that is
    // landscape, where a bottom bar would also eat height that is already scarce.
    val useRail = calculateWindowSizeClass(LocalActivity.current as FragmentActivity)
        .widthSizeClass != WindowWidthSizeClass.Compact

    // What each destination scrolled to and had open, kept while another is on screen. Without
    // this, leaving a tab disposes its composition and coming back starts it at the top.
    val stateHolder = rememberSaveableStateHolder()

    // One place for the whole app to say what it just did. Held here rather than per screen: the
    // message outlives the sheet or the dialog that caused it, and a tab change should not cut a
    // sentence in half.
    val messages = rememberVayouMessages()

    // The audio player, collapsed into the bar above the navigation and opened over the whole app.
    // One state for both ends, so a tap on a song, a tap on the bar and a drag on it all move the
    // same thing.
    val musicSheet = rememberMusicPlayerSheetState()
    val screenHeightPx = LocalWindowInfo.current.containerSize.height.toFloat()
    val liftFromBar = rememberDraggableState { delta -> musicSheet.dragBy(-delta, screenHeightPx) }

    Box(modifier = Modifier.fillMaxSize()) {
    Row(modifier = Modifier.fillMaxSize()) {
        if (useRail) {
            VayouNavRail(items = items, selectedIndex = destination.ordinal, onItemSelected = onSelect)
        }
        VayouScaffold(
            snackbarHost = { VayouMessageHost(messages) },
            modifier = Modifier
                .weight(1f)
                // The rail already padded the leading inset. Marking it consumed stops the screen
                // beside it from padding that side a second time.
                .then(
                    if (useRail) {
                        Modifier.consumeWindowInsets(WindowInsets.safeDrawing.only(WindowInsetsSides.Start))
                    } else {
                        Modifier
                    },
                ),
            bottomBar = {
                // Above the navigation, and outside the rail check: on a wide window there is no
                // bottom bar to sit on, and the bar is still where a minimised player lives.
                Column {
                    // Above the music bar, though the two can never both be showing: between the
                    // strict question one asks of the session's media type and the loose one the
                    // other asks, every item lands in exactly one of them.
                    VideoMiniController(
                        isBackgroundPlay = isBackgroundPlay,
                        onExpand = { uri, title, isLive ->
                            // Named rather than raised empty. Closing the player destroys the
                            // activity, so there is no instance to bring forward, and one built
                            // fresh with nothing named ends on the screen that shuts when no
                            // television is selected. Whether it is live travels with it, or a
                            // channel would reopen dressed as a film and rearrange itself once the
                            // stream answered.
                            context.startActivity(
                                PlayerActivity.intentFor(context, uri, title, isLive = isLive)
                                    .addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT),
                            )
                        },
                    )
                    MusicMiniController(
                        onExpand = musicSheet::expand,
                        onArtworkPlaced = { musicSheet.barArtworkBounds = it },
                        modifier = Modifier
                            // Where the player grows from and shrinks back to; nothing while the
                            // bar is not showing, so the player then rises from the foot instead.
                            .onGloballyPositioned { bar ->
                                musicSheet.barBounds = bar.boundsInRoot().takeIf { bar.size.height > 0 }
                            }
                            // Hidden while the player is open at all: the player draws this bar's
                            // face itself, in this place, and grows from it.
                            .graphicsLayer { alpha = if (musicSheet.fraction > 0f) 0f else 1f }
                            .draggable(
                                state = liftFromBar,
                                orientation = Orientation.Vertical,
                                onDragStopped = { velocity -> musicSheet.settle(velocity) },
                            ),
                    )
                    if (!useRail) {
                        VayouNavBar(items = items, selectedIndex = destination.ordinal, onItemSelected = onSelect)
                    }
                }
            },
        ) {
            CompositionLocalProvider(LocalVayouMessages provides messages) {
                stateHolder.SaveableStateProvider(destination) {
                    when (destination) {
                        TopLevelDestination.Video -> LibraryScreen(
                            isGranted = granted.takeIf { it || answered },
                            onPlayVideo = { uri, title -> onPlayVideo(PlaybackTarget(uri, title)) },
                            onPlayFromStart = { uri, title ->
                                onPlayVideo(PlaybackTarget(uri, title, startAtBeginning = true))
                            },
                        )
                        TopLevelDestination.Audio -> MusicScreen(
                            onPlaySong = { song, queue -> musicSheet.play(song.uriString, queue.map { it.uriString }) },
                        )
                        TopLevelDestination.Network -> NetworkScreen(
                            onPlay = { uri, title, subtitles ->
                                onPlayVideo(PlaybackTarget(uri, title, subtitles))
                            },
                            onPlayFromStart = { uri, title, subtitles ->
                                onPlayVideo(PlaybackTarget(uri, title, subtitles, startAtBeginning = true))
                            },
                            onPlayChannel = { uri, title, queue, queueTitles ->
                                onPlayVideo(
                                    PlaybackTarget(
                                        uri = uri,
                                        title = title,
                                        queue = queue,
                                        queueTitles = queueTitles,
                                        isLive = true,
                                    ),
                                )
                            },
                            onPlayAudio = musicSheet::playStream,
                            onBackAtRoot = { destination = TopLevelDestination.Video },
                        )
                        TopLevelDestination.Settings -> SettingsScreen()
                    }
                }
            }
        }
    }
    // Over the navigation and the bar it unfolds from, so the open player is the whole screen.
    MusicPlayerSheet(state = musicSheet)
    }
}

/**
 * What to open the player on.
 *
 * A type rather than four positional arguments: two of them are lists of strings and a boolean, and
 * a call site that gets them in the wrong order still compiles.
 */
private data class PlaybackTarget(
    val uri: String,
    val title: String,
    val subtitles: List<String> = emptyList(),
    val startAtBeginning: Boolean = false,
    val queue: List<String> = emptyList(),
    val queueTitles: List<String> = emptyList(),
    val isLive: Boolean = false,
)
