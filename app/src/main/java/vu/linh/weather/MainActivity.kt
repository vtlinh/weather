package vu.linh.weather

import android.Manifest.permission.ACCESS_BACKGROUND_LOCATION
import android.Manifest.permission.ACCESS_COARSE_LOCATION
import android.Manifest.permission.ACCESS_FINE_LOCATION
import android.Manifest.permission.POST_NOTIFICATIONS
import android.app.Activity
import android.app.AlertDialog
import android.appwidget.AppWidgetManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.Spinner
import android.widget.Switch
import android.widget.TextView
import org.json.JSONException
import java.io.IOException
import java.time.Duration
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import kotlin.reflect.KMutableProperty0

/** Where the person chooses the place, and sees the widget as it will look. */
class MainActivity : Activity() {
    // Apart, so that a search doesn't wait for the phone to find itself.
    private val refreshes = Executors.newSingleThreadExecutor()
    private val searches = Executors.newSingleThreadExecutor()
    private val updates = Executors.newSingleThreadExecutor()
    private val updater by lazy { Updater(this) }
    private val updateStatus by lazy { findViewById<TextView>(R.id.update_status) }
    private val store by lazy { WeatherStore(this) }
    private val phoneLocation by lazy { PhoneLocation(this) }
    private val status by lazy { findViewById<TextView>(R.id.status) }

