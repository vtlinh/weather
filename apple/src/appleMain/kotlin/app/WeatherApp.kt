package vu.linh.weather

import android.content.Context
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.Canvas
import org.json.JSONException
import platform.Foundation.NSData
import java.io.File
import java.io.IOException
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
 * resources are in the folder [resources]. What asks the internet blocks, and should run once at a time. Times are in
 * seconds since 1970.
 */
class WeatherApp(
    private val data: String,
    private val resources: String,
) {
    private val context get() = contextFor(density = 2f, isNight = true)
    internal val store get() = WeatherStore(context)

    init {
        File(data).mkdirs()
    }

    private fun contextFor(
        density: Float,
        isNight: Boolean,
    ) = Context(File(data), Resources(File(resources), density, isNight))

    val hasPlace: Boolean get() = store.place != null
    val followsLocation: Boolean get() = store.followsPhone
    val isRefreshDue: Boolean get() = store.isRefreshDue()

    /** So late that whoever refreshes it seems not to run. */
    val isRefreshOverdue: Boolean get() = store.isRefreshDue(late = Duration.ofHours(1))
    val favorites: List<Favorite> get() = store.favorites

    /** In dp, how high the widget is meant to be. */
    val designHeight: Double get() = WidgetDrawing.designHeight(context).toDouble()

    /** One of the Android app's texts. */
    fun text(name: String): String = context.getString(RESOURCE_NAMES.indexOf("string/$name") + 1)

    /** One that has a place for a [value]. */
    fun text(
        name: String,
        value: String,
    ): String = context.getString(RESOURCE_NAMES.indexOf("string/$name") + 1, value)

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
        try {
            findCitiesOrAddresses(text, ::httpGet) { findAddresses(context, it) }
        } catch (_: IOException) {
            null
        } catch (_: JSONException) {
            null
        }

    /** Takes in where the Mac is. False when that place has no name yet, or no weather: trying again may help. */
    fun moveTo(
        latitude: Double,
        longitude: Double,
    ): Boolean =
        WeatherUpdater.followPhone(context, ::httpGet) {
            placeNameAt(context, Spot(latitude, longitude), ::httpGet)?.at(latitude, longitude)
        }

    /** False when some of it could not be fetched. */
    fun refreshWeather(): Boolean = WeatherUpdater.refresh(context)

    /** Apart, because in some countries they take long. */
    fun refreshWarnings() {
        WarningUpdater.refresh(context)
    }

    /** What the settings show, in the order of the Android app's. */
    fun settings(): List<SettingsSection> = SettingsForm(context, store).sections()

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
     * The widget as it is at a [time], [width] and [height] dp large, with [scale] pixels for each. [firstDay] and
     * [firstHour] say what its lines begin with: see [Start].
     */
    @OptIn(NativeRuntimeApi::class)
    fun draw(
        time: Double,
        width: Double,
        height: Double,
        scale: Double,
        isNight: Boolean,
        firstDay: Int,
        firstHour: Int,
        part: Part,
    ): Picture {
        val context = contextFor(scale.toFloat(), isNight)
        val showsHours = height >= WidgetDrawing.MIN_HEIGHT_WITH_HOURS
        val views =
            WidgetDrawing.draw(
                context,
                instantOf(time),
                Start(firstDay, firstHour),
                showsHours = showsHours,
            ) { arrow, next ->
                setClick(arrow, "turn/${next.day}/${next.hour}")
            }
        views.setClick(R.id.next_place, "next_place")
        views.setClick(R.id.refresh, "refresh")
        views.setClick(R.id.open_settings, "settings")
        val root = views.inflate(context)
        if (part != Part.ALL) {
            root.children.retainAll { (it.id == R.id.background_layers) == (part == Part.BACKGROUND) }
        }
        val bitmap = Bitmap.createBitmap((width * scale).toInt(), (height * scale).toInt(), Bitmap.Config.ARGB_8888)
        // The desktop rounds the corners itself, so those of the background are left out.
        val cut =
            if (part ==
                Part.BACKGROUND
            ) {
                context.resources.sizeOf("@dimen/widget_corner") * scale.toFloat()
            } else {
                0f
            }
        root.layOut(bitmap.width + 2 * cut, bitmap.height + 2 * cut)
        root.draw(Canvas(bitmap).apply { translate(-cut, -cut) })
        val clicks =
            root.clicks().map { click ->
                ClickArea(
                    click.action,
                    click.description,
                    click.place.left / bitmap.width.toDouble(),
                    click.place.top / bitmap.height.toDouble(),
                    click.place.width / bitmap.width.toDouble(),
                    click.place.height / bitmap.height.toDouble(),
                )
            }
        val picture = Picture(bitmap.toPng(), clicks, root.texts().joinToString(", "))
        // Apple stops a widget that uses more than about 30 MB.
        GC.collect()
        return picture
    }

    private companion object {
        /** In pixels, two for each point: as large as the menu bar's other icons look. */
        const val MENU_ICON = 40
    }
}

private fun instantOf(time: Double) = Instant.ofEpochMilli((time * 1000).toLong())
