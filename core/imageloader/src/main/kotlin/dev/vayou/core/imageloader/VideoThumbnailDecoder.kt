package dev.vayou.core.imageloader

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Paint
import android.media.MediaMetadataRetriever
import android.os.Build.VERSION.SDK_INT
import androidx.core.graphics.applyCanvas
import androidx.core.graphics.createBitmap
import androidx.core.graphics.drawable.toDrawable
import androidx.core.graphics.get
import coil3.ImageLoader
import coil3.annotation.ExperimentalCoilApi
import coil3.asImage
import coil3.decode.ContentMetadata
import coil3.decode.DecodeResult
import coil3.decode.DecodeUtils
import coil3.decode.Decoder
import coil3.decode.ImageSource
import coil3.disk.DiskCache
import coil3.fetch.SourceFetchResult
import coil3.request.Options
import coil3.request.maxBitmapSize
import coil3.size.Precision
import coil3.size.Size
import coil3.size.pxOrElse
import coil3.toAndroidUri
import coil3.util.component1
import coil3.util.component2
import io.github.anilbeesetti.nextlib.mediainfo.MediaThumbnailRetriever
import kotlin.math.abs
import kotlin.math.roundToInt
import okio.FileSystem

class VideoThumbnailDecoder(
    private val source: ImageSource,
    private val options: Options,
    private val strategy: ThumbnailStrategy,
    private val diskCache: Lazy<DiskCache?>,
) : Decoder {

    private val diskCacheKey: String
        get() = options.diskCacheKey ?: run {
            val metadata = source.metadata
            when {
                metadata is ContentMetadata -> metadata.uri.toAndroidUri().toString()
                source.fileSystem === FileSystem.SYSTEM -> source.file().toFile().path
                else -> error("Not supported")
            }
        }

    @OptIn(ExperimentalCoilApi::class)
    override suspend fun decode(): DecodeResult {
        readFromDiskCache()?.use { snapshot ->
            val file = snapshot.data.toFile()

            val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            file.inputStream().use { BitmapFactory.decodeStream(it, null, boundsOpts) }
            val cachedWidth = boundsOpts.outWidth
            val cachedHeight = boundsOpts.outHeight

            val requestedWidth = options.size.width.pxOrElse { 0 }
            val requestedHeight = options.size.height.pxOrElse { 0 }

            val cacheIsSufficient = (requestedWidth == 0 || requestedWidth <= cachedWidth) &&
                (requestedHeight == 0 || requestedHeight <= cachedHeight)

            if (cacheIsSufficient) {
                val dstSize = computeDstSize(cachedWidth, cachedHeight)
                val sampling = BitmapFactory.Options().apply {
                    inSampleSize = sampleSize(
                        cachedWidth,
                        cachedHeight,
                        dstSize.width.pxOrElse { cachedWidth },
                        dstSize.height.pxOrElse { cachedHeight },
                    )
                }
                val sampledBitmap = file.inputStream().use { BitmapFactory.decodeStream(it, null, sampling) }
                    ?: error("Unreadable cached thumbnail.")
                val normalizedBitmap = normalizeBitmap(
                    inBitmap = sampledBitmap,
                    srcWidth = cachedWidth,
                    srcHeight = cachedHeight,
                    dstSize = dstSize,
                )
                return DecodeResult(
                    image = normalizedBitmap.toDrawable(options.context.resources).asImage(),
                    isSampled = DecodeUtils.computeSizeMultiplier(
                        srcWidth = cachedWidth,
                        srcHeight = cachedHeight,
                        dstWidth = normalizedBitmap.width,
                        dstHeight = normalizedBitmap.height,
                        scale = options.scale,
                        maxSize = options.maxBitmapSize,
                    ) < 1.0,
                )
            }
        }

        val rawBitmap = MediaMetadataRetriever().use { nativeRetriever ->
            MediaThumbnailRetriever().use { ffmpegRetriever ->
                nativeRetriever.setDataSource(source)
                ffmpegRetriever.setDataSource(source)

                val embeddedPicture = nativeRetriever.embeddedPicture ?: ffmpegRetriever.getEmbeddedPicture()
                val embeddedPictureBitmap = embeddedPicture?.let { pictureBytes ->
                    decodeSampled(pictureBytes) { width, height -> computeDstSize(width, height).px(width, height) }
                }

                if (embeddedPictureBitmap != null) return@use embeddedPictureBitmap

                val videoDuration = nativeRetriever
                    .extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                    ?.toLongOrNull() ?: 0L

                // The frame at the size it will be drawn, not at the film's: a 1080p frame is 8 MB
                // and a 4K one 33, for a tile that needs a fraction of that.
                val frameSize = nativeRetriever.frameSize()

                return@use when (strategy) {
                    is ThumbnailStrategy.FirstFrame -> {
                        nativeRetriever.frameAt(0, frameSize) ?: ffmpegRetriever.getFrameAtTime(0)
                    }

                    is ThumbnailStrategy.FrameAtPercentage -> {
                        val timeUs = (videoDuration * strategy.percentage * 1000).toLong()
                        nativeRetriever.frameAt(timeUs, frameSize) ?: ffmpegRetriever.getFrameAtTime(timeUs)
                    }

                    is ThumbnailStrategy.Hybrid -> {
                        val firstFrame = nativeRetriever.frameAt(0, frameSize)
                        if (firstFrame == null || isSolidColor(firstFrame)) {
                            firstFrame?.recycle()
                            val timeUs = (videoDuration * strategy.percentage * 1000).toLong()
                            nativeRetriever.frameAt(timeUs, frameSize) ?: ffmpegRetriever.getFrameAtTime(timeUs)
                        } else {
                            firstFrame
                        }
                    }
                } ?: throw IllegalStateException("Failed to get video thumbnail.")
            }
        }

        val srcWidth = rawBitmap.width
        val srcHeight = rawBitmap.height
        val dstSize = computeDstSize(srcWidth, srcHeight)
        val scaledBitmap = normalizeBitmap(
            inBitmap = rawBitmap,
            srcWidth = srcWidth,
            srcHeight = srcHeight,
            dstSize = dstSize,
        )

        writeToDiskCache(scaledBitmap)

        return DecodeResult(
            image = scaledBitmap.toDrawable(options.context.resources).asImage(),
            isSampled = DecodeUtils.computeSizeMultiplier(
                srcWidth = srcWidth,
                srcHeight = srcHeight,
                dstWidth = scaledBitmap.width,
                dstHeight = scaledBitmap.height,
                scale = options.scale,
                maxSize = options.maxBitmapSize,
            ) < 1.0,
        )
    }

    /**
     * The size the frame is wanted at, from the film's own size as it is shown -- turned a quarter
     * when the file says to -- or null when the file does not say, and the frame is taken whole.
     */
    private fun MediaMetadataRetriever.frameSize(): Pair<Int, Int>? {
        val width = extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: return null
        val height = extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: return null
        val rotation = extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
        val (shownWidth, shownHeight) = if (rotation % 180 == 0) width to height else height to width
        if (shownWidth <= 0 || shownHeight <= 0) return null
        return computeDstSize(shownWidth, shownHeight).px(shownWidth, shownHeight)
    }

    /** A frame scaled by the decoder where it can be, which is Android 8.1 on; whole before that. */
    private fun MediaMetadataRetriever.frameAt(timeUs: Long, size: Pair<Int, Int>?): Bitmap? =
        if (size != null && SDK_INT >= 27) {
            getScaledFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, size.first, size.second)
        } else {
            getFrameAtTime(timeUs)
        }

    private fun Size.px(fallbackWidth: Int, fallbackHeight: Int): Pair<Int, Int> =
        width.pxOrElse { fallbackWidth } to height.pxOrElse { fallbackHeight }

    private fun MediaMetadataRetriever.setDataSource(source: ImageSource) {
        val metadata = source.metadata
        when {
            metadata is ContentMetadata -> {
                setDataSource(options.context, metadata.uri.toAndroidUri())
            }

            source.fileSystem === FileSystem.SYSTEM -> {
                setDataSource(source.file().toFile().path)
            }

            else -> error("Not supported")
        }
    }

    private fun MediaThumbnailRetriever.setDataSource(source: ImageSource) {
        val metadata = source.metadata
        when {
            metadata is ContentMetadata -> {
                setDataSource(options.context, metadata.uri.toAndroidUri())
            }

            source.fileSystem === FileSystem.SYSTEM -> {
                setDataSource(source.file().toFile().path)
            }

            else -> error("Not supported")
        }
    }

    private fun readFromDiskCache(): DiskCache.Snapshot? = if (options.diskCachePolicy.readEnabled) {
        diskCache.value?.openSnapshot(diskCacheKey)
    } else {
        null
    }

    private fun writeToDiskCache(inBitmap: Bitmap) {
        if (!options.diskCachePolicy.writeEnabled) return
        val editor = diskCache.value?.openEditor(diskCacheKey) ?: return
        try {
            editor.data.toFile().outputStream().use { output ->
                inBitmap.compress(Bitmap.CompressFormat.JPEG, 90, output)
            }
            editor.commit()
        } catch (_: Exception) {
            runCatching { editor.abort() }
        }
    }

    private fun normalizeBitmap(inBitmap: Bitmap, srcWidth: Int, srcHeight: Int, dstSize: Size): Bitmap {
        val scale = DecodeUtils.computeSizeMultiplier(
            srcWidth = srcWidth,
            srcHeight = srcHeight,
            dstWidth = dstSize.width.pxOrElse { inBitmap.width },
            dstHeight = dstSize.height.pxOrElse { inBitmap.height },
            scale = options.scale,
            maxSize = options.maxBitmapSize,
        ).toFloat()

        if (scale == 1f) return inBitmap

        val dstWidth = (scale * inBitmap.width).roundToInt()
        val dstHeight = (scale * inBitmap.height).roundToInt()

        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val outBitmap = createBitmap(dstWidth, dstHeight, inBitmap.config ?: Bitmap.Config.ARGB_8888)
        outBitmap.applyCanvas {
            scale(scale, scale)
            drawBitmap(inBitmap, 0f, 0f, paint)
        }
        inBitmap.recycle()
        return outBitmap
    }

    @OptIn(ExperimentalCoilApi::class)
    private fun computeDstSize(srcWidth: Int, srcHeight: Int): Size {
        if (srcWidth <= 0 || srcHeight <= 0) return Size.ORIGINAL

        val (dstWidth, dstHeight) = DecodeUtils.computeDstSize(
            srcWidth = srcWidth,
            srcHeight = srcHeight,
            targetSize = options.size,
            scale = options.scale,
            maxSize = options.maxBitmapSize,
        )
        val rawScale = DecodeUtils.computeSizeMultiplier(
            srcWidth = srcWidth,
            srcHeight = srcHeight,
            dstWidth = dstWidth,
            dstHeight = dstHeight,
            scale = options.scale,
            maxSize = options.maxBitmapSize,
        )
        val finalScale = if (options.precision == Precision.INEXACT) {
            rawScale.coerceAtMost(1.0)
        } else {
            rawScale
        }
        return Size(
            (finalScale * srcWidth).roundToInt(),
            (finalScale * srcHeight).roundToInt(),
        )
    }

    class Factory(private val thumbnailStrategy: () -> ThumbnailStrategy) : Decoder.Factory {
        override fun create(result: SourceFetchResult, options: Options, imageLoader: ImageLoader): Decoder? {
            if (!isApplicable(result.mimeType)) return null
            return VideoThumbnailDecoder(
                source = result.source,
                options = options,
                strategy = thumbnailStrategy(),
                diskCache = lazy { imageLoader.diskCache },
            )
        }

        private fun isApplicable(mimeType: String?): Boolean = mimeType != null && mimeType.startsWith("video/")
    }
}

