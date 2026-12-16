package com.ios27.siri

import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.Executors

/** Blocking HTTP client. Call from a worker thread; never pass API keys to logs/intents. */
class SiriAiClient(private val context: android.content.Context, private val config: () -> SiriConfig) {
    data class Result(val reply: String, val action: JSONObject?)
    private val executor = Executors.newSingleThreadExecutor()

    fun ask(prompt: String): Result {
        require(prompt.isNotBlank()) { "Prompt cannot be empty" }
        val c = config()
        val apiKey = ApiKeyStore(context).read().orEmpty()
        require(c.model.isNotBlank()) { "Set a model in Siri & Intelligence" }
        val system = "Respond helpfully. When a device action is needed, include a JSON object named system_action with action and arguments. Supported actions: flashlight(on), open_wifi_settings(), open_bluetooth_settings(), set_alarm(hour,minute,label), set_timer(seconds,label), open_app(name), search_settings(query). Never claim an action succeeded before the device confirms it."
        val messages = JSONArray().put(JSONObject().put("role", "system").put("content", system))
            .put(JSONObject().put("role", "user").put("content", prompt))
        val response = when (c.provider) {
            Provider.OPENAI_COMPATIBLE -> openAi(c, messages, apiKey)
            Provider.GEMINI -> gemini(c, prompt, apiKey)
            Provider.OLLAMA -> ollama(c, messages)
        }
        return parseResult(response)
    }

    fun askAsync(prompt: String, callback: (Result?, Throwable?) -> Unit) {
        executor.execute { try { callback(ask(prompt), null) } catch (t: Throwable) { callback(null, t) } }
    }

    private fun request(url: String, apiKey: String?, payload: JSONObject, googleApiKey: String? = null): JSONObject {
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.requestMethod = "POST"; conn.connectTimeout = 15_000; conn.readTimeout = 60_000
            conn.doOutput = true; conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            conn.setRequestProperty("Accept", "application/json")
            if (!apiKey.isNullOrBlank()) conn.setRequestProperty("Authorization", "Bearer $apiKey")
            if (!googleApiKey.isNullOrBlank()) conn.setRequestProperty("x-goog-api-key", googleApiKey)
            conn.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (code !in 200..299) throw IllegalStateException("AI server returned HTTP $code: ${text.take(500)}")
            return JSONObject(text)
        } finally { conn.disconnect() }
    }

    private fun openAi(c: SiriConfig, messages: JSONArray, apiKey: String): JSONObject {
        val base = c.baseUrl.trimEnd('/').removeSuffix("/chat/completions")
        val url = if (base.endsWith("/v1")) "$base/chat/completions" else "$base/v1/chat/completions"
        val tools = JSONArray().put(functionTool("flashlight", "Turn flashlight on/off", obj("on" to "boolean")))
            .put(functionTool("open_wifi_settings", "Open Wi-Fi settings", JSONObject()))
            .put(functionTool("open_bluetooth_settings", "Open Bluetooth settings", JSONObject()))
            .put(functionTool("set_alarm", "Set alarm", obj("hour" to "integer", "minute" to "integer", "label" to "string")))
            .put(functionTool("set_timer", "Set timer", obj("seconds" to "integer", "label" to "string")))
            .put(functionTool("open_app", "Launch installed app", obj("name" to "string")))
            .put(functionTool("search_settings", "Search device settings", obj("query" to "string")))
        val r = request(url, apiKey, JSONObject().put("model", c.model).put("messages", messages).put("tools", tools).put("tool_choice", "auto"))
        val choice = r.getJSONArray("choices").getJSONObject(0).getJSONObject("message")
        val result = JSONObject().put("text", choice.optString("content", ""))
        val calls = choice.optJSONArray("tool_calls")
        if (calls != null && calls.length() > 0) {
            val fn = calls.getJSONObject(0).getJSONObject("function")
            result.put("system_action", JSONObject().put("action", fn.getString("name")).put("arguments", JSONObject(fn.optString("arguments", "{}"))))
        }
        return result
    }

    private fun gemini(c: SiriConfig, prompt: String, apiKey: String): JSONObject {
        require(apiKey.isNotBlank()) { "Gemini API key is required" }
        val model = URLEncoder.encode(c.model, "UTF-8")
        val url = "${c.baseUrl.trimEnd('/')}/v1beta/models/$model:generateContent"
        val instruction = "Return JSON only: {\"reply\":\"text\",\"system_action\":{\"action\":\"name\",\"arguments\":{}} or null}. Allowed action names: flashlight, open_wifi_settings, open_bluetooth_settings, set_alarm, set_timer, open_app, search_settings. User: $prompt"
        val response = request(url, null, JSONObject().put("contents", JSONArray().put(JSONObject().put("parts", JSONArray().put(JSONObject().put("text", instruction))))), googleApiKey = apiKey)
        val text = response.getJSONArray("candidates").getJSONObject(0).getJSONObject("content").getJSONArray("parts").getJSONObject(0).optString("text")
        return extractStructured(text)
    }

    private fun ollama(c: SiriConfig, messages: JSONArray): JSONObject {
        val base = c.baseUrl.trimEnd('/').removeSuffix("/api/chat")
        val url = "$base/api/chat"
        val response = request(url, null, JSONObject().put("model", c.model).put("stream", false).put("messages", messages))
        val message = response.optJSONObject("message") ?: JSONObject()
        val content = message.optString("content", "")
        val calls = message.optJSONArray("tool_calls")
        val result = JSONObject().put("text", content)
        if (calls != null && calls.length() > 0) {
            val call = calls.getJSONObject(0); val fn = call.optJSONObject("function") ?: call
            result.put("system_action", JSONObject().put("action", fn.optString("name")).put("arguments", fn.optJSONObject("arguments") ?: JSONObject()))
        } else if (content.isNotBlank()) return extractStructured(content)
        return result
    }

    private fun parseResult(json: JSONObject): Result {
        var action = json.optJSONObject("system_action")
        val reply = json.optString("text", json.optString("reply", ""))
        if (action == null && reply.isNotBlank()) {
            val parsed = extractStructured(reply)
            action = parsed.optJSONObject("system_action")
            return Result(parsed.optString("text", reply), action)
        }
        return Result(reply, action)
    }

    private fun extractStructured(text: String): JSONObject = try {
        val clean = text.trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
        val json = JSONObject(clean)
        val action = json.optJSONObject("system_action")
        if (action != null && action.has("action")) JSONObject().put("text", json.optString("reply", json.optString("text", ""))).put("system_action", action)
        else JSONObject().put("text", json.optString("reply", text))
    } catch (_: Exception) { JSONObject().put("text", text) }

    private fun functionTool(name: String, description: String, properties: JSONObject): JSONObject = JSONObject()
        .put("type", "function").put("function", JSONObject().put("name", name).put("description", description)
            .put("parameters", JSONObject().put("type", "object").put("properties", properties)))
    private fun obj(vararg fields: Pair<String, String>): JSONObject {
        val props = JSONObject(); fields.forEach { (k, type) -> props.put(k, JSONObject().put("type", type)) }; return props
    }
}
