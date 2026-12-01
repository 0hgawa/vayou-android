package dev.vayou.core.imageloader

import android.graphics.Bitmap
import android.graphics.BitmapFactory

/**
 * A picture held as bytes -- a cover tagged into a file -- decoded at about the size it will be
 * drawn rather than at its own.
 *
 * Covers are routinely 3000 pixels square, which is 36 MB decoded, for a tile of a few hundred. The
 * bounds are read first and the decoder skips rows and columns by a power of two, never below
 * [fit]'s answer, so the result is still sharp at the size asked for.
 *
 * [fit] turns the picture's own size into the size it is wanted at.
 */
internal fun decodeSampled(bytes: ByteArray, fit: (width: Int, height: Int) -> Pair<Int, Int>): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    val (width, height) = fit(bounds.outWidth, bounds.outHeight)
    val options = BitmapFactory.Options().apply {
        inSampleSize = sampleSize(bounds.outWidth, bounds.outHeight, width, height)
    }
    return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
}

/** The largest power of two that still leaves the picture at least [dstWidth] by [dstHeight]. */
internal fun sampleSize(srcWidth: Int, srcHeight: Int, dstWidth: Int, dstHeight: Int): Int {
    if (dstWidth <= 0 || dstHeight <= 0) return 1
    var size = 1
    while (srcWidth / (size * 2) >= dstWidth && srcHeight / (size * 2) >= dstHeight) size *= 2
    return size
}
