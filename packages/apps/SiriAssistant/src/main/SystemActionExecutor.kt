package com.ios27.siri

import android.app.AlarmClock
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.camera2.CameraManager
import android.provider.Settings
import org.json.JSONObject
import java.text.Normalizer
import java.util.Locale

/** Executes only allowlisted actions, and rechecks opt-in capabilities immediately before execution. */
class SystemActionExecutor(private val context: Context, private val capabilities: () -> SiriCapabilities) {
    fun execute(action: JSONObject): String {
        val name = action.optString("action")
        val args = action.optJSONObject("arguments") ?: JSONObject()
        val caps = capabilities()
        return when (name) {
            "flashlight" -> { require(caps.flashlight); flashlight(args.optBoolean("on", true)) }
            "open_wifi_settings" -> { require(caps.radios); openSettings(Settings.ACTION_WIFI_SETTINGS) }
            "open_bluetooth_settings" -> { require(caps.radios); openSettings(Settings.ACTION_BLUETOOTH_SETTINGS) }
            "set_alarm" -> { require(caps.alarms); setAlarm(args) }
            "set_timer" -> { require(caps.alarms); setTimer(args) }
            "open_app" -> { require(caps.openApps); openApp(args.optString("name")) }
            "search_settings" -> { require(caps.settingsSearch); searchSettings(args.optString("query")) }
            else -> "Action not supported"
        }
    }

    private fun flashlight(on: Boolean): String {
        if (context.checkSelfPermission(android.Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            return try {
                context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.parse("package:${context.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                "Grant camera access to Siri in Settings, then ask again"
            } catch (_: Exception) { "Camera permission is required to control the flashlight; grant it in Siri app permissions" }
        }
        return try {
            val camera = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
            val id = camera.cameraIdList.firstOrNull { camera.getCameraCharacteristics(it).get(android.hardware.camera2.CameraCharacteristics.FLASH_INFO_AVAILABLE) == true }
                ?: return "This device has no available flashlight"
            camera.setTorchMode(id, on); if (on) "Flashlight turned on" else "Flashlight turned off"
        } catch (e: Exception) { "Could not change flashlight: ${e.message ?: "unavailable"}" }
    }

    private fun openSettings(action: String): String = try {
        context.startActivity(Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); "Opening device settings"
    } catch (e: Exception) { "Unable to open settings: ${e.message ?: "activity unavailable"}" }

    private fun setAlarm(a: JSONObject): String {
        val hour = a.optInt("hour", -1); val minute = a.optInt("minute", -1)
        if (hour !in 0..23 || minute !in 0..59) return "Alarm time is invalid"
        val intent = Intent(AlarmClock.ACTION_SET_ALARM).putExtra(AlarmClock.EXTRA_HOUR, hour)
            .putExtra(AlarmClock.EXTRA_MINUTES, minute).putExtra(AlarmClock.EXTRA_MESSAGE, a.optString("label", "Siri alarm"))
            .putExtra(AlarmClock.EXTRA_SKIP_UI, false).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return startAction(intent, "Opening alarm confirmation")
    }

    private fun setTimer(a: JSONObject): String {
        val seconds = a.optInt("seconds", -1)
        if (seconds !in 1..86400) return "Timer duration must be between 1 second and 24 hours"
        val intent = Intent(AlarmClock.ACTION_SET_TIMER).putExtra(AlarmClock.EXTRA_LENGTH, seconds)
            .putExtra(AlarmClock.EXTRA_MESSAGE, a.optString("label", "Siri timer"))
            .putExtra(AlarmClock.EXTRA_SKIP_UI, false).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return startAction(intent, "Opening timer confirmation")
    }

    private fun openApp(name: String): String {
        if (name.isBlank()) return "Tell me which app to open"
        val pm = context.packageManager
        val matches = try { pm.getInstalledApplications(PackageManager.ApplicationInfoFlags.of(0)) } catch (_: NoSuchMethodError) {
            @Suppress("DEPRECATION") pm.getInstalledApplications(0)
        }.filter { pm.getLaunchIntentForPackage(it.packageName) != null }
            .map { it to pm.getApplicationLabel(it).toString() }
        val needle = normalize(name)
        val match = matches.firstOrNull { normalize(it.second) == needle }
            ?: matches.firstOrNull { normalize(it.second).contains(needle) }
            ?: return "No installed app named '$name' was found"
        return try {
            context.startActivity(pm.getLaunchIntentForPackage(match.first.packageName)!!.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            "Opening ${match.second}"
        } catch (e: Exception) { "Unable to open ${match.second}: ${e.message ?: "launch failed"}" }
    }

    private fun searchSettings(query: String): String {
        if (query.isBlank()) return "Tell me what setting to search for"
        val intent = Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            .putExtra("query", query).putExtra("android.provider.extra.SETTINGS_SEARCH_QUERY", query)
        return startAction(intent, "Opening Settings for: $query")
    }

    private fun startAction(intent: Intent, success: String): String = try {
        if (intent.resolveActivity(context.packageManager) == null) "No compatible system app is available"
        else { context.startActivity(intent); success }
    } catch (e: Exception) { "Unable to perform action: ${e.message ?: "not permitted"}" }

    private fun normalize(value: String): String = Normalizer.normalize(value, Normalizer.Form.NFD)
        .replace("\\p{M}+".toRegex(), "").lowercase(Locale.ROOT).trim()
}
