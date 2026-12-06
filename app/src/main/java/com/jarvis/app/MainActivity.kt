package com.jarvis.app

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.speech.RecognizerIntent
import android.speech.tts.TextToSpeech
import android.view.Gravity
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

    private lateinit var tts: TextToSpeech
    private lateinit var actions: Actions
    private lateinit var log: TextView
    private lateinit var scroll: ScrollView
    private lateinit var input: EditText
    private lateinit var langBtn: Button

    private var ttsReady = false
    private var sinhalaTts = false
    private var sinhalaMode = true

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        actions = Actions(this)
        tts = TextToSpeech(this, this)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#0B1220"))
            setPadding(dp(16), dp(36), dp(16), dp(16))
        }

        root.addView(TextView(this).apply {
            text = "JARVIS"
            textSize = 28f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor("#4FC3F7"))
        })

        log = TextView(this).apply {
            textSize = 16f
            setTextColor(Color.WHITE)
            setLineSpacing(0f, 1.15f)
            setPadding(0, dp(8), 0, dp(8))
        }
        scroll = ScrollView(this).apply { addView(log) }
        root.addView(scroll, LinearLayout.LayoutParams(MATCH, 0, 1f))

        // text input row
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        input = EditText(this).apply {
            hint = "මෙතන type කරන්න..."
            setHintTextColor(Color.parseColor("#7A869A"))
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
        row.addView(Button(this).apply {
            text = "යවන්න"
            setOnClickListener { sendTyped() }
        })
        root.addView(row, LinearLayout.LayoutParams(MATCH, WRAP))

        // mic + language + tts settings
        val row2 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        row2.addView(Button(this).apply {
            text = "🎤  කතා කරන්න"
            textSize = 18f
            setOnClickListener { startVoice() }
        }, LinearLayout.LayoutParams(0, dp(64), 1f))
        langBtn = Button(this).apply {
            text = "සිං"
            setOnClickListener {
                sinhalaMode = !sinhalaMode
                text = if (sinhalaMode) "සිං" else "EN"
                append("⚙️ Voice language: " + if (sinhalaMode) "සිංහල" else "English")
            }
        }
        row2.addView(langBtn, LinearLayout.LayoutParams(WRAP, dp(64)))
        row2.addView(Button(this).apply {
            text = "🔊"
            setOnClickListener {
                try {
                    startActivity(Intent("com.android.settings.TTS_SETTINGS"))
                } catch (e: Exception) {
                    append("⚠️ TTS settings open කරන්න බැරි වුණා. Settings > Text-to-speech බලන්න.")
                }
            }
        }, LinearLayout.LayoutParams(WRAP, dp(64)))
        root.addView(row2, LinearLayout.LayoutParams(MATCH, WRAP))

        setContentView(root)
        append("🤖 ආයුබෝවන්! මම JARVIS. මයික් බටන් එක ඔබලා කතා කරන්න, නැත්නම් type කරන්න. 'උදව්' කියලා කිව්වොත් මට පුළුවන් දේවල් කියන්නම්.")
    }

    override fun onInit(status: Int) {
        if (status != TextToSpeech.SUCCESS) {
            append("⚠️ Text-to-speech පටන් ගන්න බැරි වුණා.")
            return
        }
        ttsReady = true
        val r = tts.setLanguage(Locale("si", "LK"))
        sinhalaTts = r >= TextToSpeech.LANG_AVAILABLE
        if (!sinhalaTts) {
            append("⚠️ Sinhala TTS voice එක නෑ. 🔊 බටන් එකෙන් Google TTS > Install voice data > Sinhala (Sri Lanka) download කරන්න. ඒ වෙනකම් JARVIS කතා කරන්නේ නෑ, ලියලා පෙන්නනවා විතරයි.")
        }
    }

    private fun append(s: String) {
        log.append(s + "\n\n")
        scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }
    }

    private fun speak(r: Actions.Reply) {
        if (!ttsReady) return
        if (r.english) {
            tts.setLanguage(Locale.US)
        } else {
            if (!sinhalaTts) return
            tts.setLanguage(Locale("si", "LK"))
        }
        tts.speak(r.text, TextToSpeech.QUEUE_FLUSH, null, "jarvis")
    }

    private fun sendTyped() {
        val t = input.text.toString().trim()
        if (t.isEmpty()) return
        input.setText("")
        handle(t)
    }

    private fun handle(text: String) {
        append("🗣 $text")
        val cmd = Router.route(text)
        actions.run(cmd) { reply ->
            append("🤖 ${reply.text}")
            speak(reply)
        }
    }

    private fun startVoice() {
        val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, if (sinhalaMode) "si-LK" else "en-US")
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, if (sinhalaMode) "si-LK" else "en-US")
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
            putExtra(RecognizerIntent.EXTRA_PROMPT, "JARVIS ට කියන්න...")
        }
        try {
            startActivityForResult(i, REQ_VOICE)
        } catch (e: ActivityNotFoundException) {
            append("⚠️ Voice recognition app එකක් නෑ. Google app එක install කරලා තියෙනවද බලන්න.")
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQ_VOICE || resultCode != RESULT_OK) return
        val list = data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS) ?: return
        if (list.isEmpty()) return
        // pick the first recognition candidate that JARVIS understands
        val pick = list.firstOrNull { Router.route(it) != Cmd.Unknown } ?: list[0]
        handle(pick)
    }

    override fun onDestroy() {
        if (::tts.isInitialized) {
            tts.stop()
            tts.shutdown()
        }
        super.onDestroy()
    }
}
