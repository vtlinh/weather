package vu.linh.weather

import android.content.Context
import kotlin.reflect.KMutableProperty0

/** What the person changes with one of the controls of activity_main.xml, whose order and texts every app shows. */
class Setting(
    /** Of the control. */
    val id: Int,
    /** What there is to choose from. A switch has none. */
    val choices: List<String>,
    /** False while another setting leaves this one without effect. */
    val isNeeded: () -> Boolean,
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
            fun labels(ids: List<Int>) = ids.map(context::getString)

            fun texts(array: Int) = context.resources.getStringArray(array).toList()

            fun colorsLine() = store.showsTemperatureLine && store.colorsLineByWeather
            val hotChoices = store.temperatureUnit.hotChoices.toList()
            val transparencies = (0..100 step TRANSPARENCY_STEP).toList()
            return listOf(
                number(R.id.days_shown, 1..MAX_DAYS, store::daysShown),
                number(R.id.days_per_line, 1..MAX_DAYS_PER_LINE, store::daysPerLine),
                number(R.id.hours_shown, 0..MAX_HOURS, store::hoursShown),
                number(R.id.hours_per_line, 1..MAX_HOURS_PER_LINE, store::hoursPerLine),
                number(R.id.hour_step, 1..MAX_HOUR_STEP, store::hourStep),
                choice(R.id.units, TemperatureUnit.entries, texts(R.array.unit_choices), store::temperatureUnit),
                switch(R.id.feels_like, store::showsFeelsLike),
                switch(R.id.chance_of_rain, store::showsChanceOfRain),
                switch(R.id.temperature_line, store::showsTemperatureLine),
                // Only a line can have colors, and only those can take the place of the icons.
                switch(R.id.line_colors, store::colorsLineByWeather, store::showsTemperatureLine),
                choice(
                    R.id.hot_from,
                    hotChoices,
                    hotChoices.map { context.getString(R.string.degrees, it) },
                    store::hotFrom,
                    ::colorsLine,
                ),
                switch(R.id.hour_icons, store::showsHourIcons, ::colorsLine),
                switch(R.id.sun_times, store::showsSunTimes),
                switch(R.id.refresh_button, store::showsRefreshButton),
                switch(R.id.settings_button, store::showsSettingsButton),
                switch(R.id.hold_for_settings, store::holdsForSettings),
                choice(R.id.clock_place, ClockPlace.entries, texts(R.array.clock_choices), store::clockPlace),
                choice(
                    R.id.clock_style,
                    ClockStyle.entries,
                    labels(ClockStyle.entries.map { it.label }),
                    store::clockStyle,
                ) { store.clockPlace != ClockPlace.OFF },
                switch(R.id.hides_only_place, store::hidesOnlyPlace) { store.favorites.isNotEmpty() },
                choice(R.id.widget_theme, WidgetTheme.entries, texts(R.array.theme_choices), store::theme),
                choice(R.id.icon_pack, IconPack.entries, labels(IconPack.entries.map { it.label }), store::icons),
                switch(R.id.moving_icons, store::movesIcons),
                choice(R.id.sky_background, SkyBackground.entries, texts(R.array.sky_choices), store::sky),
                // The weather takes the place of the color.
                choice(
                    R.id.background_colors,
                    BackgroundColor.entries,
                    labels(BackgroundColor.entries.map { it.label }),
                    store::background,
                ) { store.sky == SkyBackground.OFF },
                choice(
                    R.id.transparency,
                    transparencies,
                    transparencies.map { context.getString(R.string.transparency, it) },
                    store::transparency,
                ),
                switch(R.id.is_frosted, store::isFrosted),
                choice(
                    R.id.refresh_every,
                    WeatherStore.REFRESH_CHOICES,
                    texts(R.array.refresh_choices),
                    store::refreshEvery,
                ),
            )
        }

        /** Which favorite the widget also shows while the phone is in another state or country. */
        fun shownWhenAway(
            context: Context,
            store: WeatherStore,
        ): Setting {
            val favorites = store.favorites
            return choice(
                R.id.shown_when_away,
                listOf(null) + favorites.map(Favorite::id),
                listOf(context.getString(R.string.none)) + favorites.map(Favorite::name),
                store::idShownWhenAway,
                // A clock can take its place.
            ) { favorites.isNotEmpty() && store.clockPlace != ClockPlace.TOP_RIGHT }
        }

        /** One of the [values], which the person sees as [texts]. */
        private fun <T> choice(
            id: Int,
            values: List<T>,
            texts: List<String>,
            setting: KMutableProperty0<T>,
            isNeeded: () -> Boolean = { true },
        ) = Setting(id, texts, isNeeded, { values.indexOf(setting.get()) }, { setting.set(values[it]) })

        private fun number(
            id: Int,
            range: IntRange,
            setting: KMutableProperty0<Int>,
        ) = choice(id, range.toList(), range.map(Int::toString), setting)

        private fun switch(
            id: Int,
            setting: KMutableProperty0<Boolean>,
            isNeeded: () -> Boolean = { true },
        ) = Setting(id, emptyList(), isNeeded, { if (setting.get()) 1 else 0 }, { setting.set(it == 1) })
    }
}
