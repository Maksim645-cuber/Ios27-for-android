package com.ios27.appstore

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.BitmapFactory
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.*
import java.net.URL
import java.util.concurrent.Executors

class StoreActivity : Activity() {
    private lateinit var content: LinearLayout
    private lateinit var title: TextView
    private lateinit var search: EditText
    private lateinit var progress: ProgressBar
    private lateinit var message: TextView
    private var catalog: StoreCatalog? = null
    private var pendingInstallButton: Button? = null
    private var tab = "Today"
    private val uiPreferences by lazy { try { org.json.JSONObject(Settings.Secure.getString(contentResolver, "ios27_ui_preferences") ?: "{}") } catch (_: Exception) { org.json.JSONObject() } }
    private val reduceMotion get() = uiPreferences.optBoolean("reduce_motion", false)
    private val reduceTransparency get() = uiPreferences.optBoolean("reduce_transparency", false)
    private val increaseContrast get() = uiPreferences.optBoolean("increase_contrast", false)
    private val io = Executors.newSingleThreadExecutor()
    private val updates = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val status = intent?.getIntExtra("status", -1) ?: -1
            val msg = intent?.getStringExtra("message") ?: "Install status $status"
            message.text = msg
            if (status == android.content.pm.PackageInstaller.STATUS_SUCCESS) {
                message.setTextColor(getColor(R.color.store_accent))
                pendingInstallButton?.apply { isEnabled = true; text = "Installed" }
                pendingInstallButton = null
                performHapticFeedback(android.view.HapticFeedbackConstants.CONFIRM)
                reload()
            } else if (status != android.content.pm.PackageInstaller.STATUS_PENDING_USER_ACTION) {
                message.setTextColor(0xffc0392b.toInt())
                pendingInstallButton?.apply { isEnabled = true; text = "Retry" }
                pendingInstallButton = null
                performHapticFeedback(android.view.HapticFeedbackConstants.REJECT)
            }
            if (status == android.content.pm.PackageInstaller.STATUS_PENDING_USER_ACTION) {
                @Suppress("DEPRECATION") val confirmation = intent?.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
                if (confirmation != null) try { startActivity(confirmation) } catch (_: Exception) { message.text = "Installation requires confirmation: $msg" }
            }
        }
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState); setContentView(R.layout.activity_store)
        content = findViewById(R.id.storeContent); title = findViewById(R.id.storeTitle)
        search = findViewById(R.id.storeSearch); progress = findViewById(R.id.storeProgress); message = findViewById(R.id.storeMessage)
        val filter = IntentFilter(StoreInstallReceiver.ACTION_RESULT)
        registerUpdatesReceiver(filter)
        buildTabs(); search.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { if (tab == "Search") render() }
            override fun afterTextChanged(s: android.text.Editable?) {}
        })
        reload()
    }
    @Suppress("DEPRECATION")
    private fun registerUpdatesReceiver(filter: IntentFilter) {
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(updates, filter, RECEIVER_NOT_EXPORTED) else registerReceiver(updates, filter)
    }
    private fun buildTabs() {
        val tabs: LinearLayout = findViewById(R.id.storeTabs)
        tabs.removeAllViews()
        listOf("Today", "Games", "Apps", "Search").forEach { label ->
            val b = Button(this).apply {
                text = label; isAllCaps = false; minHeight = dp(44)
                setTextColor(if (label == tab) getColor(R.color.store_accent) else getColor(R.color.store_text_secondary))
                setOnClickListener {
                    performHapticFeedback(android.view.HapticFeedbackConstants.CONTEXT_CLICK)
                    tab = label
                    search.visibility = if (label == "Search") View.VISIBLE else View.GONE
                    title.text = label
                    buildTabs()
                    if (reduceMotion) render() else content.animate().alpha(0.75f).setDuration(70L).withEndAction { render(); content.animate().alpha(1f).setDuration(140L).start() }.start()
                }
            }
            tabs.addView(b, LinearLayout.LayoutParams(0, dp(48), 1f))
        }
    }
    private fun reload() {
        val url = Settings.Secure.getString(contentResolver, STORE_URL_KEY)?.trim().orEmpty()
        if (url.isBlank()) { message.text = "Set a signed HTTPS manifest URL in Settings → App Store."; return }
        progress.visibility = View.VISIBLE
        io.execute { try { val result = StoreRepository(this, url).fetchCatalog(); runOnUiThread { catalog = result; progress.visibility = View.GONE; render() } }
            catch (e: Exception) { runOnUiThread { progress.visibility = View.GONE; message.text = "Could not load verified catalog: ${e.message ?: "network error"}" } } }
    }
    private fun render() {
        content.removeAllViews(); val data = catalog ?: return
        val filtered = when (tab) {
            "Today" -> data.apps.filter { it.id in data.featuredToday }
            "Games" -> data.apps.filter { it.id in data.featuredGames || it.category.contains("game", true) }
            "Search" -> { val q = search.text.toString().trim(); if (q.isBlank()) emptyList() else data.apps.filter { it.name.contains(q, true) || it.category.contains(q, true) || it.developer.contains(q, true) } }
            else -> data.apps
        }
        if (filtered.isEmpty()) addText(if (tab == "Search") "Enter a search term. Results come from the verified catalog." else "No verified listings in this section.", 15, Color.DKGRAY)
        filtered.forEach { app -> content.addView(listingCard(app)) }
    }
    private fun listingCard(app: StoreListing): View {
        val card = verticalCard(); val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val icon = ImageView(this).apply { contentDescription = "${app.name} icon"; background = android.graphics.drawable.GradientDrawable().apply { setColor(0xffeef2f8.toInt()); cornerRadius = dp(14).toFloat() }; clipToOutline = true }
        row.addView(icon, LinearLayout.LayoutParams(dp(64), dp(64))); loadImage(app.iconUrl, icon)
        val text = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), 0, 0, 0) }
        text.addView(label(app.name, 20, true)); text.addView(label("${app.developer} · ${app.category}", 13, false)); text.addView(label("★ ${app.rating}  ·  ${app.privacy}", 12, false))
        row.addView(text, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)); card.addView(row)
        card.addView(label(app.description, 14, false))
        val installed = installedVersionCode(app.id)
        val latest = app.releases.firstOrNull()
        val updateAvailable = installed != null && latest != null && latest.versionCode > installed
        val button = Button(this).apply {
            isAllCaps = false
            text = when { updateAvailable -> "Update"; installed != null -> "Open"; else -> "Get" }
            setOnClickListener {
                performHapticFeedback(android.view.HapticFeedbackConstants.CONTEXT_CLICK)
                if (installed != null && !updateAvailable) openApp(app.id) else showDetail(app)
            }
        }
        card.addView(button); card.setOnClickListener { showDetail(app) }; return card
    }
    private fun showDetail(app: StoreListing) {
        content.removeAllViews(); title.text = app.name
        content.addView(label("${app.developer} · ${app.category} · ★ ${app.rating}", 16, false))
        content.addView(label(app.description, 16, false)); content.addView(label("Screenshots", 18, true))
        val strip = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        app.screenshots.forEach { uri -> val image = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP }; strip.addView(image, LinearLayout.LayoutParams(dp(210), dp(370)).apply { rightMargin = dp(10) }); loadImage(uri, image) }
        val horizontal = HorizontalScrollView(this).apply { addView(strip) }; content.addView(horizontal)
        app.releases.forEach { release -> content.addView(label("Version ${release.versionName} · ${release.sizeBytes} bytes\n${release.whatsNew}", 14, false)) }
        val latest = app.releases.firstOrNull()
        if (latest != null) {
            val installed = installedVersionCode(app.id)
            val updateAvailable = installed != null && latest.versionCode > installed
            content.addView(Button(this).apply {
                isAllCaps = false
                text = when { updateAvailable -> "Update to ${latest.versionName}"; installed != null -> "Open"; else -> "Get ${latest.versionName}" }
                setOnClickListener {
                    performHapticFeedback(android.view.HapticFeedbackConstants.CONTEXT_CLICK)
                    if (installed != null && !updateAvailable) openApp(app.id) else install(app, latest, this)
                }
            })
        }
        content.addView(Button(this).apply { text = "Back to $tab"; setOnClickListener { title.text = tab; render() } })
    }
    private fun install(app: StoreListing, release: StoreRelease, button: Button) {
        pendingInstallButton = button
        button.isEnabled = false; button.text = "Downloading…"; progress.visibility = View.VISIBLE
        io.execute { try {
            val repo = StoreRepository(this, Settings.Secure.getString(contentResolver, STORE_URL_KEY).orEmpty())
            val apk = repo.download(release) { pct -> runOnUiThread { button.text = "Downloading $pct%" } }
            runOnUiThread { button.text = "Installing…"; StoreInstaller(this).install(app.id, apk); progress.visibility = View.GONE; message.text = "Install session submitted" }
        } catch (e: Exception) { runOnUiThread { pendingInstallButton = null; button.isEnabled = true; button.text = "Retry"; progress.visibility = View.GONE; message.text = "Install failed: ${e.message ?: "unknown error"}" } } }
    }
    private fun installedVersionCode(pkg: String): Long? = try { packageManager.getPackageInfo(pkg, 0).longVersionCode } catch (_: Exception) { null }
    private fun isInstalled(pkg: String) = installedVersionCode(pkg) != null
    private fun openApp(pkg: String) { packageManager.getLaunchIntentForPackage(pkg)?.let { startActivity(it) } ?: run { message.text = "This app has no launchable activity" } }
    private fun loadImage(url: String, target: ImageView) {
        if (!url.startsWith("https://", true)) return
        io.execute { try { val bitmap = URL(url).openStream().use { BitmapFactory.decodeStream(it) }; runOnUiThread { target.setImageBitmap(bitmap) } } catch (_: Exception) {} }
    }
    private fun verticalCard() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(16), dp(16), dp(14))
        background = android.graphics.drawable.GradientDrawable().apply {
            setColor(if (reduceTransparency) getColor(R.color.store_surface) else 0xf5ffffff.toInt()); cornerRadius = dp(20).toFloat()
            setStroke(dp(if (increaseContrast) 2 else 1), if (increaseContrast) 0xff5f636d.toInt() else 0x14000000)
        }
        elevation = if (reduceTransparency) 0f else dp(1).toFloat()
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(14) }
    }
    private fun label(s: String, size: Int, bold: Boolean) = TextView(this).apply { text = s; textSize = size.toFloat(); setTextColor(Color.rgb(25, 25, 30)); if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD); setPadding(0, dp(5), 0, dp(5)) }
    private fun addText(s: String, size: Int, color: Int) { content.addView(TextView(this).apply { text = s; textSize = size.toFloat(); setTextColor(color); setPadding(dp(8), dp(16), dp(8), dp(16)) }) }
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    override fun onDestroy() { try { unregisterReceiver(updates) } catch (_: Exception) {}; io.shutdownNow(); super.onDestroy() }
    companion object { const val STORE_URL_KEY = "ios27_store_manifest_url" }
}
EOF
