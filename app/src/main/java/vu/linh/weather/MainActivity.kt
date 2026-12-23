package vu.linh.weather

import android.Manifest.permission.ACCESS_BACKGROUND_LOCATION
import android.Manifest.permission.ACCESS_COARSE_LOCATION
import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.pm.PackageManager.PERMISSION_GRANTED
import android.os.Bundle
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ListView
import android.widget.TextView
import org.json.JSONException
import java.io.IOException
import java.util.Locale
import java.util.concurrent.Executor
import java.util.concurrent.Executors

/** Where the person chooses the place, and sees the widget as it will look. */
class MainActivity : Activity() {
    // Apart, so that a search doesn't wait for the phone to find itself.
    private val refreshes = Executors.newSingleThreadExecutor()
    private val searches = Executors.newSingleThreadExecutor()
    private val store by lazy { WeatherStore(this) }
    private val phoneLocation by lazy { PhoneLocation(this) }
    private val status by lazy { findViewById<TextView>(R.id.status) }
    private val cities by lazy { findViewById<ListView>(R.id.cities) }
    private val search by lazy { findViewById<EditText>(R.id.search) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        findViewById<View>(R.id.use_my_location).setOnClickListener {
            if (phoneLocation.isAllowed) {
                followPhone()
            } else {
                requestPermissions(arrayOf(ACCESS_COARSE_LOCATION), REQUEST_LOCATION)
            }
        }
        findViewById<View>(R.id.allow_always).setOnClickListener {
            requestPermissions(arrayOf(ACCESS_BACKGROUND_LOCATION), REQUEST_BACKGROUND_LOCATION)
        }
        search.setOnEditorActionListener { _, action, _ ->
            if (action == EditorInfo.IME_ACTION_SEARCH) searchCity(search.text.trim().toString())
            true
        }

        val widgets = AppWidgetManager.getInstance(this)
        val addWidget = findViewById<View>(R.id.add_widget)
        addWidget.visibility = if (widgets.isRequestPinAppWidgetSupported) View.VISIBLE else View.GONE
        addWidget.setOnClickListener {
            widgets.requestPinAppWidget(ComponentName(this, WeatherWidget::class.java), null, null)
        }
    }

    override fun onResume() {
        super.onResume()
        showWeather()
        if (store.followsPhone || store.place != null) refresh()
    }

    override fun onDestroy() {
        refreshes.shutdown()
        searches.shutdown()
        super.onDestroy()
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray,
    ) {
        if (requestCode != REQUEST_LOCATION) return
        if (grantResults.firstOrNull() == PERMISSION_GRANTED) followPhone() else showStatus(R.string.location_denied)
    }

    private fun followPhone() {
        store.followPhone()
        refresh()
    }

    private fun refresh() {
        showStatus(R.string.getting_weather)
        refreshes.runThenShow({ WeatherUpdater.refresh(applicationContext) }) { refreshed ->
            showStatus(
                when {
                    refreshed -> null
                    store.place == null -> R.string.location_not_found
                    else -> R.string.no_weather
                },
            )
            showWeather()
        }
    }

    private fun showWeather() {
        val preview = findViewById<FrameLayout>(R.id.preview)
        preview.removeAllViews()
        preview.addView(WeatherWidget.draw(this, WeatherWidget.DESIGN_SIZE).apply(this, preview))
        val canAskForMore = store.followsPhone && phoneLocation.isAllowed && !phoneLocation.isAllowedInBackground
        findViewById<View>(R.id.allow_always_group).visibility = if (canAskForMore) View.VISIBLE else View.GONE
    }

    private fun searchCity(name: String) {
        if (name.isEmpty()) return
        getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(search.windowToken, 0)
        showCities(emptyList())
        showStatus(R.string.searching)
        val url = OpenMeteo.citySearchUrl(name, Locale.getDefault().language)
        val find = {
            try {
                OpenMeteo.parseCities(OpenMeteo.get(url))
            } catch (_: IOException) {
                null
            } catch (_: JSONException) {
                null
            }
        }
        searches.runThenShow(find) { found ->
            showCities(found.orEmpty())
            showStatus(
                when {
                    found == null -> R.string.search_failed
                    found.isEmpty() -> R.string.no_city_found
                    else -> null
                },
            )
        }
    }

    private fun showCities(found: List<City>) {
        cities.adapter = ArrayAdapter(this, android.R.layout.simple_list_item_1, found.map(City::fullName))
        cities.setOnItemClickListener { _, _, position, _ ->
            store.pickCity(found[position].place)
            search.text.clear()
            showCities(emptyList())
            refresh()
        }
    }

    private fun showStatus(message: Int?) {
        status.text = message?.let(::getText)
    }

    /** Runs [work] off the main thread, then [show] with its result unless the screen is gone. */
    private fun <T> Executor.runThenShow(
        work: () -> T,
        show: (T) -> Unit,
    ) = execute {
        val result = work()
        runOnUiThread { if (!isDestroyed) show(result) }
    }

    private companion object {
        const val REQUEST_LOCATION = 1
        const val REQUEST_BACKGROUND_LOCATION = 2
    }
}
