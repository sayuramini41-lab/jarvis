package com.jarvis.app

import kotlin.math.abs

/** Every thing JARVIS can understand. The router turns text into one of these. */
sealed class Cmd {
    object Camera : Cmd()
    data class Torch(val on: Boolean) : Cmd()
    data class OpenSettings(val action: String, val label: String) : Cmd()
    object Battery : Cmd()
    object Time : Cmd()
    object DateToday : Cmd()
    data class Volume(val mode: String, val level: Int?) : Cmd()
    data class Media(val key: String) : Cmd()
    data class Dial(val number: String?) : Cmd()
    data class Alarm(val hour: Int, val minute: Int) : Cmd()
    data class Timer(val seconds: Int) : Cmd()
    data class YouTube(val query: String) : Cmd()
    data class WebSearch(val query: String) : Cmd()
    data class Maps(val query: String) : Cmd()
    data class OpenApp(val name: String) : Cmd()
    object Browser : Cmd()
    object Weather : Cmd()
    object News : Cmd()
    object Help : Cmd()
    object Greeting : Cmd()
    data class WaSend(val to: String, val text: String?) : Cmd()
    object WaRead : Cmd()
    data class WaReply(val text: String?) : Cmd()
    object Bye : Cmd()
    object Unknown : Cmd()
}

/**
 * Rule based router: Sinhala / English / Singlish keywords + small typo tolerance.
 * No AI model is used. To teach JARVIS a new word, just add it to the lists below.
 */
object Router {

    private fun norm(s: String): String = s.lowercase()
        .replace("‍", "")
        .replace("‌", "")
        .replace(Regex("[^\\p{L}\\p{M}\\p{N}\\s:.+]"), " ")
        .replace(Regex("\\s+"), " ")
        .trim()

    private fun isAscii(s: String): Boolean = s.all { it.code < 128 }

