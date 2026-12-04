package com.twin.launcher

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import java.io.File
import java.io.FileNotFoundException

/**
 * Tiny file sharer (replaces AndroidX FileProvider, which we don't include to stay light).
 * Gives an emulator a content:// link to one ROM. Only works for files we grant, only
 * on shared storage (/storage/...), never our private data.
 *
 * Two kinds of link to the same file:
 *  content://com.twin.launcher.roms/f/storage/…/game.chd  → has a file type (application/octet-stream …)
 *  content://com.twin.launcher.roms/n/storage/…/game.chd  → has no file type
 * Since Android 13 an emulator only gets a game if the link matches what its manifest accepts,
 * and the type is part of that: some emulators (older ARMSX2 …) only accept links without one.
 */
class RomProvider : ContentProvider() {

    companion object {
        fun authority(ctx: Context) = ctx.packageName + ".roms"

        fun uriFor(ctx: Context, f: File, typed: Boolean = true): Uri = Uri.Builder()
            .scheme("content")
            .authority(authority(ctx))
            .path((if (typed) "/f" else "/n") + f.absolutePath)
            .build()

        fun typeOf(name: String): String {
            val ext = name.substringAfterLast('.', "").lowercase()
            return MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "application/octet-stream"
        }
    }

    private fun fileOf(uri: Uri): File {
        val p = uri.path ?: throw FileNotFoundException()
        val raw = when {
            p.startsWith("/f/") -> p.removePrefix("/f")
            p.startsWith("/n/") -> p.removePrefix("/n")
            else -> throw FileNotFoundException(p)
        }
        val f = File(raw).canonicalFile
        if (!f.path.startsWith("/storage/") || !f.isFile) throw FileNotFoundException(f.path)
        return f
    }

    override fun onCreate() = true

    override fun getType(uri: Uri): String? {
        if (uri.path?.startsWith("/n/") == true) return null
        return typeOf(uri.lastPathSegment.orEmpty())
    }

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, args: Array<out String>?, sort: String?): Cursor {
        val f = fileOf(uri)
        val cols = projection ?: arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
        val c = MatrixCursor(cols, 1)
        val row = arrayOfNulls<Any>(cols.size)
        cols.forEachIndexed { i, col ->
            row[i] = when (col) {
                OpenableColumns.DISPLAY_NAME -> f.name
                OpenableColumns.SIZE -> f.length()
                "_data" -> f.absolutePath   // some emulators read the real path from here
                // Emulators that check the game with Android's document helpers (DocumentFile …)
                DocumentsContract.Document.COLUMN_DOCUMENT_ID -> f.absolutePath
                DocumentsContract.Document.COLUMN_MIME_TYPE -> typeOf(f.name)
                DocumentsContract.Document.COLUMN_LAST_MODIFIED -> f.lastModified()
                DocumentsContract.Document.COLUMN_FLAGS -> if (f.canWrite()) DocumentsContract.Document.FLAG_SUPPORTS_WRITE else 0
                else -> null
            }
        }
        c.addRow(row)
        return c
    }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor =
        ParcelFileDescriptor.open(fileOf(uri), ParcelFileDescriptor.parseMode(mode))

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, args: Array<out String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<out String>?) = 0
}
