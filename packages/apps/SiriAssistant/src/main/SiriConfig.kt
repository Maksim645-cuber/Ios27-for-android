package com.ios27.siri

import android.content.Context
import android.content.SharedPreferences

enum class Provider { OPENAI_COMPATIBLE, GEMINI, OLLAMA }
data class SiriCapabilities(val radios: Boolean = false, val flashlight: Boolean = false,
    val alarms: Boolean = false, val openApps: Boolean = false, val settingsSearch: Boolean = false,
    val screenContext: Boolean = false)
data class SiriConfig(val enabled: Boolean = false, val wakeWord: Boolean = false,
    val sideButton: Boolean = true, val provider: Provider = Provider.OPENAI_COMPATIBLE,
    val baseUrl: String = "https://api.openai.com/v1", val model: String = "gpt-4o-mini",
    val capabilities: SiriCapabilities = SiriCapabilities(), val historyEnabled: Boolean = false,
    val ttsEnabled: Boolean = true, val ttsEngine: String = "system", val ttsLanguage: String = "system",
    val ttsRate: Float = 1.0f, val ttsPitch: Float = 1.0f) {
    companion object {
        const val PREFS = "ios27_siri"
        fun load(context: Context): SiriConfig {
            ApiKeyStore(context).migrateLegacy()
            val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val encoded = android.provider.Settings.Secure.getString(context.contentResolver, "ios27_siri_config")
            if (encoded.isNullOrBlank()) return from(p)
            return try {
                val j = org.json.JSONObject(encoded)
                val provider = try { Provider.valueOf(j.optString("provider")) } catch (_: Exception) { Provider.OPENAI_COMPATIBLE }
                SiriConfig(j.optBoolean("enabled"), j.optBoolean("wake_word"), j.optBoolean("side_button", true), provider,
                    j.optString("base_url", "https://api.openai.com/v1"), j.optString("model", "gpt-4o-mini"),
                    SiriCapabilities(j.optBoolean("cap_radios"), j.optBoolean("cap_flashlight"), j.optBoolean("cap_alarms"),
                        j.optBoolean("cap_open_apps"), j.optBoolean("cap_settings_search"), j.optBoolean("cap_screen_context")), j.optBoolean("history"),
                    j.optBoolean("tts_enabled", true), j.optString("tts_engine", "system"), j.optString("tts_language", "system"),
                    j.optDouble("tts_rate", 1.0).toFloat().coerceIn(0.5f, 2.0f), j.optDouble("tts_pitch", 1.0).toFloat().coerceIn(0.5f, 2.0f))
            } catch (_: Exception) { from(p) }
        }
        fun from(p: SharedPreferences): SiriConfig {
            val provider = try { Provider.valueOf(p.getString("provider", Provider.OPENAI_COMPATIBLE.name)!!) } catch (_: Exception) { Provider.OPENAI_COMPATIBLE }
            return SiriConfig(p.getBoolean("enabled", false), p.getBoolean("wake_word", false), p.getBoolean("side_button", true), provider,
                p.getString("base_url", "https://api.openai.com/v1")!!,
                p.getString("model", "gpt-4o-mini")!!, SiriCapabilities(p.getBoolean("cap_radios", false), p.getBoolean("cap_flashlight", false),
                    p.getBoolean("cap_alarms", false), p.getBoolean("cap_open_apps", false), p.getBoolean("cap_settings_search", false), p.getBoolean("cap_screen_context", false)),
                    p.getBoolean("history", false), p.getBoolean("tts_enabled", true), p.getString("tts_engine", "system")!!,
                    p.getString("tts_language", "system")!!, p.getString("tts_rate", "1.0")!!.toFloatOrNull()?.coerceIn(0.5f, 2.0f) ?: 1.0f,
                    p.getString("tts_pitch", "1.0")!!.toFloatOrNull()?.coerceIn(0.5f, 2.0f) ?: 1.0f)
        }
    }
}
