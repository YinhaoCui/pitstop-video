package app.pitstop.video.car

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.os.SystemClock
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.util.TypedValue
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.widget.OverScroller
import androidx.media3.common.Player
import app.pitstop.video.core.Karaoke
import app.pitstop.video.core.LyricLine
import app.pitstop.video.core.Lyrics
import app.pitstop.video.core.ScrollingLyrics
import kotlin.math.abs

/** What the car screen and the phone need from a lyrics view (KTV or scrolling). */
interface LyricsPane {
    /** Redraws every frame while true; still otherwise. */
    var playing: Boolean
    val hasLines: Boolean
    fun setSong(title: String, artist: String?)
    fun setCover(bitmap: Bitmap?)
    fun setLyrics(lyrics: Lyrics?)
}

internal fun drawDimmedCover(canvas: Canvas, bmp: Bitmap, w: Float, h: Float, src: Rect, dst: RectF, paint: Paint) {
    val scale = maxOf(w / bmp.width, h / bmp.height)
    val sw = w / scale
    val sh = h / scale
    src.set(((bmp.width - sw) / 2).toInt(), ((bmp.height - sh) / 2).toInt(), ((bmp.width + sw) / 2).toInt(), ((bmp.height + sh) / 2).toInt())
    dst.set(0f, 0f, w, h)
    canvas.drawBitmap(bmp, src, dst, paint)
}

internal fun ellipsizeText(text: String, paint: Paint, maxW: Float): String {
    if (paint.measureText(text) <= maxW) return text
    val n = paint.breakText(text, true, maxW - paint.measureText("…"), null)
    return text.take(n.coerceAtLeast(0)) + "…"
}

/**
 * Scrolling lyrics: the whole song as a centred list, the sung line lit and kept in the middle with a
 * smooth scroll; a translation sits smaller under its line, long lines wrap. Word-timed lines colour
 * in as they are sung. The maths is in [ScrollingLyrics].
 *
 * [car]: sized from the view (large, for a car display), song title on top and the dimmed cover behind,
 * like [KtvLyricsView], and no touch. Otherwise (phone): drawn over the page in [setColors], the list
 * can be dragged (it glides back after [ScrollingLyrics.FOLLOW_AFTER_MS]) and a tapped line is passed
 * to [onSeek].
 */
