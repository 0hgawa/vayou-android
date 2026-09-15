package dev.vayou.feature.player

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.mediarouter.media.MediaRouteSelector
import androidx.mediarouter.media.MediaRouter
import com.google.android.gms.cast.CastMediaControlIntent
import dev.vayou.core.ui.designsystem.VayouIcons
import dev.vayou.core.ui.designsystem.components.VayouCancelButton
import dev.vayou.core.ui.designsystem.components.VayouCircularProgress
import dev.vayou.core.ui.designsystem.components.VayouDialog
import dev.vayou.core.ui.designsystem.components.VayouIconButton
import dev.vayou.core.ui.designsystem.components.VayouSheetDefaults
import dev.vayou.core.ui.designsystem.components.VayouTextButton
import dev.vayou.core.ui.theme.VayouTheme
import kotlinx.coroutines.delay

/**
 * The cast key.
 *
 * Lit once a television is playing, so the bar says where the sound is going without being
 * opened. Android's own output switcher offers the same routes from the volume keys; this is the
 * one inside the app, for whoever is looking at the player rather than at the system.
 *
 * It reads the route directly rather than a session object of our own. What is casting is a fact
 * the framework already holds, and a second copy of it is a second thing to keep true.
 */
/**
 * The name of the receiver the sound is going to, or null while it is coming out of the phone.
 *
 * The route stays in here: what another screen needs is the name to print, not a handle on the
 * framework's routing.
 */
@Composable
fun rememberCastRouteName(): String? = rememberSelectedRoute()?.name

@Composable
fun CastButton(modifier: Modifier = Modifier, onVideo: Boolean = false) {
    val route = rememberSelectedRoute()
    var isChooserOpen by remember { mutableStateOf(false) }

    val glyph: @Composable () -> Unit = {
        Icon(
            // One glyph in both states, and never a second shape for the second state. The filled
            // variant the icon set offers was not a variation at all but a solid rounded
            // square with the waves cut out of it: on a white bar, a black block where every other
            // button is a line, and a jump in weight nothing else here makes.
            //
            // Android's own cast icon can fill on connecting because it has a screen in it to fill.
            // This one is the waves alone, which is why filling it had to invent a box.
            imageVector = VayouIcons.Cast,
            contentDescription = stringResource(R.string.cast),
            // Over a film nothing changes: the key sits on a disc of its own there, and the disc
            // is already the mark. On the bar the glyph turns over with the plate under it, so
            // the two are read as one key rather than as a key that changed colour.
            tint = if (route == null || onVideo) LocalContentColor.current else VayouTheme.colors.inverseOnSurface,
            modifier = Modifier.size(VayouTheme.iconSize.md),
        )
    }

    if (onVideo) {
        // Over a film the key already stands on a disc of its own, which is what carries it against
        // a picture. A second plate under that would be a disc on a disc.
        PlayerButton(modifier = modifier, onClick = { isChooserOpen = true }, content = glyph)
    } else {
        VayouIconButton(
            modifier = modifier,
            onClick = { isChooserOpen = true },
            // Turned over while a television has it: a dark plate with a light key on it in the
            // light theme, and the other way round in the dark one. A state is easier to read as
            // a shape that fills than as a colour, and a colour would have to say which state it
            // is -- amber here would be the fourth thing wearing it, after night mode, the sleep
            // timer and background play.
            containerColor = if (route == null) Color.Transparent else VayouTheme.colors.inverseSurface,
            content = glyph,
        )
    }

    if (isChooserOpen) {
        val onDismiss = { isChooserOpen = false }
        if (route == null) CastChooser(onDismiss) else CastConnected(route, onDismiss)
    }
}

