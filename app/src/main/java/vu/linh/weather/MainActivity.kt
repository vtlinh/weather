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
import android.content.SharedPreferences
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.Editable
import android.text.SpannableStringBuilder
import android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
import android.text.TextWatcher
import android.text.style.BulletSpan
import android.text.style.StyleSpan
import android.view.Gravity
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
import org.json.JSONException
import java.io.IOException
import java.time.Duration
import java.time.Instant
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import kotlin.reflect.KMutableProperty0

/** Where the person chooses the place, and sees the widget as it will look. */
class MainActivity : Activity() {
    // Apart, so that nothing waits for the phone to find itself. And the weather of a place just picked doesn't wait for
    // that of the one before.
    private val refreshes = Executors.newCachedThreadPool()
    private val finds = Executors.newSingleThreadExecutor()
    private val searches = Executors.newSingleThreadExecutor()
    private val updates = Executors.newSingleThreadExecutor()
    private val warnings = Executors.newSingleThreadExecutor()
    private val updater by lazy { Updater(this, get) }
    private val updateStatus by lazy { findViewById<TextView>(R.id.update_status) }
    private val store by lazy { WeatherStore(this) }
    private val phoneLocation by lazy { PhoneLocation(this) }
    private val status by lazy { findViewById<TextView>(R.id.status) }
    private val followsPhone by lazy { findViewById<Switch>(R.id.follows_phone) }
    private val refreshStatus by lazy { findViewById<TextView>(R.id.refresh_status) }

    /** Held here, because Android itself only holds it weakly. */
    private var failedUpdates: SharedPreferences.OnSharedPreferenceChangeListener? = null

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
    internal var findPhone: () -> Unit = { WeatherUpdater.followPhone(applicationContext, get) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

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
            if (!askForNotifications(REQUEST_NOTIFICATIONS_OR_SETTINGS)) openNotificationSettings()
        }
        search.setOnEditorActionListener { _, action, _ ->
            if (action == EditorInfo.IME_ACTION_SEARCH) searchPlace(search.text.trim().toString())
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
        choose(R.id.units, unitLabels, store.temperatureUnit.ordinal) {
            store.temperatureUnit = TemperatureUnit.entries[it]
            WeatherWidget.redrawAll(this)
            showWeather()
        }

        askForLook()

        turnOnOrOff(R.id.feels_like, store::showsFeelsLike)
        turnOnOrOff(R.id.chance_of_rain, store::showsChanceOfRain)
        turnOnOrOff(R.id.temperature_line, store::showsTemperatureLine, ::showLineChoices)
        turnOnOrOff(R.id.line_colors, store::colorsLineByWeather, ::showLineChoices)
        turnOnOrOff(R.id.hour_icons, store::showsHourIcons)
        showLineChoices()
        turnOnOrOff(R.id.sun_times, store::showsSunTimes)

        findViewById<View>(R.id.add_favorite).setOnClickListener { askForFavorite() }
        showFavorites()

        findViewById<View>(R.id.update).setOnClickListener {
            if (updater.readyVersion == null) {
                checkForUpdate()
                showReleaseNotes()
            } else {
                installUpdate()
            }
        }
        findViewById<View>(R.id.release_notes).setOnClickListener { showReleaseNotes() }
        findViewById<View>(R.id.website).setOnClickListener {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://${getString(R.string.website)}")))
        }
        showFailedUpdate(updater.failure)
        failedUpdates =
            updater.onFailure {
                showUpdate()
                showFailedUpdate(it)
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

        choose(R.id.icon_pack, IconPackChoices(this), store.look.icons.ordinal) {
            changeLook { copy(icons = IconPack.entries[it]) }
        }
        val moving = findViewById<Switch>(R.id.moving_icons)
        moving.isChecked = store.look.movesIcons
        moving.setOnCheckedChangeListener { _, isChecked -> changeLook { copy(movesIcons = isChecked) } }

        val skyLabels = resources.getStringArray(R.array.sky_choices).toList()
        choose(R.id.sky_background, skyLabels, store.look.sky.ordinal) {
            changeLook { copy(sky = SkyBackground.entries[it]) }
        }

        val colors = findViewById<LinearLayout>(R.id.background_colors)
        for (color in BackgroundColor.entries) {
            val circle = ImageView(this)
            circle.scaleType = ImageView.ScaleType.CENTER
            circle.contentDescription = getText(color.label)
            circle.setOnClickListener { changeLook { copy(background = color) } }
            colors.addView(circle, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f))
        }

        val transparency = findViewById<SeekBar>(R.id.transparency)
        transparency.progress = store.look.transparency / TRANSPARENCY_STEP
        transparency.setOnSeekBarChangeListener(
            object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(
                    bar: SeekBar,
                    progress: Int,
                    isByPerson: Boolean,
                ) = changeLook { copy(transparency = progress * TRANSPARENCY_STEP) }

                override fun onStartTrackingTouch(bar: SeekBar) = Unit

                override fun onStopTrackingTouch(bar: SeekBar) = Unit
            },
        )

