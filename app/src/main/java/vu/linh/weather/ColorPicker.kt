package vu.linh.weather

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.view.LayoutInflater
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar

/**
 * Bars for the hue, saturation and brightness of a [color], which it starts with, and some [ready] ones to tap, each with
 * its name.
 */
class ColorPicker(
    private val context: Context,
    private val ready: Map<Int, Int>,
    color: Int,
) {
    val view: View = LayoutInflater.from(context).inflate(R.layout.color_picker, null)
    private val circles = view.findViewById<LinearLayout>(R.id.ready_colors)
    private val hue = view.findViewById<SeekBar>(R.id.hue)
    private val saturation = view.findViewById<SeekBar>(R.id.saturation)
    private val brightness = view.findViewById<SeekBar>(R.id.brightness)

    /** Not read from the bars, whose whole steps would change it a little. */
    var color = color
        private set

    init {
        for ((choice, name) in ready) {
            val circle = ImageView(context)
            circle.scaleType = ImageView.ScaleType.CENTER
            circle.contentDescription = context.getText(name)
            circle.setOnClickListener { choose(choice) }
            circles.addView(circle, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f))
        }
        val onSlide =
            object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(
                    bar: SeekBar,
                    progress: Int,
                    isByPerson: Boolean,
                ) {
                    if (isByPerson) slide(bar)
                }

                override fun onStartTrackingTouch(bar: SeekBar) = Unit

                override fun onStopTrackingTouch(bar: SeekBar) = Unit
            }
        for (bar in listOf(hue, saturation, brightness)) bar.setOnSeekBarChangeListener(onSlide)
        choose(color)
    }

    private fun choose(choice: Int) {
        color = choice
        val (degrees, share, value) = FloatArray(3).also { Color.colorToHSV(choice, it) }
        hue.progress = degrees.toInt()
        saturation.progress = (share * saturation.max).toInt()
        brightness.progress = (value * brightness.max).toInt()
        show()
    }

    private fun slide(bar: SeekBar) {
        // White and gray have no hue to change.
        if (bar == hue && saturation.progress == 0) saturation.progress = saturation.max
        color = colorAt()
        show()
    }

    /** Where the bars are, but for what is given. */
    private fun colorAt(
        degrees: Int = hue.progress,
        share: Float = saturation.progress / saturation.max.toFloat(),
        value: Float = brightness.progress / brightness.max.toFloat(),
    ): Int = Color.HSVToColor(floatArrayOf(degrees.toFloat(), share, value))

    private fun show() {
        view.findViewById<View>(R.id.picked_color).background = rounded(color, color)
        ready.keys.forEachIndexed { index, choice ->
            (circles.getChildAt(index) as ImageView).setImageDrawable(colorCircle(context, choice, choice == color))
        }
        hue.progressDrawable = bar(*IntArray(7) { colorAt(degrees = it * 60, share = 1f, value = 1f) })
        saturation.progressDrawable = bar(colorAt(share = 0f), colorAt(share = 1f))
        brightness.progressDrawable = bar(colorAt(value = 0f), colorAt(value = 1f))
    }

    /** A bar as wide as it can be, and less high than what the finger can hit. */
    private fun bar(vararg colors: Int) =
        InsetDrawable(rounded(*colors), 0, px(BAR_INSET).toInt(), 0, px(BAR_INSET).toInt())

    /** From each of [colors] to the next. */
    private fun rounded(vararg colors: Int) =
        GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, colors)
            .apply { cornerRadius = px(CORNER) }

    private fun px(dp: Float) = dp * context.resources.displayMetrics.density

    private companion object {
        /** In dp. */
        const val CORNER = 8f
        const val BAR_INSET = 16f
    }
}
