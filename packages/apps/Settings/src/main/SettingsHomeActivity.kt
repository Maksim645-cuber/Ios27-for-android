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
    private val systemRows by lazy {
        listOf(
            Row("Notifications", "App alerts and notification channels") { openSystem(Settings.ACTION_APP_NOTIFICATION_SETTINGS) },
            Row("Sounds & Haptics", "System sound settings") { openSystem(Settings.ACTION_SOUND_SETTINGS) },
            Row("Focus", "Do Not Disturb and notification policy") { openSystem(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS) },
            Row("General", "Language, date, storage and reset") { openSystem(Settings.ACTION_SETTINGS) },
            Row("Display & Brightness", "Display, font size and brightness") { openSystem(Settings.ACTION_DISPLAY_SETTINGS) },
            Row("Privacy & Security", "Permissions and privacy controls") { openSystem(Settings.ACTION_PRIVACY_SETTINGS) },
            Row("Battery", "Battery and power settings") { openSystem(Settings.ACTION_BATTERY_SAVER_SETTINGS) },
            Row("System Information", "Device model and Android build") { openSystem(Settings.ACTION_DEVICE_INFO_SETTINGS) }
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
        val dark = prefs.getBoolean("dark_appearance", false)
        val surface = if (dark) Color.rgb(28, 28, 30) else Color.WHITE
        val foreground = if (dark) Color.WHITE else Color.rgb(28, 28, 32)
        val pageBackground = if (dark) Color.rgb(12, 12, 14) else Color.rgb(242, 242, 247)
        findViewById<View>(R.id.settingsHomeRoot).setBackgroundColor(pageBackground)
        findViewById<View>(R.id.settingsScroll).setBackgroundColor(pageBackground)
        findViewById<TextView>(R.id.settingsTitle).setTextColor(foreground)

        if (matches(query, "This Device Redmi 10C iOS 27")) addGroup("DEVICE PROFILE", listOf(
            Row("This Device", "Redmi 10C · iOS 27 ROM") { openSystem(Settings.ACTION_DEVICE_INFO_SETTINGS) }
        ), query, surface, foreground)
        addGroup("CONNECTIVITY", connectivity, query, surface, foreground)

        val personal = listOf(
            Row("Siri & Intelligence", "AI provider, voice and capabilities") { startActivity(Intent(this, SiriSettingsActivity::class.java)) },
            Row("Wallpaper & Lock Screen Clock", "Font family, weight and colors") { showClockStyle() },
            Row("App Store", "Signed catalog configuration") { showStoreSettings() },
            Row("Open App Store", "Today · Apps · Games · Search") { openPackage("com.ios27.appstore", "com.ios27.appstore.StoreActivity") },
            Row("Clock", "World Clock, Alarms, Stopwatch and Timer") { openPackage("com.ios27.clock", "com.ios27.clock.ClockActivity") },
            Row("Home Screen & App Library", "Launcher pages, folders and search") { openPackage("com.ios27.launcher", "com.ios27.launcher.LauncherActivity") }
        )
        addGroup("PERSONALIZATION", personal, query, surface, foreground)

        val options = listOf(
            "dark_appearance" to "Dark appearance",
            "compact_rows" to "Compact Settings rows"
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
                    setOnCheckedChangeListener { _, checked -> prefs.edit().putBoolean(key, checked).apply(); render(query) }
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
            val item = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; minimumHeight = dp(if (prefs.getBoolean("compact_rows", false)) 44 else 56); setOnClickListener { row.action() } }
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
        background = android.graphics.drawable.GradientDrawable().apply { setColor(color); cornerRadius = dp(15).toFloat() }
    }
    private fun addSeparator(card: LinearLayout) { card.addView(View(this).apply { setBackgroundColor(0xff888890.toInt()); alpha = .18f }, LinearLayout.LayoutParams(-1, dp(1))) }
    private fun matches(query: String, value: String) = query.isBlank() || value.contains(query, ignoreCase = true)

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
                prefs.edit().putString("store_manifest_url", url).apply()
                try { Settings.Secure.putString(contentResolver, STORE_URL_KEY, url); toast("Catalog URL saved") }
                catch (_: SecurityException) { toast("Secure setting write denied; verify the priv-app whitelist") }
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
            prefs.edit().putString("clock_style", json).apply()
            try { Settings.Secure.putString(contentResolver, CLOCK_STYLE_KEY, json); toast("Clock style saved") }
            catch (_: SecurityException) { toast("Secure setting write denied") }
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
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.parse("package:$packageName")))
        }.setNegativeButton("Close", null).show()
    }

    private fun openPackage(pkg: String, activity: String) {
        try { startActivity(Intent().setClassName(pkg, activity)) } catch (_: Exception) { toast("This app is not installed") }
    }
    private fun openSystem(action: String) {
        try { startActivity(Intent(action)) } catch (_: Exception) { startActivity(Intent(Settings.ACTION_SETTINGS)) }
    }
    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    private fun dp(value: Int) = (value * resources.displayMetrics.density + .5f).toInt()

    companion object {
        private const val STORE_URL_KEY = "ios27_store_manifest_url"
        private const val CLOCK_STYLE_KEY = "ios27_clock_style"
    }
}
