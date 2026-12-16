package com.ios27.settings

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.*
import org.json.JSONObject
import java.util.Locale

class SettingsHomeActivity : Activity() {
    private data class Row(val title: String, val detail: String = "", val action: () -> Unit)
    private lateinit var rows: LinearLayout
    private var darkAppearance = false
    private var highContrastUi = false
    private var reduceMotionUi = false
    private var reduceTransparencyUi = false
    private val prefs by lazy { getSharedPreferences("ios27_settings", MODE_PRIVATE) }
    private val connectivity by lazy {
        listOf(
            Row("Airplane Mode", "Wireless and network settings") { openSystem(Settings.ACTION_AIRPLANE_MODE_SETTINGS) },
            Row("Wi-Fi", "Networks and connections") { openSystem(Settings.ACTION_WIFI_SETTINGS) },
            Row("Bluetooth", "Accessories and connections") { openSystem(Settings.ACTION_BLUETOOTH_SETTINGS) },
            Row("Cellular", "Mobile network settings") { openSystem(Settings.ACTION_NETWORK_OPERATOR_SETTINGS) },
            Row("Personal Hotspot", "Tethering settings") { openSystem(Settings.ACTION_WIRELESS_SETTINGS) }
        )
    }
    private val firmwareRows by lazy {
        listOf(
            Row("Network & Internet", "Open the firmware network settings") { openSystem(Settings.ACTION_WIRELESS_SETTINGS, Settings.ACTION_WIFI_SETTINGS) },
            Row("Wi-Fi", "Networks and connections") { openSystem(Settings.ACTION_WIFI_SETTINGS, Settings.ACTION_WIRELESS_SETTINGS) },
            Row("Connected devices · Bluetooth", "Pair and manage Bluetooth devices") { openSystem(Settings.ACTION_BLUETOOTH_SETTINGS, Settings.ACTION_WIRELESS_SETTINGS) },
            Row("Display & brightness", "Brightness, display timeout and screen settings") { openSystem(Settings.ACTION_DISPLAY_SETTINGS, Settings.ACTION_SETTINGS) },
            Row("Sound & vibration", "Ringtone, volume and vibration settings") { openSystem(Settings.ACTION_SOUND_SETTINGS, Settings.ACTION_SETTINGS) },
            Row("Apps & notifications", "Installed applications and notification controls") { openSystem(Settings.ACTION_MANAGE_APPLICATIONS_SETTINGS, Settings.ACTION_SETTINGS) },
            Row("Battery", "Power use and battery-saver controls") { openSystem(Intent.ACTION_POWER_USAGE_SUMMARY, Settings.ACTION_BATTERY_SAVER_SETTINGS, Settings.ACTION_SETTINGS) },
            Row("System & About phone", "Device information or general firmware settings") { openSystem(Settings.ACTION_DEVICE_INFO_SETTINGS, Settings.ACTION_SETTINGS) }
        )
    }
    private val accountRows by lazy {
        listOf(
            Row("Accounts on this device", "Manage Android accounts and synchronization") { openSystem(Settings.ACTION_SYNC_SETTINGS) },
            Row("Add an account", "Sign in through an installed account provider") { openSystem(Settings.ACTION_ADD_ACCOUNT) },
            Row("Backup & restore", "Android backup settings, when provided by this build") { openSystem(Settings.ACTION_PRIVACY_SETTINGS) }
        )
    }
    private val generalRows by lazy {
        listOf(
            Row("About", "Device model, Android version and build") { openSystem(Settings.ACTION_DEVICE_INFO_SETTINGS) },
            Row("Software update", "Open the update screen provided by this ROM") { openSystem(Settings.ACTION_SYSTEM_UPDATE_SETTINGS) },
            Row("Date & time", "Time zone and clock settings") { openSystem(Settings.ACTION_DATE_SETTINGS) },
            Row("Language & region", "System language and regional formats") { openSystem(Settings.ACTION_LOCALE_SETTINGS) },
            Row("Keyboard", "Installed input methods") { openSystem(Settings.ACTION_INPUT_METHOD_SETTINGS) },
            Row("Storage", "Device storage and application data") { openSystem(Settings.ACTION_STORAGE_SETTINGS) },
            Row("Background activity & battery", "Android background and battery controls") { openSystem(Settings.ACTION_BATTERY_SAVER_SETTINGS) },
            Row("Reset options", "Android reset and transfer options") { openSystem(Settings.ACTION_SETTINGS) }
        )
    }
    private val displayRows by lazy {
        listOf(
            Row("Appearance", "Light or dark Settings appearance") { prefs.edit().putBoolean("dark_appearance", !prefs.getBoolean("dark_appearance", false)).apply(); render("") },
            Row("Display & brightness", "Brightness, display timeout and screen settings") { openSystem(Settings.ACTION_DISPLAY_SETTINGS) },
            Row("Text size & display size", "Android accessibility display controls") { openSystem(Settings.ACTION_DISPLAY_SETTINGS) },
            Row("Lock Screen Clock", "Font, weight and color") { showClockStyle() }
        )
    }
    private val accessibilityRows by lazy {
        listOf(
            Row("Accessibility", "Screen reader, magnification and interaction controls") { openSystem(Settings.ACTION_ACCESSIBILITY_SETTINGS) },
            Row("Captions", "Caption preferences, when supported") { openSystem(Settings.ACTION_CAPTIONING_SETTINGS) },
            Row("Reduce motion", "Android animation scale controls") { openSystem(Settings.ACTION_DISPLAY_SETTINGS) },
            Row("Privacy & permissions", "Review app access and privacy controls") { openSystem(Settings.ACTION_PRIVACY_SETTINGS) }
        )
    }
    private val systemRows by lazy {
        listOf(
            Row("Notifications", "App alerts and notification channels") { openSystem(Settings.ACTION_APP_NOTIFICATION_SETTINGS) },
            Row("Sounds & Haptics", "System sound and vibration settings") { openSystem(Settings.ACTION_SOUND_SETTINGS) },
            Row("Focus", "Do Not Disturb and notification policy") { openSystem(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS) },
            Row("Battery", "Battery and power settings") { openSystem(Settings.ACTION_BATTERY_SAVER_SETTINGS) },
            Row("Privacy & Security", "Permissions and privacy controls") { openSystem(Settings.ACTION_PRIVACY_SETTINGS) },
            Row("All Apps", "Installed apps and application permissions") { showInstalledApps("") }
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings_home)
        rows = findViewById(R.id.settingsRows)
        findViewById<EditText>(R.id.settingsSearch).addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { render(s?.toString().orEmpty()) }
            override fun afterTextChanged(s: android.text.Editable?) {}
        })
        render("")
    }

    private fun render(queryText: String) {
        rows.removeAllViews()
        val query = queryText.trim()
        darkAppearance = prefs.getBoolean("dark_appearance", false)
        val uiPrefs = try { JSONObject(Settings.Secure.getString(contentResolver, UI_PREFERENCES_KEY) ?: "{}") } catch (_: Exception) { JSONObject() }
        highContrastUi = uiPrefs.optBoolean("increase_contrast", false)
        reduceMotionUi = uiPrefs.optBoolean("reduce_motion", false)
        reduceTransparencyUi = uiPrefs.optBoolean("reduce_transparency", false)
        val surface = if (darkAppearance) Color.rgb(28, 28, 30) else Color.WHITE
        val foreground = if (darkAppearance) Color.WHITE else Color.rgb(28, 28, 32)
        val pageBackground = if (darkAppearance) Color.rgb(12, 12, 14) else Color.rgb(242, 242, 247)
        findViewById<View>(R.id.settingsHomeRoot).setBackgroundColor(pageBackground)
        findViewById<View>(R.id.settingsScroll).setBackgroundColor(pageBackground)
        findViewById<TextView>(R.id.settingsTitle).setTextColor(foreground)
        findViewById<EditText>(R.id.settingsSearch).background = if (reduceTransparencyUi)
            android.graphics.drawable.GradientDrawable().apply { setColor(surface); setCornerRadius(dp(12).toFloat()); setStroke(dp(1), if (highContrastUi) foreground else 0x5565656b) }
        else getDrawable(R.drawable.settings_search_field)

        if (matches(query, "This Device Redmi 10C iOS 27")) addGroup("DEVICE PROFILE", listOf(
            Row("This Device", "Redmi 10C · iOS 27 ROM") { openSystem(Settings.ACTION_DEVICE_INFO_SETTINGS) }
        ), query, surface, foreground)
        addGroup("ACCOUNT & CLOUD", accountRows, query, surface, foreground)
        addGroup("NETWORK & INTERNET", connectivity, query, surface, foreground)
        addGroup("FIRMWARE SYSTEM SETTINGS", firmwareRows, query, surface, foreground)

        val personal = listOf(
            Row("Siri & Intelligence", "AI provider, voice and capabilities") { startActivity(Intent(this, SiriSettingsActivity::class.java)) },
            Row("Wallpaper & Lock Screen Clock", "Font family, weight and colors") { showClockStyle() },
            Row("App Store", "Signed catalog configuration") { showStoreSettings() },
            Row("Open App Store", "Today · Apps · Games · Search") { openPackage("com.ios27.appstore", "com.ios27.appstore.StoreActivity") },
            Row("Clock", "World Clock, Alarms, Stopwatch and Timer") { openPackage("com.ios27.clock", "com.ios27.clock.ClockActivity") },
            Row("Home Screen & App Library", "Launcher pages, folders and search") { openPackage("com.ios27.launcher", "com.ios27.launcher.LauncherActivity") }
        )
        addGroup("PERSONALIZATION", personal, query, surface, foreground)
        addGroup("GENERAL", generalRows, query, surface, foreground)
        addGroup("DISPLAY & BRIGHTNESS", displayRows, query, surface, foreground)
        addGroup("ACCESSIBILITY", accessibilityRows, query, surface, foreground)

        val options = listOf(
            "dark_appearance" to "Dark appearance",
            "compact_rows" to "Compact Settings rows",
            "reduce_motion" to "Reduce motion",
            "reduce_transparency" to "Reduce transparency",
            "increase_contrast" to "Increase contrast"
        ).filter { matches(query, it.second) }
        if (options.isNotEmpty()) {
            addHeading("PREFERENCES")
            val card = makeCard(surface)
            rows.addView(card)
            options.forEach { (key, label) ->
                val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; minimumHeight = dp(54) }
                row.addView(TextView(this).apply { text = label; textSize = 16f; setTextColor(foreground) }, LinearLayout.LayoutParams(0, -2, 1f))
                row.addView(Switch(this).apply {
                    isChecked = prefs.getBoolean(key, false)
                    setOnCheckedChangeListener { _, checked ->
                        if (key in VISUAL_PREFERENCE_KEYS && !writeVisualPreference(key, checked)) {
                            toast("Could not apply the visual preference; secure settings are unavailable")
                            render(query)
                        } else {
                            prefs.edit().putBoolean(key, checked).apply()
                            render(query)
                        }
                    }
                })
                card.addView(row); addSeparator(card)
            }
        }

        addGroup("SYSTEM", systemRows, query, surface, foreground)
        val appMatch = query.isNotBlank() && installedAppMatches(query)
        if (query.isBlank() || matches(query, "Apps Installed applications permissions and storage") || appMatch) {
            val appRow = if (appMatch) Row("Apps matching \"$query\"", "Open matching app details") { showInstalledApps(query) }
                else Row("Apps", "Installed applications and permissions") { showInstalledApps("") }
            addGroup("APPLICATIONS", listOf(appRow), query, surface, foreground)
        }
        if (rows.childCount == 0) rows.addView(TextView(this).apply { text = "No settings found"; textSize = 15f; setTextColor(foreground); setPadding(dp(8), dp(20), dp(8), dp(20)) })
    }

    private fun addGroup(section: String, entries: List<Row>, query: String, surface: Int, foreground: Int) {
        val filtered = entries.filter { matches(query, "${it.title} ${it.detail}") }
        if (filtered.isEmpty()) return
        addHeading(section)
        val card = makeCard(surface)
        rows.addView(card)
        filtered.forEach { row ->
            val item = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                minimumHeight = dp(if (prefs.getBoolean("compact_rows", false)) 44 else 56)
                isClickable = true; isFocusable = true
                setOnClickListener {
                    performHapticFeedback(android.view.HapticFeedbackConstants.CONTEXT_CLICK)
                    if (reduceMotionUi) row.action() else animate().alpha(0.76f).setDuration(70L).withEndAction {
                        animate().alpha(1f).setDuration(110L).start()
                        row.action()
                    }.start()
                }
            }
            val texts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(6), dp(8), dp(6)) }
            texts.addView(TextView(this).apply { text = row.title; textSize = 16f; setTextColor(foreground) })
            if (row.detail.isNotBlank()) texts.addView(TextView(this).apply { text = row.detail; textSize = 12f; setTextColor(if (foreground == Color.WHITE) 0xffb9b9c0.toInt() else Color.GRAY) })
            item.addView(texts, LinearLayout.LayoutParams(0, -2, 1f))
            item.addView(TextView(this).apply { text = "›"; textSize = 24f; setTextColor(Color.GRAY) })
            card.addView(item); addSeparator(card)
        }
    }

    private fun addHeading(label: String) {
        rows.addView(TextView(this).apply { text = label; textSize = 12f; setTextColor(Color.GRAY); setPadding(dp(4), dp(17), 0, dp(6)) })
    }
    private fun makeCard(color: Int) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL; setPadding(dp(14), dp(2), dp(14), dp(2))
        background = android.graphics.drawable.GradientDrawable().apply {
            val glassColor = if (reduceTransparencyUi) color else (color and 0x00ffffff) or (0xf5 shl 24)
            setColor(glassColor); cornerRadius = dp(18).toFloat()
            setStroke(dp(1), when {
                highContrastUi -> if (darkAppearance) Color.WHITE else 0xff45454d.toInt()
                darkAppearance -> 0x28ffffff
                else -> 0x22909098
            })
        }
    }
    private fun addSeparator(card: LinearLayout) { card.addView(View(this).apply { setBackgroundColor(if (highContrastUi) 0xff68686f.toInt() else 0xff888890.toInt()); alpha = if (highContrastUi) .55f else .18f }, LinearLayout.LayoutParams(-1, dp(1))) }
    private fun matches(query: String, value: String) = query.isBlank() || value.contains(query, ignoreCase = true)

    private fun writeVisualPreference(key: String, value: Boolean): Boolean = try {
        val json = JSONObject(Settings.Secure.getString(contentResolver, UI_PREFERENCES_KEY) ?: "{}")
            .put(key, value)
        Settings.Secure.putString(contentResolver, UI_PREFERENCES_KEY, json.toString())
    } catch (_: Exception) { false }

    private fun showStoreSettings() {
        val edit = EditText(this).apply {
            hint = "https://your-store.example/manifest.json"; setSingleLine(true)
            setText(Settings.Secure.getString(contentResolver, STORE_URL_KEY).orEmpty())
        }
        AlertDialog.Builder(this).setTitle("App Store Catalog")
            .setMessage("Enter an HTTPS manifest URL. The Store verifies its detached Ed25519 signature before displaying listings.")
            .setView(edit).setPositiveButton("Save") { _, _ ->
                val url = edit.text.toString().trim()
                if (url.isNotEmpty() && !url.startsWith("https://", true)) { toast("Use an HTTPS URL"); return@setPositiveButton }
                try {
                    check(Settings.Secure.putString(contentResolver, STORE_URL_KEY, url)) { "Secure setting rejected the catalog URL" }
                    prefs.edit().putString("store_manifest_url", url).apply()
                    toast("Catalog URL saved")
                } catch (e: Exception) { toast("Could not save catalog URL: ${e.message ?: "secure setting write denied"}") }
            }.setNegativeButton("Cancel", null).show()
    }

    private fun showClockStyle() {
        val old = try { JSONObject(Settings.Secure.getString(contentResolver, CLOCK_STYLE_KEY) ?: "{}") } catch (_: Exception) { JSONObject() }
        val panel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(18), 0, dp(18), 0) }
        val styles = listOf("system", "serif", "monospace", "condensed")
        val style = Spinner(this).apply { adapter = ArrayAdapter(this@SettingsHomeActivity, android.R.layout.simple_spinner_dropdown_item, styles); setSelection(styles.indexOf(old.optString("font", "system")).coerceAtLeast(0)) }
        val weight = SeekBar(this).apply { max = 800; progress = (old.optInt("weight", 300) - 100).coerceIn(0, 800) }
        val palette = listOf("Blue" to 0xff0a84ff.toInt(), "Pink" to 0xffff375f.toInt(), "Green" to 0xff30d158.toInt(), "Purple" to 0xffbf5af2.toInt(), "White" to Color.WHITE, "Black" to Color.BLACK)
        val accent = Spinner(this).apply { adapter = ArrayAdapter(this@SettingsHomeActivity, android.R.layout.simple_spinner_dropdown_item, palette.map { it.first }); setSelection(palette.indexOfFirst { it.second == old.optInt("accent", palette[0].second) }.coerceAtLeast(0)) }
        val clockText = Spinner(this).apply { adapter = ArrayAdapter(this@SettingsHomeActivity, android.R.layout.simple_spinner_dropdown_item, palette.map { it.first }); setSelection(palette.indexOfFirst { it.second == old.optInt("textColor", Color.WHITE) }.coerceAtLeast(0)) }
        val preview = TextView(this).apply { text = "9:41"; textSize = 44f; gravity = Gravity.CENTER; setPadding(0, dp(8), 0, dp(8)) }
        val updatePreview = {
            val family = when (style.selectedItem?.toString()) { "serif" -> "serif"; "monospace" -> "monospace"; "condensed" -> "sans-serif-condensed"; else -> "sans-serif" }
            preview.typeface = if (android.os.Build.VERSION.SDK_INT >= 28) android.graphics.Typeface.create(family, weight.progress + 100, false)
                else android.graphics.Typeface.create(family, if (weight.progress + 100 >= 600) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL)
            preview.setTextColor(palette[clockText.selectedItemPosition.coerceIn(palette.indices)].second)
        }
        panel.addView(TextView(this).apply { text = "Live preview" }); panel.addView(preview)
        panel.addView(TextView(this).apply { text = "Font family" }); panel.addView(style)
        panel.addView(TextView(this).apply { text = "Weight / emphasis" }); panel.addView(weight)
        panel.addView(TextView(this).apply { text = "Accent color" }); panel.addView(accent)
        panel.addView(TextView(this).apply { text = "Clock text color" }); panel.addView(clockText)
        style.onItemSelectedListener = selectionListener { updatePreview() }
        accent.onItemSelectedListener = selectionListener { updatePreview() }
        clockText.onItemSelectedListener = selectionListener { updatePreview() }
        weight.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) = updatePreview()
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })
        updatePreview()
        AlertDialog.Builder(this).setTitle("Lock Screen Clock Style").setView(panel).setPositiveButton("Save") { _, _ ->
            val json = JSONObject().put("font", style.selectedItem.toString()).put("weight", weight.progress + 100)
                .put("accent", palette[accent.selectedItemPosition].second).put("textColor", palette[clockText.selectedItemPosition].second).toString()
            try {
                check(Settings.Secure.putString(contentResolver, CLOCK_STYLE_KEY, json)) { "Secure setting rejected the clock style" }
                prefs.edit().putString("clock_style", json).apply()
                toast("Clock style saved")
            } catch (e: Exception) { toast("Could not save clock style: ${e.message ?: "secure setting write denied"}") }
        }.setNegativeButton("Cancel", null).show()
    }

    private fun selectionListener(action: () -> Unit) = object : android.widget.AdapterView.OnItemSelectedListener {
        override fun onNothingSelected(parent: android.widget.AdapterView<*>?) {}
        override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: View?, position: Int, id: Long) { action() }
    }

    @Suppress("DEPRECATION")
    private fun installedAppMatches(query: String): Boolean = packageManager.getInstalledApplications(0).any {
        packageManager.getApplicationLabel(it).toString().contains(query, true) || it.packageName.contains(query, true)
    }

    private fun showInstalledApps(query: String) {
        @Suppress("DEPRECATION") val apps = packageManager.getInstalledApplications(0)
            .filter { packageManager.getApplicationLabel(it).toString().contains(query, true) || it.packageName.contains(query, true) }
            .sortedBy { packageManager.getApplicationLabel(it).toString().lowercase(Locale.ROOT) }
        val labels = apps.map { "${packageManager.getApplicationLabel(it)}\n${it.packageName}" }.toTypedArray()
        if (apps.isEmpty()) { toast("No matching apps"); return }
        AlertDialog.Builder(this).setTitle("Apps").setItems(labels) { _, index ->
            val packageName = apps[index].packageName
            val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.parse("package:$packageName"))
            try {
                if (packageManager.resolveActivity(intent, 0) == null) toast("App details are unavailable on this firmware")
                else startActivity(intent)
            } catch (_: Exception) { toast("Could not open app details on this firmware") }
        }.setNegativeButton("Close", null).show()
    }

    private fun openPackage(pkg: String, activity: String) {
        try { startActivity(Intent().setClassName(pkg, activity)) } catch (_: Exception) { toast("This app is not installed") }
    }
    private fun openSystem(vararg actions: String) {
        for (action in actions) {
            try {
                val intent = Intent(action)
                if (packageManager.resolveActivity(intent, 0) != null) {
                    startActivity(intent)
                    return
                }
            } catch (_: Exception) {
                // Try the next documented Android settings action for this capability.
            }
        }
        toast("This system settings screen is unavailable on this firmware")
    }
    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    private fun dp(value: Int) = (value * resources.displayMetrics.density + .5f).toInt()

    companion object {
        private const val STORE_URL_KEY = "ios27_store_manifest_url"
        private const val CLOCK_STYLE_KEY = "ios27_clock_style"
        private const val UI_PREFERENCES_KEY = "ios27_ui_preferences"
        private val VISUAL_PREFERENCE_KEYS = setOf("reduce_motion", "reduce_transparency", "increase_contrast")
    }
}