/**
 * The television being played to, or null while everything is coming out of the phone.
 *
 * Asked of the router every time rather than mirrored into a value of its own. A mirror is only
 * ever as true as the last event that wrote it, and events are changes: a receiver already selected
 * when this screen arrives announces nothing, because from the router's side nothing happened. The
 * first read then stood for ever -- and it lands while the cast provider is still connecting, which
 * is early enough to read "nothing is selected" on a phone that is casting.
 *
 * That silence was unrecoverable rather than merely wrong. Believing nothing was selected, the key
 * opened the chooser; picking the receiver asked to select a route the router already had selected,
 * which it discards without a word; and the next press did the same. [CastChooser] guards its half
 * of that.
 *
 * The callbacks stay, as the signal to look again -- [state] is what makes a look happen.
 */
@Composable
internal fun rememberSelectedRoute(): MediaRouter.RouteInfo? {
    val router = rememberMediaRouter() ?: return null
    var state by remember { mutableIntStateOf(0) }

    DisposableEffect(router) {
        val callback = object : MediaRouter.Callback() {
            override fun onRouteSelected(router: MediaRouter, route: MediaRouter.RouteInfo, reason: Int) {
                state++
            }

            override fun onRouteUnselected(router: MediaRouter, route: MediaRouter.RouteInfo, reason: Int) {
                state++
            }

            // The provider answering, which is the event the first read was too early for: the
            // receiver was selected all along and this is the moment it becomes visible.
            override fun onRouteAdded(router: MediaRouter, route: MediaRouter.RouteInfo) {
                state++
            }

            override fun onRouteChanged(router: MediaRouter, route: MediaRouter.RouteInfo) {
                state++
            }
        }
        // Passive: this only wants to know what is already selected, and an active scan holds the
        // Wi-Fi awake for as long as the screen is up.
        router.addCallback(CastRoutes, callback)
        onDispose { router.removeCallback(callback) }
    }

    // Read on every pass, and again whenever the screen comes back: another app can end a session
    // while this one is away, and the router says so to nobody who was not listening at the time.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_START) state++
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }

    return remember(state) { router.selectedRoute.takeIf { it.isReceiver } }
}

/**
 * The televisions on this network.
 *
 * An active scan, unlike the passive one above: this dialog exists to find something, and a
 * receiver that has not announced itself since the app opened would otherwise never appear. It ends
 * when the dialog closes.
 */
