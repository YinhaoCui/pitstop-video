package app.pitstop.video.car

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.view.View
import app.pitstop.video.core.Karaoke
import app.pitstop.video.core.LyricLine
import app.pitstop.video.core.Lyrics

/**
 * KTV-style lyrics: two lines that take turns (upper one left-aligned, lower one right-aligned). The
 * line being sung fills with colour from left to right as it is sung; the other slot already shows
 * the next line. Song title on top, the cover dimmed behind. Everything is sized from the view's
 * own width and height, so it fits any car screen, the split layout and the side-card layout.
 */
class KtvLyricsView(context: Context, private val positionMs: () -> Long) : View(context), LyricsPane {
    private var lines: List<LyricLine> = emptyList()
    private var title = ""
    private var artist = ""
    private var cover: Bitmap? = null
    override var playing = false
        set(value) { field = value; if (value) postInvalidateOnAnimation() }

    private val density = resources.displayMetrics.density
    private val sungColor = 0xFF2DD4BF.toInt()
    private val restColor = Color.WHITE

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.DEFAULT_BOLD }
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.DEFAULT_BOLD; style = Paint.Style.STROKE; color = 0xE6000000.toInt(); strokeJoin = Paint.Join.ROUND
    }
    private val small = Paint(Paint.ANTI_ALIAS_FLAG)
    private val coverPaint = Paint(Paint.FILTER_BITMAP_FLAG).apply { alpha = 70 }
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = sungColor }
    private val coverSrc = Rect()
    private val coverDst = RectF()
    private var cachedHeaderKey = ""
    private var cachedHeaderWidth = -1f
    private var cachedHeaderText = ""

    override fun setSong(title: String, artist: String?) {
        if (title == this.title && artist.orEmpty() == this.artist) return
        this.title = title
        this.artist = artist.orEmpty()
        invalidate()
    }

    override fun setCover(bitmap: Bitmap?) {
        if (bitmap === cover) return
        cover = bitmap
        invalidate()
    }

    private var source: Lyrics? = null

    override fun setLyrics(lyrics: Lyrics?) {
        if (lyrics === source) return
        source = lyrics
        lines = lyrics?.let { Karaoke.singable(it.lines) }.orEmpty()
        invalidate()
    }

    override val hasLines get() = lines.isNotEmpty()

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        canvas.drawColor(0xFF141217.toInt())
        cover?.let { drawCover(canvas, it, w, h) }
        if (lines.isEmpty() || w <= 0 || h <= 0) return
        val pad = maxOf(w * 0.05f, 16 * density)

        // Header: title · artist, small, one line.
        small.textSize = (h * 0.055f).coerceIn(13 * density, 22 * density)
        small.color = 0xFFE6DDF5.toInt()
        val headerMaxW = w - 2 * pad
        val headerRaw = if (artist.isEmpty()) title else "$title · $artist"
        if (headerRaw != cachedHeaderKey || headerMaxW != cachedHeaderWidth) {
            cachedHeaderKey = headerRaw
            cachedHeaderWidth = headerMaxW
            cachedHeaderText = ellipsize(headerRaw, small, headerMaxW)
        }
        canvas.drawText(cachedHeaderText, pad, pad + small.textSize, small)

        val pos = positionMs()
        val frame = Karaoke.frame(lines, pos)
        val i = frame.index
        // Upper and lower slots: the sung line in its own slot (i % 2), the next one in the other.
        val upper = if (i % 2 == 0) i else i + 1
        val lower = if (i % 2 == 0) i + 1 else i
        val base = minOf(h * 0.13f, w * 0.07f).coerceAtLeast(18 * density)
        val top = pad + small.textSize * 1.6f
        val usable = h - top - pad
        drawLine(canvas, lines.getOrNull(upper), if (upper == i) frame.fraction else 0f, base, pad, w - pad, top + usable * 0.38f, left = true)
        drawLine(canvas, lines.getOrNull(lower), if (lower == i) frame.fraction else 0f, base, pad, w - pad, top + usable * 0.80f, left = false)

        // Before a line after a pause (and the first one): countdown dots, one per second, KTV style.
        val first = lines.getOrNull(i)
        val waitMs = first?.let { it.startMs - pos } ?: 0
        if (first != null && waitMs in 1..3_000 && (i == 0 || first.startMs - (lines[i - 1].endMs ?: 0) > 4_000)) {
            val r = base * 0.14f
            val n = ((waitMs + 999) / 1000).toInt()
            val y = top + usable * 0.38f - base * 1.15f
            val slotLeft = if (i % 2 == 0) pad else w - pad - r * 2 * 3 - r * 2
            for (k in 0 until n) canvas.drawCircle(slotLeft + r + k * r * 3, y, r, dot)
        }
        if (playing) postInvalidateOnAnimation()
    }

    /** One lyric line in a slot, shrunk to fit the width; the sung part ([fraction]) in colour. */
    private fun drawLine(canvas: Canvas, line: LyricLine?, fraction: Float, base: Float, l: Float, r: Float, baseline: Float, left: Boolean) {
        line ?: return
        val maxW = r - l
        fill.textSize = base
        val full = fill.measureText(line.text)
        if (full > maxW) fill.textSize = (base * maxW / full).coerceAtLeast(base * 0.5f)
        stroke.textSize = fill.textSize
        stroke.strokeWidth = fill.textSize * 0.12f
        val tw = fill.measureText(line.text).coerceAtMost(maxW)
        val x = if (left) l else r - tw
        canvas.save()
        canvas.clipRect(l, 0f, r, height.toFloat())
        canvas.drawText(line.text, x, baseline, stroke)
        fill.color = restColor
        canvas.drawText(line.text, x, baseline, fill)
        if (fraction > 0f) {
            canvas.save()
            canvas.clipRect(x, baseline - fill.textSize * 1.2f, x + tw * fraction, baseline + fill.textSize * 0.4f)
            fill.color = sungColor
            canvas.drawText(line.text, x, baseline, fill)
            canvas.restore()
        }
        line.translation?.let { tr ->
            small.textSize = (fill.textSize * 0.5f).coerceAtLeast(12 * density)
            small.color = 0xFFB8B0C8.toInt()
            val text = ellipsize(tr, small, maxW)
            val tx = if (left) l else r - small.measureText(text)
            canvas.drawText(text, tx, baseline + small.textSize * 1.4f, small)
        }
        canvas.restore()
    }

    private fun drawCover(canvas: Canvas, bmp: Bitmap, w: Float, h: Float) {
        // Centre-crop the cover over the whole view, dimmed.
        val scale = maxOf(w / bmp.width, h / bmp.height)
        val sw = w / scale
        val sh = h / scale
        coverSrc.set(((bmp.width - sw) / 2).toInt(), ((bmp.height - sh) / 2).toInt(), ((bmp.width + sw) / 2).toInt(), ((bmp.height + sh) / 2).toInt())
        coverDst.set(0f, 0f, w, h)
        canvas.drawBitmap(bmp, coverSrc, coverDst, coverPaint)
    }

    private fun ellipsize(text: String, paint: Paint, maxW: Float): String {
        if (paint.measureText(text) <= maxW) return text
        val n = paint.breakText(text, true, maxW - paint.measureText("…"), null)
        return text.take(n.coerceAtLeast(0)) + "…"
    }
}
