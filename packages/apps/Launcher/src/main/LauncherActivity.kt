package com.ios27.launcher

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.*
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class LauncherActivity : Activity() {
    private data class App(val pkg: String, val name: String, val icon: android.graphics.drawable.Drawable)
    private lateinit var pageContent: LinearLayout
    private lateinit var dock: LinearLayout
    private lateinit var search: EditText
    private lateinit var title: TextView
    private lateinit var clock: TextView
    private lateinit var appWidgetHost: android.appwidget.AppWidgetHost
    private lateinit var appWidgetManager: android.appwidget.AppWidgetManager
    private lateinit var hostedWidgetRow: LinearLayout
    private var pendingWidgetId = -1
    private var apps = listOf<App>()
    private var library = false
    private var page = 0
    private val columns = 4
    private val perPage = 20
    private val handler = Handler(Looper.getMainLooper())
    private var batteryReceiver: android.content.BroadcastReceiver? = null
    private val folderPrefs by lazy { getSharedPreferences("launcher_layout", MODE_PRIVATE) }
    private val uiPreferences by lazy { try { JSONObject(android.provider.Settings.Secure.getString(contentResolver, "ios27_ui_preferences") ?: "{}") } catch (_: Exception) { JSONObject() } }
    private val reduceMotion get() = uiPreferences.optBoolean("reduce_motion", false)
    private val reduceTransparency get() = uiPreferences.optBoolean("reduce_transparency", false)
    private val increaseContrast get() = uiPreferences.optBoolean("increase_contrast", false)
    private val ticker = object : Runnable {
        override fun run() {
            clock.text = SimpleDateFormat("h:mm\na EEEE, MMM d", Locale.getDefault()).format(Date())
            handler.postDelayed(this, 30_000)
        }
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState); setContentView(R.layout.activity_launcher)
        pageContent = findViewById(R.id.pageContent); dock = findViewById(R.id.launcherDock)
        search = findViewById(R.id.appSearch); title = findViewById(R.id.pageTitle); clock = findViewById(R.id.launcherClock)
        hostedWidgetRow = findViewById(R.id.hostedWidgetRow)
        if (reduceTransparency) dock.background = android.graphics.drawable.GradientDrawable().apply {
            setColor(0xee344054.toInt()); cornerRadius = dp(28).toFloat(); setStroke(dp(1), 0xffffffff.toInt())
        }
        appWidgetManager = android.appwidget.AppWidgetManager.getInstance(this)
        appWidgetHost = android.appwidget.AppWidgetHost(this, 0x1027)
        try { appWidgetHost.startListening() } catch (_: Exception) { }
        listOf(R.id.addWidgetButton, R.id.homePageButton, R.id.libraryPageButton).forEach { id -> styleControlButton(findViewById(id)) }
        search.setTextColor(Color.WHITE); search.setHintTextColor(0xDDFFFFFF.toInt())
        findViewById<Button>(R.id.addWidgetButton).setOnClickListener { performHapticFeedback(android.view.HapticFeedbackConstants.CONTEXT_CLICK); pickWidget() }
        findViewById<HomeSwipeScrollView>(R.id.homeSwipeScroll).onHorizontalSwipe = { direction -> swipePage(direction) }
        loadApps(); buildWidgets(); restoreHostedWidgets(); buildDock()
        findViewById<Button>(R.id.homePageButton).setOnClickListener { library = false; page = 0; render() }
        findViewById<Button>(R.id.libraryPageButton).setOnClickListener { library = true; page = 0; search.visibility = View.VISIBLE; title.text = "App Library"; render() }
        search.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { if (library) render() }
            override fun afterTextChanged(s: android.text.Editable?) {}
        })
        handler.post(ticker); render()
    }
    private fun loadApps() {
        val pm = packageManager
        @Suppress("DEPRECATION") val installed = pm.getInstalledApplications(PackageManager.GET_META_DATA)
        val found = installed.mapNotNull { info ->
            pm.getLaunchIntentForPackage(info.packageName) ?: return@mapNotNull null
            if (info.packageName == packageName) return@mapNotNull null
            App(info.packageName, pm.getApplicationLabel(info).toString(), pm.getApplicationIcon(info))
        }.sortedBy { it.name.lowercase(Locale.getDefault()) }
        val savedOrder = folderPrefs.getString("app_order", "")!!.split('|').filter { it.isNotBlank() }
        val rank = savedOrder.withIndex().associate { it.value to it.index }
        apps = found.sortedWith(compareBy<App> { rank[it.pkg] ?: Int.MAX_VALUE }.thenBy { it.name.lowercase(Locale.getDefault()) })
    }
    private fun buildWidgets() {
        val row: LinearLayout = findViewById(R.id.widgetRow)
        val time = widgetCard("Clock", SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date()))
        val battery = widgetCard("Battery", batteryText())
        row.addView(time, LinearLayout.LayoutParams(0, dp(96), 1f).apply { rightMargin = dp(8) })
        row.addView(battery, LinearLayout.LayoutParams(0, dp(96), 1f))
        batteryReceiver = object : android.content.BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) { (battery.getChildAt(1) as TextView).text = batteryText() }
        }
        registerBatteryReceiver(android.content.IntentFilter(Intent.ACTION_BATTERY_CHANGED))
    }
    private fun widgetCard(name: String, value: String): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; setPadding(dp(8), dp(7), dp(8), dp(7));
        background = android.graphics.drawable.GradientDrawable().apply { setColor(0x88FFFFFF.toInt()); cornerRadius = dp(20).toFloat() }
        addView(TextView(this@LauncherActivity).apply { text = name; textSize = 13f; setTextColor(Color.DKGRAY) })
        addView(TextView(this@LauncherActivity).apply { text = value; textSize = 22f; setTextColor(Color.BLACK); tag = "widget_value" })
    }
    @Suppress("DEPRECATION")
    private fun registerBatteryReceiver(filter: android.content.IntentFilter) {
        if (android.os.Build.VERSION.SDK_INT >= 33) registerReceiver(batteryReceiver, filter, RECEIVER_NOT_EXPORTED)
        else registerReceiver(batteryReceiver, filter)
    }
    private fun swipePage(direction: Int) {
        if (direction > 0) {
            if (library) { library = false; search.visibility = View.GONE; page = 0 }
            else {
                val visiblePages = (apps.filterNot { readFolders().containsKey(it.pkg) }.size + perPage - 1) / perPage
                if (page + 1 < visiblePages) page++ else { library = true; search.visibility = View.VISIBLE }
            }
        } else if (library) { library = false; search.visibility = View.GONE; page = ((apps.size - 1).coerceAtLeast(0) / perPage) }
        else if (page > 0) page--
        render()
    }
    private fun pickWidget() {
        val id = appWidgetHost.allocateAppWidgetId(); pendingWidgetId = id
        val intent = Intent(android.appwidget.AppWidgetManager.ACTION_APPWIDGET_PICK)
            .putExtra(android.appwidget.AppWidgetManager.EXTRA_APPWIDGET_ID, id)
        try { startActivityForResult(intent, REQUEST_PICK_WIDGET) }
        catch (_: Exception) { appWidgetHost.deleteAppWidgetId(id); pendingWidgetId = -1; Toast.makeText(this, "No system widget picker is available", Toast.LENGTH_LONG).show() }
    }
    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQUEST_PICK_WIDGET) {
            val id = data?.getIntExtra(android.appwidget.AppWidgetManager.EXTRA_APPWIDGET_ID, pendingWidgetId) ?: pendingWidgetId
            if (resultCode == RESULT_OK && id >= 0) {
                pendingWidgetId = id
                val info = appWidgetManager.getAppWidgetInfo(id)
                val configure = info?.configure
                if (configure != null) {
                    try { startActivityForResult(Intent().setComponent(configure).putExtra(android.appwidget.AppWidgetManager.EXTRA_APPWIDGET_ID, id), REQUEST_CONFIGURE_WIDGET) }
                    catch (_: Exception) { persistWidget(id); attachWidget(id) }
                } else { persistWidget(id); attachWidget(id) }
            } else if (id >= 0) appWidgetHost.deleteAppWidgetId(id)
        } else if (requestCode == REQUEST_CONFIGURE_WIDGET) {
            if (resultCode == RESULT_OK && pendingWidgetId >= 0) { persistWidget(pendingWidgetId); attachWidget(pendingWidgetId) }
            else if (pendingWidgetId >= 0) appWidgetHost.deleteAppWidgetId(pendingWidgetId)
            pendingWidgetId = -1
        }
    }
    private fun persistWidget(id: Int) {
        val ids = folderPrefs.getStringSet("widget_ids", emptySet())?.toMutableSet() ?: mutableSetOf()
        ids.add(id.toString()); folderPrefs.edit().putStringSet("widget_ids", ids).apply()
    }
    private fun restoreHostedWidgets() {
        folderPrefs.getStringSet("widget_ids", emptySet())?.forEach { value -> value.toIntOrNull()?.let(::attachWidget) }
    }
    private fun attachWidget(id: Int) {
        try {
            val info = appWidgetManager.getAppWidgetInfo(id) ?: return
            val view = appWidgetHost.createView(this, id, info)
            view.setAppWidget(id, info)
            view.background = android.graphics.drawable.GradientDrawable().apply { setColor(0x22FFFFFF); cornerRadius = dp(24).toFloat(); setStroke(dp(1), 0x55FFFFFF) }
            view.clipToOutline = true
            view.setPadding(dp(5), dp(5), dp(5), dp(5))
            val params = LinearLayout.LayoutParams(dp(260), dp(160)).apply { rightMargin = dp(10) }
            hostedWidgetRow.addView(view, params)
        } catch (_: Exception) { Toast.makeText(this, "Unable to restore this widget", Toast.LENGTH_SHORT).show() }
    }
    private fun batteryText(): String {
        val intent = registerReceiver(null, android.content.IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return "Unavailable"
        val level = intent.getIntExtra("level", -1); val scale = intent.getIntExtra("scale", 100)
        return if (level >= 0) "${level * 100 / scale}%" else "Unavailable"
    }
    private fun buildDock() {
        dock.removeAllViews()
        apps.take(4).forEach { app -> dock.addView(iconView(app, false), LinearLayout.LayoutParams(0, dp(64), 1f)) }
    }
    private fun render() {
        pageContent.animate().cancel()
        pageContent.alpha = if (reduceMotion) 1f else 0.82f
        pageContent.removeAllViews()
        findViewById<View>(R.id.widgetRow).visibility = if (library) View.GONE else View.VISIBLE
        findViewById<View>(R.id.widgetControls).visibility = if (library) View.GONE else View.VISIBLE
        hostedWidgetRow.visibility = if (library) View.GONE else View.VISIBLE
        if (library) { title.text = if (search.text.isNullOrBlank()) "App Library" else "Search"; renderLibrary(); if (!reduceMotion) pageContent.animate().alpha(1f).setDuration(160L).start() else pageContent.alpha = 1f; return }
        search.visibility = View.GONE; title.text = "Home Screen" + if (page > 0) " · ${page + 1}" else ""
        val folders = readFolders()
        folders.keys.sorted().forEach { folder ->
            val members = apps.filter { folders[it.pkg] == folder }
            if (members.isNotEmpty()) pageContent.addView(folderCard(folder, members))
        }
        val homeApps = apps.filter { !folders.containsKey(it.pkg) }
        val pages = (homeApps.size + perPage - 1) / perPage
        page = page.coerceIn(0, (pages - 1).coerceAtLeast(0))
        val slice = homeApps.drop(page * perPage).take(perPage)
        val grid = android.widget.GridLayout(this).apply { columnCount = columns; useDefaultMargins = true; alignmentMode = android.widget.GridLayout.ALIGN_BOUNDS }
        slice.forEach { app -> grid.addView(iconView(app, true), android.widget.GridLayout.LayoutParams().apply { width = 0; height = dp(98); columnSpec = android.widget.GridLayout.spec(android.widget.GridLayout.UNDEFINED, 1f) }) }
        pageContent.addView(grid)
        val nav = LinearLayout(this).apply { gravity = Gravity.CENTER; orientation = LinearLayout.HORIZONTAL }
        nav.addView(Button(this).apply { text = "‹"; isEnabled = page > 0; styleControlButton(this); setOnClickListener { performHapticFeedback(android.view.HapticFeedbackConstants.CONTEXT_CLICK); page--; render() } })
        if (pages > 0) {
            val dots = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
            repeat(pages) { index -> dots.addView(TextView(this).apply {
                text = "●"; textSize = 13f; gravity = Gravity.CENTER; setTextColor(if (index == page) Color.WHITE else 0x77FFFFFF); setPadding(dp(5), dp(10), dp(5), dp(10)); setOnClickListener { performHapticFeedback(android.view.HapticFeedbackConstants.CONTEXT_CLICK); page = index; render() }
            }) }
            nav.addView(dots)
        } else nav.addView(TextView(this).apply { text = "No launchable apps"; setTextColor(Color.WHITE) })
        nav.addView(Button(this).apply { text = "›"; isEnabled = page + 1 < pages; styleControlButton(this); setOnClickListener { performHapticFeedback(android.view.HapticFeedbackConstants.CONTEXT_CLICK); page++; render() } })
        pageContent.addView(nav)
        if (!reduceMotion) pageContent.animate().alpha(1f).setDuration(160L).start() else pageContent.alpha = 1f
    }
    private fun renderLibrary() {
        val query = search.text.toString().trim()
        val items = apps.sortedBy { it.name.lowercase(Locale.getDefault()) }.filter { query.isBlank() || it.name.contains(query, true) || it.pkg.contains(query, true) }
        val headings = items.groupBy { it.name.firstOrNull()?.uppercaseChar()?.toString() ?: "#" }.toSortedMap()
        headings.forEach { (initial, list) ->
            pageContent.addView(TextView(this).apply { text = initial; textSize = 20f; setTextColor(Color.WHITE); setPadding(dp(8), dp(14), 0, dp(4)) })
            list.forEach { app -> pageContent.addView(iconView(app, false).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setOnLongClickListener { folderDialog(app); true } }) }
        }
        if (items.isEmpty()) pageContent.addView(TextView(this).apply { text = "No matching apps"; setTextColor(Color.WHITE) })
    }
    private fun iconView(app: App, home: Boolean): LinearLayout {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; setPadding(dp(3), dp(4), dp(3), dp(4)); setOnClickListener { performHapticFeedback(android.view.HapticFeedbackConstants.CONTEXT_CLICK); launch(app) }; setOnLongClickListener { performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS); folderDialog(app); true } }
        val image = ImageView(this).apply { setImageDrawable(app.icon); scaleType = ImageView.ScaleType.FIT_CENTER; background = android.graphics.drawable.GradientDrawable().apply { setColor(if (reduceTransparency) 0xff49576a.toInt() else 0x66FFFFFF); cornerRadius = dp(20).toFloat(); if (increaseContrast) setStroke(dp(2), Color.WHITE) }; clipToOutline = true }
        box.addView(image, LinearLayout.LayoutParams(dp(56), dp(56)))
        val text = TextView(this).apply { this.text = app.name; textSize = 11f; setTextColor(Color.WHITE); gravity = Gravity.CENTER; maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }
        if (home) box.addView(text)
        else box.addView(text, LinearLayout.LayoutParams(0, dp(52), 1f).apply { leftMargin = dp(14) })
        return box
    }
    private fun folderCard(name: String, members: List<App>): View = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL; setPadding(dp(12), dp(8), dp(12), dp(8)); background = android.graphics.drawable.GradientDrawable().apply { setColor(if (reduceTransparency) 0xff49576a.toInt() else 0x55FFFFFF); cornerRadius = dp(20).toFloat(); if (increaseContrast) setStroke(dp(2), Color.WHITE) }
        addView(TextView(this@LauncherActivity).apply { text = name; textSize = 15f; setTextColor(Color.WHITE) })
        val row = LinearLayout(this@LauncherActivity).apply { orientation = LinearLayout.HORIZONTAL }
        members.take(4).forEach { app -> row.addView(ImageView(this@LauncherActivity).apply { setImageDrawable(app.icon); setOnClickListener { launch(app) } }, LinearLayout.LayoutParams(dp(42), dp(42)).apply { rightMargin = dp(5) }) }
        addView(row); setOnClickListener { AlertDialog.Builder(this@LauncherActivity).setTitle(name).setItems(members.map { it.name }.toTypedArray()) { _, which -> launch(members[which]) }.setNegativeButton("Close", null).show() }
    }
    private fun folderDialog(app: App) {
        val choices = listOf("Move earlier", "Move later", "Move to / rename folder…", "Remove from folder")
        AlertDialog.Builder(this).setTitle("Organize ${app.name}").setItems(choices.toTypedArray()) { _, which ->
            when (which) {
                0 -> moveApp(app, -1)
                1 -> moveApp(app, 1)
                2 -> editFolder(app)
                3 -> { val folders = readFolders(); folders.remove(app.pkg); saveFolders(folders); render() }
            }
        }.setNegativeButton("Cancel", null).show()
    }
    private fun editFolder(app: App) {
        val input = EditText(this).apply { hint = "Folder name (blank removes from folder)" }
        val folders = readFolders(); input.setText(folders[app.pkg].orEmpty())
        AlertDialog.Builder(this).setTitle("Folder for ${app.name}").setView(input).setPositiveButton("Save") { _, _ ->
            val name = input.text.toString().trim(); if (name.isBlank()) folders.remove(app.pkg) else folders[app.pkg] = name
            saveFolders(folders); render()
        }.setNegativeButton("Cancel", null).show()
    }
    private fun moveApp(app: App, delta: Int) {
        val reordered = apps.toMutableList(); val from = reordered.indexOfFirst { it.pkg == app.pkg }
        if (from < 0) return
        val to = (from + delta).coerceIn(0, reordered.lastIndex)
        val moved = reordered.removeAt(from); reordered.add(to, moved)
        apps = reordered
        folderPrefs.edit().putString("app_order", reordered.joinToString("|") { it.pkg }).apply()
        buildDock(); render()
    }
    private fun readFolders(): MutableMap<String, String> = try { val j = JSONObject(folderPrefs.getString("folders", "{}")!!); j.keys().asSequence().associateWith { j.getString(it) }.toMutableMap() } catch (_: Exception) { mutableMapOf() }
    private fun saveFolders(folders: Map<String, String>) { val j = JSONObject(); folders.forEach { (k, v) -> j.put(k, v) }; folderPrefs.edit().putString("folders", j.toString()).apply() }
    private fun launch(app: App) { try { startActivity(packageManager.getLaunchIntentForPackage(app.pkg) ?: return) } catch (_: Exception) { Toast.makeText(this, "Unable to launch ${app.name}", Toast.LENGTH_SHORT).show() } }
    private fun styleControlButton(button: Button) {
        button.isAllCaps = false
        button.setTextColor(Color.WHITE)
        button.background = android.graphics.drawable.GradientDrawable().apply {
            setColor(0x3DFFFFFF); cornerRadius = dp(20).toFloat(); setStroke(dp(1), 0x55FFFFFF)
        }
        button.setPadding(dp(16), dp(7), dp(16), dp(7))
    }
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    override fun onDestroy() {
        handler.removeCallbacks(ticker); batteryReceiver?.let { try { unregisterReceiver(it) } catch (_: Exception) {} }; batteryReceiver = null
        try { appWidgetHost.stopListening() } catch (_: Exception) {}
        super.onDestroy()
    }
    companion object { private const val REQUEST_PICK_WIDGET = 4101; private const val REQUEST_CONFIGURE_WIDGET = 4102 }
}
