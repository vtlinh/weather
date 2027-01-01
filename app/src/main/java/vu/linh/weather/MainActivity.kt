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
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.view.ViewGroup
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
import android.widget.SpinnerAdapter
import android.widget.Switch
import android.widget.TextView
import java.time.Instant
import java.util.concurrent.Executors

/** Where the person chooses the place, and sees the widget as it will look. */
class MainActivity : Activity() {
    // Apart, so that nothing waits for the phone to find itself. And the weather of a place just picked doesn't wait for
    // that of the one before.
    private val background = Executors.newCachedThreadPool()
    private val searches = Executors.newSingleThreadExecutor()
    private val updater by lazy { Updater(this, get) }
    private val update by lazy { UpdatePanel(this, updater, background) }
    private val store by lazy { WeatherStore(this) }
    private val phoneLocation by lazy { PhoneLocation(this) }
    private val status by lazy { findViewById<TextView>(R.id.status) }
    private val followsPhone by lazy { findViewById<Switch>(R.id.follows_phone) }
    private val refreshStatus by lazy { findViewById<TextView>(R.id.refresh_status) }

    private val settings get() = Setting.allOf(this, store)

    private var refreshesRunning = 0

    private var isFindingPhone = false

    /** What the widget on this screen shows first. */
    private var start = Start()
    private val search by lazy { findViewById<EditText>(R.id.search) }

    /** What asks the internet for weather and updates. Tests replace it. */
    internal var get: (String) -> String = ::httpGet

    /** What finds addresses. Tests replace it. */
    internal var addressSearch: (String) -> List<City> = { findAddresses(applicationContext, it) }

    /** Gets new weather, and says whether it could. Tests replace it. */
    internal var getWeather: () -> Boolean = { WeatherUpdater.refresh(applicationContext, get) }

    /** Looks where the phone is, and gets the weather there. Tests replace it. */
    internal var findPhone: (isAsked: Boolean) -> Unit = { isAsked ->
        WeatherUpdater.followPhone(applicationContext, get) { PhoneLocation(applicationContext, get).find(isAsked) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        if (intent.action == AppWidgetManager.ACTION_APPWIDGET_CONFIGURE) {
            // Otherwise a launcher that asks before it adds the widget would drop it.
            val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
            setResult(RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id))
        }

        followsPhone.isChecked = store.followsPhone
        followsPhone.setOnCheckedChangeListener { _, isChecked ->
            when {
                // It only shows what is already so.
                isChecked == store.followsPhone -> Unit

                !isChecked -> stopFollowingPhone()

                phoneLocation.isAllowedPrecisely -> followPhone()

                else -> requestPermissions(arrayOf(ACCESS_FINE_LOCATION, ACCESS_COARSE_LOCATION), REQUEST_LOCATION)
            }
        }
        findViewById<View>(R.id.allow_always).setOnClickListener {
            requestPermissions(arrayOf(ACCESS_BACKGROUND_LOCATION), REQUEST_BACKGROUND_LOCATION)
        }
        findViewById<View>(R.id.allow_notifications).setOnClickListener {
            if (!askForNotifications()) openNotificationSettings()
        }
        search.setOnEditorActionListener { _, action, _ ->
            if (action == EditorInfo.IME_ACTION_SEARCH) searchPlace(search.text.trim().toString())
            true
        }

        settings.forEach(::bind)
        findViewById<View>(R.id.refresh_now).setOnClickListener { refresh(isAsked = true, isUnderButton = true) }

        val lineColors =
            LineColorDialogs(this, store) {
                WeatherWidget.redrawAll(this)
                showWeather()
            }
        findViewById<View>(R.id.edit_line_colors).setOnClickListener { lineColors.show() }

        findViewById<View>(R.id.add_favorite).setOnClickListener { askForFavorite() }
        showFavorites()

        update.start()
        findViewById<View>(R.id.feature_request).setOnClickListener { openWeb(newIssueUrl()) }
        findViewById<View>(R.id.website).setOnClickListener { openWeb("https://${getString(R.string.website)}") }
        val widgets = AppWidgetManager.getInstance(this)
        val addWidget = findViewById<View>(R.id.add_widget)
        addWidget.isVisible = widgets.isRequestPinAppWidgetSupported
        addWidget.setOnClickListener {
            widgets.requestPinAppWidget(ComponentName(this, WeatherWidget::class.java), null, null)
        }
    }

