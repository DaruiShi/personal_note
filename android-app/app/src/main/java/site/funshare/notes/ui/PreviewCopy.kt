package site.funshare.notes.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.text.Spannable
import android.widget.TextView
import io.noties.markwon.image.AsyncDrawableSpan
import site.funshare.notes.ClipboardImageProvider
import java.io.ByteArrayOutputStream

/**
 * Copying figures out of the note preview: a long-press on a rendered
 * image lands its PNG on the system clipboard via
 * [ClipboardImageProvider] (raw bitmaps cannot cross app boundaries).
 */
object PreviewCopy {

    /**
     * The loaded image at (x, y) in the preview TextView, or null when the
     * press did not land on a figure (or it has not finished loading).
     * Hit-tested geometrically: a figure's line often has just two glyph
     * boundaries, so offset-based lookup rounds presses on it to the
     * span's end boundary.
     */
    fun imageAt(tv: TextView, x: Float, y: Float): Drawable? {
        val layout = tv.layout ?: return null
        val text = tv.text as? Spannable ?: return null
        val line = layout.getLineForVertical(y.toInt())
        for (span in text.getSpans(0, text.length, AsyncDrawableSpan::class.java)) {
            val start = text.getSpanStart(span)
            val end = text.getSpanEnd(span)
            if (end <= start) continue
            if (layout.getLineForOffset(start) != line) continue
            val left = layout.getPrimaryHorizontal(start)
            val right = layout.getPrimaryHorizontal(end)
            if (x >= left && x <= right) return span.drawable.result
        }
        return null
    }

    /** The drawable as PNG bytes, or null when it has no intrinsic size. */
    fun pngBytes(d: Drawable): ByteArray? {
        val bmp = when (d) {
            is BitmapDrawable -> d.bitmap
            else -> {
                val w = d.intrinsicWidth
                val h = d.intrinsicHeight
                if (w <= 0 || h <= 0) return null
                Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also {
                    d.setBounds(0, 0, w, h)
                    d.draw(Canvas(it))
                }
            }
        }
        return ByteArrayOutputStream().use { out ->
            if (!bmp.compress(Bitmap.CompressFormat.PNG, 100, out)) return null
            out.toByteArray()
        }
    }

    /**
     * Put the drawable on the clipboard as an image/png content URI.
     * Returns false when the image could not be encoded.
     */
    fun copyImage(context: Context, d: Drawable): Boolean {
        val bytes = pngBytes(d) ?: return false
        val uri = ClipboardImageProvider.stage(bytes)
        val clip = ClipData.newUri(context.contentResolver, "Image", uri)
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(clip)
        return true
    }
}
