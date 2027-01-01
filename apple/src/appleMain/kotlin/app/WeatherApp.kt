package vu.linh.weather

import android.content.Context
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.Canvas
import android.widget.Layer
import android.widget.ViewNode
import org.json.JSONObject
import platform.Foundation.NSData
import java.io.File
import java.time.Duration
import java.time.Instant
import kotlin.native.runtime.GC
import kotlin.native.runtime.NativeRuntimeApi

/** A place of a drawn widget to click on, as shares of its width and height, and what a click there does. */
class ClickArea(
    val action: String,
    val description: String,
    val x: Double,
    val y: Double,
    val width: Double,
    val height: Double,
)

/** The widget as a picture, in PNG format. */
class Picture(
    val png: NSData,
    val clicks: List<ClickArea>,
    /** For someone who can't see it. */
    val description: String,
)

/** The widget as layers from back to front, of which some move. */
class Drawing(
    val layers: List<Layer>,
    val clicks: List<ClickArea>,
    /** For someone who can't see it. */
    val description: String,
)

/** What the menu bar shows. */
class Summary(
    val icon: NSData,
    val temperature: String,
    /** The place and what the weather there is like. */
    val description: String,
)

/** Which part of the widget to draw. The desktop shows the background as large as the widget is, and by itself. */
enum class Part {
    ALL,
    BACKGROUND,
    CONTENT,
}

/**
 * All that the Mac app and its widget do with the shared code. What it knows is in the folder [data], and the Android app's
 * resources are in the folder [resources]. What asks the internet blocks. [refreshWeather] and [moveTo] should run one at
 * a time, and so should [refreshWarnings]. Times are in seconds since 1970.
 */
