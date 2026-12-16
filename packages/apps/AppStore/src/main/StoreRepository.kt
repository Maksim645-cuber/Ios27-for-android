package com.ios27.appstore

import android.content.Context
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.security.KeyFactory
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import java.security.MessageDigest
import android.util.Base64
import java.io.File
import java.io.FileOutputStream
import java.util.Locale

 data class StoreRelease(val versionName: String, val versionCode: Long, val apkUrl: String,
                         val sha256: String, val sizeBytes: Long, val whatsNew: String)
data class StoreListing(val id: String, val name: String, val developer: String, val category: String,
                        val description: String, val iconUrl: String, val screenshots: List<String>,
                        val rating: Double, val privacy: String, val releases: List<StoreRelease>)
data class StoreCatalog(val apps: List<StoreListing>, val featuredToday: Set<String>, val featuredGames: Set<String>)

class StoreRepository(private val context: Context, private val manifestUrl: String) {
    private fun get(url: String): ByteArray {
        require(url.startsWith("https://", true)) { "Store resources must use HTTPS" }
        val c = URL(url).openConnection() as HttpURLConnection
        try { c.connectTimeout = 15000; c.readTimeout = 30000; c.setRequestProperty("Accept", "application/json, application/octet-stream")
            if (c.responseCode !in 200..299) throw IllegalStateException("Store HTTP ${c.responseCode}")
            return c.inputStream.use { it.readBytes() }
        } finally { c.disconnect() }
    }
    fun fetchCatalog(): StoreCatalog {
        val bytes = get(manifestUrl); val signature = get("$manifestUrl.sig")
        verify(bytes, signature)
        val root = JSONObject(String(bytes, Charsets.UTF_8)); require(root.optInt("version") == 1) { "Unsupported store manifest version" }
        val generated = root.optString("generatedAt")
        val prefs = context.getSharedPreferences("store_state", Context.MODE_PRIVATE)
        val old = prefs.getString("generatedAt", "") ?: ""
        require(generated.isNotBlank() && generated >= old) { "Manifest is older than the previously accepted version" }
        val array = root.getJSONArray("apps")
        val apps = (0 until array.length()).map { i ->
            val a = array.getJSONObject(i); val versions = a.getJSONArray("versions")
            val releases = (0 until versions.length()).map { j ->
                val v = versions.getJSONObject(j)
                val splitArray = v.optJSONArray("splits")
                require(splitArray == null || splitArray.length() == 0) { "Split APK release is not supported by this single-APK installer" }
                StoreRelease(v.getString("versionName"), v.getLong("versionCode"), v.getString("apk"),
                    v.getString("sha256").lowercase(Locale.ROOT), v.optLong("sizeBytes", -1), v.optString("whatsNew"))
            }
            StoreListing(a.getString("id"), a.getString("name"), a.optString("developer"), a.optString("category"),
                a.optString("description"), a.optString("icon"), a.optJSONArray("screenshots")?.let { s -> (0 until s.length()).map(s::getString) } ?: emptyList(),
                a.optDouble("rating", 0.0), a.optString("privacyLabel"), releases.sortedByDescending { it.versionCode })
        }
        prefs.edit().putString("generatedAt", generated).apply()
        val featured = root.optJSONObject("featured") ?: JSONObject()
        fun ids(key: String) = featured.optJSONArray(key)?.let { (0 until it.length()).map(it::getString).toSet() } ?: emptySet()
        return StoreCatalog(apps, ids("today"), ids("games"))
    }
    private fun verify(data: ByteArray, sig: ByteArray) {
        val encoded = context.getString(R.string.store_ed25519_public_key).trim()
        require(encoded.isNotEmpty()) { "Store public key is not configured in res/values/strings.xml" }
        val der = Base64.decode(encoded, Base64.DEFAULT)
        val publicKey = KeyFactory.getInstance("Ed25519").generatePublic(X509EncodedKeySpec(der))
        check(Signature.getInstance("Ed25519").run { initVerify(publicKey); update(data); verify(sig) }) { "Manifest signature invalid" }
    }
    fun download(release: StoreRelease, progress: (Int) -> Unit): File {
        require(release.apkUrl.startsWith("https://", true)) { "APK must be hosted over HTTPS" }
        val c = URL(release.apkUrl).openConnection() as HttpURLConnection
        val out = File(context.cacheDir, "${release.sha256}.apk")
        try {
            c.connectTimeout = 15000; c.readTimeout = 60000
            if (c.responseCode !in 200..299) throw IllegalStateException("APK download HTTP ${c.responseCode}")
            val digest = MessageDigest.getInstance("SHA-256")
            c.inputStream.use { input -> FileOutputStream(out).use { output ->
                val buf = ByteArray(32768); var count: Long = 0; val total = if (release.sizeBytes > 0) release.sizeBytes else c.contentLengthLong
                while (true) { val n = input.read(buf); if (n < 0) break; output.write(buf, 0, n); digest.update(buf, 0, n); count += n
                    if (total > 0) progress(((count * 100 / total).toInt()).coerceIn(0, 100)) }
            } }
            val hash = digest.digest().joinToString("") { "%02x".format(it) }
            check(hash.equals(release.sha256, true)) { out.delete(); "APK SHA-256 does not match signed manifest" }
            if (release.sizeBytes > 0) check(out.length() == release.sizeBytes) { out.delete(); "APK size mismatch" }
            return out
        } finally { c.disconnect() }
    }
}
