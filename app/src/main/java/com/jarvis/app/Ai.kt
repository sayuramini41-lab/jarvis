package com.jarvis.app

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

/**
 * Online brain (Google Gemini API). Used only when the offline rules do not understand the text.
 * The AI either answers in Sinhala, or replies "CMD: <command>" so the rules can run it.
 * If one model is busy (503), overloaded (429) or missing (404), the next model in MODELS is tried.
 */
object Ai {
    private val MODELS = listOf("gemini-2.5-flash", "gemini-flash-latest", "gemini-2.5-flash-lite", "gemini-flash-lite-latest")

    private const val SYSTEM = """You are JARVIS, a voice assistant inside an Android phone app in Sri Lanka.
The user writes Sinhala, English or Singlish (Sinhala in English letters). Speech recognition may contain mistakes.

If the user wants a phone action, reply with ONLY one line: CMD: <short English command>. Allowed commands:
CMD: camera | CMD: torch on | CMD: torch off | CMD: bluetooth settings | CMD: wifi settings | CMD: settings |
CMD: location settings | CMD: battery | CMD: time | CMD: date | CMD: volume up | CMD: volume down | CMD: volume 40 |
CMD: mute | CMD: alarm 6:30 am | CMD: timer 5 minutes | CMD: call 0771234567 | CMD: youtube <search words> |
CMD: google <search words> | CMD: maps <place> | CMD: open <app name> | CMD: weather | CMD: news |
CMD: music play | CMD: music pause | CMD: next song

Otherwise answer the question helpfully in Sinhala script, at most 3 short sentences, plain text only (no markdown, no lists, no emoji).
If you are not sure, answer briefly and say so."""

    private fun body(text: String): String = JSONObject()
        .put("system_instruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", SYSTEM))))
        .put(
            "contents",
            JSONArray().put(
                JSONObject().put("role", "user")
                    .put("parts", JSONArray().put(JSONObject().put("text", text)))
            )
        )
        .put("generationConfig", JSONObject().put("maxOutputTokens", 2048))
        .toString()

    /** One call to one model. Returns the text, or "ERR:<code> <message>". */
    private fun call(model: String, key: String, payload: String): String = try {
        val url = "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent"
        val c = URL(url).openConnection() as HttpURLConnection
        c.requestMethod = "POST"
        c.connectTimeout = 10000
        c.readTimeout = 25000
        c.doOutput = true
        c.setRequestProperty("Content-Type", "application/json")
        c.setRequestProperty("x-goog-api-key", key)
        c.outputStream.use { it.write(payload.toByteArray()) }
        if (c.responseCode in 200..299) {
            val resp = JSONObject(c.inputStream.bufferedReader().use { it.readText() })
            val parts = resp.getJSONArray("candidates").getJSONObject(0)
                .getJSONObject("content").getJSONArray("parts")
            val sb = StringBuilder()
            for (i in 0 until parts.length()) sb.append(parts.getJSONObject(i).optString("text"))
            sb.toString().trim().ifEmpty { "ERR:empty" }
        } else {
            val err = try {
                c.errorStream?.bufferedReader()?.use { it.readText() } ?: ""
            } catch (e: Exception) {
                ""
            }
            val msg = try {
                JSONObject(err).getJSONObject("error").optString("message")
            } catch (e: Exception) {
                err
            }
            "ERR:" + c.responseCode + " " + msg.take(160)
        }
    } catch (e: Exception) {
        "ERR:" + e.javaClass.simpleName + " " + (e.message ?: "").take(120)
    }

    /** Errors where another model (or a short wait) may succeed. */
    private fun retryable(r: String) =
        r.startsWith("ERR:503") || r.startsWith("ERR:429") || r.startsWith("ERR:404") ||
            r.startsWith("ERR:500") || r.startsWith("ERR:empty") || r.startsWith("ERR:SocketTimeout")

    /** done gets the AI text or "ERR:...". */
    fun ask(key: String, text: String, done: (String?) -> Unit) {
        thread {
            val payload = body(text)
            var result = "ERR:none"
            loop@ for (round in 0..1) {
                for (m in MODELS) {
                    result = call(m, key, payload)
                    if (!result.startsWith("ERR:")) break@loop
                    if (!retryable(result)) break@loop
                }
                if (round == 0) Thread.sleep(1500)
            }
            val out = result
            android.os.Handler(android.os.Looper.getMainLooper()).post { done(out) }
        }
    }
}
