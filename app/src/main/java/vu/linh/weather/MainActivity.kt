package vu.linh.weather

import android.Manifest.permission.ACCESS_BACKGROUND_LOCATION
import android.Manifest.permission.ACCESS_COARSE_LOCATION
import android.Manifest.permission.ACCESS_FINE_LOCATION
import android.Manifest.permission.POST_NOTIFICATIONS
import android.app.Activity
import android.app.AlertDialog
import android.app.NotificationManager
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.AutoCompleteTextView
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.Spinner
import android.widget.Switch
import android.widget.TextView
import org.json.JSONException
import java.io.IOException
import java.time.Duration
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import kotlin.concurrent.thread
import kotlin.reflect.KMutableProperty0

/** Where the person chooses the place, and sees the widget as it will look. */
class MainActivity : Activity() {
    // Apart, so that a search doesn't wait for the phone to find itself.
    private val refreshes = Executors.newSingleThreadExecutor()
    private val searches = Executors.newSingleThreadExecutor()
    private val updates = Executors.newSingleThreadExecutor()
    private val updater by lazy { Updater(this, get) }
    private val updateStatus by lazy { findViewById<TextView>(R.id.update_status) }
    private val store by lazy { WeatherStore(this) }
    private val phoneLocation by lazy { PhoneLocation(this) }
    private val status by lazy { findViewById<TextView>(R.id.status) }
    private val refreshStatus by lazy { findViewById<TextView>(R.id.refresh_status) }

    /** Those waiting for their turn, too. */
    private var refreshesRunning = 0

    /** Where the opacity was before frosted glass lowered it, for when the person only tried that. */
    private var progressBeforeGlass: Int? = null

    /** What the widget on this screen shows first. */
    private var start = Start()
    private val search by lazy { findViewById<EditText>(R.id.search) }

    /** What asks the internet for weather and updates. Tests replace it. */
    internal var get: (String) -> String = ::httpGet

    /** What the home address dialog searches with. Tests replace it. */
    internal var addressSearch: (String) -> List<City> = { findAddresses(applicationContext, it) }

    /** Gets new weather, and says whether it could. Tests replace it. */
    internal var getWeather: () -> Boolean = {
        // Nothing here waits for the warnings, which can take long.
        WeatherUpdater.refresh(applicationContext, get).also {
            thread {
                WarningUpdater.refresh(applicationContext, get = get)
                runOnUiThread { if (!isDestroyed) showWeather() }
            }
        }
    }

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
        findViewById<View>(R.id.allow_notifications).setOnClickListener {
            if (!askForNotifications(REQUEST_NOTIFICATIONS_OR_SETTINGS)) openNotificationSettings()
        }
        search.setOnEditorActionListener { _, action, _ ->
            if (action == EditorInfo.IME_ACTION_SEARCH) searchCity(search.text.trim().toString())
            true
        }

        chooseNumber(R.id.days_shown, 1..MAX_DAYS, store::daysShown)
        chooseNumber(R.id.days_per_line, 1..MAX_DAYS_PER_LINE, store::daysPerLine)
        chooseNumber(R.id.hours_shown, 0..MAX_HOURS, store::hoursShown)
        chooseNumber(R.id.hours_per_line, 1..MAX_HOURS_PER_LINE, store::hoursPerLine)
        chooseNumber(R.id.hour_step, 1..MAX_HOUR_STEP, store::hourStep)
        val refreshLabels = resources.getStringArray(R.array.refresh_choices).toList()
        choose(R.id.refresh_every, refreshLabels, WeatherStore.REFRESH_CHOICES.indexOf(store.refreshEvery)) {
            store.refreshEvery = WeatherStore.REFRESH_CHOICES[it]
            RefreshJob.reschedule(this)
        }

        findViewById<View>(R.id.refresh_now).setOnClickListener { refresh(isAsked = true) }

        val unitLabels = resources.getStringArray(R.array.unit_choices).toList()
        choose(R.id.temperature_unit, unitLabels, store.temperatureUnit.ordinal) {
            store.temperatureUnit = TemperatureUnit.entries[it]
            WeatherWidget.redrawAll(this)
            showWeather()
        }

        askForLook()

