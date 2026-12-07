package app.pitstop.video.car

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.View

/** Thin marks laid over a progress bar where each chapter starts ([fractions] of its width, 0..1). */
class ChapterMarksView(ctx: Context) : View(ctx) {
    private val paint = Paint().apply { color = 0xE6FFFFFF.toInt() }
    private val markWidth = 2f * ctx.resources.displayMetrics.density

    var fractions: FloatArray = FloatArray(0)
        set(value) {
            if (field.contentEquals(value)) return
            field = value
            invalidate()
        }

    override fun onDraw(canvas: Canvas) {
        for (f in fractions) {
            val x = f * width
            canvas.drawRect(x - markWidth / 2, 0f, x + markWidth / 2, height.toFloat(), paint)
        }
    }
}
