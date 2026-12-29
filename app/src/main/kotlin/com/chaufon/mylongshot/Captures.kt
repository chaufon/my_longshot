package com.chaufon.mylongshot

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.provider.OpenableColumns
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException

/** The most recent captures, in the app's private storage until the user saves or shares one. */
object Captures {
    private const val KEEP = 3 // so an image you copied can still be pasted after another capture

    private fun folder(context: Context) = File(context.filesDir, "captures").apply { mkdirs() }

    private fun all(context: Context) =
        folder(context).listFiles().orEmpty().filter { it.length() > 0 }.sortedByDescending { it.name }

    fun latest(context: Context): File? = all(context).firstOrNull()

    fun newFile(context: Context): File {
        all(context).drop(KEEP - 1).forEach { it.delete() }
        return File(folder(context), "long_capture_${System.currentTimeMillis()}.png")
    }

    fun find(context: Context, name: String): File? = all(context).firstOrNull { it.name == name }

    fun uri(file: File): Uri = Uri.parse("content://com.chaufon.mylongshot.images/${file.name}")

    /** Adding our own image to the gallery needs no storage permission on Android 10 and later. */
    fun saveToGallery(context: Context, file: File) {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, file.name)
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/Long captures")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            ?: throw IOException("The gallery refused the image")
        try {
            resolver.openOutputStream(uri)!!.use { out -> file.inputStream().use { it.copyTo(out) } }
            values.clear()
            values.put(MediaStore.Images.Media.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
        } catch (e: IOException) {
            resolver.delete(uri, null, null)
            throw e
        }
    }
}

/** Hands a capture to the app where you paste or share it. Read-only. */
class ImageProvider : ContentProvider() {
    private fun file(uri: Uri): File =
        uri.lastPathSegment?.let { Captures.find(context!!, it) } ?: throw FileNotFoundException(uri.toString())

    override fun onCreate() = true
    override fun getType(uri: Uri) = "image/png"

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if (mode != "r") throw SecurityException("Read-only")
        return ParcelFileDescriptor.open(file(uri), ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun query(uri: Uri, projection: Array<String>?, selection: String?, args: Array<String>?, sort: String?): Cursor {
        val columns = projection ?: arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
        val cursor = MatrixCursor(columns, 1)
        val file = try { file(uri) } catch (_: FileNotFoundException) { return cursor }
        cursor.addRow(columns.map {
            when (it) {
                OpenableColumns.DISPLAY_NAME -> file.name
                OpenableColumns.SIZE -> file.length()
                else -> null
            }
        })
        return cursor
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? = throw UnsupportedOperationException()
    override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<String>?) =
        throw UnsupportedOperationException()
    override fun delete(uri: Uri, selection: String?, args: Array<String>?) = throw UnsupportedOperationException()
}
