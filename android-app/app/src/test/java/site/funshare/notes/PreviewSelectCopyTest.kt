package site.funshare.notes

import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.text.Spannable
import android.util.Base64
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import io.noties.markwon.core.spans.LinkSpan
import io.noties.markwon.image.AsyncDrawableSpan
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import site.funshare.notes.ui.MarkdownText
import java.io.ByteArrayOutputStream

/**
 * Preview select & copy: text is selectable even in notes with task
 * checkboxes, links still open after selection was turned on (the
 * movement method no longer dispatches them), and a long-press on a
 * rendered figure puts its PNG on the clipboard through the app's
 * FileProvider.
 */
@RunWith(RobolectricTestRunner::class)
@org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
// same qualifiers as every other NATIVE-graphics test: the RNG runtime is
// process-wide and initializing it at another density wedges later classes
@Config(sdk = [34], qualifiers = "w411dp-h891dp-440dpi")
class PreviewSelectCopyTest {

    private class Mounted(
        val activity: ComponentActivity,
        val root: ComposeView,
        val tv: TextView,
        val clicked: MutableList<Int>,
    )

    private fun mount(md: String): Mounted {
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        val clicked = mutableListOf<Int>()
        val composeView = ComposeView(activity)
        activity.setContentView(composeView)
        composeView.setContent {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                MarkdownText(
                    markdown = md,
                    client = OkHttpClient(),
                    onTaskClick = { clicked += it },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        remeasure(composeView)
        val tv = findTextView(composeView) ?: error("interop TextView not found")
        return Mounted(activity, composeView, tv, clicked)
    }

    private fun remeasure(root: View) {
        root.measure(
            View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(2400, View.MeasureSpec.EXACTLY),
        )
        root.layout(0, 0, 1080, 2400)
    }

    private fun findTextView(root: View): TextView? {
        if (root is TextView) return root
        if (root is ViewGroup) {
            for (i in 0 until root.childCount) {
                findTextView(root.getChildAt(i))?.let { return it }
            }
        }
        return null
    }

    private fun tap(view: View, x: Float, y: Float) {
        val down = MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, x, y, 0)
        val up = MotionEvent.obtain(0, 0, MotionEvent.ACTION_UP, x, y, 0)
        view.dispatchTouchEvent(down)
        view.dispatchTouchEvent(up)
        down.recycle()
        up.recycle()
    }

    private fun longPress(view: View, x: Float, y: Float) {
        val down = MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, x, y, 0)
        val up = MotionEvent.obtain(0, 700, MotionEvent.ACTION_UP, x, y, 0)
        view.dispatchTouchEvent(down)
        view.dispatchTouchEvent(up)
        down.recycle()
        up.recycle()
    }

    private fun pngBase64(): String {
        val bmp = Bitmap.createBitmap(40, 40, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(0xFFFF4444.toInt())
        val out = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
        return Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
    }

    /** Centre of the first link's text, from its laid-out span. */
    private fun linkCenter(tv: TextView): Pair<Float, Float> {
        val sp = tv.text as Spannable
        val layout = tv.layout
        val span = sp.getSpans(0, sp.length, LinkSpan::class.java).first()
        val start = sp.getSpanStart(span)
        val end = sp.getSpanEnd(span)
        val line = layout.getLineForOffset(start)
        val y = (layout.getLineTop(line) + layout.getLineBottom(line)) / 2f
        val x = (layout.getPrimaryHorizontal(start) + layout.getPrimaryHorizontal(end)) / 2f
        return x to y
    }

    /** Centre of the first image, waiting for the async load to finish. */
    private fun imageCenter(m: Mounted): Pair<Float, Float> {
        val sp = m.tv.text as Spannable
        val span = sp.getSpans(0, sp.length, AsyncDrawableSpan::class.java).first()
        for (i in 1..100) {
            if (span.drawable.result != null) break
            // result delivery is a main-thread post; the paused test
            // looper must run it before the poll can see it
            shadowOf(android.os.Looper.getMainLooper()).idle()
            Thread.sleep(50)
        }
        assertNotNull("figure did not load", span.drawable.result)
        remeasure(m.root) // the line heights changed with the loaded image
        val layout = m.tv.layout
        val start = sp.getSpanStart(span)
        val line = layout.getLineForOffset(start)
        val y = (layout.getLineTop(line) + layout.getLineBottom(line)) / 2f
        val x = (layout.getPrimaryHorizontal(start) + layout.getPrimaryHorizontal(sp.getSpanEnd(span))) / 2f
        return x to y
    }

    private val md: String by lazy {
        "# 有图有链接的笔记\n\n![figure](data:image/png;base64,${pngBase64()})\n\n" +
            "Read the [docs](https://example.com/page) for details.\n\n- [ ] a task\n- [x] done task\n"
    }

    @Test
    fun textIsSelectableEvenWithTasks() {
        val m = mount(md)
        assertTrue("preview must be selectable when tasks exist", m.tv.isTextSelectable)
    }

    @Test
    fun tappingALinkStillOpensIt() {
        val m = mount(md)
        val (x, y) = linkCenter(m.tv)
        // control: dispatching the span's onClick directly must produce the intent
        val sp = m.tv.text as Spannable
        val direct = sp.getSpans(0, sp.length, LinkSpan::class.java).first()
        direct.onClick(m.tv)
        assertNotNull(
            "direct span click must start a VIEW intent",
            shadowOf(m.activity).nextStartedActivity,
        )

        tap(m.root, x, y)
        val intent = shadowOf(m.activity).peekNextStartedActivity()
        assertNotNull("link tap should start a VIEW intent", intent)
        assertEquals(android.content.Intent.ACTION_VIEW, intent.action)
        assertEquals("https://example.com/page", intent.data.toString())
    }

    @Test
    fun checkboxTapsKeepWorkingAlongsideSelection() {
        val m = mount(md)
        val sp = m.tv.text as Spannable
        val layout = m.tv.layout
        val span = sp.getSpans(0, sp.length, io.noties.markwon.ext.tasklist.TaskListSpan::class.java)
            .sortedBy { sp.getSpanStart(it) }
            .first()
        val line = layout.getLineForOffset(sp.getSpanStart(span))
        val x = span.getLeadingMargin(true) / 2f
        val y = (layout.getLineTop(line) + layout.getLineBottom(line)) / 2f
        tap(m.root, x, y)
        assertEquals("checkbox tap must fire with selection on", listOf(0), m.clicked)
    }

    @Test
    fun longPressOnAFigureCopiesItToTheClipboard() {
        val m = mount(md)
        val (x, y) = imageCenter(m)
        longPress(m.root, x, y)
        val cm = m.activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val clip = cm.primaryClip
        assertNotNull("long-press on a figure should fill the clipboard", clip)
        assertTrue(clip!!.description.hasMimeType("image/png"))
        val uri = clip.getItemAt(0).uri
        assertNotNull("clipboard image must be a content uri", uri)
        assertEquals(site.funshare.notes.ClipboardImageProvider.AUTHORITY, uri.authority)
    }

    @Test
    fun longPressOnPlainTextDoesNotCopyAnImage() {
        val m = mount(md)
        val sp = m.tv.text as Spannable
        // the heading line: no image there
        val layout = m.tv.layout
        val y = (layout.getLineTop(0) + layout.getLineBottom(0)) / 2f
        longPress(m.root, layout.getPrimaryHorizontal(1), y)
        val cm = m.activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        assertTrue(
            "no image clip from a text long-press",
            cm.primaryClip?.description?.hasMimeType("image/png") != true,
        )
    }
}
