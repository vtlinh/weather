package vu.linh.weather

import android.content.Context
import kotlin.reflect.KMutableProperty0

/** What the person changes with one of the controls of activity_main.xml, whose order and texts every app shows. */
class Setting(
    /** Of the control. */
    val id: Int,
    /** What there is to choose from. A switch has none. */
    val choices: List<String> = emptyList(),
    /** False while another setting leaves this one without effect. */
    val isNeeded: () -> Boolean = { true },
    private val read: () -> Int,
    private val write: (Int) -> Unit,
) {
    /** The position of the one of [choices]. That of a switch is 1 when it is on. */
    var chosen: Int
        get() = read()
        set(value) = write(value)

    companion object {
        /** Two fewer than Open-Meteo has, so that all still show after two days without a connection. */
        private const val MAX_DAYS = 14
        private const val MAX_HOURS = 48

        /** More get too small to read. */
        private const val MAX_DAYS_PER_LINE = 7
        private const val MAX_HOURS_PER_LINE = 12
        private const val MAX_HOUR_STEP = 24

        /** In percent. */
        private const val TRANSPARENCY_STEP = 5

        fun allOf(
            context: Context,
            store: WeatherStore,
        ): List<Setting> {
            fun look(change: WidgetLook.() -> WidgetLook) {
                store.look = store.look.change()
            }

            fun colorsLine() = store.showsTemperatureLine && store.colorsLineByWeather
            return listOf(
                number(R.id.days_shown, 1..MAX_DAYS, store::daysShown),
                number(R.id.days_per_line, 1..MAX_DAYS_PER_LINE, store::daysPerLine),
                number(R.id.hours_shown, 0..MAX_HOURS, store::hoursShown),
                number(R.id.hours_per_line, 1..MAX_HOURS_PER_LINE, store::hoursPerLine),
                number(R.id.hour_step, 1..MAX_HOUR_STEP, store::hourStep),
                choice(
                    R.id.units,
                    context.textsOf(R.array.unit_choices),
                    read = { store.temperatureUnit.ordinal },
                ) { store.temperatureUnit = TemperatureUnit.entries[it] },
                switch(R.id.feels_like, store::showsFeelsLike),
                switch(R.id.chance_of_rain, store::showsChanceOfRain),
                switch(R.id.temperature_line, store::showsTemperatureLine),
                // Only a line can have colors, and only those can take the place of the icons.
                switch(R.id.line_colors, store::colorsLineByWeather, store::showsTemperatureLine),
                choice(
                    R.id.hot_from,
                    store.temperatureUnit.hotChoices.map { context.getString(R.string.degrees, it) },
                    ::colorsLine,
                    { store.temperatureUnit.hotChoices.indexOf(store.hotFrom) },
                ) { store.hotFrom = store.temperatureUnit.hotChoices.elementAt(it) },
                switch(R.id.hour_icons, store::showsHourIcons, ::colorsLine),
                switch(R.id.sun_times, store::showsSunTimes),
                switch(R.id.refresh_button, store::showsRefreshButton),
                switch(R.id.settings_button, store::showsSettingsButton),
                switch(R.id.hold_for_settings, store::holdsForSettings),
                choice(
                    R.id.clock_place,
                    context.textsOf(R.array.clock_choices),
                    read = { store.clockPlace.ordinal },
                ) { store.clockPlace = ClockPlace.entries[it] },
                choice(
                    R.id.clock_style,
                    ClockStyle.entries.map { context.getString(it.label) },
                    { store.clockPlace != ClockPlace.OFF },
                    { store.clockStyle.ordinal },
                ) { store.clockStyle = ClockStyle.entries[it] },
                switch(R.id.hides_only_place, store::hidesOnlyPlace) { store.favorites.isNotEmpty() },
                choice(
                    R.id.widget_theme,
                    context.textsOf(R.array.theme_choices),
                    read = { store.look.theme.ordinal },
                ) { look { copy(theme = WidgetTheme.entries[it]) } },
                choice(
                    R.id.icon_pack,
                    IconPack.entries.map { context.getString(it.label) },
                    read = { store.look.icons.ordinal },
                ) { look { copy(icons = IconPack.entries[it]) } },
                Setting(
                    R.id.moving_icons,
                    read = { store.look.movesIcons.toInt() },
                    write = { look { copy(movesIcons = it == 1) } },
                ),
                choice(
                    R.id.sky_background,
                    context.textsOf(R.array.sky_choices),
                    read = { store.look.sky.ordinal },
                ) { look { copy(sky = SkyBackground.entries[it]) } },
                Setting(
                    R.id.background_colors,
                    BackgroundColor.entries.map { context.getString(it.label) },
                    // The weather takes the place of the color.
                    isNeeded = { store.look.sky == SkyBackground.OFF },
                    read = { store.look.background.ordinal },
                    write = { look { copy(background = BackgroundColor.entries[it]) } },
                ),
                choice(
                    R.id.transparency,
                    (0..100 step TRANSPARENCY_STEP).map { context.getString(R.string.transparency, it) },
                    read = { store.look.transparency / TRANSPARENCY_STEP },
                ) { look { copy(transparency = it * TRANSPARENCY_STEP) } },
                Setting(
                    R.id.is_frosted,
                    read = { store.look.isFrosted.toInt() },
                    write = { look { copy(isFrosted = it == 1) } },
                ),
                choice(
                    R.id.refresh_every,
                    context.textsOf(R.array.refresh_choices),
                    read = { WeatherStore.REFRESH_CHOICES.indexOf(store.refreshEvery) },
                ) { store.refreshEvery = WeatherStore.REFRESH_CHOICES[it] },
            )
        }

        /** Which favorite the widget also shows while the phone is in another state or country. */
        fun shownWhenAway(
            context: Context,
            store: WeatherStore,
        ): Setting {
            val ids = listOf(null) + store.favorites.map(Favorite::id)
            val names = listOf(context.getString(R.string.none)) + store.favorites.map(Favorite::name)
            return Setting(
                R.id.shown_when_away,
                names,
                // A clock can take its place.
                isNeeded = { ids.size > 1 && store.clockPlace != ClockPlace.TOP_RIGHT },
                read = { ids.indexOf(store.idShownWhenAway) },
                write = { store.idShownWhenAway = ids[it] },
            )
        }

        private fun choice(
            id: Int,
            choices: List<String>,
            isNeeded: () -> Boolean = { true },
            read: () -> Int,
            write: (Int) -> Unit,
        ) = Setting(id, choices, isNeeded, read, write)

        private fun number(
            id: Int,
            range: IntRange,
            setting: KMutableProperty0<Int>,
        ) = choice(
            id,
            range.map(Int::toString),
            read = { setting.get() - range.first },
        ) { setting.set(range.first + it) }

        private fun switch(
            id: Int,
            setting: KMutableProperty0<Boolean>,
            isNeeded: () -> Boolean = { true },
        ) = Setting(id, isNeeded = isNeeded, read = { setting.get().toInt() }, write = { setting.set(it == 1) })

        private fun Boolean.toInt() = if (this) 1 else 0

        private fun Context.textsOf(array: Int) = resources.getStringArray(array).toList()
    }
}