        val frosted = findViewById<Switch>(R.id.is_frosted)
        frosted.isChecked = store.look.isFrosted
        frosted.setOnCheckedChangeListener { _, isChecked -> changeLook { copy(isFrosted = isChecked) } }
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
        val isLight = look.isLight(this)
        findViewById<TextView>(R.id.transparency_label).text = getString(R.string.transparency, look.transparency)
        val circles = findViewById<LinearLayout>(R.id.background_colors)
        // The weather takes the place of the color.
        findViewById<View>(R.id.background_color_group).visibility =
            if (look.sky == SkyBackground.OFF) View.VISIBLE else View.GONE
        for ((index, color) in BackgroundColor.entries.withIndex()) {
            val circle = circles.getChildAt(index) as ImageView
            circle.isSelected = color == look.background
            circle.setImageDrawable(colorCircle(if (isLight) color.light else color.dark, circle.isSelected))
        }
    }

    /** The chosen one has a ring, with a gap between them, because the two can have the same color. */
    private fun colorCircle(
        color: Int,
        isChosen: Boolean,
    ): Drawable {
        fun px(dp: Int) = (dp * resources.displayMetrics.density).toInt()

        fun oval(size: Int) =
            GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setSize(px(size), px(size))
            }
        val ring = oval(32)
        if (isChosen) ring.setStroke(px(2), getColor(R.color.accent))
        val circle = oval(24)
        circle.setColor(color)
        circle.setStroke(px(1), getColor(R.color.circle_edge))
        return LayerDrawable(arrayOf(ring, circle)).apply { setLayerGravity(1, Gravity.CENTER) }
    }

    private fun turnOnOrOff(
        id: Int,
        setting: KMutableProperty0<Boolean>,
        onChange: () -> Unit = {},
    ) {
        val switch = findViewById<Switch>(id)
        switch.isChecked = setting.get()
        switch.setOnCheckedChangeListener { _, isChecked ->
            setting.set(isChecked)
            onChange()
            WeatherWidget.redrawAll(this)
            showWeather()
            refreshIfDue()
        }
    }

    /** Only a line can have colors, and only those can take the place of the icons. */
    private fun showLineChoices() {
        val hasLine = store.showsTemperatureLine
        findViewById<View>(R.id.line_colors).visibility = if (hasLine) View.VISIBLE else View.GONE
        findViewById<View>(R.id.hour_icons).visibility =
            if (hasLine && store.colorsLineByWeather) View.VISIBLE else View.GONE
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
        val adapter = ArrayAdapter(this, R.layout.chosen, choices)
        adapter.setDropDownViewResource(R.layout.choice)
        choose(id, adapter, selected, onChange)
    }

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
        showUpdate()
        updates.runThenShow({ updater.check(atMostEvery = Duration.ofMinutes(10)) }) { showUpdate() }
    }

    private fun showUpdate() {
        val ready = updater.readyVersion
        val title = findViewById<TextView>(R.id.update_title)
        val action = findViewById<TextView>(R.id.update_action)
        if (ready == null) {
            title.text = getString(R.string.version, updater.installedVersion)
            action.setText(R.string.check_for_update)
        } else {
            title.setText(R.string.update_available)
            action.text = getString(R.string.install_update, ready)
        }
    }

    /** At once with what is known, and then with the newest version if it can be reached. */
    private fun showReleaseNotes() {
        val known = updater.releases
        val dialog =
            AlertDialog
                .Builder(this)
                // As plain text, without the link's underline.
                .setTitle(getString(R.string.release_notes))
                .setMessage(releaseNotes(known))
                .setPositiveButton(R.string.close, null)
                .show()
        // Not after the updates, which can be busy with a download.
        refreshes.runThenShow(updater::refreshReleases) {
            val newest = updater.releases
            // The person may have scrolled, which a new text undoes.
            if (newest != known) dialog.setMessage(releaseNotes(newest))
        }
    }

    private fun releaseNotes(releases: List<Release>): CharSequence {
        val text = SpannableStringBuilder()
        val gap = (8 * resources.displayMetrics.density).toInt()
        for (release in releases) {
            if (text.isNotEmpty()) text.append("\n\n")
            val heading = if (release.isNew) R.string.new_version else R.string.version
            text.append(getString(heading, release.version), StyleSpan(Typeface.BOLD), SPAN_EXCLUSIVE_EXCLUSIVE)
            for (note in release.notes) {
                text.append("\n")
                text.append(note, BulletSpan(gap), SPAN_EXCLUSIVE_EXCLUSIVE)
            }
        }
        return text
    }

    private fun showFailedUpdate(reason: String?) =
        updateStatus.show(reason?.let { getString(R.string.update_failed_because, it) })

    private fun checkForUpdate() {
        // So that the app can say when an update is ready.
        askForNotifications(REQUEST_NOTIFICATIONS)
        updateStatus.say(R.string.checking_for_update)
        updates.runThenShow({ updater.check() }) { worked ->
            showUpdate()
            updateStatus.say(
                when {
                    !worked -> R.string.update_check_failed
                    updater.readyVersion == null -> R.string.up_to_date
                    else -> null
                },
            )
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
            updateStatus.say(R.string.allow_install)
            startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName")))
            return
        }
        // First, because it also empties the status.
        updater.forgetFailure()
        updateStatus.say(R.string.installing_update)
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
        updates.runThenShow(install) { started -> if (!started) updateStatus.say(R.string.update_failed) }
    }

    override fun onDestroy() {
        refreshes.shutdown()
        finds.shutdown()
        searches.shutdown()
        updates.shutdown()
        warnings.shutdown()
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

    private fun stopFollowingPhone() {
        store.stopFollowingPhone()
        WeatherUpdater.stopLookingForPhone()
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

    /** Says how it went under the button when the person asked for it there, which can be far from the status line. */
    private fun refresh(isAsked: Boolean = false) {
        refreshStatus.say(null)
        // Whatever it said about the last one is over.
        status.say(if (isAsked) null else R.string.getting_weather)
        refreshesRunning++
        refreshes.runThenShow(getWeather) { refreshed ->
            refreshesRunning--
            val problem = if (refreshed) null else problem()
            when {
                // The one for the place picked meanwhile says how it went.
                refreshesRunning > 0 -> Unit

                !isAsked -> status.say(problem)

                // Without a place there was nothing to refresh yet.
                store.place != null -> refreshStatus.say(problem ?: R.string.weather_refreshed)
            }
            showWeather()
            refreshWarnings()
            // Afterwards, because it can take long, and the weather of the place last known is good until then. Not when
            // that failed: most likely there is no connection.
            if (store.place == null || !store.isForecastDue()) followIfWanted()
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
    private fun followIfWanted() {
        if (!store.followsPhone) return
        status.say(R.string.finding_phone)
        if (isFindingPhone) return
        isFindingPhone = true
        val last = store.place
        finds.runThenShow(findPhone) {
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
        warnings.runThenShow({ WarningUpdater.refresh(applicationContext, get = get) }) { showWeather() }

    private fun showRefreshing() {
        val isRunning = refreshesRunning > 0
        findViewById<View>(R.id.refreshing).visibility = if (isRunning) View.VISIBLE else View.GONE
        findViewById<View>(R.id.refresh_now).isEnabled = !isRunning && (store.followsPhone || store.place != null)
    }

    private fun showWeather() {
        val preview = findViewById<FrameLayout>(R.id.preview)
        preview.removeAllViews()
        preview.setBackgroundResource(if (store.look.transparency > 0) R.drawable.example_wallpaper else 0)
        // Lower where it would leave too little room for the settings below it, as on a phone held sideways.
        val height = minOf(WeatherWidget.designHeight(this), resources.configuration.screenHeightDp * PREVIEW_SHARE)
        preview.layoutParams =
            preview.layoutParams.apply { this.height = (height * resources.displayMetrics.density).toInt() }
        val arrows = mutableMapOf<Int, Start>()
        val widget = WeatherWidget.draw(this, start = start) { arrow, next -> arrows[arrow] = next }
        preview.addView(widget.apply(this, preview))
        for ((arrow, next) in arrows) {
            preview.findViewById<View>(arrow).setOnClickListener {
                start = next
                showWeather()
            }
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
        findViewById<View>(R.id.allow_always_group).visibility = if (canAskForMore) View.VISIBLE else View.GONE
        findViewById<View>(R.id.allow_notifications_group).visibility = if (mayNotify()) View.GONE else View.VISIBLE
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
        findViewById<View>(R.id.shown_when_away_row).visibility = if (favorites.isEmpty()) View.GONE else View.VISIBLE
        val ids = listOf(null) + favorites.map(Favorite::id)
        val names = listOf(getString(R.string.none)) + favorites.map(Favorite::name)
        choose(R.id.shown_when_away, names, ids.indexOf(store.idShownWhenAway)) {
            store.idShownWhenAway = ids[it]
            WeatherWidget.redrawAll(this)
            showWeather()
        }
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
        address.addTextChangedListener(
            object : TextWatcher {
                override fun afterTextChanged(text: Editable) {
                    saveButton.isEnabled = text.isNotBlank()
                }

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
            },
        )
    }

    private fun changeFavorites(change: () -> Unit) {
        change()
        showFavorites()
        WeatherWidget.redrawAll(this)
        // A new name needs no new weather. A new address has none yet, so that it is due.
        if (store.isRefreshDue()) refresh() else showWeather()
    }

    private fun searchCityOrAddress(
        text: String,
        onChosen: (City) -> Unit,
    ) = search({ findCitiesOrAddresses(text, get, addressSearch) }, onChosen)

    private fun searchPlace(text: String) {
        hideKeyboard(search)
        if (text.isEmpty()) return
        searchCityOrAddress(text) {
            store.pickCity(it.place)
            WeatherUpdater.stopLookingForPhone()
            followsPhone.isChecked = false
            search.text.clear()
            refresh()
        }
    }

    /** Runs [find] and lets the person choose from what it finds. */
    private fun search(
        find: () -> List<City>,
        onChosen: (City) -> Unit,
    ) {
        status.say(R.string.searching)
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

    private fun TextView.say(message: Int?) = show(message?.let(::getText))

    /** Takes room on the screen only while there is a [message]. */
    private fun TextView.show(message: CharSequence?) {
        // Before its text, because a screen reader hears only of what is shown.
        visibility = if (message == null) View.GONE else View.VISIBLE
        text = message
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

        /** The most of the screen's height that the widget at the top takes. */
        const val PREVIEW_SHARE = 0.45f

        /** More get too small to read. */
        const val MAX_DAYS_PER_LINE = 7
        const val MAX_HOURS_PER_LINE = 12
        const val MAX_HOUR_STEP = 24

        /** In percent. */
        const val TRANSPARENCY_STEP = 5

        const val REQUEST_BACKGROUND_LOCATION = 2
        const val REQUEST_NOTIFICATIONS = 3
        const val REQUEST_NOTIFICATIONS_OR_SETTINGS = 4
    }
}