    /** Shows what is chosen, and lets the person change it. */
    private fun bind(setting: Setting) {
        when (val view = findViewById<View>(setting.id)) {
            is Switch -> {
                view.isChecked = setting.chosen == 1
                view.setOnCheckedChangeListener { _, isChecked -> change(setting, if (isChecked) 1 else 0) }
            }

            is Spinner -> {
                val choices = if (setting.id == R.id.icon_pack) IconPackChoices(this) else adapterOf(setting.choices)
                choose(setting.id, choices, setting.chosen) { change(setting, it) }
            }

            is SeekBar -> {
                view.max = setting.choices.lastIndex
                view.progress = setting.chosen
                view.onChange { change(setting, view.progress) }
            }

            is LinearLayout -> {
                for ((index, name) in setting.choices.withIndex()) {
                    view.addCircle(name) { change(setting, index) }
                }
            }
        }
    }

    private fun change(
        setting: Setting,
        choice: Int,
    ) {
        setting.chosen = choice
        when (setting.id) {
            R.id.refresh_every -> RefreshJob.reschedule(this)

            in LINES -> start = Start()

            // What it offers is in the other unit now.
            R.id.units -> bind(settings.first { it.id == R.id.hot_from })
        }
        showNeededSettings()
        WeatherWidget.redrawAll(this)
        showWeather()
        refreshIfDue()
    }

    private fun showNeededSettings() {
        for (setting in settings) {
            // Those with more than the control itself.
            val group =
                when (setting.id) {
                    R.id.background_colors -> R.id.background_color_group
                    R.id.hot_from -> R.id.hot_from_row
                    R.id.clock_style -> R.id.clock_style_row
                    R.id.shown_when_away -> R.id.shown_when_away_row
                    else -> setting.id
                }
            findViewById<View>(group).isVisible = setting.isNeeded()
        }
        findViewById<View>(R.id.line_colors_row).isVisible = findViewById<View>(R.id.hour_icons).isVisible
        val look = store.look
        val isLight = look.isLight(this)
        findViewById<TextView>(R.id.transparency_label).text = getString(R.string.transparency, look.transparency)
        val circles = findViewById<LinearLayout>(R.id.background_colors)
        for ((index, color) in BackgroundColor.entries.withIndex()) {
            val circle = circles.getChildAt(index) as ImageView
            circle.isSelected = color == look.background
            circle.setImageDrawable(colorCircle(this, color.color.on(isLight), circle.isSelected))
        }
    }

    private fun hideKeyboard(field: View) =
        getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(field.windowToken, 0)

    private fun adapterOf(choices: List<String>): SpinnerAdapter =
        ArrayAdapter(this, R.layout.chosen, choices).apply { setDropDownViewResource(R.layout.choice) }

    /** Fills a list with [choices] and calls [onChange] with the position of a newly chosen one. */
    private fun choose(
        id: Int,
        choices: SpinnerAdapter,
        selected: Int,
        onChange: (Int) -> Unit,
    ) {
        val spinner = findViewById<Spinner>(id)
        spinner.adapter = choices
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
        refreshIfDue()
        update.check()
    }

