package com.jarvis.app

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ResolveInfo
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.Manifest
import android.app.RemoteInput
import android.content.pm.PackageManager
import android.os.BatteryManager
import android.os.Bundle
import android.provider.ContactsContract
import android.provider.Settings
import android.os.Handler
import android.os.Looper
import android.provider.AlarmClock
import android.provider.MediaStore
import android.view.KeyEvent
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.concurrent.thread

/** Carries out a command on the phone and returns what JARVIS should say. */
class Actions(private val ctx: Context) {

    data class Reply(val text: String, val english: Boolean = false)

    private val ui = Handler(Looper.getMainLooper())
    private var torchOn = false

    private val altNames = mapOf(
        "gallery" to listOf("gallery", "photos"),
        "files" to listOf("files", "file manager", "my files"),
        "messages" to listOf("messages", "messaging"),
        "contacts" to listOf("contacts", "phone")
    )

    private fun launch(i: Intent): Boolean = try {
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ctx.startActivity(i)
        true
    } catch (e: Exception) {
        false
    }

    fun online(): Boolean {
        val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    private fun http(url: String): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 8000
        c.readTimeout = 8000
        c.setRequestProperty("User-Agent", "Mozilla/5.0 (JARVIS)")
        return c.inputStream.bufferedReader().use { it.readText() }
    }

    private fun setTorch(on: Boolean): Boolean = try {
        val cm = ctx.getSystemService(Context.CAMERA_SERVICE) as CameraManager
        val id = cm.cameraIdList.firstOrNull {
            cm.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
        }
        if (id == null) {
            false
        } else {
            cm.setTorchMode(id, on)
            torchOn = on
            true
        }
    } catch (e: Exception) {
        false
    }

    private fun mediaKey(code: Int) {
        val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
        am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
    }

    private fun openApp(name: String): Boolean {
        val pm = ctx.packageManager
        val main = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = pm.queryIntentActivities(main, 0)
        val targets = (altNames[name] ?: listOf(name)).map { it.lowercase() }
        var best: ResolveInfo? = null
        var bestScore = Int.MAX_VALUE
        for (ri in apps) {
            val label = ri.loadLabel(pm).toString().lowercase()
            for (t in targets) {
                val score = when {
                    label == t -> 0
                    label.contains(t) -> 1
                    t.contains(label) && label.length >= 3 -> 2
                    else -> {
                        val d = Router.lev(label, t)
                        if (d <= 2 && t.length >= 4) 3 + d else Int.MAX_VALUE
                    }
                }
                if (score < bestScore) {
                    bestScore = score
                    best = ri
                }
            }
        }
        val b = best ?: return false
        val intent = pm.getLaunchIntentForPackage(b.activityInfo.packageName) ?: return false
        return launch(intent)
    }

    private fun unescape(s: String): String = s
        .replace("<![CDATA[", "").replace("]]>", "")
        .replace("&amp;", "&").replace("&quot;", "\"").replace("&#39;", "'")
        .replace("&lt;", "<").replace("&gt;", ">")

    /** 0771234567 / +94771234567 / 771234567 -> 94771234567 (wa.me format). */
    private fun intl(raw: String): String {
        val d = raw.filter { it.isDigit() }
        return when {
            d.startsWith("00") -> d.drop(2)
            d.startsWith("0") -> "94" + d.drop(1)
            d.length == 9 -> "94$d"
            else -> d
        }
    }

