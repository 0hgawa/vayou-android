package dev.vayou.feature.player

import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.media3.common.MediaMetadata
import dev.vayou.core.player.close
import dev.vayou.core.ui.designsystem.VayouIcons
import dev.vayou.core.ui.designsystem.components.VayouArtwork
import dev.vayou.core.ui.designsystem.components.VayouIconButton
import dev.vayou.core.ui.designsystem.components.VayouMiniPlayer
import dev.vayou.core.ui.theme.VayouTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * A film playing somewhere other than on the player, from anywhere else in the app.
 *
 * Two halves of one situation, seen from two distances: a film sent to a television, and a film
 * left running when the player was closed. The first had a bar of its own; the second appeared
 * nowhere at all, because the music bar turns films away on purpose -- so the only way back to it
 * was to find the file and open it again, which starts it over rather than returning to it.
 *
 * The difference worth showing is *where* it is playing, and that is the glyph beside the title and
 * the line under it.
 *
 * The music bar asks the strict question of the session's media type and this asks the loose one,
 * of the same field, so between them every item lands in exactly one bar and the two can never be
 * on screen together. Loose is not laxness: what a television is playing comes back through the
 * cast converter carrying no type at all.
 *
 * [onExpand] is handed what to reopen with. It names the film rather than bringing the player
 * forward empty, because closing the player destroyed the activity: there is no instance to raise,
 * and one built fresh with nothing named ends on the screen that shuts when no television is
 * selected. Naming it is only safe because [PlayerViewModel.open] now recognises a film already
 * running and leaves it alone.
 */
@Composable
fun VideoMiniController(
    /** Whether the sound is set to carry on once the player is left. */
    isBackgroundPlay: Boolean,
    onExpand: (uri: String, title: String?, isLive: Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    val route = rememberSelectedRoute()
    // What decides whether to look is the switch, not what is shown. Binding to the session starts
    // the service, and the service builds the player, the decoders and the whole cast framework --
    // so it is asked for only where a film could still be running: a television selected, or the
    // switch on. With neither, closing the player empties the session and there would be nothing
    // to find.
    val isWanted = route != null || isBackgroundPlay
    val controller = rememberPlaybackController(isWanted = isWanted)

    var uri by remember { mutableStateOf<String?>(null) }
    var isPlaying by remember { mutableStateOf(false) }
    var isLive by remember { mutableStateOf(false) }
    var title by remember { mutableStateOf("") }
    var progress by remember { mutableFloatStateOf(0f) }

    // Forgotten when there is no longer anywhere a film could be playing -- and not when the
    // connection goes, which is a different thing entirely. The controller is let go every time
    // this screen stops and taken again when it starts, so a trip into the player releases it
    // twice; clearing on that slid the bar off the bottom and back up on every return. What is
    // playing does not change while we are away. The music bar beside this one says the same.
    LaunchedEffect(isWanted) { if (!isWanted) uri = null }

    LaunchedEffect(controller) {
        val player = controller ?: return@LaunchedEffect
        // Polled rather than listened to: the position moves without an event, and this bar is a
        // progress line and a play button -- everything on it changes with the clock.
        while (true) {
            val item = player.currentMediaItem
            when {
                // What the session actually holds, and not the setting that made this look: a bar
                // that appeared on the strength of a switch would be a bar over nothing.
                item != null -> {
                    uri = item.mediaId.takeIf { item.mediaMetadata.mediaType != MediaMetadata.MEDIA_TYPE_MUSIC }
                    isLive = player.isCurrentMediaItemLive
                    title = item.mediaMetadata.title?.toString().orEmpty()
                }
                // Nothing queued at all, which is a session that has ended rather than one in the
                // middle of something.
                player.mediaItemCount == 0 -> uri = null
                // Otherwise a gap, and the reading stands. Putting one film on in place of another
                // empties the timeline for an instant -- it travels to this side of the session a
                // message at a time -- and a bar that believed the first sample to land in that
                // instant slid off the bottom of the screen and back up again, on every change of
                // film.
            }
            isPlaying = player.isPlaying
            progress = (player.currentPosition.toFloat() / player.duration.coerceAtLeast(1)).coerceIn(0f, 1f)
            delay(TickMs)
        }
    }

    val current = uri
    val deviceName = route?.name ?: stringResource(R.string.cast)

    VayouMiniPlayer(
        visible = current != null,
        // The room is the subject when the film has no name to show: a bar reading "Cast" over
        // "Cast" says nothing twice.
        title = title.ifEmpty { if (route != null) deviceName else stringResource(R.string.background_play) },
        // Where it is playing. Nothing to say for a film on this phone -- the glyph beside it
        // already says so, and a second line repeating it is a line saying nothing.
        subtitle = if (route != null && title.isNotEmpty()) deviceName else "",
        progress = progress,
        onClick = { current?.let { onExpand(it, title.ifEmpty { null }, isLive) } },
        modifier = modifier,
        leading = {
            VayouArtwork(
                model = current,
                iconTint = VayouTheme.colors.onSurfaceVariant,
                modifier = Modifier.size(ArtworkSize),
                icon = if (route != null) VayouIcons.Cast else VayouIcons.Headset,
                shape = VayouTheme.shapes.small,
            )
        },
        actions = {
            VayouIconButton(
                onClick = {
                    val player = controller ?: return@VayouIconButton
                    if (player.isPlaying) player.pause() else player.play()
                },
            ) {
                Icon(
                    imageVector = if (isPlaying) VayouIcons.PauseFilled else VayouIcons.Play,
                    contentDescription = stringResource(if (isPlaying) R.string.pause else R.string.play),
                    tint = VayouTheme.colors.onSurface,
                )
            }
            // The way out, which this bar needs and the music bar does not: a song ends and takes
            // the bar with it, while a film left running was put there on purpose and stays until
            // it is told otherwise. Without this the only way to end it is the notification, which
            // means leaving the app to stop something the app is showing.
            VayouIconButton(onClick = { scope.launch { controller?.close() } }) {
                Icon(
                    imageVector = VayouIcons.Close,
                    contentDescription = stringResource(R.string.close),
                    tint = VayouTheme.colors.onSurface,
                )
            }
        },
    )
}

/** Twice a second, which is what a progress line under a title needs and no more. */
private const val TickMs = 500L

/** The same square the music bar leads with, so the two stack as one object. */
private val ArtworkSize = 40.dp