@Composable
private fun CastChooser(onDismiss: () -> Unit) {
    val router = rememberMediaRouter()
    val routes = remember { mutableStateListOf<MediaRouter.RouteInfo>() }
    var isSearching by remember { mutableStateOf(true) }

    DisposableEffect(router) {
        if (router == null) return@DisposableEffect onDispose {}
        val callback = object : MediaRouter.Callback() {
            override fun onRouteAdded(router: MediaRouter, route: MediaRouter.RouteInfo) {
                if (route.matchesSelector(CastRoutes) && route !in routes) routes += route
            }

            override fun onRouteRemoved(router: MediaRouter, route: MediaRouter.RouteInfo) {
                routes -= route
            }

            override fun onRouteChanged(router: MediaRouter, route: MediaRouter.RouteInfo) {
                val index = routes.indexOfFirst { it.id == route.id }
                if (index >= 0) routes[index] = route
            }
        }
        router.addCallback(CastRoutes, callback, MediaRouter.CALLBACK_FLAG_PERFORM_ACTIVE_SCAN)
        routes += router.routes.filter { it.matchesSelector(CastRoutes) && it !in routes }
        onDispose { router.removeCallback(callback) }
    }

    // Stops saying "searching" after a moment, so a network with nothing on it says so rather than
    // spinning for ever. The scan itself carries on while the dialog is up.
    LaunchedEffect(Unit) {
        delay(SearchPatienceMs)
        isSearching = false
    }

    VayouDialog(
        onDismissRequest = onDismiss,
        title = stringResource(R.string.cast_to),
        confirmButton = {},
        dismissButton = { VayouCancelButton(onClick = onDismiss) },
    ) {
        when {
            routes.isNotEmpty() -> Column(modifier = Modifier.heightIn(max = VayouSheetDefaults.ListMaxHeight)) {
                // One row per name: a receiver often advertises itself twice, once over each
                // protocol, and two identical lines is a choice nobody can make.
                routes.distinctBy { it.name }.forEach { route ->
                    DeviceRow(name = route.name) {
                        onDismiss()
                        // Asking for a route the router already has selected is discarded in
                        // silence, and a press that does nothing has nothing to say about why. It
                        // happens whenever this dialog is reached believing nothing is selected --
                        // see [rememberSelectedRoute] -- and there the receiver is already ours to
                        // play to, so the press has already got what it asked for.
                        if (route.isSelected) return@DeviceRow
                        runCatching { router?.selectRoute(route) }
                    }
                }
            }

            isSearching -> Waiting(stringResource(R.string.cast_searching))

            else -> Text(
                text = stringResource(R.string.no_cast_devices_found),
                modifier = Modifier.fillMaxWidth(),
                style = VayouTheme.typography.bodyMedium,
                color = VayouTheme.colors.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun CastConnected(route: MediaRouter.RouteInfo, onDismiss: () -> Unit) {
    val router = rememberMediaRouter()
    VayouDialog(
        onDismissRequest = onDismiss,
        title = stringResource(R.string.cast_active),
        confirmButton = {
            VayouTextButton(onClick = {
                onDismiss()
                // Back to the phone by selecting the default route, which is what Media3 watches
                // for: it moves the queue and the position home on its own.
                runCatching { router?.selectRoute(router.defaultRoute) }
            }) {
                Text(text = stringResource(R.string.disconnect))
            }
        },
        dismissButton = { VayouCancelButton(onClick = onDismiss) },
    ) {
        // Full ink where a device you could still pick is drawn in the variant, which is how
        // the rest of the app separates the chosen thing from the ones around it.
        DeviceRow(name = route.name, tint = VayouTheme.colors.onSurface, onClick = null)
    }
}

@Composable
private fun DeviceRow(name: String, tint: Color? = null, onClick: (() -> Unit)?) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (onClick == null) Modifier else Modifier.clickable(onClick = onClick))
            .padding(vertical = VayouTheme.spacing.md),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(VayouTheme.spacing.lg),
    ) {
        Icon(
            imageVector = VayouIcons.Tv,
            contentDescription = null,
            modifier = Modifier.size(VayouTheme.iconSize.md),
            tint = tint ?: VayouTheme.colors.onSurfaceVariant,
        )
        Text(text = name, style = VayouTheme.typography.bodyLarge, color = VayouTheme.colors.onSurface)
    }
}

@Composable
private fun Waiting(text: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = VayouTheme.spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(VayouTheme.spacing.lg),
    ) {
        VayouCircularProgress(strokeWidth = ThinStroke, size = VayouTheme.iconSize.md)
        Text(text = text, style = VayouTheme.typography.bodyLarge, color = VayouTheme.colors.onSurface)
    }
}

/**
 * Null on a device with no Play services, which is a device that was never going to cast. Every
 * caller then draws nothing rather than a key that cannot work.
 */
@Composable
private fun rememberMediaRouter(): MediaRouter? {
    val context = LocalContext.current
    return remember(context) { runCatching { MediaRouter.getInstance(context) }.getOrNull() }
}

/**
 * A room to send a film to, as against a thing to listen through.
 *
 * Not simply "the route is not the phone's own speaker". A pair of headphones is a route, so is a
 * car, so is a Bluetooth microphone -- the framework routes sound to all of them, and none of them
 * is a television. Asking whether the route speaks the cast protocol is the only question that
 * separates the two, and it is the same one the chooser asks when it lists what is out there.
 */
internal val MediaRouter.RouteInfo.isReceiver: Boolean
    get() = !isDefault && matchesSelector(CastRoutes)

/** Receivers that speak the default media protocol, which is every Chromecast and Android TV. */
internal val CastRoutes: MediaRouteSelector = MediaRouteSelector.Builder()
    .addControlCategory(
        CastMediaControlIntent.categoryForCast(CastMediaControlIntent.DEFAULT_MEDIA_RECEIVER_APPLICATION_ID),
    )
    .build()

private const val SearchPatienceMs = 2_000L

private val ThinStroke = 2.dp
