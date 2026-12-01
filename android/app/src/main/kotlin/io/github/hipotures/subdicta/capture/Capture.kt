package io.github.hipotures.subdicta.capture

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Rect
import android.location.Location
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.Log
import io.github.hipotures.subdicta.BuildConfig
import io.github.hipotures.subdicta.CaptureFormat
import io.github.hipotures.subdicta.CropMode
import io.github.hipotures.subdicta.SubdictaApp.Companion.TAG
import io.github.hipotures.subdicta.ffi.CaptureFields
import io.github.hipotures.subdicta.ffi.ExifFields
import io.github.hipotures.subdicta.ffi.embedCapture
import io.github.hipotures.subdicta.subdicta
import java.io.ByteArrayOutputStream
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

/**
 * One screenshot taken by Subdicta, held in memory until the dictation dialog
 * closes; then [finish] writes the file once, metadata included.
 *
 * Crop rectangles for every mode are worked out at capture time (the windows
 * on screen are known only then), so the dialog can switch the crop.
 */
class Capture(
    val id: Long,
    val full: Bitmap,
    val at: ZonedDateTime,
    val sourceApp: String?,
    val sourceAppLabel: String?,
    /** The kept area per crop mode, in [full]'s pixels. */
    val crops: Map<CropMode, Rect>,
    var crop: CropMode,
    val format: CaptureFormat,
    val quality: Int,
    val location: CompletableFuture<Location?>,
    /** Screens stitched into [full] (a long screenshot), else 1. */
    val frames: Int = 1,
) {
    /** What was said before the sheet went away for a long screenshot. */
    var draft = ""

    /** OCR of the crop chosen at capture time; null when off or failed. */
    var ocr: CompletableFuture<Ocr.Result?> = CompletableFuture.completedFuture(null)

    /** A part cut out by hand; overrides [crop]. */
    var manual: Rect? = null

    /** The kept area, in [full]'s pixels. */
    fun area(): Rect = manual ?: crops[crop] ?: Rect(0, 0, full.width, full.height)

    fun cropped(): Bitmap {
        val r = area()
        return if (r.width() == full.width && r.height() == full.height) full
        else Bitmap.createBitmap(full, r.left, r.top, r.width(), r.height())
    }

    fun encode(bitmap: Bitmap): ByteArray {
        val out = ByteArrayOutputStream(bitmap.byteCount / 8)
        val (fmt, q) = when (format) {
            // For lossless WebP the "quality" is the compression effort.
            CaptureFormat.WEBP -> Bitmap.CompressFormat.WEBP_LOSSLESS to 75
            CaptureFormat.PNG -> Bitmap.CompressFormat.PNG to 100
            CaptureFormat.JPEG -> Bitmap.CompressFormat.JPEG to quality
        }
        check(bitmap.compress(fmt, q, out)) { "encoding failed" }
        return out.toByteArray()
    }

    /** The file name: `Screenshot_YYYYMMDD_HHMMSS.<ext>` (no app name; that is in the metadata). */
    val displayName: String
        get() = "Screenshot_" + at.format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss")) + "." + format.ext

    /**
     * Encodes, embeds the metadata (Rust) and writes the file through
     * MediaStore, pending until complete. Blocking; returns the new item.
     */
    fun finish(context: Context, dictation: String?, language: String?): Uri {
        val bitmap = cropped()
        val ocrResult = runCatching { ocr.get(OCR_WAIT_S, TimeUnit.SECONDS) }.getOrNull()
        val loc = runCatching { location.get(LOCATION_WAIT_S, TimeUnit.SECONDS) }.getOrNull()
        val rect = area()
        val whole = rect.left == 0 && rect.top == 0 && rect.right == full.width && rect.bottom == full.height
        val fields = CaptureFields(
            dictation = dictation?.trim()?.takeIf { it.isNotEmpty() },
            dictationLanguage = language.takeIf { !dictation.isNullOrBlank() },
            sourceApp = sourceApp,
            sourceAppLabel = sourceAppLabel,
            ocrText = ocrResult?.text,
            ocrEngine = ocrResult?.engine,
            capturedAt = at.format(DateTimeFormatter.ISO_OFFSET_DATE_TIME),
            originalWidth = full.width.toUInt(),
            originalHeight = full.height.toUInt(),
            crop = if (manual != null) "manual" else crop.tag,
            cropRect = if (whole) emptyList()
            else listOf(rect.left, rect.top, rect.right, rect.bottom).map { it.toUInt() },
            format = format.tag,
            quality = if (format == CaptureFormat.JPEG) quality.toUInt() else null,
            scrollFrames = frames.takeIf { it > 1 }?.toUInt(),
            version = BuildConfig.VERSION_NAME,
        )
        val exif = ExifFields(
            make = Build.MANUFACTURER,
            model = Build.MODEL,
            software = "Subdicta ${BuildConfig.VERSION_NAME}",
            dateTime = at.format(DateTimeFormatter.ofPattern("yyyy:MM:dd HH:mm:ss")),
            offset = at.format(DateTimeFormatter.ofPattern("xxx")),
            width = bitmap.width.toUInt(),
            height = bitmap.height.toUInt(),
            latitude = loc?.latitude,
            longitude = loc?.longitude,
            altitude = loc?.takeIf { it.hasAltitude() }?.altitude,
        )
        val bytes = embedCapture(encode(bitmap), fields, exif)

        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
            put(MediaStore.MediaColumns.MIME_TYPE, format.mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, FOLDER)
            put(MediaStore.MediaColumns.DATE_TAKEN, at.toInstant().toEpochMilli())
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values)
            ?: error("MediaStore refused the new file")
        try {
            resolver.openOutputStream(uri)!!.use { it.write(bytes) }
            resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            throw e
        }
        path(context, uri)?.let { context.subdicta.prefs.addRecent(it) }
        Log.i(TAG, "capture $id saved: $uri (${bytes.size} bytes, ${bitmap.width}x${bitmap.height}, ${if (manual != null) "manual" else crop.tag})")
        return uri
    }

    companion object {
        const val FOLDER = "DCIM/Screenshots/"
        private const val OCR_WAIT_S = 10L
        private const val LOCATION_WAIT_S = 4L

        fun path(context: Context, uri: Uri): String? = runCatching {
            @Suppress("DEPRECATION")
            context.contentResolver.query(uri, arrayOf(MediaStore.MediaColumns.DATA), null, null, null)
                ?.use { if (it.moveToFirst()) it.getString(0) else null }
        }.getOrNull()

        /** The captures waiting for their dialog, by id. */
        private val open = mutableMapOf<Long, Capture>()

        @Synchronized fun put(c: Capture) { open[c.id] = c }
        @Synchronized fun get(id: Long): Capture? = open[id]
        @Synchronized fun remove(id: Long): Capture? = open.remove(id)
    }
}
