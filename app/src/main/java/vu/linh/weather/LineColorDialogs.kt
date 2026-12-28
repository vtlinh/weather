package vu.linh.weather

import android.app.AlertDialog
import android.content.Context
import android.view.LayoutInflater
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView

/** Lets the person pick the colors of the line through the temperatures. [onChange] is called after each change. */
class LineColorDialogs(
    private val context: Context,
    private val store: WeatherStore,
    private val onChange: () -> Unit,
) {
    private val inflater = LayoutInflater.from(context)

    /** Shows which icon has which color. A tap on one changes it. */
    fun show() {
        val view = inflater.inflate(R.layout.line_colors, null)
        val list = view.findViewById<ViewGroup>(R.id.line_color_list)
        showRows(list)
        AlertDialog
            .Builder(context)
            .setTitle(R.string.line_color_list)
            .setView(view)
            .setPositiveButton(R.string.close, null)
            .setNeutralButton(R.string.original_colors, null)
            .show()
            // Set here, so that it leaves the list open.
            .getButton(AlertDialog.BUTTON_NEUTRAL)
            .setOnClickListener { change(list, emptyMap()) }
    }

    private fun showRows(list: ViewGroup) {
        list.removeAllViews()
        val isOnLight = !context.resources.configuration.isNightModeActive
        for ((kind, color) in store.lineColors) {
            val row = inflater.inflate(R.layout.line_color, list, false)
            val moon = if (kind == LineColor.CLEAR_NIGHT) SAMPLE_MOON else null
            val layers = store.look.icons.layersOf(context, kind.condition, moon)
            row.findViewById<ImageView>(R.id.icon).setImageDrawable(iconOf(context, layers, isOnLight))
            row.findViewById<TextView>(R.id.name).setText(kind.label)
            row.findViewById<ImageView>(R.id.color).setImageDrawable(colorCircle(context, color))
            row.setOnClickListener { pick(list, kind, color) }
            list.addView(row)
        }
    }

    private fun pick(
        list: ViewGroup,
        kind: LineColor,
        current: Int,
    ) {
        // Clouds and fog begin with the same one.
        val ready = LineColor.entries.distinctBy(LineColor::standard).associate { it.standard to it.label }
        val picker = ColorPicker(context, ready, current)
        AlertDialog
            .Builder(context)
            .setTitle(kind.label)
            .setView(picker.view)
            .setPositiveButton(R.string.save) { _, _ -> change(list, store.lineColors + (kind to picker.color)) }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun change(
        list: ViewGroup,
        colors: Map<LineColor, Int>,
    ) {
        store.lineColors = colors
        showRows(list)
        onChange()
    }

    private companion object {
        /** More than half of it lit. */
        val SAMPLE_MOON = Moon(110.0, isSouthern = false)
    }
}