    /** What the widget on this screen shows first. */
    private var start = Start()
    private val search by lazy { findViewById<EditText>(R.id.search) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        findViewById<View>(R.id.use_my_location).setOnClickListener {
            if (phoneLocation.isAllowedPrecisely) {
                followPhone()
            } else {
                requestPermissions(arrayOf(ACCESS_FINE_LOCATION, ACCESS_COARSE_LOCATION), REQUEST_LOCATION)
            }
        }
        findViewById<View>(R.id.allow_always).setOnClickListener {
            requestPermissions(arrayOf(ACCESS_BACKGROUND_LOCATION), REQUEST_BACKGROUND_LOCATION)
        }
        search.setOnEditorActionListener { _, action, _ ->
            if (action == EditorInfo.IME_ACTION_SEARCH) searchCity(search.text.trim().toString())
            true
        }

        askForNumber(R.id.days_shown, 1..MAX_DAYS, store::daysShown)
        askForNumber(R.id.hours_shown, 0..MAX_HOURS, store::hoursShown)
        askForNumber(R.id.hour_step, 1..MAX_HOUR_STEP, store::hourStep)
        val refreshLabels = resources.getStringArray(R.array.refresh_choices).toList()
        choose(R.id.refresh_every, refreshLabels, WeatherStore.REFRESH_CHOICES.indexOf(store.refreshEvery)) {
            store.refreshEvery = WeatherStore.REFRESH_CHOICES[it]
            RefreshJob.reschedule(this)
        }

        findViewById<View>(R.id.refresh_now).setOnClickListener { refresh(whenDone = R.string.weather_refreshed) }

        val unitLabels = resources.getStringArray(R.array.unit_choices).toList()
        choose(R.id.temperature_unit, unitLabels, store.temperatureUnit.ordinal) {
            store.temperatureUnit = TemperatureUnit.entries[it]
            WeatherWidget.redrawAll(this)
            showWeather()
        }

        findViewById<View>(R.id.home_button).setOnClickListener { askForHome() }
        val showsHome = findViewById<Switch>(R.id.shows_home)
        showsHome.isChecked = store.showsHome
        showsHome.setOnCheckedChangeListener { _, isChecked ->
            store.showsHome = isChecked
            refresh()
        }
        showHome()

        findViewById<View>(R.id.update).setOnClickListener {
            if (updater.readyVersion == null) checkForUpdate() else installUpdate()
        }

        val widgets = AppWidgetManager.getInstance(this)
        val addWidget = findViewById<View>(R.id.add_widget)
        addWidget.visibility = if (widgets.isRequestPinAppWidgetSupported) View.VISIBLE else View.GONE
        addWidget.setOnClickListener {
            widgets.requestPinAppWidget(ComponentName(this, WeatherWidget::class.java), null, null)
        }
        if (savedInstanceState == null) offerSharedPlace(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        offerSharedPlace(intent)
    }

    /** Offers to make home the place that the person shared with the app. */
    private fun offerSharedPlace(intent: Intent) {
        if (intent.action != Intent.ACTION_SEND) return
        val text = intent.getStringExtra(Intent.EXTRA_TEXT) ?: return
        search({ GoogleMaps.findShared(applicationContext, text) }, R.string.set_as_home, ::setHome)
    }

    /** Lets the person type [setting], which takes on every number in [range] at once. */
    private fun askForNumber(
        id: Int,
        range: IntRange,
        setting: KMutableProperty0<Int>,
    ) {
        val field = findViewById<EditText>(id)
        field.setText(setting.get().toString())
        field.doAfterChange { text ->
            val typed = text.toIntOrNull() ?: return@doAfterChange
            val number = typed.coerceIn(range)
            if (typed > number) field.setText(number.toString())
            if (number == setting.get()) return@doAfterChange
            setting.set(number)
            start = Start()
            WeatherWidget.redrawAll(this)
            showWeather()
        }
        // Shows what counts, when the person typed nothing or a number out of range.
        field.setOnFocusChangeListener { _, isFocused -> if (!isFocused) field.setText(setting.get().toString()) }
        field.setOnEditorActionListener { _, _, _ ->
            hideKeyboard(field)
            field.clearFocus()
            true
        }
    }

    private fun EditText.doAfterChange(onChange: (String) -> Unit) =
        addTextChangedListener(
            object : TextWatcher {
                override fun beforeTextChanged(
                    text: CharSequence,
                    start: Int,
                    count: Int,
                    after: Int,
                ) = Unit

                override fun onTextChanged(
                    text: CharSequence,
                    start: Int,
                    before: Int,
                    count: Int,
                ) = Unit

                override fun afterTextChanged(text: Editable) = onChange(text.toString())
            },
        )

    private fun hideKeyboard(field: View) =
        getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(field.windowToken, 0)

    /** Fills a list of [choices] and calls [onChange] with the position of a newly chosen one. */
    private fun choose(
        id: Int,
        choices: List<String>,
        selected: Int,
        onChange: (Int) -> Unit,
    ) {
        val spinner = findViewById<Spinner>(id)
        val adapter = ArrayAdapter(this, android.R.layout.simple_spinner_item, choices)
        adapter.setDropDownViewResource(R.layout.choice)
        spinner.adapter = adapter
        spinner.setSelection(selected)
        spinner.onItemSelectedListener =
            object : AdapterView.OnItemSelectedListener {
                // Android also reports the selection the screen opens with.
                private var current = selected

                override fun onItemSelected(
                    parent: AdapterView<*>,
                    view: View?,
                    position: Int,
                    itemId: Long,
                ) {
                    if (position == current) return
                    current = position
                    onChange(position)
                }

                override fun onNothingSelected(parent: AdapterView<*>) = Unit
            }
    }

    override fun onResume() {
        super.onResume()
        showWeather()
        if (store.followsPhone || store.place != null) refresh()
        showUpdate()
        updates.runThenShow({ updater.check(atMostEvery = Duration.ofMinutes(10)) }) { showUpdate() }
    }

    private fun showUpdate() {
        val ready = updater.readyVersion
        findViewById<TextView>(R.id.update).text =
            if (ready == null) {
                getString(R.string.check_for_update, updater.installedVersion)
            } else {
                getString(R.string.install_update, ready)
            }
    }

    private fun checkForUpdate() {
        askForNotifications()
        updateStatus.setText(R.string.checking_for_update)
        updates.runThenShow({ updater.check() }) { worked ->
            showUpdate()
            updateStatus.text =
                when {
                    !worked -> getText(R.string.update_check_failed)
                    updater.readyVersion == null -> getText(R.string.up_to_date)
                    else -> null
                }
        }
    }

    /** So that the app can say when an update is ready. Android asks the person only the first times. */
    private fun askForNotifications() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            requestPermissions(arrayOf(POST_NOTIFICATIONS), REQUEST_NOTIFICATIONS)
        }
    }

    private fun installUpdate() {
        if (!packageManager.canRequestPackageInstalls()) {
            updateStatus.setText(R.string.allow_install)
            startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName")))
            return
        }
        updateStatus.setText(R.string.installing_update)
        val install = {
            try {
                updater.install()
                true
            } catch (_: IOException) {
                false
            } catch (_: SecurityException) {
                // The person can take the permission back at any moment.
                false
            }
        }
        updates.runThenShow(install) { started -> if (!started) updateStatus.setText(R.string.update_failed) }
    }

    override fun onDestroy() {
        refreshes.shutdown()
        searches.shutdown()
        updates.shutdown()
        super.onDestroy()
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray,
    ) {
        if (requestCode != REQUEST_LOCATION) return
        if (phoneLocation.isAllowed) followPhone() else showStatus(R.string.location_denied)
    }

    private fun followPhone() {
        store.followPhone()
        refresh()
    }

    private fun refresh(whenDone: Int? = null) {
        showStatus(R.string.getting_weather)
        refreshes.runThenShow({ WeatherUpdater.refresh(applicationContext) }) { refreshed ->
            showStatus(
                when {
                    refreshed -> whenDone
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
        val width = (resources.configuration.screenWidthDp - 2 * SCREEN_PADDING).toFloat()
        val height = WeatherWidget.designHeight(this) * resources.displayMetrics.density
        preview.layoutParams = preview.layoutParams.apply { this.height = height.toInt() }
        val arrows = mutableMapOf<Int, Start>()
        val widget = WeatherWidget.draw(this, width, start = start) { arrow, next -> arrows[arrow] = next }
        preview.addView(widget.apply(this, preview))
        for ((arrow, next) in arrows) {
            preview.findViewById<View>(arrow).setOnClickListener {
                start = next
                showWeather()
            }
        }
        findViewById<View>(R.id.refresh_now).isEnabled = store.followsPhone || store.place != null
        val canAskForMore = store.followsPhone && phoneLocation.isAllowed && !phoneLocation.isAllowedInBackground
        findViewById<View>(R.id.allow_always_group).visibility = if (canAskForMore) View.VISIBLE else View.GONE
    }

    private fun showHome() {
        val home = store.home
        findViewById<TextView>(R.id.home_button).text =
            if (home == null) getText(R.string.set_home) else getString(R.string.home_is, home.name)
        findViewById<View>(R.id.shows_home).visibility = if (home == null) View.GONE else View.VISIBLE
    }

    private fun askForHome() {
        val form = layoutInflater.inflate(R.layout.home, null)
        val address = form.findViewById<EditText>(R.id.address)
        val dialog =
            AlertDialog
                .Builder(this)
                .setTitle(R.string.home_address)
                .setView(form)
                .setPositiveButton(R.string.search) { _, _ ->
                    val text = address.text.trim().toString()
                    if (text.isNotEmpty()) search({ findHome(text) }, R.string.set_as_home, ::setHome)
                }.setNegativeButton(R.string.cancel, null)
        if (store.home != null) dialog.setNeutralButton(R.string.remove_home) { _, _ -> setHome(null) }
        val shown = dialog.show()
        form.findViewById<View>(R.id.open_maps).setOnClickListener {
            shown.dismiss()
            openGoogleMaps(address.text.trim().toString())
        }
    }

    private fun findHome(text: String): List<City> =
        if (GoogleMaps.isLink(text)) {
            GoogleMaps.findShared(applicationContext, text)
        } else {
            findAddress(applicationContext, text)
        }

    private fun openGoogleMaps(address: String) =
        try {
            startActivity(Intent(Intent.ACTION_VIEW, GoogleMaps.searchUrl(address)))
        } catch (_: ActivityNotFoundException) {
            showStatus(R.string.no_maps)
        }

    private fun setHome(home: Place?) {
        store.home = home
        showHome()
        refresh()
    }

    private fun searchCity(name: String) {
        hideKeyboard(search)
        if (name.isEmpty()) return
        search({ findCities(name) }, R.string.choose_result) {
            store.pickCity(it)
            search.text.clear()
            refresh()
        }
    }

    /** Runs [find] and lets the person choose from what it finds. */
    private fun search(
        find: () -> List<City>,
        title: Int,
        onChosen: (Place) -> Unit,
    ) {
        showStatus(R.string.searching)
        val findOrFail = {
            try {
                find()
            } catch (_: IOException) {
                null
            } catch (_: JSONException) {
                null
            }
        }
        searches.runThenShow(findOrFail) { found ->
            showStatus(null)
            if (found.isNullOrEmpty()) {
                // Not in the status line, which the weather's own progress overwrites.
                AlertDialog
                    .Builder(this)
                    .setMessage(if (found == null) R.string.search_failed else R.string.no_city_found)
                    .setPositiveButton(android.R.string.ok, null)
                    .show()
                return@runThenShow
            }
            AlertDialog
                .Builder(this)
                .setTitle(title)
                .setItems(found.map(City::fullName).toTypedArray()) { _, position -> onChosen(found[position].place) }
                .show()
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

        /** Two fewer than Open-Meteo has, so that all still show after two days without a connection. */
        const val MAX_DAYS = 14

        const val MAX_HOURS = 48
        const val MAX_HOUR_STEP = 24

        /** In dp, as in activity_main.xml. */
        const val SCREEN_PADDING = 16

        const val REQUEST_BACKGROUND_LOCATION = 2
        const val REQUEST_NOTIFICATIONS = 3
    }
}
