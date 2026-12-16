package com.ios27.siri

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.os.Bundle

/** Signature-protected bridge: Settings submits a transient secret to the Siri app UID. */
class SiriConfigProvider : ContentProvider() {
    override fun onCreate(): Boolean {
        context?.let { app -> runCatching { ApiKeyStore(app).migrateLegacy() } }
        return true
    }

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle {
        val app = requireNotNull(context) { "Provider has no context" }
        app.enforceCallingPermission(CONTROL_PERMISSION, "Only platform-signed Settings/SystemUI may access Siri configuration")
        val result = Bundle()
        try {
            val keys = ApiKeyStore(app)
            when (method) {
                ApiKeyStore.METHOD_SAVE -> {
                    val value = extras?.getString(ApiKeyStore.EXTRA_API_KEY).orEmpty()
                    keys.save(value)
                    result.putBoolean(ApiKeyStore.EXTRA_RESULT, true)
                }
                ApiKeyStore.METHOD_CLEAR -> {
                    keys.clear()
                    result.putBoolean(ApiKeyStore.EXTRA_RESULT, true)
                }
                ApiKeyStore.METHOD_HAS_KEY -> {
                    keys.migrateLegacy()
                    result.putBoolean(ApiKeyStore.EXTRA_RESULT, !keys.read().isNullOrBlank())
                }
                ApiKeyStore.METHOD_TEST -> {
                    keys.migrateLegacy()
                    val response = SiriAiClient(app) { SiriConfig.load(app) }.ask("Reply briefly with a connection confirmation.")
                    result.putBoolean(ApiKeyStore.EXTRA_RESULT, true)
                    result.putString("reply", response.reply)
                }
                else -> throw IllegalArgumentException("Unsupported Siri config operation")
            }
        } catch (e: Exception) {
            result.putBoolean(ApiKeyStore.EXTRA_RESULT, false)
            result.putString(ApiKeyStore.EXTRA_ERROR, e.message ?: e.javaClass.simpleName)
        }
        return result
    }

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? =
        throw UnsupportedOperationException("Siri config provider exposes call methods only")
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = throw UnsupportedOperationException("Use call(save_api_key)")
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = throw UnsupportedOperationException("Use call(clear_api_key)")
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = throw UnsupportedOperationException("Use call methods")

    companion object { const val CONTROL_PERMISSION = "com.ios27.siri.permission.CONTROL" }
}
