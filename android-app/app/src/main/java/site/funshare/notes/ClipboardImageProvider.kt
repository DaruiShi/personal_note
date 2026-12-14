package site.funshare.notes

import android.content.ContentProvider
import android.content.ContentValues
import android.content.res.AssetFileDescriptor
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import java.io.IOException
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Serves the figure PNGs copied from the note preview to the system
 * clipboard. Android cannot hand a raw bitmap across app boundaries, so
 * the clip carries a content URI and the pasting app streams the bytes
 * from here. Staged in memory, bounded to the last few copies.
 */
class ClipboardImageProvider : ContentProvider() {

    override fun onCreate() = true

    override fun getType(uri: Uri): String = "image/png"

    override fun query(
        uri: Uri,
        projection: Array<String>?,
        selection: String?,
        selectionArgs: Array<String>?,
        sortOrder: String?,
    ): Cursor? {
        val bytes = PENDING[uri.lastPathSegment ?: return null] ?: return null
        val cols = projection ?: arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
        val cursor = MatrixCursor(cols)
        val row = cursor.newRow()
        for (c in cols) {
            when (c) {
                OpenableColumns.DISPLAY_NAME -> row.add("funshare-image.png")
                OpenableColumns.SIZE -> row.add(bytes.size.toLong())
                else -> row.add(null)
            }
        }
        return cursor
    }

    override fun openAssetFile(uri: Uri, mode: String): AssetFileDescriptor? {
        if (mode.contains("w")) return null
        val bytes = PENDING[uri.lastPathSegment ?: return null] ?: return null
        val pipe = ParcelFileDescriptor.createPipe()
        Thread {
            try {
                ParcelFileDescriptor.AutoCloseOutputStream(pipe[1]).use { it.write(bytes) }
            } catch (_: IOException) {
                // the reader went away before draining the pipe
            }
        }.apply { isDaemon = true }.start()
        return AssetFileDescriptor(pipe[0], 0, bytes.size.toLong())
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<String>?): Int = 0

    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<String>?,
    ): Int = 0

    companion object {
        private val PENDING = ConcurrentHashMap<String, ByteArray>()

        /** Stage [bytes] and return the content URI for the clipboard. */
        fun stage(bytes: ByteArray): Uri {
            if (PENDING.size > 3) PENDING.clear() // bounded: recent copies only
            val key = UUID.randomUUID().toString().substring(0, 8)
            PENDING[key] = bytes
            return Uri.parse("content://$AUTHORITY/$key")
        }

        const val AUTHORITY = "site.funshare.notes.clipimg"
    }
}
