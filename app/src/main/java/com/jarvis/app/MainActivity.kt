package com.jarvis.app

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.text.Spannable
import android.text.SpannableStringBuilder
import android.text.style.ForegroundColorSpan
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.util.Locale

class MainActivity : Activity(), TextToSpeech.OnInitListener {

    private val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
    private val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
    private val REQ_VOICE = 101
    private val REQ_PERM = 102

    private val CYAN = Color.parseColor("#22D3EE")
    private val BG = Color.parseColor("#05080F")
    private val USERC = Color.parseColor("#7DD3FC")
    private val MUTED = Color.parseColor("#7A869A")
    private val ui = Handler(Looper.getMainLooper())

    private lateinit var tts: TextToSpeech
    private lateinit var actions: Actions
    private lateinit var hud: HudView
    private lateinit var log: TextView
    private lateinit var live: TextView
    private lateinit var scroll: ScrollView
    private lateinit var input: EditText
    private lateinit var langBtn: Button
    private lateinit var convoBtn: Button

    private var sr: SpeechRecognizer? = null
    private var listening = false
    private var resumed = false
    private var ttsReady = false
    private var sinhalaTts = false
    private var sinhalaMode = true
    private var convo = false
    private var emptyTurns = 0
    private var handsFree = false
    private var sessionUntil = 0L
    private var errStreak = 0
    private lateinit var handsBtn: Button
    private var pending: ((String) -> Unit)? = null
    private val logText = SpannableStringBuilder()

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun pill(fill: Int, stroke: Int) = GradientDrawable().apply {
        cornerRadius = dp(26).toFloat()
        setColor(fill)
        setStroke(dp(1), stroke)
    }

    private fun btn(label: String, size: Float = 20f): Button = Button(this).apply {
        text = label
        textSize = size
        isAllCaps = false
        setTextColor(CYAN)
        background = pill(Color.parseColor("#0B1B2B"), CYAN)
    }

    private fun lp(): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(0, dp(56), 1f).apply { setMargins(dp(3), dp(6), dp(3), 0) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = BG
        window.navigationBarColor = BG
        actions = Actions(this)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(BG)
            setPadding(dp(14), dp(28), dp(14), dp(10))
        }

        hud = HudView(this)
        hud.setOnClickListener { if (listening) stopVoice() else startVoice() }
        hud.setOnLongClickListener {
            toggleConvo()
            true
        }
        root.addView(hud, LinearLayout.LayoutParams(MATCH, dp(250)))

        log = TextView(this).apply {
            textSize = 15f
            setTextColor(Color.WHITE)
            setLineSpacing(0f, 1.15f)
            setPadding(dp(2), dp(6), dp(2), dp(6))
        }
        scroll = ScrollView(this).apply { addView(log) }
        root.addView(scroll, LinearLayout.LayoutParams(MATCH, 0, 1f))

        live = TextView(this).apply {
            textSize = 14f
            setTypeface(typeface, Typeface.ITALIC)
            setTextColor(MUTED)
            setPadding(dp(2), 0, dp(2), dp(4))
        }
        root.addView(live, LinearLayout.LayoutParams(MATCH, WRAP))

        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        input = EditText(this).apply {
            hint = "මෙතන type කරන්න..."
            setHintTextColor(MUTED)
            setTextColor(Color.WHITE)
            setSingleLine(true)
            imeOptions = EditorInfo.IME_ACTION_SEND
            setOnEditorActionListener { _, actionId, _ ->
                if (actionId == EditorInfo.IME_ACTION_SEND) {
                    sendTyped()
                    true
                } else {
                    false
                }
            }
        }
        row.addView(input, LinearLayout.LayoutParams(0, WRAP, 1f))
        row.addView(btn("➤").apply { setOnClickListener { sendTyped() } }, LinearLayout.LayoutParams(dp(64), dp(48)))
        root.addView(row, LinearLayout.LayoutParams(MATCH, WRAP))

        val row2 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        row2.addView(btn("🎤", 24f).apply { setOnClickListener { if (listening) stopVoice() else startVoice() } }, lp())
        langBtn = btn("සිං", 18f).apply {
            setOnClickListener {
                sinhalaMode = !sinhalaMode
                text = if (sinhalaMode) "සිං" else "EN"
                append("⚙️ Voice language: " + if (sinhalaMode) "සිංහල" else "English", MUTED)
            }
        }
        row2.addView(langBtn, lp())
        convoBtn = btn("🔁", 22f).apply { setOnClickListener { toggleConvo() } }
        row2.addView(convoBtn, lp())
        handsBtn = btn("👂", 22f).apply { setOnClickListener { toggleHandsFree() } }
        row2.addView(handsBtn, lp())
        row2.addView(btn("⚙", 22f).apply { setOnClickListener { openMenu() } }, lp())
        root.addView(row2, LinearLayout.LayoutParams(MATCH, WRAP))