    internal fun lev(a: String, b: String): Int {
        val dp = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            var prev = dp[0]
            dp[0] = i
            for (j in 1..b.length) {
                val tmp = dp[j]
                dp[j] = minOf(dp[j] + 1, dp[j - 1] + 1, prev + if (a[i - 1] == b[j - 1]) 0 else 1)
                prev = tmp
            }
        }
        return dp[b.length]
    }

    private class Ctx(val text: String) {
        val tokens: List<String> = text.split(" ").map { it.trim('.', ':') }.filter { it.isNotEmpty() }

        fun has(vararg words: String): Boolean {
            for (raw in words) {
                val w = norm(raw)
                if (w.isEmpty()) continue
                when {
                    w.contains(' ') -> if (text.contains(w)) return true
                    !isAscii(w) -> if (text.contains(w)) return true
                    w.length <= 3 -> if (tokens.contains(w)) return true
                    w.length == 4 -> if (tokens.any { it.startsWith(w) }) return true
                    else -> {
                        if (text.contains(w)) return true
                        val maxD = if (w.length >= 8) 2 else 1
                        if (tokens.any { it.length >= 4 && abs(it.length - w.length) <= maxD && lev(it, w) <= maxD }) return true
                    }
                }
            }
            return false
        }
    }

    private val JUNK = setOf(
        "jarvis", "javis", "jarvish", "ජාර්විස්", "ජාවිස්", "hey", "hi", "please", "pls", "plz",
        "eke", "ekeh", "ek", "eka", "ekak", "ekata", "ekat", "ekt", "ekath", "eken",
        "karanna", "karann", "karan", "karanawa", "kara", "karala", "kiyala", "kiyal", "kiyanna",
        "search", "open", "start", "launch", "balanna", "hoyanna", "hoya", "dapan", "danna", "dapn",
        "ona", "oni", "one", "mata", "oyaa", "me", "map", "maps", "google", "youtube", "play",
        "for", "on", "the", "a", "to", "in", "ko", "kohomada", "yamu", "yamn", "yanna", "denna",
        "navigate", "direction", "directions", "penna", "pennanna", "pennan",
        "එකේ", "එක", "එකට", "කරන්න", "කරන", "කියලා", "සර්ච්", "හොයන්න", "සොයන්න", "බලන්න",
        "දාන්න", "ඕනේ", "ඕනි", "මට", "ඕපන්", "යූටියුබ්", "ගූගල්", "මැප්", "කරලා", "පෙන්නන්න",
        "ඔපන්", "විවෘත", "පටන්", "දෙන්න", "යන්න"
    )

    /** Short app names people say -> the label used to find the installed app. */
    private val APP_ALIASES = listOf(
        "whatsapp" to "whatsapp", "වට්ස්ඇප්" to "whatsapp", "වට්සැප්" to "whatsapp", "වට්ස්අප්" to "whatsapp",
        "facebook" to "facebook", "ෆේස්බුක්" to "facebook", "ෆේස්බුක්" to "facebook", "fb" to "facebook",
        "messenger" to "messenger", "මැසෙන්ජර්" to "messenger",
        "instagram" to "instagram", "ඉන්ස්ටා" to "instagram", "ඉන්ස්ටාග්‍රෑම්" to "instagram",
        "telegram" to "telegram", "ටෙලිග්‍රෑම්" to "telegram",
        "tiktok" to "tiktok", "ටික්ටොක්" to "tiktok",
        "gmail" to "gmail", "ජීමේල්" to "gmail",
        "play store" to "play store", "ප්ලේ ස්ටෝර්" to "play store",
        "calculator" to "calculator", "කැල්කියුලේටර්" to "calculator", "calc" to "calculator",
        "contacts" to "contacts", "කොන්ටැක්ට්ස්" to "contacts",
        "gallery" to "gallery", "ගැලරි" to "gallery", "photos" to "gallery",
        "calendar" to "calendar", "කැලැන්ඩර්" to "calendar",
        "clock" to "clock", "ඔරලෝසුව" to "clock",
        "files" to "files", "file manager" to "files",
        "messages" to "messages", "sms" to "messages",
        "spotify" to "spotify", "netflix" to "netflix", "viber" to "viber", "imo" to "imo"
    )

    private fun query(c: Ctx): String = c.tokens.filter { it !in JUNK }.joinToString(" ").trim()

    private fun parseClock(c: Ctx): Pair<Int, Int>? {
        var h: Int
        var m = 0
        val colon = Regex("(\\d{1,2})[:.](\\d{2})").find(c.text)
        if (colon != null) {
            h = colon.groupValues[1].toInt()
            m = colon.groupValues[2].toInt()
        } else {
            val nums = Regex("\\d+").findAll(c.text).map { it.value.toInt() }.toList()
            if (nums.isEmpty()) return null
            h = nums[0]
            if (nums.size > 1 && nums[1] in 0..59) m = nums[1]
        }
        val pm = c.has("pm", "රෑ", "රාත්‍රී", "සවස", "හවස", "sawasa", "hawasa", "raa", "rathri") ||
            Regex("\\dpm").containsMatchIn(c.text)
        val am = c.has("am", "උදේ", "උදෑසන", "ude", "udee", "udasana") ||
            Regex("\\dam").containsMatchIn(c.text)
        if (pm && h < 12) h += 12
        if (am && h == 12) h = 0
        if (h > 23 || m > 59) return null
        return Pair(h, m)
    }

    // ---------- WhatsApp helpers ----------
    private val WA_NAMES = setOf("whatsapp", "watsapp", "whatsap", "වට්ස්ඇප්", "වට්සැප්", "වට්ස්අප්")
    private val WA_MARK = setOf("ta", "to", "ට")
    private val WA_LEAD = WA_NAMES + setOf(
        "jarvis", "javis", "hey", "hi", "please", "pls", "send", "yawanna", "yewwa", "message", "massage",
        "msg", "text", "මැසේජ්", "පණිවිඩයක්", "පණිවිඩය", "eke", "ekeh", "ek", "eka", "ekak", "ekata", "ekat",
        "එකේ", "එකක්", "එක", "reply", "රිප්ලයි", "pilituru", "පිළිතුරු", "karanna", "කරන්න", "mata", "මට",
        "kiyala", "kiyal", "කියලා", "saying", "say", "that", "a", "an", "the", "one"
    )
    private val WA_TRAIL = setOf(
        "kiyala", "kiyal", "කියලා", "yawanna", "yawan", "යවන්න", "send", "karanna", "karann", "කරන්න",
        "ewanna", "එවන්න", "kiyanna", "pls", "please", "danna", "දාන්න", "eka", "ekak", "reply",
        "whatsapp", "message", "msg"
    )
    private val WA_TEXT_LEAD = setOf("kiyala", "kiyal", "කියලා", "saying", "say", "that", "message", "msg")

    /** "kamal ta hello kiyala yawanna" -> ("kamal", "hello"). */
    private fun waParse(c: Ctx): Pair<String, String> {
        val numRe = Regex("\\+?\\d[\\d ]{7,}\\d")
        val num = numRe.find(c.text)?.value?.replace(" ", "")
        val tokens = (if (num != null) numRe.replace(c.text, " ") else c.text)
            .split(" ").filter { it.isNotEmpty() }
        val mi = tokens.indexOfFirst { it in WA_MARK }
        var to: String
        var rest: List<String>
        if (num != null) {
            to = num
            rest = (if (mi >= 0) tokens.drop(mi + 1) else tokens).dropWhile { it in WA_LEAD || it in WA_MARK }
        } else if (mi >= 0) {
            val before = tokens.take(mi).filter { it !in WA_LEAD }
            val after = tokens.drop(mi + 1)
            if (before.isNotEmpty()) {
                to = before.joinToString(" ")
                rest = after
            } else {
                val a2 = after.dropWhile { it in WA_LEAD }
                to = a2.firstOrNull() ?: ""
                rest = a2.drop(1)
            }
        } else {
            val a = tokens.dropWhile { it in WA_LEAD }
            to = a.firstOrNull() ?: ""
            rest = a.drop(1)
            if (to.length > 1 && to.last() == 'ට') to = to.dropLast(1)
        }
        rest = rest.dropWhile { it in WA_TEXT_LEAD }.dropLastWhile { it in WA_TRAIL }
        return Pair(to, rest.joinToString(" "))
    }

    private fun waReplyText(c: Ctx): String =
        c.tokens.dropWhile { it in WA_LEAD || it in WA_MARK }.dropLastWhile { it in WA_TRAIL }.joinToString(" ")

    fun route(input: String): Cmd {
        val c = Ctx(norm(input))
        if (c.text.isEmpty()) return Cmd.Unknown

        // ---- WhatsApp (send / read / reply) ----
        val waName = c.has("whatsapp", "watsapp", "whatsap", "වට්ස්ඇප්", "වට්සැප්", "වට්ස්අප්")
        if (c.has("reply", "රිප්ලයි", "pilituru", "පිළිතුරු")) return Cmd.WaReply(waReplyText(c))
        if (waName) {
            val sendVerb = c.has("send", "yawanna", "yawan", "yewwa", "ewanna", "එවන්න", "යවන්න")
            val readVerb = c.has("read", "kiyawanna", "කියවන්න", "balanna", "බලන්න", "unread", "inbox", "ආපු", "new")
            val msgWord = c.has("message", "messages", "massage", "msg", "මැසේජ්", "පණිවිඩ")
            val hasMark = c.tokens.any { it in WA_MARK }
            if (sendVerb || (msgWord && hasMark)) {
                val (to, text) = waParse(c)
                return Cmd.WaSend(to, text)
            }
            if (readVerb || msgWord) return Cmd.WaRead
        }

        // ---- Timer / Alarm ----
        if (c.has("timer", "ටයිමර්")) {
            val n = Regex("\\d+").find(c.text)?.value?.toIntOrNull()
            if (n != null) {
                val secs = when {
                    c.has("hour", "පැය", "paya") -> n * 3600
                    c.has("second", "sec", "තත්පර", "thathpara") -> n
                    else -> n * 60
                }
                return Cmd.Timer(secs)
            }
        }
        if (c.has("alarm", "alaram", "අලාරම්", "එලාම්", "ඇලාම්", "අලාම්", "wake me", "wake up")) {
            val t = parseClock(c)
            if (t != null) return Cmd.Alarm(t.first, t.second)
            return Cmd.OpenSettings("android.intent.action.SHOW_ALARMS", "Alarms")
        }

        // ---- YouTube ----
        if (c.has("youtube", "yutube", "you tube", "යූටියුබ්", "යූ ටියුබ්", "යුටියුබ්")) {
            return Cmd.YouTube(query(c))
        }

        // ---- Call ----
        val digits = c.text.replace(Regex("(?<=\\d)\\s+(?=\\d)"), "")
        val number = Regex("\\+?\\d{7,}").find(digits)?.value
        if (c.has("call", "dial", "කෝල්", "ඇමතුම", "අමතන්න", "ඇමතීම")) {
            return Cmd.Dial(number)
        }

        // ---- Online info ----
        if (c.has("weather", "kalagunaya", "kalaguna", "කාලගුණ", "කාලගුණය", "වැසි", "wahinawada")) return Cmd.Weather
        if (c.has("news", "puwath", "puwatha", "පුවත්", "නිව්ස්", "ප්‍රවෘත්ති")) return Cmd.News

        // ---- Torch / Camera ----
        if (c.has("torch", "flashlight", "flash light", "flash", "ටෝච්", "ටෝච", "ෆ්ලෑෂ්", "ෆ්ලැෂ්", "ලයිට් එක", "light eka")) {
            val off = c.has("off", "nawatha", "nawattanna", "නවත්තන්න", "නවත්ත", "අයින්", "ඕෆ්", "නිවන්න", "niwanna", "niwa", "nithara", "නිවා", "close")
            return Cmd.Torch(!off)
        }
        if (c.has("camera", "cam", "කැමරා", "කැමරාව", "selfie", "photo ganna", "pic ganna", "ෆොටෝ ගන්න", "ඡායාරූප")) return Cmd.Camera

        // ---- Maps ----
        if (c.has("map", "maps", "navigate", "direction", "directions", "මැප්", "මැප්ස්", "මාර්ගය")) {
            return Cmd.Maps(query(c))
        }

        // ---- Settings pages ----
        if (c.has("bluetooth", "blutooth", "blootooth", "bluetoth", "බ්ලූටූත්", "බ්ලූටුත්", "බ්ලුටූත්", "බ්ලුටුත්", "බ්ලූ ටූත්")) {
            return Cmd.OpenSettings("android.settings.BLUETOOTH_SETTINGS", "Bluetooth settings")
        }
        if (c.has("wifi", "wi fi", "wai fai", "වයිෆයි", "වයි ෆයි", "වයිෆෙයි")) {
            return Cmd.OpenSettings("android.settings.WIFI_SETTINGS", "WiFi settings")
        }
        if (c.has("airplane", "aeroplane", "flight mode", "ගුවන් යානා", "එයාප්ලේන්", "එයාර්ප්ලේන්")) {
            return Cmd.OpenSettings("android.settings.AIRPLANE_MODE_SETTINGS", "Airplane mode settings")
        }
        if (c.has("mobile data", "data", "ඩේටා", "මොබයිල් ඩේටා")) {
            return Cmd.OpenSettings("android.settings.NETWORK_OPERATOR_SETTINGS", "Mobile network settings")
        }
        if (c.has("location", "gps", "ලොකේෂන්", "ලොකේශන්", "ස්ථානය")) {
            return Cmd.OpenSettings("android.settings.LOCATION_SOURCE_SETTINGS", "Location settings")
        }
        if (c.has("brightness", "display", "screen", "බ්‍රයිට්නස්", "ඩිස්ප්ලේ", "තිරය")) {
            return Cmd.OpenSettings("android.settings.DISPLAY_SETTINGS", "Display settings")
        }
        if (c.has("battery saver", "power saving", "power saver", "බැටරි සේවර්")) {
            return Cmd.OpenSettings("android.settings.BATTERY_SAVER_SETTINGS", "Battery saver settings")
        }
        if (c.has("battery", "bataree", "batari", "බැටරි", "බැටරිය", "charge", "charging", "ආරෝපණ", "චාජ්", "චාර්ජ්")) {
            return Cmd.Battery
        }
        if (c.has("setting", "settings", "සෙටින්ස්", "සෙටිං", "සැකසුම්", "සැකසුම")) {
            return Cmd.OpenSettings("android.settings.SETTINGS", "Settings")
        }

        // ---- Volume ----
        if (c.has("volume", "vol", "sound", "sabdaya", "sadda", "සද්දය", "සද්දෙ", "සද්ද", "වොලියුම්", "වොල්යුම්", "වොලුම්", "ශබ්ද")) {
            val level = Regex("\\d+").find(c.text)?.value?.toIntOrNull()
            return when {
                c.has("mute", "silent", "නිශ්ශබ්ද", "nisabda", "නිහඬ") -> Cmd.Volume("mute", null)
                level != null -> Cmd.Volume("set", level.coerceIn(0, 100))
                c.has("up", "wadi", "wedi", "increase", "high", "louder", "වැඩි", "වැඩිකරන්න", "ඉහල", "උස") -> Cmd.Volume("up", null)
                c.has("down", "adu", "low", "decrease", "lower", "quiet", "අඩු", "අඩුකරන්න", "පහල") -> Cmd.Volume("down", null)
                else -> Cmd.Volume("show", null)
            }
        }

        // ---- Date / Time ----
        if (c.has("date", "dawasa", "dinaya", "දිනය", "දවස", "today date")) return Cmd.DateToday
        if (c.has("time", "welawa", "welaawa", "wela", "වෙලාව", "වේලාව", "වෙලාවක්", "kiyada", "කීයද")) return Cmd.Time

        // ---- Music keys ----
        if (c.has("next", "ඊළඟ", "ඊලඟ")) return Cmd.Media("next")
        if (c.has("previous", "prev", "back song", "කලින් එක", "පස්සට")) return Cmd.Media("prev")
        if (c.has("pause", "stop music", "music nawatha", "සින්දුව නවත්තන්න", "සින්දු නවත්තන්න")) return Cmd.Media("pause")
        if (c.has("music", "song", "sindu", "සින්දු", "සින්දුව", "ගීතය", "resume")) return Cmd.Media("play")

        // ---- Web search / browser ----
        if (c.has("google", "search", "hoyanna", "ගූගල්", "සොයන්න", "හොයන්න")) {
            val q = query(c)
            return if (q.isEmpty()) Cmd.Browser else Cmd.WebSearch(q)
        }
        if (c.has("chrome", "browser", "බ්‍රවුසර්", "ක්‍රෝම්")) return Cmd.Browser

        // ---- Open apps ----
        for ((alias, label) in APP_ALIASES) {
            if (c.has(alias)) return Cmd.OpenApp(label)
        }
        if (c.has("open", "start", "launch", "ඕපන්", "ඔපන්", "විවෘත", "පටන්")) {
            val q = query(c)
            if (q.isNotEmpty()) return Cmd.OpenApp(q)
        }

        if (c.has("bye", "goodbye", "ඉවරයි", "ස්තූතියි", "ස්තුතියි")) return Cmd.Bye

        // ---- Help / greeting ----
        if (c.has("help", "udaw", "udaw", "උදව්", "commands", "menu", "ඔයාට මොනවද")) return Cmd.Help
        if (c.has("hello", "hi", "hey", "ayubowan", "හෙලෝ", "හායි", "ආයුබෝවන්", "jarvis", "ජාර්විස්")) return Cmd.Greeting

        return Cmd.Unknown
    }
}
