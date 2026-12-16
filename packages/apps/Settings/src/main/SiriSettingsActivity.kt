package com.ios27.settings

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.graphics.Color
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import com.ios27.siri.ApiKeyStore
import com.ios27.siri.Provider
import com.ios27.siri.SiriConfig

/** Standalone Siri & Intelligence screen, designed to embed in the Settings navigation. */
class SiriSettingsActivity : Activity() {
    private lateinit var prefs: android.content.SharedPreferences
    private lateinit var root: LinearLayout
    private val fields = mutableMapOf<String, EditText>()
    private val toggles = mutableMapOf<String, Switch>()
    private lateinit var provider: Spinner
    private var legacyApiKeyPending = false
    private var darkMode = false
    private var highContrast = false
    private val pageColor get() = if (darkMode) Color.rgb(12, 12, 14) else Color.rgb(242, 242, 247)
    private val surfaceColor get() = if (darkMode) Color.rgb(28, 28, 30) else Color.WHITE
    private val primaryColor get() = if (darkMode) Color.WHITE else Color.rgb(28, 28, 32)
    private val secondaryColor get() = if (darkMode) Color.rgb(185, 185, 192) else Color.DKGRAY

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = getSharedPreferences(SiriConfig.PREFS, MODE_PRIVATE)
        legacyApiKeyPending = migrateLegacyApiKey()
        darkMode = getSharedPreferences("ios27_settings", MODE_PRIVATE).getBoolean("dark_appearance", false)
        highContrast = try { org.json.JSONObject(Settings.Secure.getString(contentResolver, "ios27_ui_preferences") ?: "{}").optBoolean("increase_contrast", false) } catch (_: Exception) { false }
        val scroll = ScrollView(this).apply { setBackgroundColor(pageColor); clipToPadding = false; setPadding(dp(16), dp(18), dp(16), dp(32)) }
        root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(root); setContentView(scroll)
        text("‹ Settings", 17, Color.rgb(0, 122, 255)).setOnClickListener { finish() }
        text("Siri & Intelligence", 32, primaryColor, true)
        text("Configure your assistant, AI provider, and allowed device actions.", 14, secondaryColor)
        group("ASSISTANT") {
            toggle("Siri", "enabled", false)
            toggle("Listen for Hey Siri while assistant is open", "wake_word", false)
            text("Wake phrase detection uses the installed Android speech-recognition service while the Siri overlay is active; it is not an always-on boot listener.", 12, secondaryColor)
            toggle("Side button trigger", "side_button", true)
            toggle("Spoken responses", "tts_enabled", true)
            card.addView(label("Speech engine: Android system TTS"))
            field("Voice language (system or BCP-47)", "tts_language", "system")
            field("Speech rate (0.5–2.0)", "tts_rate", "1.0")
            field("Voice pitch (0.5–2.0)", "tts_pitch", "1.0")
            button("Show Siri overlay") { launchAssistant() }
        }
        group("AI BACKEND") {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            row.addView(label("Provider"), LinearLayout.LayoutParams(0, dp(54), 1f))
            provider = Spinner(this).apply { adapter = ArrayAdapter(this@SiriSettingsActivity, android.R.layout.simple_spinner_dropdown_item, listOf("OpenAI-compatible", "Gemini", "Ollama")) }
            row.addView(provider, LinearLayout.LayoutParams(dp(180), dp(54))); card.addView(row)
            field("Base URL", "base_url", "https://api.openai.com/v1")
            field("API key", "api_key", "", secret = true)
            button("Encrypt and save API key") { saveApiKey() }
            button("Clear API key and rotate encryption key") { clearApiKey() }
            field("Model", "model", "gpt-4o-mini")
            button("Test connection") { testConnection() }
        }
        group("SYSTEM ACTION PERMISSIONS") {
            toggle("Open Wi-Fi / Bluetooth settings", "cap_radios", false)
            toggle("Control flashlight", "cap_flashlight", false)
            toggle("Set alarms and timers", "cap_alarms", false)
            toggle("Open installed apps", "cap_open_apps", false)
            toggle("Search Settings", "cap_settings_search", false)
            toggle("Read screen context (not available in this build)", "cap_screen_context", false)
        }
        group("PRIVACY") { toggle("Conversation history", "history", false); button("Clear stored conversation history") { prefs.edit().remove("conversation_history").apply(); toast("History cleared") } }
        button("Save changes") { save(); toast("Siri settings saved") }
        loadValues()
    }

    private lateinit var card: LinearLayout
    private fun group(title: String, body: SiriSettingsActivity.() -> Unit) {
        text(title, 12, secondaryColor, true)
        card = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(14), dp(6), dp(14), dp(6)); background = android.graphics.drawable.GradientDrawable().apply {
                setColor(surfaceColor); cornerRadius = dp(16).toFloat()
                if (highContrast) setStroke(dp(1), if (darkMode) Color.WHITE else 0xff45454d.toInt())
            } }
        root.addView(card, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(22) })
        body()
    }
    private fun toggle(title: String, key: String, default: Boolean) {
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        row.addView(label(title), LinearLayout.LayoutParams(0, dp(52), 1f))
        val sw = Switch(this).apply { isChecked = prefs.getBoolean(key, default); setOnCheckedChangeListener { _, _ -> save() } }
        toggles[key] = sw; row.addView(sw); card.addView(row)
    }
    private fun field(title: String, key: String, default: String, secret: Boolean = false) {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(7), 0, dp(7)) }
        box.addView(label(title))
        val edit = EditText(this).apply {
            setSingleLine(true); textSize = 15f; setTextColor(primaryColor); setHintTextColor(secondaryColor)
            setText(if (key == "api_key") "" else prefs.getString(key, default))
            if (secret) inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
            if (key == "tts_rate" || key == "tts_pitch") inputType = android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL
        }
        fields[key] = edit
        if (key != "api_key") edit.addTextChangedListener(after = { save() })
        box.addView(edit); card.addView(box)
    }
    private fun loadValues() {
        fields.forEach { (k, v) -> if (k != "api_key") v.setText(prefs.getString(k, if (k == "model") "gpt-4o-mini" else "")) }
        val providerName = prefs.getString("provider", Provider.OPENAI_COMPATIBLE.name)
        provider.setSelection(when (providerName) { Provider.GEMINI.name -> 1; Provider.OLLAMA.name -> 2; else -> 0 })
        provider.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onNothingSelected(parent: android.widget.AdapterView<*>?) {}
            override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: View?, position: Int, id: Long) {
                val base = fields["base_url"]?.text?.toString().orEmpty()
                if (base.isBlank() || base == "https://api.openai.com/v1" || base == "https://generativelanguage.googleapis.com" || base == "http://127.0.0.1:11434") {
                    fields["base_url"]?.setText(when (position) { 1 -> "https://generativelanguage.googleapis.com"; 2 -> "http://127.0.0.1:11434"; else -> "https://api.openai.com/v1" })
                }
                save()
            }
        }
    }
    private fun save() {
        if (!::prefs.isInitialized || legacyApiKeyPending) return
        val providerName = when (if (::provider.isInitialized) provider.selectedItemPosition else 0) { 1 -> Provider.GEMINI.name; 2 -> Provider.OLLAMA.name; else -> Provider.OPENAI_COMPATIBLE.name }
        prefs.edit().putString("provider", providerName).apply {
            fields.filterKeys { it != "api_key" }.forEach { (key, value) -> putString(key, value.text.toString().trim()) }
            remove("api_key")
            toggles.forEach { (key, value) -> putBoolean(key, value.isChecked) }
        }.apply()
        val configJson = org.json.JSONObject().put("enabled", prefs.getBoolean("enabled", false))
            .put("wake_word", prefs.getBoolean("wake_word", false)).put("side_button", prefs.getBoolean("side_button", true))
            .put("provider", providerName).put("base_url", prefs.getString("base_url", ""))
            .put("model", prefs.getString("model", ""))
            .put("cap_radios", prefs.getBoolean("cap_radios", false)).put("cap_flashlight", prefs.getBoolean("cap_flashlight", false))
            .put("cap_alarms", prefs.getBoolean("cap_alarms", false)).put("cap_open_apps", prefs.getBoolean("cap_open_apps", false))
            .put("cap_settings_search", prefs.getBoolean("cap_settings_search", false)).put("cap_screen_context", prefs.getBoolean("cap_screen_context", false))
            .put("history", prefs.getBoolean("history", false))
            .put("tts_enabled", prefs.getBoolean("tts_enabled", true)).put("tts_engine", "system")
            .put("tts_language", prefs.getString("tts_language", "system"))
            .put("tts_rate", prefs.getString("tts_rate", "1.0")?.toFloatOrNull()?.coerceIn(0.5f, 2.0f) ?: 1.0f)
            .put("tts_pitch", prefs.getString("tts_pitch", "1.0")?.toFloatOrNull()?.coerceIn(0.5f, 2.0f) ?: 1.0f).toString()
        Settings.Secure.putString(contentResolver, SECURE_CONFIG_KEY, configJson)
        sendBroadcast(Intent(ACTION_CONFIG_CHANGED).setPackage("com.ios27.siri"), "com.ios27.siri.permission.CONTROL")
    }
    private fun launchAssistant() {
        save()
        if (!prefs.getBoolean("enabled", false)) { toast("Turn Siri on first"); return }
        val intent = Intent().setComponent(android.content.ComponentName("com.ios27.siri", "com.ios27.siri.SiriPermissionActivity"))
        startActivity(intent)
    }
    private fun migrateLegacyApiKey(): Boolean {
        val prefs = getSharedPreferences(SiriConfig.PREFS, MODE_PRIVATE)
        val secureJson = try { org.json.JSONObject(Settings.Secure.getString(contentResolver, SECURE_CONFIG_KEY) ?: "{}") } catch (_: Exception) { org.json.JSONObject() }
        val legacy = prefs.getString("api_key", null)?.takeIf { it.isNotBlank() }
            ?: secureJson.optString("api_key").takeIf { it.isNotBlank() } ?: return false
        return try {
            val extras = Bundle().apply { putString(ApiKeyStore.EXTRA_API_KEY, legacy) }
            val result = contentResolver.call(android.net.Uri.parse(ApiKeyStore.URI), ApiKeyStore.METHOD_SAVE, null, extras)
            if (result?.getBoolean(ApiKeyStore.EXTRA_RESULT) != true) {
                toast("Legacy API key migration failed; the old value was retained: ${result?.getString(ApiKeyStore.EXTRA_ERROR) ?: "Siri service unavailable"}")
                return true
            }
            val localRemoved = prefs.edit().remove("api_key").commit()
            secureJson.remove("api_key")
            val secureRemoved = Settings.Secure.putString(contentResolver, SECURE_CONFIG_KEY, secureJson.toString())
            if (!localRemoved || !secureRemoved) throw IllegalStateException("Legacy secret cleanup did not complete")
            false
        } catch (e: Exception) { toast("Legacy key migration/cleanup incomplete; any uncleared legacy value remains: ${e.message ?: "Siri unavailable"}"); true }
    }

    private fun saveApiKey() {
        if (legacyApiKeyPending) { toast("Resolve legacy key migration before replacing it"); return }
        val value = fields["api_key"]?.text?.toString().orEmpty().trim()
        if (value.isBlank()) { toast("Enter an API key or clear the current key"); return }
        save()
        Thread {
            try {
                val extras = Bundle().apply { putString(ApiKeyStore.EXTRA_API_KEY, value) }
                val result = contentResolver.call(android.net.Uri.parse(ApiKeyStore.URI), ApiKeyStore.METHOD_SAVE, null, extras)
                runOnUiThread { if (result?.getBoolean(ApiKeyStore.EXTRA_RESULT) == true) { fields["api_key"]?.setText(""); toast("API key encrypted and saved") } else toast(result?.getString(ApiKeyStore.EXTRA_ERROR) ?: "Could not save key") }
            } catch (e: Exception) { runOnUiThread { toast("Could not save key: ${e.message ?: "Siri unavailable"}") } }
        }.start()
    }

    private fun clearApiKey() {
        Thread {
            try {
                val result = contentResolver.call(android.net.Uri.parse(ApiKeyStore.URI), ApiKeyStore.METHOD_CLEAR, null, null)
                if (result?.getBoolean(ApiKeyStore.EXTRA_RESULT) != true) {
                    runOnUiThread { toast(result?.getString(ApiKeyStore.EXTRA_ERROR) ?: "Could not clear key") }
                    return@Thread
                }
                check(prefs.edit().remove("api_key").commit()) { "Could not remove legacy preference value" }
                val secureJson = try { org.json.JSONObject(Settings.Secure.getString(contentResolver, SECURE_CONFIG_KEY) ?: "{}") }
                    catch (_: Exception) { throw IllegalStateException("Could not safely inspect legacy Secure configuration") }
                if (secureJson.has("api_key")) {
                    secureJson.remove("api_key")
                    check(Settings.Secure.putString(contentResolver, SECURE_CONFIG_KEY, secureJson.toString())) {
                        "Could not remove legacy Secure configuration value"
                    }
                }
                runOnUiThread { fields["api_key"]?.setText(""); legacyApiKeyPending = false; toast("Key cleared, legacy values removed, and encryption key rotated") }
            } catch (e: Exception) {
                runOnUiThread { toast("Encrypted key was cleared, but legacy cleanup needs attention: ${e.message ?: "cleanup failed"}") }
            }
        }.start()
    }

    private fun testConnection() {
        save()
        Thread {
            try {
                val result = contentResolver.call(android.net.Uri.parse(ApiKeyStore.URI), ApiKeyStore.METHOD_TEST, null, null)
                runOnUiThread { if (result?.getBoolean(ApiKeyStore.EXTRA_RESULT) == true) toast("AI backend connection succeeded") else toast("Connection failed: ${result?.getString(ApiKeyStore.EXTRA_ERROR) ?: "Siri unavailable"}") }
            } catch (e: Exception) { runOnUiThread { toast("Connection failed: ${e.message ?: "Siri unavailable"}") } }
        }.start()
    }
    private fun label(value: String) = TextView(this).apply { text = value; textSize = 16f; setTextColor(primaryColor); gravity = Gravity.CENTER_VERTICAL }
    private fun text(value: String, size: Int, color: Int, bold: Boolean = false) = TextView(this).apply { text = value; textSize = size.toFloat(); setTextColor(color); if (bold) typeface = Typeface.DEFAULT_BOLD; setPadding(0, dp(9), 0, dp(9)); root.addView(this) }
    private fun button(title: String, action: () -> Unit) { val v = TextView(this).apply { text = title; textSize = 16f; setTextColor(Color.rgb(0, 122, 255)); gravity = Gravity.CENTER; setPadding(0, dp(15), 0, dp(15)); setOnClickListener { action() } }; card.addView(v) }
    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    private fun dp(n: Int) = (n * resources.displayMetrics.density).toInt()
    companion object { const val ACTION_CONFIG_CHANGED = "com.ios27.siri.CONFIG_CHANGED"; const val SECURE_CONFIG_KEY = "ios27_siri_config" }
}

private fun EditText.addTextChangedListener(after: () -> Unit) {
    addTextChangedListener(object : android.text.TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, afterCount: Int) {}
        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { after() }
        override fun afterTextChanged(s: android.text.Editable?) {}
    })
}