        setContentView(root)

        tts = TextToSpeech(this, this)
        append(
            "🤖 ආයුබෝවන්! මම JARVIS.\nරවුම touch කරලා (හෝ 🎤) කතා කරන්න. රවුම long-press / 🔁 = Conversation mode. 'උදව්' කියන්න.",
            Color.WHITE
        )

        val need = arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.READ_CONTACTS)
            .filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (need.isNotEmpty()) requestPermissions(need.toTypedArray(), REQ_PERM)
    }

    override fun onResume() {
        super.onResume()
        resumed = true
    }

    override fun onPause() {
        resumed = false
        if (!handsFree) stopVoice()
        super.onPause()
    }

    override fun onInit(status: Int) {
        if (status != TextToSpeech.SUCCESS) {
            append("⚠️ Text-to-speech පටන් ගන්න බැරි වුණා.", MUTED)
            return
        }
        ttsReady = true
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {
                runOnUiThread {
                    hud.state = 3
                    hud.label = "SPEAKING"
                }
            }

            override fun onDone(utteranceId: String?) {
                runOnUiThread { speakingDone() }
            }

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                runOnUiThread { speakingDone() }
            }
        })
        val r = tts.setLanguage(Locale("si", "LK"))
        sinhalaTts = r >= TextToSpeech.LANG_AVAILABLE
        if (!sinhalaTts) {
            append("⚠️ Sinhala TTS voice එක නෑ. ⚙ > Sinhala voice (TTS) > Install voice data > Sinhala (Sri Lanka) download කරන්න. ඒ වෙනකම් JARVIS ලියලා පෙන්නනවා විතරයි.", MUTED)
        }
    }

    // ---------- log ----------

    private fun append(s: String, color: Int = Color.WHITE) {
        val start = logText.length
        logText.append(s).append("\n\n")
        logText.setSpan(ForegroundColorSpan(color), start, start + s.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        log.text = logText
        scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }
    }

    // ---------- speaking ----------

    private fun speak(r: Actions.Reply) {
        var spoke = false
        if (ttsReady && (r.english || sinhalaTts)) {
            tts.setLanguage(if (r.english) Locale.US else Locale("si", "LK"))
            spoke = tts.speak(r.text.take(3500), TextToSpeech.QUEUE_FLUSH, null, "jarvis") == TextToSpeech.SUCCESS
        }
        if (!spoke) afterSpeech()
    }

    private fun speakingDone() {
        hud.state = 0
        hud.label = "READY"
        afterSpeech()
    }

    /** After JARVIS finishes (or cannot) speak: keep listening if a question is pending or conversation mode is on. */
    private fun afterSpeech() {
        if (handsFree && sessionUntil != 0L) sessionUntil = System.currentTimeMillis() + 12000
        if ((pending != null || convo || handsFree) && (resumed || handsFree)) {
            ui.postDelayed({ if ((resumed || handsFree) && !listening) startVoice() }, 350)
        }
    }

    private fun reply(r: Actions.Reply) {
        append("🤖 ${r.text}", Color.WHITE)
        speak(r)
    }

    // ---------- conversation / flows ----------

    private fun updateConvoBtn() {
        convoBtn.background = pill(if (convo) CYAN else Color.parseColor("#0B1B2B"), CYAN)
        convoBtn.setTextColor(if (convo) BG else CYAN)
    }

    private fun toggleConvo() {
        convo = !convo
        emptyTurns = 0
        updateConvoBtn()
        append(
            if (convo) "🔁 Conversation mode ON. JARVIS උත්තර දීලා ඉවර වුණාම ආයෙ ඇහුම්කන් දෙනවා. නවත්තන්න 'bye' කියන්න."
            else "🔁 Conversation mode OFF",
            MUTED
        )
        if (convo && !listening) startVoice()
    }

    private fun ask(q: String, cb: (String) -> Unit) {
        pending = cb
        reply(Actions.Reply(q))
    }

    private fun isCancel(t: String): Boolean =
        t.trim().lowercase() in setOf("cancel", "epa", "එපා", "stop", "nawattanna", "අවලංගු")

    private fun waSendFlow(to: String, text: String?) {
        when {
            to.isEmpty() -> ask("කාටද message එක යවන්න ඕනේ?") { ans -> waSendFlow(ans.trim().trimEnd('.'), text) }
            text.isNullOrEmpty() -> ask("$to ට මොනවද යවන්න ඕනේ?") { ans -> waSendFlow(to, ans) }
            else -> actions.run(Cmd.WaSend(to, text)) { reply(it) }
        }
    }

    private fun waReplyFlow(text: String?) {
        if (text.isNullOrEmpty()) {
            ask("මොනවද reply කරන්න ඕනේ?") { ans -> waReplyFlow(ans) }
        } else {
            actions.run(Cmd.WaReply(text)) { reply(it) }
        }
    }

    private fun sendTyped() {
        val t = input.text.toString().trim()
        if (t.isEmpty()) return
        input.setText("")
        handle(t)
    }

    private fun handle(text: String) {
        append("🗣 $text", USERC)
        val p = pending
        if (p != null) {
            pending = null
            if (isCancel(text)) reply(Actions.Reply("හරි, අවලංගු කළා")) else p(text)
            return
        }
        val cmd = Router.route(text)
        if (cmd == Cmd.Bye || isSimple(cmd) || !aiAvailable()) runCmd(cmd) else askAi(text, cmd)
    }

    /** Clear, deterministic commands run instantly from the offline rules (no AI round trip). */
    private fun isSimple(cmd: Cmd): Boolean = when (cmd) {
        Cmd.Camera, is Cmd.Torch, is Cmd.OpenSettings, Cmd.Battery, Cmd.Time, Cmd.DateToday,
        is Cmd.Volume, is Cmd.Media, is Cmd.Alarm, is Cmd.Timer, Cmd.Weather, Cmd.News,
        Cmd.Help, Cmd.Greeting -> true
        else -> false
    }

    private fun prefsKey(): String =
        getSharedPreferences("jarvis", MODE_PRIVATE).getString("gemini_key", "") ?: ""

    /** Internet + Gemini key present -> Gemini understands everything. Otherwise the offline rules do. */
    private fun aiAvailable(): Boolean = prefsKey().isNotEmpty() && actions.online()

    private fun unknownText(): String = when {
        prefsKey().isEmpty() -> "ඒක මට තේරුණේ නෑ. Online AI පාවිච්චි කරන්න ⚙ > Gemini API key එකක් දාන්න. නැත්නම් 'උදව්' කියන්න."
        !actions.online() -> "ඒක මට තේරුණේ නෑ, Internet නැති නිසා AI එකට යන්නත් බෑ. 'උදව්' කියලා කියන්න."
        else -> "ඒක මට තේරුණේ නෑ. 'උදව්' කියලා කියන්න."
    }

    private fun runCmd(cmd: Cmd) {
        when (cmd) {
            Cmd.Bye -> {
                convo = false
                updateConvoBtn()
                reply(Actions.Reply("හරි, ආයුබෝවන්!"))
            }
            is Cmd.WaSend -> waSendFlow(cmd.to, cmd.text)
            is Cmd.WaReply -> waReplyFlow(cmd.text)
            Cmd.Unknown -> reply(Actions.Reply(unknownText()))
            else -> actions.run(cmd) { reply(it) }
        }
    }

    /** Gemini's "CMD:" line. WhatsApp: WA_SEND|name|text, WA_READ, WA_REPLY|text. Others go through the rules. */
    private fun parseAiCmd(line: String): Cmd {
        val parts = line.split("|", limit = 3).map { it.trim() }
        return when (parts[0].uppercase()) {
            "WA_SEND" -> Cmd.WaSend(parts.getOrElse(1) { "" }, parts.getOrNull(2)?.ifEmpty { null })
            "WA_READ" -> Cmd.WaRead
            "WA_REPLY" -> Cmd.WaReply(parts.getOrNull(1)?.ifEmpty { null })
            else -> Router.route(line)
        }
    }

    /** Online: Gemini decides. If it fails, fall back to the offline rules result. */
    private fun askAi(text: String, rulesCmd: Cmd) {
        append("☁️ AI...", MUTED)
        hud.state = 2
        hud.label = "THINKING"
        Ai.ask(prefsKey(), text) { ans ->
            hud.state = 0
            hud.label = "READY"
            if (ans == null || ans.startsWith("ERR:")) {
                append("⚠️ AI වැඩ කළේ නෑ (${ans?.removePrefix("ERR:") ?: "network"}). Offline rules වලින් try කරනවා.", MUTED)
                runCmd(rulesCmd)
                return@ask
            }
            val line = ans.lines().map { it.trim() }.firstOrNull { it.startsWith("CMD:", ignoreCase = true) }
            if (line != null) {
                val body = line.substring(4).trim()
                val c = parseAiCmd(body)
                if (c == Cmd.Unknown) {
                    runCmd(rulesCmd)
                } else {
                    append("☁️ → $body", MUTED)
                    runCmd(c)
                }
            } else {
                reply(Actions.Reply(ans))
            }
        }
    }

    // ---------- voice ----------

    private val listener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {}
        override fun onBeginningOfSpeech() {}
        override fun onRmsChanged(rmsdB: Float) {
            hud.level = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
        }

        override fun onBufferReceived(buffer: ByteArray?) {}
        override fun onEndOfSpeech() {
            hud.state = 2
            hud.label = "THINKING"
        }

        override fun onError(error: Int) {
            listening = false
            hud.state = 0
            hud.label = "READY"
            live.text = ""
            onVoiceError(error)
        }

        override fun onResults(results: Bundle?) {
            listening = false
            hud.state = 0
            hud.label = "READY"
            live.text = ""
            val list = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
            if (list.isNullOrEmpty()) {
                onVoiceError(SpeechRecognizer.ERROR_NO_MATCH)
                return
            }
            emptyTurns = 0
            errStreak = 0
            onHeard(list)
        }

        override fun onPartialResults(partialResults: Bundle?) {
            live.text = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull() ?: ""
        }

        override fun onEvent(eventType: Int, params: Bundle?) {}
    }

    private fun errText(e: Int): String = when (e) {
        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT, SpeechRecognizer.ERROR_SERVER ->
            "Voice recognition එකට Internet/Google ප්‍රශ්නයක් (error $e). Offline speech pack එකක් download කරලා තියෙනවද බලන්න."
        SpeechRecognizer.ERROR_AUDIO -> "Mic එකේ වැරැද්දක් (error $e)"
        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Mic permission එක දෙන්න (⚙ > Permissions)"
        12, 13 -> "මේ භාෂාව voice recognition එකට support නෑ (error $e). 'සිං' බටන් එකෙන් English කරන්න."
        else -> "Voice error $e"
    }

    private fun onVoiceError(e: Int) {
        if (handsFree && pending == null) {
            when (e) {
                SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> {
                    errStreak = 0
                    ui.postDelayed({ if (handsFree && !listening) startVoice() }, 250)
                }
                else -> {
                    errStreak++
                    if (errStreak > 8) {
                        setHandsFree(false)
                        append("👂 Hands-free නැවැත්තුවා: ${errText(e)}", MUTED)
                    } else {
                        ui.postDelayed({ if (handsFree && !listening) startVoice() }, 1200)
                    }
                }
            }
            return
        }
        when (e) {
            SpeechRecognizer.ERROR_CLIENT -> {}
            SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> {
                if (pending != null) {
                    pending = null
                    append("⏱ කිසිවක් ඇහුණේ නෑ. අවලංගු කළා.", MUTED)
                } else if (convo) {
                    emptyTurns++
                    if (emptyTurns >= 2) {
                        convo = false
                        updateConvoBtn()
                        append("🔁 කිසිවක් ඇහුණේ නෑ, Conversation mode නැවැත්තුවා", MUTED)
                    } else {
                        ui.postDelayed({ if (resumed && !listening) startVoice() }, 300)
                    }
                } else {
                    append("🎙 කිසිවක් ඇහුණේ නෑ", MUTED)
                }
            }
            SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> {
                sr?.cancel()
                append("🎙 Voice recognizer busy. ආයෙ try කරන්න.", MUTED)
            }
            else -> {
                convo = false
                pending = null
                updateConvoBtn()
                append(errText(e), MUTED)
            }
        }
        if (handsFree) ui.postDelayed({ if (handsFree && !listening) startVoice() }, 500)
    }

    private fun startVoice() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(
                arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.READ_CONTACTS), REQ_PERM
            )
            append("🎙 Mic permission දීලා ආයෙ රවුම touch කරන්න", MUTED)
            return
        }
        if (ttsReady) tts.stop()
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            startVoiceIntent()
            return
        }
        val r = sr ?: SpeechRecognizer.createSpeechRecognizer(this).also {
            it.setRecognitionListener(listener)
            sr = it
        }
        val lang = if (sinhalaMode) "si-LK" else "en-US"
        val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, lang)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, lang)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, packageName)
            // long sentences / messages: wait longer before deciding the speaker has finished
            // commands: short silence = fast answer; dictating a message: wait longer
            val dictating = pending != null
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, if (dictating) 2500L else 1400L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, if (dictating) 2000L else 1000L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 800L)
            if (!actions.online()) putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
        }
        r.cancel()
        listening = true
        hud.state = 1
        hud.label = "LISTENING"
        live.text = ""
        r.startListening(i)
    }

    private fun stopVoice() {
        sr?.cancel()
        listening = false
        live.text = ""
        if (hud.state == 1 || hud.state == 2) {
            hud.state = 0
            hud.label = "READY"
        }
    }

    /** Fallback when no in-app recognizer exists: the Google speech popup. */
    private fun startVoiceIntent() {
        val lang = if (sinhalaMode) "si-LK" else "en-US"
        val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, lang)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
            putExtra(RecognizerIntent.EXTRA_PROMPT, "JARVIS ට කියන්න...")
        }
        try {
            startActivityForResult(i, REQ_VOICE)
        } catch (e: ActivityNotFoundException) {
            append("⚠️ Voice recognition app එකක් නෑ. Google app එක install කරලා තියෙනවද බලන්න.", MUTED)
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQ_VOICE || resultCode != RESULT_OK) return
        val list = data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS) ?: return
        if (list.isEmpty()) return
        handle(list.firstOrNull { Router.route(it) != Cmd.Unknown } ?: list[0])
    }

    // ---------- hands-free / wake word ----------

    private val WAKE_SI = listOf("ජාර්විස්", "ජාවිස්", "ජාර්වීස්", "ජාවීස්", "ජාර්විස", "ජාවිස")

    /** Returns the text after the wake word ("" if only the wake word), or null if there is no wake word. */
    private fun findWake(raw: String): String? {
        val low = raw.lowercase()
        for (w in WAKE_SI) {
            val i = low.indexOf(w)
            if (i >= 0) return low.substring(i + w.length).trim()
        }
        val toks = low.split(Regex("\\s+")).filter { it.isNotEmpty() }
        for ((i, t) in toks.withIndex()) {
            val c = t.trim(',', '.', '!', '?')
            if (c.length in 5..8 && c.all { it.code < 128 } && c[0] in "jgdyt" && Router.lev(c, "jarvis") <= 2) {
                return toks.drop(i + 1).joinToString(" ")
            }
        }
        return null
    }

    private fun pickBest(list: List<String>): String =
        if (pending != null) list[0] else (list.firstOrNull { Router.route(it) != Cmd.Unknown } ?: list[0])

    private fun beep() {
        try {
            val tg = android.media.ToneGenerator(android.media.AudioManager.STREAM_MUSIC, 80)
            tg.startTone(android.media.ToneGenerator.TONE_PROP_ACK, 150)
            ui.postDelayed({ tg.release() }, 500)
        } catch (e: Exception) {
        }
    }

    /** Result of a recognition: in hands-free mode only text after "Hey JARVIS" (or during an active session) is used. */
    private fun onHeard(list: List<String>) {
        if (!handsFree || pending != null) {
            handle(pickBest(list))
            return
        }
        val now = System.currentTimeMillis()
        for (cand in list) {
            val rest = findWake(cand) ?: continue
            sessionUntil = now + 15000
            if (rest.isBlank()) {
                beep()
                append("👂 ඔව්, කියන්න...", MUTED)
                ui.postDelayed({ if (!listening) startVoice() }, 200)
            } else {
                handle(rest)
            }
            return
        }
        if (now < sessionUntil) {
            sessionUntil = now + 15000
            handle(pickBest(list))
            return
        }
        ui.postDelayed({ if (!listening) startVoice() }, 150)
    }

    private fun setHandsFree(on: Boolean) {
        handsFree = on
        handsBtn.background = pill(if (on) CYAN else Color.parseColor("#0B1B2B"), CYAN)
        handsBtn.setTextColor(if (on) BG else CYAN)
        if (!on) {
            KeepAlive.onStop = null
            stopService(Intent(this, KeepAliveService::class.java))
            stopVoice()
        }
    }

    private fun toggleHandsFree() {
        if (handsFree) {
            setHandsFree(false)
            append("👂 Hands-free OFF", MUTED)
            return
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.READ_CONTACTS), REQ_PERM)
            append("🎙 Mic permission දීලා ආයෙ 👂 ඔබන්න", MUTED)
            return
        }
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQ_PERM)
        }
        try {
            startForegroundService(Intent(this, KeepAliveService::class.java))
        } catch (e: Exception) {
            append("⚠️ Background service පටන් ගන්න බැරි වුණා: ${e.message}", MUTED)
            return
        }
        KeepAlive.onStop = {
            runOnUiThread {
                setHandsFree(false)
                append("👂 Hands-free OFF (notification එකෙන්)", MUTED)
            }
        }
        sessionUntil = 0L
        errStreak = 0
        setHandsFree(true)
        append("👂 Hands-free ON. Phone එක background එකේ තිබුණත් 'Hey JARVIS' / 'ජාර්විස්' කියලා commands කියන්න. Notification එකේ Stop එකෙන් නවත්තන්න.", MUTED)
        if (!Settings.canDrawOverlays(this)) {
            append("ℹ️ Background එකේදී camera/app open වෙන්න ⚙ > 'Display over other apps' JARVIS ට දෙන්න.", MUTED)
        }
        if (!listening) startVoice()
    }

    // ---------- settings menu ----------

    private fun openSettings(action: String, note: String? = null) {
        try {
            startActivity(Intent(action))
            if (note != null) append(note, MUTED)
        } catch (e: Exception) {
            append("⚠️ Settings page එක open කරන්න බැරි වුණා. Phone Settings වලින් හොයාගන්න.", MUTED)
        }
    }

    private fun openMenu() {
        val items = arrayOf(
            "🔔 WhatsApp messages කියවන්න (Notification access)",
            "♿ Message auto-send (Accessibility)",
            "🔊 Sinhala voice (TTS)",
            "🔑 Gemini API key",
            "🎙 Mic / Contacts permissions",
            "🪟 Background වල app open කරන්න (Display over other apps)",
            "🔋 Battery: Unrestricted (background වල නොනැවතී ඉන්න)"
        )
        AlertDialog.Builder(this, AlertDialog.THEME_DEVICE_DEFAULT_DARK)
            .setTitle("JARVIS settings")
            .setItems(items) { _, which ->
                val restricted = "ℹ️ Android 13+ වල 'Restricted setting' කියලා block වුණොත්: Phone Settings > Apps > JARVIS > ⋮ > Allow restricted settings, ආයෙ try කරන්න."
                when (which) {
                    0 -> openSettings(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS, "JARVIS on කරන්න. $restricted")
                    1 -> openSettings(Settings.ACTION_ACCESSIBILITY_SETTINGS, "Downloaded apps > JARVIS on කරන්න. $restricted")
                    2 -> openSettings("com.android.settings.TTS_SETTINGS")
                    3 -> askKey()
                    5 -> openSettings(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, "JARVIS තෝරලා on කරන්න.")
                    6 -> openSettings(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS, "JARVIS ට Unrestricted / Not optimized දෙන්න.")
                    4 -> requestPermissions(
                        arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.READ_CONTACTS), REQ_PERM
                    )
                }
            }
            .show()
    }

    private fun askKey() {
        val prefs = getSharedPreferences("jarvis", MODE_PRIVATE)
        val et = EditText(this).apply {
            hint = "Gemini API key (AIza...)"
            setSingleLine(true)
            setText(prefs.getString("gemini_key", ""))
        }
        AlertDialog.Builder(this, AlertDialog.THEME_DEVICE_DEFAULT_DARK)
            .setTitle("Gemini API key")
            .setMessage("aistudio.google.com/apikey එකෙන් free key එකක් ගන්න. Key එක save වෙන්නේ මේ phone එකේ විතරයි.")
            .setView(et)
            .setPositiveButton("Save") { _, _ ->
                prefs.edit().putString("gemini_key", et.text.toString().trim()).apply()
                append("🔑 Key එක save කළා. දැන් rules වලට තේරෙන්නැති දේවල් AI එකට යනවා.", MUTED)
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (handsFree) moveTaskToBack(true) else super.onBackPressed()
    }

    override fun onDestroy() {
        if (handsFree) {
            KeepAlive.onStop = null
            stopService(Intent(this, KeepAliveService::class.java))
        }
        sr?.destroy()
        if (::tts.isInitialized) {
            tts.stop()
            tts.shutdown()
        }
        super.onDestroy()
    }
}