class ScrollingLyricsView(
    context: Context,
    private val positionMs: () -> Long,
    private val car: Boolean,
) : View(context), LyricsPane {
    private var lines: List<LyricLine> = emptyList()
    private var timed = true
    private var source: Lyrics? = null
    private var title = ""
    private var artist = ""
    private var cover: Bitmap? = null

    override var playing = false
        set(value) { field = value; if (value) postInvalidateOnAnimation() }

    /** Phone: called with a tapped line's start time. */
    var onSeek: ((Long) -> Unit)? = null

    /** Seeks and pauses redraw the view while it is otherwise still (no frame loop while paused). */
    var player: Player? = null
        set(value) {
            if (field === value) return
            if (isAttachedToWindow) field?.removeListener(playerListener)
            field = value
            if (isAttachedToWindow) value?.addListener(playerListener)
        }
    private val playerListener = object : Player.Listener {
        override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) = invalidate()
        override fun onIsPlayingChanged(isPlaying: Boolean) = invalidate()
    }

    private val density = resources.displayMetrics.density
    private var textColor = Color.WHITE
    private var sungColor = 0xFF2DD4BF.toInt()
    private val dim = if (car) 0.45f else 0.4f
    private val smallScale = if (car) 0.9f else 0.86f

    private val linePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.DEFAULT_BOLD }
    private val transPaint = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val small = Paint(Paint.ANTI_ALIAS_FLAG)
    private val coverPaint = Paint(Paint.FILTER_BITMAP_FLAG).apply { alpha = 70 }
    private val coverSrc = Rect()
    private val coverDst = RectF()

    // Laid out for one width and height; rebuilt when either or the lines change.
    private var layouts: List<StaticLayout> = emptyList()
    private var transLayouts: List<StaticLayout?> = emptyList()
    private var tops = FloatArray(0)
    private var heights = FloatArray(0)
    private var laidW = -1
    private var laidH = -1
    private var pad = 0f
    private var gap = 0f
    private var transGap = 0f
    private var areaTop = 0f
    private var areaH = 0f

    /** List pixels above the top of the lyric area. */
    private var offset = 0f
    private var snap = true
    private var lastFrame = 0L

    private val scroller = OverScroller(context)
    private var velocity: VelocityTracker? = null
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private val minFling = ViewConfiguration.get(context).scaledMinimumFlingVelocity
    private val maxFling = ViewConfiguration.get(context).scaledMaximumFlingVelocity
    private var touching = false
    private var dragging = false
    private var stoppedFling = false
    private var downY = 0f
    private var lastY = 0f
    private var followAt = 0L
    private val follow = Runnable { invalidate() }

    override fun setSong(title: String, artist: String?) {
        if (title == this.title && artist.orEmpty() == this.artist) return
        this.title = title
        this.artist = artist.orEmpty()
        if (car) invalidate()
    }

    override fun setCover(bitmap: Bitmap?) {
        if (bitmap === cover) return
        cover = bitmap
        if (car) invalidate()
    }

    override fun setLyrics(lyrics: Lyrics?) {
        if (lyrics === source) return
        source = lyrics
        lines = lyrics?.let { Karaoke.singable(it.lines) }.orEmpty()
        timed = ScrollingLyrics.timed(lines)
        laidW = -1
        snap = true
        followAt = 0L
        scroller.forceFinished(true)
        invalidate()
    }

    override val hasLines get() = lines.isNotEmpty()

    /** Phone: text in the page's colour, the sung part in [sung]. */
    fun setColors(text: Int, sung: Int) {
        if (text == textColor && sung == sungColor) return
        textColor = text
        sungColor = sung
        invalidate()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        player?.addListener(playerListener)
        snap = true
    }

    override fun onDetachedFromWindow() {
        player?.removeListener(playerListener)
        removeCallbacks(follow)
        super.onDetachedFromWindow()
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        // Shown again (style switch, back from driving): straight to the sung line.
        if (visibility == VISIBLE) { snap = true; lastFrame = 0L }
    }

    private fun sp(v: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, v, resources.displayMetrics)

    private fun layOut(w: Int, h: Int) {
        if (w == laidW && h == laidH) return
        laidW = w
        laidH = h
        val base: Float
        if (car) {
            // As large as fits about six lines; the header like the KTV view's.
            pad = maxOf(w * 0.05f, 16 * density)
            base = minOf(h * 0.075f, w * 0.055f).coerceIn(20 * density, 44 * density)
            small.textSize = (h * 0.055f).coerceIn(13 * density, 22 * density)
            areaTop = pad + small.textSize * 1.6f
            areaH = h - areaTop - pad * 0.5f
        } else {
            pad = 16 * density
            base = sp(20f)
            areaTop = 0f
            areaH = h.toFloat()
        }
        linePaint.textSize = base
        transPaint.textSize = maxOf(base * 0.62f, (if (car) 14 else 13) * density)
        gap = base * 0.85f
        transGap = base * 0.2f
        val inner = (w - 2 * pad).toInt().coerceAtLeast(1)
        layouts = lines.map { layout(it.text, linePaint, inner) }
        transLayouts = lines.map { l -> l.translation?.takeIf { it.isNotBlank() }?.let { layout(it, transPaint, inner) } }
        tops = FloatArray(lines.size)
        heights = FloatArray(lines.size)
        var y = 0f
        for (i in lines.indices) {
            val tr = transLayouts[i]
            tops[i] = y
            heights[i] = layouts[i].height + (if (tr != null) transGap + tr.height else 0f)
            y += heights[i] + gap
        }
        snap = true
    }

    private fun layout(text: String, paint: TextPaint, width: Int) =
        StaticLayout.Builder.obtain(text, 0, text.length, paint, width)
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .setIncludePad(false)
            .build()

    override fun onDraw(canvas: Canvas) {
        val w = width
        val h = height
        if (car) {
            canvas.drawColor(0xFF141217.toInt())
            cover?.let { drawDimmedCover(canvas, it, w.toFloat(), h.toFloat(), coverSrc, coverDst, coverPaint) }
        }
        if (lines.isEmpty() || w <= 0 || h <= 0) return
        layOut(w, h)
        if (car) {
            small.color = 0xFFE6DDF5.toInt()
            val header = if (artist.isEmpty()) title else "$title · $artist"
            canvas.drawText(ellipsizeText(header, small, w - 2 * pad), pad, pad + small.textSize, small)
        }

        val now = SystemClock.uptimeMillis()
        val dt = if (lastFrame == 0L) 16L else (now - lastFrame).coerceIn(0L, 64L)
        lastFrame = now
        val pos = positionMs()
        val cur = ScrollingLyrics.current(lines, pos)
        val target = ScrollingLyrics.target(tops, heights, cur, areaH, timed, gap)
        var moving = false
        if (scroller.computeScrollOffset()) {
            offset = scroller.currY.toFloat()
            moving = true
        } else if (!touching && now >= followAt && (timed || snap)) {
            offset = if (snap) target else ScrollingLyrics.step(offset, target, dt, areaH * 1.5f)
            moving = offset != target
        }
        snap = false

        canvas.save()
        canvas.clipRect(0f, areaTop, w.toFloat(), areaTop + areaH)
        val fadeZone = areaH * 0.18f
        for (i in lines.indices) {
            val y = areaTop + tops[i] - offset
            if (y > areaTop + areaH || y + heights[i] < areaTop) continue
            val e = ScrollingLyrics.emphasis(lines, cur, i, pos)
            val fade = ScrollingLyrics.edgeFade(y + heights[i] / 2 - areaTop, areaH, fadeZone)
            if (fade <= 0f) continue
            val alpha = (dim + (1f - dim) * e) * fade
            val scale = smallScale + (1f - smallScale) * e
            canvas.save()
            canvas.translate(pad, y)
            canvas.scale(scale, scale, (w - 2 * pad) / 2f, heights[i] / 2f)
            val text = layouts[i]
            linePaint.color = withAlpha(textColor, alpha)
            text.draw(canvas)
            if (i == cur && lines[i].words.isNotEmpty()) drawSung(canvas, text, Karaoke.fraction(lines[i], pos), alpha)
            transLayouts[i]?.let { tr ->
                canvas.translate(0f, text.height + transGap)
                transPaint.color = withAlpha(textColor, alpha * 0.8f)
                tr.draw(canvas)
            }
            canvas.restore()
        }
        canvas.restore()

        if (playing || moving || touching) postInvalidateOnAnimation() else lastFrame = 0L
    }

    /** The sung part ([fraction] of the characters) of a word-timed line in the sung colour. */
    private fun drawSung(canvas: Canvas, layout: StaticLayout, fraction: Float, alpha: Float) {
        if (fraction <= 0f) return
        val total = layout.text.length
        val sung = fraction * total
        linePaint.color = withAlpha(sungColor, alpha)
        for (j in 0 until layout.lineCount) {
            val start = layout.getLineStart(j)
            val end = layout.getLineVisibleEnd(j)
            if (sung <= start) break
            val right = if (sung >= end) layout.getLineRight(j) else {
                val k = sung.toInt()
                val a = layout.getPrimaryHorizontal(k)
                val b = if (k + 1 <= end) layout.getPrimaryHorizontal(k + 1) else layout.getLineRight(j)
                a + (b - a) * (sung - k)
            }
            canvas.save()
            canvas.clipRect(layout.getLineLeft(j), layout.getLineTop(j).toFloat(), right, layout.getLineBottom(j).toFloat())
            layout.draw(canvas)
            canvas.restore()
        }
        linePaint.color = withAlpha(textColor, alpha)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (car || lines.isEmpty()) return false
        val v = velocity ?: VelocityTracker.obtain().also { velocity = it }
        v.addMovement(event)
        val range = ScrollingLyrics.range(tops, heights, areaH, timed, gap)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                stoppedFling = !scroller.isFinished
                scroller.forceFinished(true)
                touching = true
                dragging = false
                downY = event.y
                lastY = event.y
                removeCallbacks(follow)
                parent?.requestDisallowInterceptTouchEvent(true)
            }
            MotionEvent.ACTION_MOVE -> {
                if (!dragging && abs(event.y - downY) > slop) dragging = true
                if (dragging) {
                    offset = (offset - (event.y - lastY)).coerceIn(range.start, range.endInclusive)
                    invalidate()
                }
                lastY = event.y
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                touching = false
                followAt = SystemClock.uptimeMillis() + ScrollingLyrics.FOLLOW_AFTER_MS
                if (dragging) {
                    v.computeCurrentVelocity(1000, maxFling.toFloat())
                    val vy = v.yVelocity
                    if (abs(vy) > minFling) {
                        scroller.fling(0, offset.toInt(), 0, -vy.toInt(), 0, 0, range.start.toInt(), range.endInclusive.toInt())
                    }
                } else if (event.actionMasked == MotionEvent.ACTION_UP && !stoppedFling) {
                    performClick()
                    tap(event.y)
                }
                velocity?.recycle()
                velocity = null
                removeCallbacks(follow)
                postDelayed(follow, maxOf(0L, followAt - SystemClock.uptimeMillis()))
            }
        }
        invalidate()
        return true
    }

    override fun performClick(): Boolean = super.performClick()

    /** A tap on a line seeks there; the list then follows straight away. */
    private fun tap(y: Float) {
        val seek = onSeek ?: return
        if (!timed) return
        val i = ScrollingLyrics.lineAt(tops, heights, y - areaTop + offset, gap)
        if (i < 0) return
        followAt = 0L
        seek(lines[i].startMs)
    }

    private fun withAlpha(color: Int, alpha: Float) =
        (color and 0x00FFFFFF) or ((Color.alpha(color) * alpha.coerceIn(0f, 1f)).toInt() shl 24)
}
