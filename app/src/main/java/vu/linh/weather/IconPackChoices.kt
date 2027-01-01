package vu.linh.weather

import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.ImageView
import android.widget.LinearLayout

/** The names of the icon packs. The open list also shows some icons of each. */
class IconPackChoices(
    context: Context,
) : ArrayAdapter<String>(
        context,
        R.layout.chosen,
        android.R.id.text1,
        IconPack.entries.map { context.getString(it.label) },
    ) {
    init {
        setDropDownViewResource(R.layout.choice_icons)
    }

    override fun getDropDownView(
        position: Int,
        convertView: View?,
        parent: ViewGroup,
    ): View {
        val view = super.getDropDownView(position, convertView, parent)
        val icons = view.findViewById<LinearLayout>(R.id.icons)
        icons.removeAllViews()
        for (condition in SAMPLES) {
            val icon = ImageView(context)
            val layers = IconPack.entries[position].layersOf(context, condition, moon = null)
            icon.setImageDrawable(iconOf(context, layers, context.hasLightTheme))
            val size = LinearLayout.LayoutParams(context.px(ICON_SIZE), context.px(ICON_SIZE))
            size.marginStart = context.px(GAP)
            icons.addView(icon, size)
        }
        return view
    }

    private companion object {
        val SAMPLES = listOf(Condition.CLEAR, Condition.PARTLY_CLOUDY, Condition.RAIN, Condition.THUNDERSTORM)

        /** In dp. */
        const val ICON_SIZE = 32
        const val GAP = 6
    }
}
