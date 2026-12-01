package dev.vayou.core.player

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.net.Uri
import androidx.annotation.OptIn
import androidx.core.content.res.ResourcesCompat
import androidx.core.graphics.createBitmap
import androidx.media3.common.MediaMetadata
import androidx.media3.common.util.BitmapLoader
import androidx.media3.common.util.UnstableApi
import coil3.ImageLoader
import coil3.request.ErrorResult
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.guava.future

/**
 * The cover for the system's own media controls, read by the loader the rest of the app uses.
 *
 * Media3's own loader opens the address with a `DataSource` and hands the bytes to `BitmapFactory`.
 * That works for a file and fails for what a music library actually stores: `content://` album art
 * is not a file on modern Android but something the provider renders on request, and asked for as
 * bytes it answers `Failed to create image decoder ... unimplemented`. The notification then has no
 * picture, and the platform's media control -- which takes its colours from the picture -- comes up
 * colourless, which is the "transparent" panel.
 *
 * Coil already knows how to ask a provider properly, and it is already in this app for every cover
 * on screen. Handing it this too means one answer to "what does this track look like" instead of
 * two that disagree.
 *
 * Hardware bitmaps are refused on purpose: what comes out of here is put in a notification and
 * crosses a process boundary, and a bitmap that lives only on the GPU cannot be written to a parcel.
 */
@OptIn(UnstableApi::class)
class CoilBitmapLoader(
    private val context: Context,
    private val imageLoader: ImageLoader,
    private val scope: CoroutineScope,
) : BitmapLoader {

    override fun supportsMimeType(mimeType: String): Boolean = mimeType.startsWith("image/")

    /** Bytes carried by the file itself, which need no fetching -- only decoding. */
    override fun decodeBitmap(data: ByteArray): ListenableFuture<Bitmap> = scope.future {
        BitmapFactory.decodeByteArray(data, 0, data.size, sampledDownToTheMark(data))
            ?: error("Could not decode the artwork carried by the track")
    }

    /**
     * How to read a cover without taking it whole.
     *
     * Whoever tagged the track chose the size of the picture inside it, and a square of three
     * thousand pixels is thirty-six megabytes once unpacked -- carried for the life of the track,
     * and written into a parcel bound for the system's own panel. That panel draws it at
     * [MarkSize], and every pixel past that is paid for and never seen.
     *
     * Read twice on purpose. The first pass asks for the header alone, which decodes nothing and
     * only reports how big the picture is; the second halves it until it fits. Halving is the one
     * reduction the decoder does while reading, rather than after.
     */
    private fun sampledDownToTheMark(data: ByteArray) = BitmapFactory.Options().apply {
        inJustDecodeBounds = true
        BitmapFactory.decodeByteArray(data, 0, data.size, this)
        inJustDecodeBounds = false
        inSampleSize = 1
        while (outWidth / inSampleSize > MarkSize || outHeight / inSampleSize > MarkSize) {
            inSampleSize *= 2
        }
    }

    /**
     * Two music notes on a dark graphite plate, for a track that has no picture at all.
     *
     * Without a picture the system's panel has nothing to take its colours from and comes up as a
     * colourless plate -- the "transparent" one -- while every other player on the phone shows
     * something. The notes are not a cover and do not pretend to be: they say "music, no picture".
     * The app's own mark used to stand here, and read as a cover that was not one.
     *
     * The plate is opaque on purpose: the panel lays the picture on black, so any transparency
     * only comes out as a flatter black. A soft diagonal fade gives it depth instead.
     *
     * Drawn once and kept: it is the same picture for every track that lacks one, and the panel
     * asks again on each change of track.
     */
    private val mark: Bitmap by lazy {
        createBitmap(MarkSize, MarkSize).also { bitmap ->
            val canvas = Canvas(bitmap)
            val size = MarkSize.toFloat()
            canvas.drawRect(
                0f, 0f, size, size,
                Paint().apply {
                    shader = LinearGradient(0f, 0f, size, size, PlateLight, PlateDark, Shader.TileMode.CLAMP)
                },
            )
            val notes = ResourcesCompat.getDrawable(context.resources, R.drawable.ic_music_note_mark, null)
                ?: return@also
            notes.setTint(NotesColour)
            // The notes fill most of their own square (rows 32 to 480 of 512); the square is sized
            // so the notes themselves cover [MarkFraction] of the plate.
            val span = (MarkSize * MarkFraction / NotesWithinDrawable).toInt()
            val offset = (MarkSize - span) / 2
            notes.setBounds(offset, offset, offset + span, offset + span)
            notes.draw(canvas)
        }
    }

    /**
     * What the track says it looks like, or the mark.
     *
     * Media3 asks this first and only falls back to [loadBitmap] when it returns null, so a track
     * with no artwork of any kind is answered here rather than by a failure further down.
     */
    override fun loadBitmapFromMetadata(metadata: MediaMetadata): ListenableFuture<Bitmap>? {
        val data = metadata.artworkData
        if (data != null) return decodeBitmap(data)
        val uri = metadata.artworkUri ?: return scope.future { mark }
        return scope.future { runCatching { coilBitmapOf(uri) }.getOrDefault(mark) }
    }

    override fun loadBitmap(uri: Uri): ListenableFuture<Bitmap> = scope.future {
        runCatching { coilBitmapOf(uri) }.getOrDefault(mark)
    }

    private suspend fun coilBitmapOf(uri: Uri): Bitmap {
        val request = ImageRequest.Builder(context)
            .data(uri)
            // Bounded, at the size the lock screen draws. With no size asked for, a request decodes
            // the source whole -- a frame of a 4K film, or a sleeve scanned three thousand pixels
            // across, held in memory to be drawn at five hundred.
            .size(MarkSize, MarkSize)
            .allowHardware(false)
            .build()
        val result = imageLoader.execute(request)
        return (result as? SuccessResult)?.image?.toBitmap()
            ?: error("No picture at $uri: ${(result as? ErrorResult)?.throwable}")
    }
}

/** Square, and large enough for the lock screen, which draws it biggest. */
private const val MarkSize = 512

/** The plate fades from graphite at the top left to near black at the bottom right. */
private const val PlateLight = 0xFF34343A.toInt()

private const val PlateDark = 0xFF141416.toInt()

/** White, a touch softened, so the notes sit on the plate rather than glare off it. */
private const val NotesColour = 0xE6FFFFFF.toInt()

/** How much of the plate the notes themselves cover, top to bottom. */
private const val MarkFraction = 0.46f

/** How much of its own square the drawing fills (`ic_music_note_mark`: rows 32 to 480 of 512). */
private const val NotesWithinDrawable = 0.875f
