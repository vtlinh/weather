package vu.linh.weather

import android.content.Context
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.Canvas
import android.widget.RemoteViews
import platform.CoreFoundation.CFDataCreateMutable
import platform.CoreFoundation.CFMutableDataRef
import platform.CoreFoundation.CFRelease
import platform.CoreFoundation.CFRetain
import platform.CoreFoundation.CFStringRef
import platform.CoreGraphics.CGBitmapContextCreateImage
import platform.Foundation.CFBridgingRelease
import platform.Foundation.CFBridgingRetain
import platform.Foundation.NSData
import platform.ImageIO.CGImageDestinationAddImage
import platform.ImageIO.CGImageDestinationCreateWithData
import platform.ImageIO.CGImageDestinationFinalize
import java.io.File
import java.time.Instant
import java.util.Locale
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
 * resources are in the folder [resources]. Everything here blocks, and only one thing may run at a time.
 */
class WeatherApp(
    private val data: String,
    private val resources: String,
) {
    private val context = contextFor(density = 2f, isNight = true)
    internal val store get() = WeatherStore(context)

    /** A test sets another. */
    internal var clock: () -> Instant = Instant::now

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

    /** The number of dp that the widget is meant to be high, where it is [WIDTH] wide. */
    val designHeight: Double get() = WidgetDrawing.designHeight(context).toDouble()

    fun followLocation() = store.followPhone()

    fun showNextPlace() = store.showNextPlace()

    /** Takes in where the Mac is. False when that place has no name yet, or no weather: trying again may help. */
    fun moveTo(
        latitude: Double,
        longitude: Double,
    ): Boolean =
        WeatherUpdater.followPhone(context, ::httpGet) {
            placeNameAt(context, Spot(latitude, longitude), ::httpGet)?.at(latitude, longitude)
        }

    /** False when some of it could not be fetched. */
    fun refresh(): Boolean = WeatherUpdater.refresh(context).also { WarningUpdater.refresh(context) }

    /** Null without any weather. */
    fun summary(isNight: Boolean): Summary? {
        val context = contextFor(density = 2f, isNight)
        val now = clock()
        val forecast = store.shownForecast?.takeIf { it.covers(now) } ?: return null
        val weather = forecast.weatherAt(now)
        val layers = store.look.icons.layersOf(context, weather.condition, weather.currentMoon(now))
        val size = 2 * MENU_ICON
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        iconOf(context, layers, isOnLight = !isNight).run {
            setBounds(0, 0, size, size)
            draw(Canvas(bitmap))
        }
        val temperature = context.getString(R.string.degrees, store.temperatureUnit.degrees(weather.temperature))
        val description = "${forecast.placeName}, ${context.getText(weather.condition.label)}"
        return Summary(pngOf(bitmap), temperature, description)
    }

    /**
     * The widget, [width] and [height] dp large, with [scale] pixels for each. [firstDay] and [firstHour] say what its
     * lines begin with: see [Start].
     */
    @OptIn(NativeRuntimeApi::class)
    fun draw(
        width: Double,
        height: Double,
        scale: Double,
        isNight: Boolean,
        firstDay: Int,
        firstHour: Int,
        part: Part,
    ): Picture {
        val context = contextFor(scale.toFloat(), isNight)
        val views =
            viewsFrom(
                context,
                Start(firstDay, firstHour),
                showsHours =
                    height >= WidgetDrawing.MIN_HEIGHT_WITH_HOURS,
            )
        val root = views.inflate(context)
        if (part != Part.ALL) {
            root.children.retainAll { (it.id == R.id.background_layers) == (part == Part.BACKGROUND) }
        }
        val bitmap =
            Bitmap.createBitmap((width * scale).toInt(), (height * scale).toInt(), Bitmap.Config.ARGB_8888)
        root.layOut(bitmap.width.toFloat(), bitmap.height.toFloat())
        root.draw(Canvas(bitmap))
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
        val picture = Picture(pngOf(bitmap), clicks, root.texts().joinToString(", "))
        // Apple stops a widget that uses more than about 30 MB.
        GC.collect()
        return picture
    }

    private fun viewsFrom(
        context: Context,
        start: Start,
        showsHours: Boolean,
    ): RemoteViews {
        val views =
            WidgetDrawing.draw(context, clock(), start, showsHours = showsHours) { arrow, next ->
                setClick(arrow, "turn/${next.day}/${next.hour}")
            }
        views.setClick(R.id.next_place, "next_place")
        views.setClick(R.id.refresh, "refresh")
        views.setClick(R.id.open_settings, "settings")
        return views
    }

    private fun pngOf(bitmap: Bitmap): NSData {
        val png = checkNotNull(CFDataCreateMutable(null, 0))

        @Suppress("UNCHECKED_CAST")
        val type = CFBridgingRetain("public.png") as CFStringRef?
        val file = CGImageDestinationCreateWithData(png, type, 1u, null)
        bitmap.withImage { CGImageDestinationAddImage(file, it, null) }
        check(CGImageDestinationFinalize(file)) { "Could not write the picture" }
        CFRelease(file)
        CFRelease(type)
        return CFBridgingRelease(png) as NSData
    }

    companion object {
        /** In dp, as large as the menu bar's other icons look. */
        private const val MENU_ICON = 20
    }
}