    private fun lookupContact(name: String): String? {
        val q = name.trim()
        if (q.isEmpty()) return null
        var bestName: String? = null
        var bestNum: String? = null
        try {
            ctx.contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                arrayOf(
                    ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                    ContactsContract.CommonDataKinds.Phone.NUMBER
                ),
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME + " LIKE ?",
                arrayOf("%$q%"), null
            )?.use { c ->
                while (c.moveToNext()) {
                    val n = c.getString(0) ?: continue
                    val num = c.getString(1) ?: continue
                    if (bestName == null || n.length < bestName!!.length) {
                        bestName = n
                        bestNum = num
                    }
                }
            }
        } catch (e: Exception) {
            return null
        }
        return bestNum
    }

    private fun listenerEnabled(): Boolean {
        val s = Settings.Secure.getString(ctx.contentResolver, "enabled_notification_listeners") ?: ""
        return s.contains(ctx.packageName)
    }

    private fun accessibilityEnabled(): Boolean {
        val s = Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: ""
        return s.contains(ctx.packageName + "/")
    }

    fun run(cmd: Cmd, done: (Reply) -> Unit) {
        when (cmd) {
            Cmd.Camera -> {
                val ok = launch(Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA))
                done(Reply(if (ok) "කැමරාව open කරනවා" else "කැමරා app එක හොයාගන්න බැරි වුණා"))
            }

            is Cmd.Torch -> {
                val ok = setTorch(cmd.on)
                done(
                    Reply(
                        when {
                            !ok -> "ටෝච් එක පාවිච්චි කරන්න බැරි වුණා"
                            cmd.on -> "ටෝච් එක දැම්මා"
                            else -> "ටෝච් එක නිවා දැම්මා"
                        }
                    )
                )
            }

            is Cmd.OpenSettings -> {
                val ok = launch(Intent(cmd.action))
                done(Reply(if (ok) "${cmd.label} open කරනවා" else "${cmd.label} open කරන්න බැරි වුණා"))
            }

            Cmd.Battery -> {
                val i = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
                val level = i?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
                val scale = i?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
                val status = i?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
                val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
                    status == BatteryManager.BATTERY_STATUS_FULL
                if (level < 0) {
                    done(Reply("බැටරිය බලාගන්න බැරි වුණා"))
                } else {
                    val pct = level * 100 / scale
                    done(Reply("බැටරිය $pct පර්සන්ට් යි" + if (charging) ", ආරෝපණය වෙමින් පවතිනවා" else ""))
                }
            }

            Cmd.Time -> {
                val t = SimpleDateFormat("h:mm a", Locale.ENGLISH).format(Date())
                done(Reply("දැන් වෙලාව $t"))
            }

            Cmd.DateToday -> {
                val d = SimpleDateFormat("EEEE, d MMMM yyyy", Locale("si", "LK")).format(Date())
                done(Reply("අද $d"))
            }

            is Cmd.Volume -> {
                val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
                val st = AudioManager.STREAM_MUSIC
                val flag = AudioManager.FLAG_SHOW_UI
                when (cmd.mode) {
                    "up" -> {
                        am.adjustStreamVolume(st, AudioManager.ADJUST_RAISE, flag)
                        done(Reply("සද්දය වැඩි කළා"))
                    }
                    "down" -> {
                        am.adjustStreamVolume(st, AudioManager.ADJUST_LOWER, flag)
                        done(Reply("සද්දය අඩු කළා"))
                    }
                    "mute" -> {
                        am.setStreamVolume(st, 0, flag)
                        done(Reply("සද්දය නිශ්ශබ්ද කළා"))
                    }
                    "set" -> {
                        val max = am.getStreamMaxVolume(st)
                        val lvl = cmd.level ?: 50
                        am.setStreamVolume(st, (lvl * max / 100).coerceIn(0, max), flag)
                        done(Reply("සද්දය $lvl% කළා"))
                    }
                    else -> {
                        am.adjustStreamVolume(st, AudioManager.ADJUST_SAME, flag)
                        done(Reply("volume එක පෙන්නනවා"))
                    }
                }
            }

            is Cmd.Media -> {
                when (cmd.key) {
                    "next" -> mediaKey(KeyEvent.KEYCODE_MEDIA_NEXT)
                    "prev" -> mediaKey(KeyEvent.KEYCODE_MEDIA_PREVIOUS)
                    "pause" -> mediaKey(KeyEvent.KEYCODE_MEDIA_PAUSE)
                    else -> mediaKey(KeyEvent.KEYCODE_MEDIA_PLAY)
                }
                done(Reply("හරි"))
            }

            is Cmd.Dial -> {
                val ok = if (cmd.number != null) {
                    launch(Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + cmd.number)))
                } else {
                    launch(Intent(Intent.ACTION_DIAL))
                }
                done(
                    Reply(
                        when {
                            !ok -> "Dialer එක open කරන්න බැරි වුණා"
                            cmd.number != null -> "${cmd.number} ට call කරන්න dialer එක open කළා. Call බටන් එක ඔබන්න"
                            else -> "Dialer එක open කළා"
                        }
                    )
                )
            }

            is Cmd.Alarm -> {
                val i = Intent(AlarmClock.ACTION_SET_ALARM)
                    .putExtra(AlarmClock.EXTRA_HOUR, cmd.hour)
                    .putExtra(AlarmClock.EXTRA_MINUTES, cmd.minute)
                    .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
                val ok = launch(i)
                val hh = if (cmd.hour % 12 == 0) 12 else cmd.hour % 12
                val ap = if (cmd.hour < 12) "AM" else "PM"
                val mm = cmd.minute.toString().padStart(2, '0')
                done(Reply(if (ok) "$hh:$mm $ap ට alarm එකක් හැදුවා" else "Alarm එක හදන්න බැරි වුණා"))
            }

            is Cmd.Timer -> {
                val i = Intent(AlarmClock.ACTION_SET_TIMER)
                    .putExtra(AlarmClock.EXTRA_LENGTH, cmd.seconds)
                    .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
                val ok = launch(i)
                val mins = cmd.seconds / 60
                val label = if (cmd.seconds < 60) "තත්පර ${cmd.seconds}" else "විනාඩි $mins"
                done(Reply(if (ok) "$label ක timer එකක් පටන් ගත්තා" else "Timer එක හදන්න බැරි වුණා"))
            }

            is Cmd.YouTube -> {
                if (cmd.query.isEmpty()) {
                    val pm = ctx.packageManager
                    val li = pm.getLaunchIntentForPackage("com.google.android.youtube")
                    val ok = if (li != null) launch(li) else launch(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com")))
                    done(Reply(if (ok) "YouTube open කරනවා" else "YouTube open කරන්න බැරි වුණා"))
                } else {
                    val url = "https://www.youtube.com/results?search_query=" + Uri.encode(cmd.query)
                    val ok = launch(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                    done(Reply(if (ok) "YouTube එකේ ${cmd.query} search කරනවා" else "YouTube search කරන්න බැරි වුණා"))
                }
            }

            is Cmd.WebSearch -> {
                val url = "https://www.google.com/search?q=" + Uri.encode(cmd.query)
                val ok = launch(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                done(Reply(if (ok) "Google එකේ ${cmd.query} search කරනවා" else "Search කරන්න බැරි වුණා"))
            }

            Cmd.Browser -> {
                val ok = launch(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com")))
                done(Reply(if (ok) "Browser එක open කරනවා" else "Browser එක open කරන්න බැරි වුණා"))
            }

            is Cmd.Maps -> {
                val uri = if (cmd.query.isEmpty()) "geo:0,0" else "geo:0,0?q=" + Uri.encode(cmd.query)
                var ok = launch(Intent(Intent.ACTION_VIEW, Uri.parse(uri)))
                if (!ok) {
                    ok = launch(
                        Intent(
                            Intent.ACTION_VIEW,
                            Uri.parse("https://www.google.com/maps/search/?api=1&query=" + Uri.encode(cmd.query))
                        )
                    )
                }
                done(
                    Reply(
                        when {
                            !ok -> "Maps open කරන්න බැරි වුණා"
                            cmd.query.isEmpty() -> "Maps open කරනවා"
                            else -> "Maps එකේ ${cmd.query} පෙන්නනවා"
                        }
                    )
                )
            }

            is Cmd.OpenApp -> {
                val ok = openApp(cmd.name)
                done(Reply(if (ok) "${cmd.name} open කරනවා" else "${cmd.name} කියලා app එකක් හොයාගන්න බැරි වුණා"))
            }

            Cmd.Weather -> {
                if (!online()) {
                    done(Reply("Internet නැති නිසා කාලගුණය බලන්න බෑ"))
                    return
                }
                thread {
                    val r = try {
                        val t = http("https://wttr.in/?format=%25l:+%25t+%25C").trim()
                        Reply("Weather. $t", english = true)
                    } catch (e: Exception) {
                        Reply("කාලගුණය ගන්න බැරි වුණා")
                    }
                    ui.post { done(r) }
                }
            }

            Cmd.News -> {
                if (!online()) {
                    done(Reply("Internet නැති නිසා news ගන්න බෑ"))
                    return
                }
                thread {
                    val r = try {
                        val xml = http("https://news.google.com/rss?hl=en-LK&gl=LK&ceid=LK:en")
                        val titles = Regex("<item>.*?<title>(.*?)</title>", RegexOption.DOT_MATCHES_ALL)
                            .findAll(xml).map { unescape(it.groupValues[1]).trim() }.take(5).toList()
                        if (titles.isEmpty()) {
                            Reply("News ගන්න බැරි වුණා")
                        } else {
                            Reply(
                                "Top headlines. " + titles.mapIndexed { i, t -> "${i + 1}. $t" }.joinToString(". "),
                                english = true
                            )
                        }
                    } catch (e: Exception) {
                        Reply("News ගන්න බැරි වුණා")
                    }
                    ui.post { done(r) }
                }
            }

            is Cmd.WaSend -> {
                val raw = cmd.to.trim()
                val text = cmd.text ?: ""
                val number: String? = if (raw.count { it.isDigit() } >= 7) {
                    intl(raw)
                } else {
                    if (ctx.checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
                        done(Reply("Contacts permission එක දෙන්න. ⚙ මෙනු එකෙන් Permissions තෝරන්න"))
                        return
                    }
                    lookupContact(raw)?.let { intl(it) }
                }
                if (number == null) {
                    done(Reply("\"$raw\" කියලා contact එකක් හොයාගන්න බැරි වුණා. නම English අකුරෙන් contacts වල තියෙනවද බලන්න, නැත්නම් number එක කියන්න"))
                    return
                }
                val auto = text.isNotEmpty() && accessibilityEnabled()
                if (auto) AutoSend.arm()
                val suffix = if (text.isNotEmpty()) "?text=" + Uri.encode(text) else ""
                val uri = Uri.parse("https://wa.me/$number$suffix")
                var ok = false
                for (pkg in listOf("com.whatsapp", "com.whatsapp.w4b", "")) {
                    val i = Intent(Intent.ACTION_VIEW, uri)
                    if (pkg.isNotEmpty()) i.setPackage(pkg)
                    if (launch(i)) {
                        ok = true
                        break
                    }
                }
                done(
                    Reply(
                        when {
                            !ok -> "WhatsApp open කරන්න බැරි වුණා"
                            auto -> "$raw ට message එක යවනවා"
                            text.isNotEmpty() -> "$raw ගේ chat එක open කළා. Message එක ලියලා තියෙනවා, send බටන් එක ඔබන්න"
                            else -> "$raw ගේ WhatsApp chat එක open කළා"
                        }
                    )
                )
            }

            Cmd.WaRead -> {
                if (!Inbox.connected && !listenerEnabled()) {
                    launch(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                    done(Reply("WhatsApp messages කියවන්න Notification access ඕනේ. JARVIS on කරන්න"))
                    return
                }
                val m = Inbox.latest(3)
                done(
                    Reply(
                        if (m.isEmpty()) "අලුත් WhatsApp message නෑ"
                        else m.joinToString(". ") { "${it.sender} කිව්වා ${it.text}" }
                    )
                )
            }

            is Cmd.WaReply -> {
                val text = cmd.text ?: ""
                val m = Inbox.lastReplyable()
                if (m == null || m.action == null) {
                    done(Reply("Reply කරන්න පුළුවන් WhatsApp message එකක් නෑ"))
                    return
                }
                if (text.isEmpty()) {
                    done(Reply("Reply එකේ text එකක් නෑ"))
                    return
                }
                try {
                    val a = m.action!!
                    val ri = a.remoteInputs
                    val intent = Intent()
                    val b = Bundle()
                    b.putCharSequence(ri[0].resultKey, text)
                    RemoteInput.addResultsToIntent(ri, intent, b)
                    a.actionIntent.send(ctx, 0, intent)
                    done(Reply("${m.sender} ට reply කළා: $text"))
                } catch (e: Exception) {
                    done(Reply("Reply කරන්න බැරි වුණා. Message එක notification එකෙන් ඉවත් වෙලා වෙන්න ඇති"))
                }
            }

            Cmd.Bye -> done(Reply("ආයුබෝවන්!"))

            Cmd.Help -> done(
                Reply(
                    "මට පුළුවන්: කැමරා, ටෝච්, Bluetooth/WiFi/Settings open කරන්න, බැටරිය, වෙලාව, දවස, volume, " +
                        "alarm, timer, call, YouTube search, Google search, Maps, app open කරන්න, කාලගුණය, news. " +
                        "WhatsApp: 'whatsapp eke kamal ta hello kiyala yawanna', 'whatsapp message balanna', 'reply ok'. " +
                        "උදාහරණ: ටෝච් දාන්න. alarm 6:30 am. YouTube එකේ kandy dance search කරන්න. whatsapp open කරන්න."
                )
            )

            Cmd.Greeting -> done(Reply("ආයුබෝවන්! මම JARVIS. මම ඔයාට කොහොමද උදව් කරන්න ඕනේ?"))

            Cmd.Unknown -> done(Reply("සමාවෙන්න, ඒක මට තේරුණේ නෑ. 'උදව්' කියලා කියන්න, මට පුළුවන් දේවල් කියන්නම්."))
        }
    }
}
