package vu.linh.weather

import android.content.Context
import org.w3c.dom.Element

/** What kind of control a [SettingsRow] is. */
enum class Control {
    SWITCH,
    CHOICE,

    /** For many choices, where each one's text says what the row is about. */
    SLIDER,

    /** One of the colors of the line through the temperatures. */
    COLOR,
    FOLLOW_LOCATION,
    SEARCH_PLACE,
    FAVORITES,
    REFRESH,
}

class SettingsRow(
    val control: Control,
    val label: String,
    val choices: List<String> = emptyList(),
    private val read: () -> Int = { 0 },
    private val write: (Int) -> Unit = {},
) {
    /** The position of the one of [choices], 1 for a switch that is on, or a color. */
    var value: Int
        get() = read()
        set(value) = write(value)
}

class SettingsSection(
    val title: String,
    val rows: List<SettingsRow>,
)

/** Reads the Android app's settings screen, so that the Mac shows the same settings with the same texts in the same order. */
internal class SettingsForm(
    private val context: Context,
    private val store: WeatherStore,
) {
    private val settings =
        (
            Setting.allOf(
                context,
                store,
            ) + Setting.shownWhenAway(context, store)
        ).associateBy(Setting::id)
    private val sections = mutableListOf<Pair<String, MutableList<SettingsRow>>>()

    /** The last text above or beside a control is what it is about. */
    private var label = ""

    fun sections(): List<SettingsSection> {
        read(context.resources.layoutOf(R.layout.activity_main))
        return sections.filter { it.second.isNotEmpty() }.map { (title, rows) -> SettingsSection(title, rows) }
    }

    private fun read(element: Element) {
        val text = element.getAttribute("android:text").ifEmpty { null }?.let(context.resources::numberOf)
        if (text != null) label = context.getString(text)
        if (element.getAttribute("style") == "@style/Heading") sections += label to mutableListOf()
        val id = element.getAttribute("android:id").ifEmpty { null }?.let(context.resources::numberOf)
        sections.lastOrNull()?.second?.addAll(rowsOf(id))
        element.children.forEach(::read)
    }

    private fun rowsOf(id: Int?): List<SettingsRow> =
        when (id) {
            null -> emptyList()

            // Nothing moves in Apple's widgets.
            R.id.moving_icons -> emptyList()

            R.id.follows_phone -> listOf(SettingsRow(Control.FOLLOW_LOCATION, label))

            R.id.search -> listOf(SettingsRow(Control.SEARCH_PLACE, context.getString(R.string.search_place)))

            R.id.add_favorite -> listOf(SettingsRow(Control.FAVORITES, label))

            R.id.refresh_now -> listOf(SettingsRow(Control.REFRESH, label))

            R.id.edit_line_colors -> if (settings.getValue(R.id.hour_icons).isNeeded()) lineColors() else emptyList()

            else -> listOfNotNull(settings[id]?.takeIf { it.isNeeded() }?.let(::rowOf))
        }

    private fun rowOf(setting: Setting): SettingsRow {
        val control =
            when {
                setting.choices.isEmpty() -> Control.SWITCH
                setting.id == R.id.transparency -> Control.SLIDER
                else -> Control.CHOICE
            }
        val isSky = setting.id == R.id.sky_background
        val choices = if (isSky) setting.choices.take(SkyBackground.MOVING.ordinal) else setting.choices
        return SettingsRow(control, label, choices, setting::chosen) { setting.chosen = it }
    }

    private fun lineColors() =
        store.lineColors.keys.map { kind ->
            SettingsRow(Control.COLOR, context.getString(kind.label), read = { store.lineColors.getValue(kind) }) {
                store.lineColors += kind to it
            }
        }
}