private inline fun <T> MediaMetadataRetriever.use(block: (MediaMetadataRetriever) -> T): T {
    try {
        return block(this)
    } finally {
        if (SDK_INT >= 29) {
            close()
        } else {
            release()
        }
    }
}

sealed class ThumbnailStrategy {
    data object FirstFrame : ThumbnailStrategy()
    data class FrameAtPercentage(val percentage: Float = 0.33f) : ThumbnailStrategy()
    data class Hybrid(val percentage: Float = 0.33f) : ThumbnailStrategy()
}

private fun isSolidColor(bitmap: Bitmap, threshold: Float = 0.7f): Boolean {
    val width = bitmap.width
    val height = bitmap.height

    val marginX = width / 10
    val marginY = height / 10
    val sampleAreaRight = width - marginX
    val sampleAreaBottom = height - marginY

    val gridSize = 10
    val stepX = (sampleAreaRight - marginX) / gridSize
    val stepY = (sampleAreaBottom - marginY) / gridSize

    if (stepX <= 0 || stepY <= 0) return false

    val sampledColors = mutableListOf<Int>()

    for (x in 0 until gridSize) {
        for (y in 0 until gridSize) {
            val pixelX = marginX + x * stepX
            val pixelY = marginY + y * stepY
            if (pixelX < width && pixelY < height) {
                sampledColors.add(bitmap[pixelX, pixelY])
            }
        }
    }

    if (sampledColors.isEmpty()) return false

    val referenceColor = sampledColors[0]
    val referenceR = (referenceColor shr 16) and 0xFF
    val referenceG = (referenceColor shr 8) and 0xFF
    val referenceB = referenceColor and 0xFF

    val tolerance = 30
    val similarCount = sampledColors.count { color ->
        val r = (color shr 16) and 0xFF
        val g = (color shr 8) and 0xFF
        val b = color and 0xFF

        abs(r - referenceR) <= tolerance &&
            abs(g - referenceG) <= tolerance &&
            abs(b - referenceB) <= tolerance
    }

    val similarityRatio = similarCount.toFloat() / sampledColors.size
    return similarityRatio >= threshold
}
