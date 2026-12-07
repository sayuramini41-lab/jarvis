package com.jarvis.app

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

/**
 * Online brain (Google Gemini API).
 * The AI either answers in Sinhala, or replies with one "CMD: ..." line that the app executes.
 * Fastest model first; if a model is busy (503), overloaded (429) or missing (404) the next one is tried.
 * It also remembers the last few turns so follow-up sentences make sense.
 */
object Ai {
    private val MODELS = listOf("gemini-2.5-flash-lite", "gemini-2.5-flash", "gemini-flash-lite-latest", "gemini-flash-latest")

    private const val SYSTEM = """You are JARVIS, the brain of an Android voice assistant used in Sri Lanka.
The user speaks or types Sinhala, English or Singlish (Sinhala written in English letters). The text often comes from speech recognition, so it may contain mistakes, and English words may be written in Sinhala letters (for example "වට්ස්ඇප් මැසේජ්"). Work out what the user really means.

If the user wants the phone to DO something, reply with exactly one line that starts with "CMD:" and nothing else. Commands:
CMD: camera | CMD: torch on | CMD: torch off | CMD: bluetooth settings | CMD: wifi settings | CMD: settings |
CMD: location settings | CMD: battery | CMD: time | CMD: date | CMD: volume up | CMD: volume down | CMD: volume 40 |
CMD: mute | CMD: alarm 6:30 am | CMD: timer 5 minutes | CMD: call 0771234567 | CMD: youtube <search words> |
CMD: google <search words> | CMD: maps <place> | CMD: open <app name> | CMD: weather | CMD: news |
CMD: music play | CMD: music pause | CMD: next song
WhatsApp:
CMD: WA_SEND|<contact name>|<message text>   (leave a part empty if the user did not say it, e.g. CMD: WA_SEND|Kamal| )
CMD: WA_READ   (read the latest WhatsApp messages aloud)
CMD: WA_REPLY|<reply text>   (reply to the latest WhatsApp message)
For WA_SEND write the contact name in English letters (transliterate Sinhala names, e.g. කමල් becomes Kamal) or give phone number digits. Keep the message text in the user's own words and language, without quotes.

Otherwise answer the question helpfully in Sinhala script, at most 2 short sentences, plain text only (no markdown, no lists, no emoji).
If you are not sure, answer briefly and say so."""

    /** Last few turns (role, text). Touched only on the main thread. */
    private val history = ArrayList<Pair<String, String>>()

    private fun part(text: String) = JSONArray().put(JSONObject().put("text", text))

    private fun body(text: String, hist: List<Pair<String, String>>, model: String): String {
        val contents = JSONArray()
        for ((role, t) in hist) {
            contents.put(JSONObject().put("role", role).put("parts", part(t)))
        }
        contents.put(JSONObject().put("role", "user").put("parts", part(text)))
        val gen = JSONObject().put("maxOutputTokens", 600)
        // 2.5 models "think" by default, which makes answers slow; commands do not need it.
        if (model.startsWith("gemini-2.5")) gen.put("thinkingConfig", JSONObject().put("thinkingBudget", 0))
        return JSONObject()
            .put("system_instruction", JSONObject().put("parts", part(SYSTEM)))
            .put("contents", contents)
            .put("generationConfig", gen)
            .toString()
    }

    /** One call to one model. Returns the text, or "ERR:<code> <message>". */
    private fun call(model: String, key: String, payload: String): String = try {
        val url = "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent"
        val c = URL(url).openConnection() as HttpURLConnection
        c.requestMethod = "POST"
        c.connectTimeout = 8000
        c.readTimeout = 15000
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
            r.startsWith("ERR:500") || r.startsWith("ERR:empty") || r.startsWith("ERR:SocketTimeout") ||
            (r.startsWith("ERR:400") && r.contains("think", ignoreCase = true))

    /** done gets the AI text or "ERR:...". Call from the main thread. */
    fun ask(key: String, text: String, done: (String?) -> Unit) {
        val snapshot = history.toList()
        thread {
            var result = "ERR:none"
            loop@ for (round in 0..1) {
                for (m in MODELS) {
                    result = call(m, key, body(text, snapshot, m))
                    if (!result.startsWith("ERR:")) break@loop
                    if (!retryable(result)) break@loop
                }
                if (round == 0) Thread.sleep(1000)
            }
            val out = result
            android.os.Handler(android.os.Looper.getMainLooper()).post {
                if (!out.startsWith("ERR:")) {
                    history.add(Pair("user", text))
                    history.add(Pair("model", out))
                    while (history.size > 10) history.removeAt(0)
                }
                done(out)
            }
        }
    }
}
