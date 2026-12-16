package com.ios27.siri

/** Fail-closed tool gate; actions must be revalidated by privileged service at execution time. */
class ToolPolicy(private val capabilities: SiriCapabilities) {
    fun allowed(name: String): Boolean = when (name) {
        "toggle_wifi", "toggle_bluetooth" -> capabilities.radios
        "toggle_flashlight" -> capabilities.flashlight
        "set_alarm", "set_timer" -> capabilities.alarms
        "open_app" -> capabilities.openApps
        "search_settings" -> capabilities.settingsSearch
        "read_screen_context" -> capabilities.screenContext
        else -> false
    }
}