    private fun openWeb(url: String) = startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))

    /** For a feature request or a bug. Everyone can read it, so it holds only what helps to understand it. */
    private fun newIssueUrl(): String {
        val phone = "Android ${Build.VERSION.RELEASE}, ${Build.MANUFACTURER} ${Build.MODEL}"
        // Two lines above it are free to write in.
        val body = "\n\n$phone, version ${updater.installedVersion}"
        return "https://github.com/vtlinh/weather/issues/new?body=${Uri.encode(body)}"
    }

    /** Android asks the person only the first times. False on versions that never do. */
    private fun askForNotifications(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return false
        requestPermissions(arrayOf(POST_NOTIFICATIONS), REQUEST_NOTIFICATIONS)
        return true
    }

    private fun openNotificationSettings() =
        startActivity(
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName),
        )

    override fun onDestroy() {
        background.shutdown()
        searches.shutdown()
        update.stop()
        super.onDestroy()
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray,
    ) {
        when (requestCode) {
            REQUEST_LOCATION -> {
                if (phoneLocation.isAllowed) followPhone() else status.say(R.string.location_denied)
                followsPhone.isChecked = store.followsPhone
            }

            REQUEST_NOTIFICATIONS -> {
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

    private fun stopFollowingPhone() {
        store.stopFollowingPhone()
        WeatherUpdater.stopLookingForPhone(this)
        status.say(null)
        WeatherWidget.redrawAll(this)
        if (store.isRefreshDue()) refresh() else showWeather()
    }

    /** Not each time the person opens the app, but as often as they chose. */
    private fun refreshIfDue() {
        if (refreshesRunning > 0 || isFindingPhone) return
        if (store.isRefreshDue()) return refresh()
        clearProblem()
        if (store.isPhoneDue) followIfWanted()
    }

    /** The new weather can have come in the background meanwhile. */
    private fun clearProblem() {
        val problems = listOf(R.string.location_not_found, R.string.showing_saved_weather, R.string.no_weather)
        for (line in listOf(status, refreshStatus)) {
            if (line.text.toString() in problems.map(::getString)) line.say(null)
        }
    }

    /**
     * Says how it went in the status line, or under the button when the person asked for it there, which can be far from it.
     * When the person asked anywhere, GPS is asked where the phone is.
     */
    private fun refresh(
        isAsked: Boolean = false,
        isUnderButton: Boolean = false,
    ) {
        refreshStatus.say(null)
        // Whatever it said about the last one is over.
        status.say(if (isUnderButton) null else R.string.getting_weather)
        refreshesRunning++
        runThenShow(background, getWeather) { refreshed ->
            refreshesRunning--
            val problem = if (refreshed) null else problem()
            when {
                // The one for the place picked meanwhile says how it went.
                refreshesRunning > 0 -> {
                    Unit
                }

                !isUnderButton -> {
                    status.say(problem)
                }

                else -> {
                    // One that nobody asked for may have started, and ended, meanwhile.
                    status.say(null)
                    // Without a place there was nothing to refresh yet.
                    if (store.place != null) refreshStatus.say(problem ?: R.string.weather_refreshed)
                }
            }
            showWeather()
            refreshWarnings()
            // Afterwards, because it can take long, and the weather of the place last known is good until then. Not when
            // that failed: most likely there is no connection.
            if (store.place == null || !store.isForecastDue()) followIfWanted(isAsked)
        }
        showWeather()
    }

    private fun problem(): Int =
        when {
            store.place == null -> R.string.location_not_found
            store.forecast != null -> R.string.showing_saved_weather
            else -> R.string.no_weather
        }

    /** Shows the weather where the phone is now, if that is somewhere else. */
    private fun followIfWanted(isAsked: Boolean = false) {
        if (!store.followsPhone) return
        status.say(R.string.finding_phone)
        if (isFindingPhone) return
        isFindingPhone = true
        val last = store.place
        runThenShow(background, { findPhone(isAsked) }) {
            isFindingPhone = false
            // Also when it knew nothing, or every look at the app would ask again.
            store.askedPhoneAt = Instant.now()
            // The person may have picked a city meanwhile, which has a status of its own.
            if (store.followsPhone) status.say(if (store.isRefreshDue()) problem() else null)
            showWeather()
            if (store.place != last) refreshWarnings()
        }
    }

    /** Apart, because in some countries they take long. */
    private fun refreshWarnings() =
        runThenShow(background, { WarningUpdater.refresh(applicationContext, get = get) }) { showWeather() }

    private fun showRefreshing() {
        val isRunning = refreshesRunning > 0
        findViewById<View>(R.id.refreshing).isVisible = isRunning
        findViewById<View>(R.id.refresh_now).isEnabled = !isRunning && (store.followsPhone || store.place != null)
    }

    private fun showWeather() {
        val preview = findViewById<FrameLayout>(R.id.preview)
        preview.removeAllViews()
        preview.setBackgroundResource(if (store.look.transparency > 0) R.drawable.example_wallpaper else 0)
        // Lower where it would leave too little room for the settings below it, as on a phone held sideways.
        val height = minOf(WidgetDrawing.designHeight(this), resources.configuration.screenHeightDp * PREVIEW_SHARE)
        preview.layoutParams = preview.layoutParams.apply { this.height = px(height) }
        val arrows = mutableMapOf<Int, Start>()
        val widget =
            WeatherWidget.draw(this, start = start, isRefreshing = refreshesRunning > 0) { arrow, next ->
                arrows[arrow] = next
            }
        preview.addView(widget.apply(this, preview))
        for ((arrow, next) in arrows) {
            preview.findViewById<View>(arrow).setOnClickListener {
                start = next
                showWeather()
            }
        }
        // The settings button needs nothing here, where the settings are.
        preview.findViewById<View>(R.id.refresh).setOnClickListener {
            if (refreshesRunning == 0) refresh(isAsked = true)
        }
        // Shown only when there is another.
        preview.findViewById<View>(R.id.next_place).setOnClickListener {
            store.showNextPlace()
            start = Start()
            WeatherWidget.redrawAll(this)
            showWeather()
        }
        showRefreshing()
        val canAskForMore = store.followsPhone && phoneLocation.isAllowed && !phoneLocation.isAllowedInBackground
        findViewById<View>(R.id.allow_always).isVisible = canAskForMore
        findViewById<View>(R.id.allow_notifications).isVisible = !mayNotify()
    }

    private fun mayNotify() = getSystemService(NotificationManager::class.java).areNotificationsEnabled()

    private fun showFavorites() {
        val favorites = store.favorites
        val list = findViewById<ViewGroup>(R.id.favorites)
        list.removeAllViews()
        for (favorite in favorites) {
            val row = layoutInflater.inflate(R.layout.favorite, list, false)
            row.findViewById<TextView>(R.id.name).text = favorite.name
            row.findViewById<TextView>(R.id.full_name).text = favorite.city.fullName
            row.setOnClickListener { askForFavorite(favorite) }
            list.addView(row)
        }
        bind(settings.first { it.id == R.id.shown_when_away })
        showNeededSettings()
    }

    /** Lets the person change [favorite], or add one. */
    private fun askForFavorite(favorite: Favorite? = null) {
        val form = layoutInflater.inflate(R.layout.favorite_form, null)
        val label = form.findViewById<EditText>(R.id.label)
        val address = form.findViewById<AutoCompleteTextView>(R.id.address)
        label.setText(favorite?.label)
        address.setText(favorite?.city?.fullName)
        val suggestions = AddressSuggestions(this, addressSearch)
        address.setAdapter(suggestions)
        address.addTextChangedListener(suggestions)
        var chosen = favorite?.city
        address.setOnItemClickListener { _, _, position, _ -> chosen = suggestions.cityAt(position) }

        fun save(city: City) = changeFavorites { store.saveFavorite(label.text.trim().toString(), city, favorite?.id) }

        val dialog =
            AlertDialog
                .Builder(this)
                .setTitle(if (favorite == null) R.string.add_favorite else R.string.edit_favorite)
                .setView(form)
                .setPositiveButton(R.string.save) { _, _ ->
                    val text = address.text.trim().toString()
                    val city = chosen?.takeIf { it.fullName.trim() == text }
                    if (city == null) searchCityOrAddress(text, ::save) else save(city)
                }.setNegativeButton(R.string.cancel, null)
        if (favorite != null) {
            dialog.setNeutralButton(R.string.remove) { _, _ -> changeFavorites { store.removeFavorite(favorite.id) } }
        }
        val saveButton = dialog.show().getButton(AlertDialog.BUTTON_POSITIVE)
        saveButton.isEnabled = address.text.isNotBlank()
        address.onTextChange { saveButton.isEnabled = it.isNotBlank() }
    }

    private fun changeFavorites(change: () -> Unit) {
        change()
        showFavorites()
        WeatherWidget.redrawAll(this)
        // A new name needs no new weather. A new address has none yet, so that it is due.
        if (store.isRefreshDue()) refresh() else showWeather()
    }

    private fun searchPlace(text: String) {
        hideKeyboard(search)
        if (text.isEmpty()) return
        searchCityOrAddress(text) {
            store.pickCity(it.place)
            WeatherUpdater.stopLookingForPhone(this)
            followsPhone.isChecked = false
            search.text.clear()
            refresh()
        }
    }

    /** Lets the person choose from what [text] can mean. */
    private fun searchCityOrAddress(
        text: String,
        onChosen: (City) -> Unit,
    ) {
        status.say(R.string.searching)
        val find = { orNull { findCitiesOrAddresses(text, get, addressSearch) } }
        runThenShow(searches, find) { found ->
            status.say(null)
            if (found.isNullOrEmpty()) {
                // Not in the status line, which the weather's own progress overwrites.
                AlertDialog
                    .Builder(this)
                    .setMessage(if (found == null) R.string.search_failed else R.string.nothing_found)
                    .setPositiveButton(android.R.string.ok, null)
                    .show()
                return@runThenShow
            }
            AlertDialog
                .Builder(this)
                .setTitle(R.string.choose_result)
                .setItems(found.map(City::fullName).toTypedArray()) { _, position -> onChosen(found[position]) }
                .show()
        }
    }

    private companion object {
        const val REQUEST_LOCATION = 1
        const val REQUEST_BACKGROUND_LOCATION = 2
        const val REQUEST_NOTIFICATIONS = 3

        /** What decides which days and hours stand on the widget's lines. */
        val LINES =
            setOf(R.id.days_shown, R.id.days_per_line, R.id.hours_shown, R.id.hours_per_line, R.id.hour_step)

        /** The most of the screen's height that the widget at the top takes. */
        const val PREVIEW_SHARE = 0.45f
    }
}