class WeatherApp(
    private val data: String,
    private val resources: String,
) {
    /** For all but drawing, which also depends on the screen. */
    private val context = contextFor(density = 1f, isNight = true)
    internal val store = WeatherStore(context)

    private fun contextFor(
        density: Float,
        isNight: Boolean,
        mayMove: Boolean = false,
    ) = Context(File(data), Resources(File(resources), density, isNight), mayMove)

    val hasPlace: Boolean get() = store.place != null
    val followsLocation: Boolean get() = store.followsPhone
    val isRefreshDue: Boolean get() = store.isRefreshDue()

    /** So late that whoever refreshes it seems not to run. */
    val isRefreshOverdue: Boolean get() = store.isRefreshDue(late = Duration.ofHours(1))
    val favorites: List<Favorite> get() = store.favorites

    /** In dp, how high the widget is meant to be. */
    val designHeight: Double get() = WidgetDrawing.designHeight(context).toDouble()

    /** In dp, how wide it is where nothing limits it: wider for more days or hours on a line. */
    val designWidth: Double get() = maxOf(MIN_WIDTH, WidgetDrawing.roomyWidth(context).toDouble())

    /** One of the Android app's texts. */
    fun text(name: String): String = context.getString(textNumberOf(name))

    /** One that has a place for a [value]. */
    fun text(
        name: String,
        value: String,
    ): String = context.getString(textNumberOf(name), value)

    private fun textNumberOf(name: String) = context.resources.numberOf("string/$name")

    /** What each version brought: see [Release.list]. [published] is the newest version's `version.json`, if known. */
    fun releases(
        installed: String,
        published: String?,
    ): List<Release> = Release.list(installed, published?.let { JSONObject(it).getJSONArray("releases").toString() })

    fun followLocation() = store.followPhone()

    fun stopFollowingLocation() = store.stopFollowingPhone()

    fun showNextPlace() = store.showNextPlace()

    fun pickPlace(city: City) = store.pickCity(city.place)

    /** Changes [favorite], or adds one. */
    fun saveFavorite(
        favorite: Favorite?,
        name: String,
        city: City,
    ) = store.saveFavorite(name, city, favorite?.id)

    fun removeFavorite(favorite: Favorite) = store.removeFavorite(favorite.id)

    /** Null when it could not be searched. */
    fun search(text: String): List<City>? =
        orNull { findCitiesOrAddresses(text, ::httpGet) { findAddresses(context, it) } }

    /** Takes in where the Mac is, unless that place has no name yet, or no weather. */
    fun moveTo(
        latitude: Double,
        longitude: Double,
    ) {
        WeatherUpdater.followPhone(context) {
            val spot = Spot(latitude, longitude)
            placeNameAt(context, spot, ::httpGet, last = store.place)?.at(spot)
        }
    }

    /** False when some of it could not be fetched. */
    fun refreshWeather(): Boolean = WeatherUpdater.refresh(context)

    /** Apart, because in some countries they take long. */
    fun refreshWarnings() {
        WarningUpdater.refresh(context)
    }

    /** What the person set, as the text of a file: see [SettingsFile]. [own] is what only the Mac has. */
    fun settingsText(own: Map<String, Boolean>): String = SettingsFile(context, store).write(own)

    /** Takes in what [settingsText] once gave, or the person wrote. What only the Mac has comes back, or null without any sense in it. */
    fun readSettings(text: String): Map<String, Boolean>? = SettingsFile(context, store).read(text)

    /** What the settings show, in the order of the Android app's. */
    fun settings(): List<SettingsSection> = SettingsForm(context, store).sections()

    /** What the widget begins with after a click that does this [action]. Null unless it was on an arrow. */
    fun startAfter(action: String): Start? {
        if (!action.startsWith(TURN)) return null
        val (day, hour) = action.removePrefix(TURN).split('/').map(String::toInt)
        return Start(day, hour)
    }

    /** Null without any weather. */
    fun summary(
        time: Double,
        isNight: Boolean,
    ): Summary? {
        val context = contextFor(density = 2f, isNight)
        val now = instantOf(time)
        val forecast = store.shownForecast?.takeIf { it.covers(now) } ?: return null
        val weather = forecast.weatherAt(now)
        val layers = store.look.icons.layersOf(context, weather.condition, weather.currentMoon(now))
        val bitmap = Bitmap.createBitmap(MENU_ICON, MENU_ICON, Bitmap.Config.ARGB_8888)
        iconOf(context, layers, isOnLight = !isNight).run {
            setBounds(0, 0, MENU_ICON, MENU_ICON)
            draw(Canvas(bitmap))
        }
        val temperature = context.getString(R.string.degrees, store.temperatureUnit.degrees(weather.temperature))
        val description = "${forecast.placeName}, ${context.getText(weather.condition.label)}"
        return Summary(bitmap.toPng(), temperature, description)
    }

    /**
     * The widget as it is at a [time], [width] and [height] dp large, with [scale] pixels for each. [start] says what its
     * lines begin with.
     */
    @OptIn(NativeRuntimeApi::class)
    fun draw(
        time: Double,
        width: Double,
        height: Double,
        scale: Double,
        isNight: Boolean,
        start: Start,
        part: Part,
    ): Picture {
        val context = contextFor(scale.toFloat(), isNight)
        // Behind its widgets Apple puts one color, on which light texts could not be read.
        val look = store.look.copy(transparency = 0)
        val root = widget(context, time, width, height, start, look)
        if (part != Part.ALL) {
            root.children.retainAll { (it.id == R.id.background_layers) == (part == Part.BACKGROUND) }
        }
        val bitmap = Bitmap.createBitmap((width * scale).toInt(), (height * scale).toInt(), Bitmap.Config.ARGB_8888)
        // The desktop rounds the corners itself, so those of the background are left out.
        val corner = context.resources.sizeOf("@dimen/widget_corner") * scale.toFloat()
        val cut = if (part == Part.BACKGROUND) corner else 0f
        root.layOut(bitmap.width + 2 * cut, bitmap.height + 2 * cut)
        root.draw(Canvas(bitmap).apply { translate(-cut, -cut) })
        val picture = Picture(bitmap.toPng(), root.clickAreas(), root.texts().joinToString(", "))
        // Apple stops a widget that uses more than about 30 MB.
        GC.collect()
        return picture
    }

    /** As [draw], for what can also move. While [isRefreshing], the refresh button turns. */
    @OptIn(NativeRuntimeApi::class)
    fun drawLayers(
        time: Double,
        width: Double,
        height: Double,
        scale: Double,
        isNight: Boolean,
        start: Start,
        mayMove: Boolean,
        isRefreshing: Boolean,
    ): Drawing {
        val context = contextFor(scale.toFloat(), isNight, mayMove)
        val root = widget(context, time, width, height, start, store.look, isRefreshing)
        root.layOut((width * scale).toFloat(), (height * scale).toFloat())
        val drawing = Drawing(root.layers(), root.clickAreas(), root.texts().joinToString(", "))
        // Kotlin doesn't know how much memory pictures take, and would keep them for long.
        GC.collect()
        return drawing
    }

    private fun widget(
        context: Context,
        time: Double,
        width: Double,
        height: Double,
        start: Start,
        look: WidgetLook,
        isRefreshing: Boolean = false,
    ): ViewNode {
        val showsHours = height >= WidgetDrawing.MIN_HEIGHT_WITH_HOURS
        val views =
            WidgetDrawing.draw(
                context,
                instantOf(time),
                start,
                isRefreshing,
                showsHours,
                look,
                width.toFloat(),
            ) { arrow, next -> setClick(arrow, "$TURN${next.day}/${next.hour}") }
        views.setClick(R.id.next_place, NEXT_PLACE)
        views.setClick(R.id.refresh, REFRESH)
        views.setClick(R.id.open_settings, SETTINGS)
        return views.inflate(context)
    }

    private fun ViewNode.clickAreas() =
        clicks().map { click ->
            ClickArea(
                click.action,
                click.description,
                click.place.left / width.toDouble(),
                click.place.top / height.toDouble(),
                click.place.width / width.toDouble(),
                click.place.height / height.toDouble(),
            )
        }

    /** The actions of what can be clicked. */
    companion object {
        const val NEXT_PLACE = "next_place"
        const val REFRESH = "refresh"
        const val SETTINGS = "settings"

        /** What that of an arrow begins with, before the day and the hour that it leads to. */
        private const val TURN = "turn/"

        /** In pixels, two for each point: as large as the menu bar's other icons look. */
        private const val MENU_ICON = 40

        /** In dp. */
        private const val MIN_WIDTH = 440.0
    }
}

private fun instantOf(time: Double) = Instant.ofEpochMilli((time * 1000).toLong())
