package app.pitstop.video.ui

import android.graphics.Color
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.LinearLayout
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.PlayerView
import app.pitstop.video.R
import app.pitstop.video.player.RepeatMode

/**
 * Shuffle and repeat in the player's own bottom bar (beside subtitles, settings and full screen, in
 * line with the time), so the controls are all on the picture. They act on the hub's queue; [show]
 * updates them from its state.
 */
@OptIn(UnstableApi::class)
internal class BarButtons private constructor(private val shuffle: ImageButton, private val repeat: ImageButton) {

    fun show(visible: Boolean, shuffleOn: Boolean, repeatMode: RepeatMode, litColor: Int, shuffleLabel: String, repeatLabel: String) {
        val v = if (visible) View.VISIBLE else View.GONE
        shuffle.visibility = v
        repeat.visibility = v
        shuffle.setColorFilter(if (shuffleOn) litColor else Color.WHITE)
        shuffle.contentDescription = shuffleLabel
        repeat.setImageResource(if (repeatMode == RepeatMode.ONE) R.drawable.ic_repeat_one else R.drawable.ic_repeat)
        repeat.setColorFilter(if (repeatMode != RepeatMode.OFF) litColor else Color.WHITE)
        repeat.contentDescription = repeatLabel
    }

    companion object {
        /** Adds the two buttons at the start of [view]'s bottom-bar buttons; null if the layout has none. */
        fun addTo(view: PlayerView, onShuffle: () -> Unit, onRepeat: () -> Unit): BarButtons? {
            val bar = view.findViewById<ViewGroup>(androidx.media3.ui.R.id.exo_basic_controls) ?: return null
            val ctx = view.context
            val density = ctx.resources.displayMetrics.density
            val ripple = TypedValue().also { ctx.theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, it, true) }.resourceId
            fun button(icon: Int, onClick: () -> Unit) = ImageButton(ctx).apply {
                layoutParams = LinearLayout.LayoutParams((48 * density).toInt(), (48 * density).toInt())
                val pad = (12 * density).toInt()
                setPadding(pad, pad, pad, pad)
                scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
                if (ripple != 0) setBackgroundResource(ripple) else background = null
                setImageResource(icon)
                setOnClickListener { onClick() }
            }
            val shuffle = button(R.drawable.ic_shuffle, onShuffle)
            val repeat = button(R.drawable.ic_repeat, onRepeat)
            bar.addView(shuffle, 0)
            bar.addView(repeat, 1)
            return BarButtons(shuffle, repeat)
        }
    }
}