        findViewById<View>(R.id.home_button).setOnClickListener { askForHome() }
        turnOnOrOff(R.id.feels_like, store::showsFeelsLike)
        turnOnOrOff(R.id.chance_of_rain, store::showsChanceOfRain)
        turnOnOrOff(R.id.shows_home, store::showsHome)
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
    }

    /** Lets the person choose [setting] from the numbers in [range]. */
    private fun chooseNumber(
        id: Int,
        range: IntRange,
        setting: KMutableProperty0<Int>,
    ) = choose(id, range.map(Int::toString), range.indexOf(setting.get())) {
        setting.set(range.first + it)
        start = Start()
        WeatherWidget.redrawAll(this)
        showWeather()
    }

    private fun askForLook() {
        val themeLabels = resources.getStringArray(R.array.theme_choices).toList()
        choose(R.id.widget_theme, themeLabels, store.look.theme.ordinal) {
            changeLook { copy(theme = WidgetTheme.entries[it]) }
        }

        val colors = findViewById<LinearLayout>(R.id.background_colors)
        for (color in BackgroundColor.entries) {
            val circle = ImageView(this)
            circle.scaleType = ImageView.ScaleType.CENTER
            circle.contentDescription = getText(color.label)
            circle.setOnClickListener { changeLook { copy(background = color) } }
            colors.addView(circle, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f))
        }

        val opacity = findViewById<SeekBar>(R.id.background_opacity)
        val frosted = findViewById<Switch>(R.id.is_frosted)
        opacity.progress = store.look.opacity / OPACITY_STEP
        opacity.setOnSeekBarChangeListener(
            object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(
                    bar: SeekBar,
                    progress: Int,
                    isByPerson: Boolean,
                ) = changeLook { copy(opacity = progress * OPACITY_STEP) }

                override fun onStartTrackingTouch(bar: SeekBar) = Unit

                override fun onStopTrackingTouch(bar: SeekBar) = Unit
            },
        )
        frosted.isChecked = store.look.isFrosted
        frosted.setOnCheckedChangeListener { _, isChecked ->
            changeLook { copy(isFrosted = isChecked) }
            val glass = GLASS_OPACITY / OPACITY_STEP
            if (isChecked && opacity.progress > glass) {
                // Glass that nothing shines through doesn't look like any.
                progressBeforeGlass = opacity.progress
                opacity.progress = glass
            } else if (!isChecked && opacity.progress == glass) {
                progressBeforeGlass?.let(opacity::setProgress)
            }
        }
        showLook()
    }

    private fun changeLook(change: WidgetLook.() -> WidgetLook) {
        store.look = store.look.change()
        showLook()
        WeatherWidget.redrawAll(this)
        showWeather()
    }

    private fun showLook() {
        val look = store.look
        findViewById<TextView>(R.id.background_opacity_label).text =
            getString(R.string.background_opacity, look.opacity)
        val isLight =
            look.theme == WidgetTheme.LIGHT ||
                (look.theme == WidgetTheme.PHONE && !resources.configuration.isNightModeActive)
        val density = resources.displayMetrics.density
        val circles = findViewById<LinearLayout>(R.id.background_colors)
        for ((index, color) in BackgroundColor.entries.withIndex()) {
            val circle = circles.getChildAt(index) as ImageView
            circle.isSelected = color == look.background
            circle.setImageDrawable(
                GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(if (isLight) color.light else color.dark)
                    setSize((34 * density).toInt(), (34 * density).toInt())
                    val edge = if (circle.isSelected) R.color.text_primary else R.color.circle_edge
                    setStroke(((if (circle.isSelected) 3 else 1) * density).toInt(), getColor(edge))
                },
            )
        }
    }

    /** Also refreshes, because the last forecast can lack what the person turned on. */
    private fun turnOnOrOff(
        id: Int,
        setting: KMutableProperty0<Boolean>,
    ) {
        val switch = findViewById<Switch>(id)
        switch.isChecked = setting.get()
        switch.setOnCheckedChangeListener { _, isChecked ->
            setting.set(isChecked)
            WeatherWidget.redrawAll(this)
            showWeather()
            if (store.followsPhone || store.place != null) refresh()
        }
    }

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
        // So that the app can say when an update is ready.
        askForNotifications(REQUEST_NOTIFICATIONS)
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

    /** Android asks the person only the first times. False on versions that never do. */
    private fun askForNotifications(request: Int): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return false
        requestPermissions(arrayOf(POST_NOTIFICATIONS), request)
        return true
    }

    private fun openNotificationSettings() =
        startActivity(
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName),
        )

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
        when (requestCode) {
            REQUEST_LOCATION -> {
                if (phoneLocation.isAllowed) followPhone() else showStatus(R.string.location_denied)
            }

            REQUEST_NOTIFICATIONS_OR_SETTINGS -> {
                // Android no longer asks, so the button would do nothing.
                val isRefusedForGood = !shouldShowRequestPermissionRationale(POST_NOTIFICATIONS)
                if (!mayNotify() && isRefusedForGood) openNotificationSettings()
                // Some rain may be due already.
                WeatherWidget.redrawAll(this)
                showWeather()
            }
        }
    }

    private fun followPhone() {
        store.followPhone()
        refresh()
    }

    /** Says how it went under the button when the person asked for it there, which can be far from the status line. */
    private fun refresh(isAsked: Boolean = false) {
        refreshStatus.text = null
        // Whatever it said about the last one is over.
        showStatus(if (isAsked) null else R.string.getting_weather)
        refreshesRunning++
        refreshes.runThenShow(getWeather) { refreshed ->
            refreshesRunning--
            val problem =
                when {
                    refreshed -> null
                    store.place == null -> R.string.location_not_found
                    store.forecast != null -> R.string.showing_saved_weather
                    else -> R.string.no_weather
                }
            if (isAsked) refreshStatus.setText(problem ?: R.string.weather_refreshed) else showStatus(problem)
            showWeather()
        }
        showWeather()
    }

    private fun showRefreshing() {
        val isRunning = refreshesRunning > 0
        findViewById<View>(R.id.refreshing).visibility = if (isRunning) View.VISIBLE else View.GONE
        findViewById<View>(R.id.refresh_now).isEnabled = !isRunning && (store.followsPhone || store.place != null)
    }

    private fun showWeather() {
        val preview = findViewById<FrameLayout>(R.id.preview)
        preview.removeAllViews()
        preview.setBackgroundResource(if (store.look.opacity < 100) R.drawable.example_wallpaper else 0)
        val height = WeatherWidget.designHeight(this) * resources.displayMetrics.density
        preview.layoutParams = preview.layoutParams.apply { this.height = height.toInt() }
        val arrows = mutableMapOf<Int, Start>()
        val widget = WeatherWidget.draw(this, start = start) { arrow, next -> arrows[arrow] = next }
        preview.addView(widget.apply(this, preview))
        for ((arrow, next) in arrows) {
            preview.findViewById<View>(arrow).setOnClickListener {
                start = next
                showWeather()
            }
        }
        showRefreshing()
        findViewById<TextView>(R.id.use_my_location)
            .setText(if (store.followsPhone) R.string.using_my_location else R.string.use_my_location)
        val canAskForMore = store.followsPhone && phoneLocation.isAllowed && !phoneLocation.isAllowedInBackground
        findViewById<View>(R.id.allow_always_group).visibility = if (canAskForMore) View.VISIBLE else View.GONE
        findViewById<View>(R.id.allow_notifications_group).visibility = if (mayNotify()) View.GONE else View.VISIBLE
    }

    private fun mayNotify() = getSystemService(NotificationManager::class.java).areNotificationsEnabled()

    private fun showHome() {
        val home = store.home
        findViewById<TextView>(R.id.home_button).text =
            if (home == null) getText(R.string.set_home) else getString(R.string.home_is, home.name)
        findViewById<View>(R.id.shows_home).visibility = if (home == null) View.GONE else View.VISIBLE
    }

    private fun askForHome() {
        val form = layoutInflater.inflate(R.layout.home, null)
        val address = form.findViewById<AutoCompleteTextView>(R.id.address)
        val suggestions = AddressSuggestions(this, addressSearch)
        address.setAdapter(suggestions)
        address.addTextChangedListener(suggestions)
        val dialog =
            AlertDialog
                .Builder(this)
                .setTitle(R.string.home_address)
                .setView(form)
                .setPositiveButton(R.string.search) { _, _ ->
                    val text = address.text.trim().toString()
                    if (text.isNotEmpty()) search({ addressSearch(text) }, R.string.set_as_home, ::setHome)
                }.setNegativeButton(R.string.cancel, null)
        if (store.home != null) dialog.setNeutralButton(R.string.remove_home) { _, _ -> setHome(null) }
        val shown = dialog.show()
        address.setOnItemClickListener { _, _, position, _ ->
            shown.dismiss()
            setHome(suggestions.placeAt(position))
        }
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

        /** More get too small to read. */
        const val MAX_DAYS_PER_LINE = 7
        const val MAX_HOURS_PER_LINE = 12
        const val MAX_HOUR_STEP = 24

        /** In percent, and the most that frosted glass starts with. */
        const val OPACITY_STEP = 5
        const val GLASS_OPACITY = 60

        const val REQUEST_BACKGROUND_LOCATION = 2
        const val REQUEST_NOTIFICATIONS = 3
        const val REQUEST_NOTIFICATIONS_OR_SETTINGS = 4
    }
}
