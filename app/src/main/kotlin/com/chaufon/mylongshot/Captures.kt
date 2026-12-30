package com.chaufon.mylongshot

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Rect
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore.Images.Media
import android.util.Size
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** [name] has no ".png". [taken] is in milliseconds. */
data class Capture(val uri: Uri, val name: String, val taken: Long)

/**
 * The captures, which are ordinary pictures in the phone's Pictures folder. Android 10 and later let an
 * app add, list, change and delete its own pictures without a permission. After a reinstall they are no
 * longer the app's own: they stay in the folder, but not in the list.
 */
object Captures {
    const val FOLDER = "Pictures/Long captures"
    private const val STRIP = 2048 // rows held in memory while cropping
    private val columns = arrayOf(Media._ID, Media.DISPLAY_NAME, Media.DATE_ADDED)

    /** Newest first. */
    fun all(context: Context): List<Capture> = query(
        context, Media.EXTERNAL_CONTENT_URI, "${Media.RELATIVE_PATH} = ?", arrayOf("$FOLDER/"),
    )

    /** Null once the picture has been deleted, here or in another app. */
    fun find(context: Context, uri: Uri): Capture? = query(context, uri, null, null).firstOrNull()

    private fun query(context: Context, from: Uri, where: String?, args: Array<String>?): List<Capture> {
        val order = "${Media.DATE_ADDED} DESC, ${Media._ID} DESC"
        val cursor = context.contentResolver.query(from, columns, where, args, order) ?: return emptyList()
        return cursor.use {
            List(it.count) { row ->
                it.moveToPosition(row)
                Capture(
                    ContentUris.withAppendedId(Media.EXTERNAL_CONTENT_URI, it.getLong(0)),
                    it.getString(1).removeSuffix(".png"),
                    it.getLong(2) * 1000,
                )
            }
        }
    }

    /** If the name is taken, Android adds a number to it. Nothing is overwritten. */
    fun add(context: Context, name: String = newName(), write: (OutputStream) -> Unit): Uri {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(Media.DISPLAY_NAME, "$name.png")
            put(Media.MIME_TYPE, "image/png")
            put(Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/" + FOLDER.substringAfter('/'))
            put(Media.IS_PENDING, 1)
        }
        val uri = resolver.insert(Media.EXTERNAL_CONTENT_URI, values)
            ?: throw IOException("Android refused the picture")
        try {
            (resolver.openOutputStream(uri) ?: throw FileNotFoundException(uri.toString())).use(write)
            resolver.update(uri, ContentValues().apply { put(Media.IS_PENDING, 0) }, null, null)
        } catch (e: Throwable) {
            resolver.delete(uri, null, null)
            throw e
        }
        return uri
    }

    private fun newName() = "Long_capture_" + SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())

    fun delete(context: Context, capture: Capture) {
        context.contentResolver.delete(capture.uri, null, null)
    }

    private fun open(context: Context, uri: Uri): InputStream =
        context.contentResolver.openInputStream(uri) ?: throw FileNotFoundException(uri.toString())

    fun size(context: Context, capture: Capture): Size {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        open(context, capture.uri).use { BitmapFactory.decodeStream(it, null, options) }
        if (options.outWidth <= 0) throw IOException("Not a readable picture")
        return Size(options.outWidth, options.outHeight)
    }

    /** Reduced when the picture is very long; the file itself keeps full quality. */
    fun preview(context: Context, capture: Capture, size: Size): Bitmap? {
        var sample = 1
        while (size.height / sample > 10_000) sample *= 2
        val options = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.RGB_565
        }
        return open(context, capture.uri).use { BitmapFactory.decodeStream(it, null, options) }
    }

    /** The top of the picture, which is easier to recognise than a very thin copy of the whole. */
    fun thumbnail(context: Context, capture: Capture, width: Int): Bitmap? = open(context, capture.uri).use {
        val decoder = regions(it)
        try {
            val area = Rect(0, 0, decoder.width, minOf(decoder.height, decoder.width * 4 / 3))
            decoder.decodeRegion(area, BitmapFactory.Options().apply { inSampleSize = maxOf(1, decoder.width / width) })
        } finally {
            decoder.recycle()
        }
    }

    @Suppress("DEPRECATION") // the replacement needs Android 12
    private fun regions(stream: InputStream): BitmapRegionDecoder =
        BitmapRegionDecoder.newInstance(stream, false) ?: throw IOException("Not a readable picture")

    /**
     * Keeps the rows from [top] until [bottom]. With its own [name] the capture is replaced; with another,
     * a new one is added. The crop is finished in a temporary file first, so a failure leaves the original.
     */
    fun crop(context: Context, capture: Capture, top: Int, bottom: Int, name: String): Uri {
        val temp = File.createTempFile("crop", ".png", context.cacheDir)
        try {
            temp.outputStream().use { out -> open(context, capture.uri).use { copyRows(it, out, top, bottom) } }
            if (name != capture.name) return add(context, name) { out -> temp.inputStream().use { it.copyTo(out) } }
            val out = context.contentResolver.openOutputStream(capture.uri, "wt")
                ?: throw FileNotFoundException(capture.uri.toString())
            out.use { temp.inputStream().use { from -> from.copyTo(it) } }
            return capture.uri
        } finally {
            temp.delete()
        }
    }

    private fun copyRows(from: InputStream, to: OutputStream, top: Int, bottom: Int) {
        val decoder = regions(from)
        try {
            val w = decoder.width
            val png = PngWriter(to, w, bottom - top)
            val rgb = ByteArray(w * 3)
            val options = BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.ARGB_8888 }
            for (start in top until bottom step STRIP) {
                val strip = decoder.decodeRegion(Rect(0, start, w, minOf(start + STRIP, bottom)), options)
                    ?: throw IOException("Not a readable picture")
                val rgba = ByteBuffer.allocate(w * 4 * strip.height)
                strip.copyPixelsToBuffer(rgba)
                val bytes = rgba.array()
                for (y in 0 until strip.height) {
                    for (x in 0 until w) System.arraycopy(bytes, (y * w + x) * 4, rgb, x * 3, 3)
                    png.row(rgb)
                }
                strip.recycle()
            }
            png.finish()
        } finally {
            decoder.recycle()
        }
    }

    /** Version 0.1 kept its last captures in private storage. */
    @Synchronized
    fun moveFromOldStorage(context: Context) {
        for (file in File(context.filesDir, "captures").listFiles().orEmpty().sortedBy { it.name }) {
            if (file.length() > 0) add(context, file.nameWithoutExtension) { out -> file.inputStream().use { it.copyTo(out) } }
            file.delete()
        }
    }
}
