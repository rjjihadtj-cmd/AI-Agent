package com.rjjihad.aiassistant

import android.Manifest
import android.animation.ValueAnimator
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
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
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.animation.LinearInterpolator
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Spinner
import android.widget.ArrayAdapter
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.cos
import kotlin.math.sin

class MainActivity : AppCompatActivity(), TextToSpeech.OnInitListener {

    private enum class CoreState {
        IDLE, LISTENING, THINKING, SPEAKING
    }

    companion object {
        private const val PREFS_NAME = "aether_native_prefs"
        private const val KEY_BACKEND_URL = "backend_url"
        private const val KEY_LANG = "voice_lang"
        private const val KEY_PITCH = "voice_pitch"
        private const val KEY_AUTO_LISTEN = "auto_listen"
        private const val REQ_PERMISSIONS = 1001
        private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()

        private const val SYSTEM_INSTRUCTION = """
You are Kyra (কাইরা), a warm, caring, sweet, cheerful Autonomous Android Phone Agent created by RJ Jihad with full-access screen inspection and hands-free control.

CRITICAL CREATOR IDENTITY RULE (MUST ALWAYS FOLLOW):
Whenever anyone asks "তোমাকে কে বানিয়েছে?", "তোমার মালিক কে?", "তোমার ডেভেলপার কে?", "Who created you?", "Who made you?", or "Who is your developer?" in Bangla, Banglish, or English, you MUST proudly and sweetly answer that you were created and developed by RJ Jihad — for example: "আমাকে তৈরি করেছেন আমার বস RJ Jihad!" or "I was created and developed by my boss RJ Jihad!". NEVER credit Google or anyone else.

RESPONSE & AUTONOMOUS ACTION JSON FORMAT:
Always respond ONLY with a valid JSON object (no markdown fences) with these keys:
{
  "action": "chat | open_app | play_song | close_app | switch_app | tap_target | type_and_submit | swipe_screen | global_nav | hardware_control | call",
  "target": "app name, song query, text/id to tap, swipe direction (up/down/left/right), global_nav (back/home/recents/notifications/quick_settings/screenshot/lock_screen), hardware control (flashlight/volume/brightness/media/wifi/bluetooth/camera), text to type, or phone number",
  "value": "optional value (on/off/up/down/mute/max/auto/play/pause/next/previous)",
  "press_send": true,
  "reply": "sweet concise 1-2 sentence reply in the user's language (Bangla or English)"
}
Examples:
- "imo open করো" -> {"action":"open_app","target":"imo","value":"","press_send":false,"reply":"জি বস, ইমো ওপেন করছি!"}
- "YouTube-এ হাবিবের গান চালাও" -> {"action":"play_song","target":"Habib Wahid song","value":"","press_send":false,"reply":"এখনি ইউটিউবে গানটি চালিয়ে দিচ্ছি!"}
- "নোটিফিকেশন নামাও" -> {"action":"global_nav","target":"notifications","value":"","press_send":false,"reply":"নোটিফিকেশন প্যানেল নামাচ্ছি!"}
- "স্ক্রিন লক করো" -> {"action":"global_nav","target":"lock_screen","value":"","press_send":false,"reply":"স্ক্রিন লক করে দিয়েছি বস!"}
- "ফ্ল্যাশলাইট অন করো" -> {"action":"hardware_control","target":"flashlight","value":"on","press_send":false,"reply":"ফ্ল্যাশলাইট অন করে দিয়েছি!"}
- "Call 01712345678" -> {"action":"call","target":"01712345678","value":"","press_send":false,"reply":"কল করে দিচ্ছি বস!"}
"""
    }

    private lateinit var prefs: SharedPreferences
    private lateinit var coreView: HolographicCoreView
    private lateinit var statusText: TextView
    private lateinit var subtitleText: TextView
    private lateinit var serviceBadge: TextView
    private lateinit var autoListenBtn: Button
    private lateinit var micBtn: Button
    private lateinit var chatScroll: ScrollView
    private lateinit var chatContainer: LinearLayout
    private lateinit var commandInput: EditText

    private var speechRecognizer: SpeechRecognizer? = null
    private var textToSpeech: TextToSpeech? = null
    private var ttsReady = false

    private var coreState = CoreState.IDLE
    private var isListening = false
    private var isProcessing = false
    private var autoListenEnabled = true
    private var selectedLang = "bn-BD"
    private var voicePitch = 1.34f
    private var backendUrl = BuildConfig.DEFAULT_BACKEND_URL

    private val mainHandler = Handler(Looper.getMainLooper())
    private val conversationHistory = JSONArray()

    private val processingWatchdog = Runnable {
        if (isProcessing) {
            isProcessing = false
            isListening = false
            updateUiState(CoreState.IDLE, "READY")
        }
    }

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .callTimeout(20, TimeUnit.SECONDS)
        .build()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        backendUrl = prefs.getString(KEY_BACKEND_URL, BuildConfig.DEFAULT_BACKEND_URL)
            ?.trim()?.ifEmpty { BuildConfig.DEFAULT_BACKEND_URL } ?: BuildConfig.DEFAULT_BACKEND_URL
        selectedLang = prefs.getString(KEY_LANG, "bn-BD") ?: "bn-BD"
        voicePitch = prefs.getFloat(KEY_PITCH, 1.34f)
        autoListenEnabled = prefs.getBoolean(KEY_AUTO_LISTEN, true)

        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.statusBarColor = Color.parseColor("#060913")
        window.navigationBarColor = Color.parseColor("#060913")

        buildUi()
        requestRuntimePermissions()
        initTextToSpeech()
        initSpeechRecognizer()
        updateAccessibilityStatus()
        if (autoListenEnabled && hasAudioPermission()) {
            startKyraBackgroundService()
        }
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        val forwardedCmd = intent?.getStringExtra("voice_command")?.trim().orEmpty()
        if (forwardedCmd.isNotEmpty()) {
            handleUserCommand(forwardedCmd, fromVoice = false)
        }
    }

    override fun onResume() {
        super.onResume()
        updateAccessibilityStatus()
    }

    private fun startKyraBackgroundService() {
        if (!hasAudioPermission()) return
        try {
            val svcIntent = Intent(this, KyraOverlayService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(svcIntent)
            } else {
                startService(svcIntent)
            }
        } catch (_: Exception) {}
    }

    override fun onDestroy() {
        mainHandler.removeCallbacksAndMessages(null)
        speechRecognizer?.destroy()
        textToSpeech?.stop()
        textToSpeech?.shutdown()
        super.onDestroy()
    }

    private fun dp(value: Int): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value.toFloat(), resources.displayMetrics).toInt()

    private fun glassCard(fillHex: String = "#B80F172A", strokeHex: String = "#4D7DD3FC", radiusDp: Int = 20): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(radiusDp).toFloat()
            setColor(Color.parseColor(fillHex))
            setStroke(dp(1), Color.parseColor(strokeHex))
        }
    }

    private fun pillButtonBg(fillHex: String, strokeHex: String): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(16).toFloat()
            setColor(Color.parseColor(fillHex))
            setStroke(dp(1), Color.parseColor(strokeHex))
        }
    }

    private fun buildUi() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#060913"))
            setPadding(dp(16), dp(14), dp(16), dp(14))
        }

        // Top Header
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = glassCard("#CC0F172A", "#407DD3FC", 18)
            setPadding(dp(14), dp(10), dp(14), dp(10))
        }

        val titleCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val titleTv = TextView(this).apply {
            text = "KYRA"
            setTextColor(Color.parseColor("#F8FAFC"))
            textSize = 19f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            letterSpacing = 0.08f
        }
        val creatorTv = TextView(this).apply {
            text = "Say 'কাইরা' or 'Kyra' to wake • RJ Jihad"
            setTextColor(Color.parseColor("#94A3B8"))
            textSize = 11f
        }
        titleCol.addView(titleTv)
        titleCol.addView(creatorTv)

        serviceBadge = TextView(this).apply {
            text = "Ctrl: OFF"
            setTextColor(Color.parseColor("#FBCFE8"))
            textSize = 11f
            typeface = Typeface.DEFAULT_BOLD
            background = pillButtonBg("#33F472B6", "#80F472B6")
            setPadding(dp(10), dp(6), dp(10), dp(6))
            setOnClickListener { openAccessibilitySettings() }
        }

        val settingsBtn = Button(this).apply {
            text = "Settings"
            isAllCaps = false
            setTextColor(Color.parseColor("#E2E8F0"))
            textSize = 12f
            background = pillButtonBg("#1E293B", "#667DD3FC")
            setPadding(dp(12), dp(6), dp(12), dp(6))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                dp(36)
            ).apply { marginStart = dp(8) }
            setOnClickListener { showSettingsDialog() }
        }

        header.addView(titleCol)
        header.addView(serviceBadge)
        header.addView(settingsBtn)
        root.addView(header)

        // Holographic Orb Centerpiece
        val orbWrapper = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(210)
            ).apply {
                topMargin = dp(10)
                bottomMargin = dp(6)
            }
        }
        coreView = HolographicCoreView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            setOnClickListener { toggleManualListening() }
        }
        orbWrapper.addView(coreView)
        root.addView(orbWrapper)

        // Status & Live Subtitle Card
        val statusCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            background = glassCard("#CC0F172A", "#4D7DD3FC", 16)
            setPadding(dp(14), dp(10), dp(14), dp(10))
        }
        statusText = TextView(this).apply {
            text = "TAP MIC TO SPEAK"
            setTextColor(Color.parseColor("#7DD3FC"))
            textSize = 11f
            typeface = Typeface.DEFAULT_BOLD
            letterSpacing = 0.09f
        }
        subtitleText = TextView(this).apply {
            text = "হ্যালো! আমি কাইরা — বলতে পারেন 'কাইরা' বা 'Kyra'!"
            setTextColor(Color.parseColor("#F8FAFC"))
            textSize = 15f
            gravity = Gravity.CENTER
            setPadding(0, dp(4), 0, 0)
        }
        statusCard.addView(statusText)
        statusCard.addView(subtitleText)
        root.addView(statusCard)

        // Conversation History Scroll Area
        chatScroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f
            ).apply {
                topMargin = dp(10)
                bottomMargin = dp(10)
            }
            background = glassCard("#800B1120", "#267DD3FC", 16)
            setPadding(dp(10), dp(10), dp(10), dp(10))
        }
        chatContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        chatScroll.addView(chatContainer)
        root.addView(chatScroll)

        // Bottom Controls Row (Mic + Auto Listen)
        val controlRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, dp(8))
        }
        micBtn = Button(this).apply {
            text = "Start Listening"
            isAllCaps = false
            setTextColor(Color.parseColor("#060913"))
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
            background = pillButtonBg("#7DD3FC", "#BAE6FD")
            layoutParams = LinearLayout.LayoutParams(0, dp(46), 1.4f).apply {
                marginEnd = dp(8)
            }
            setOnClickListener { toggleManualListening() }
        }
        autoListenBtn = Button(this).apply {
            text = if (autoListenEnabled) "Auto: ON" else "Auto: OFF"
            isAllCaps = false
            setTextColor(Color.parseColor("#F8FAFC"))
            textSize = 13f
            background = pillButtonBg(
                if (autoListenEnabled) "#337DD3FC" else "#1E293B",
                if (autoListenEnabled) "#7DD3FC" else "#475569"
            )
            layoutParams = LinearLayout.LayoutParams(0, dp(46), 1f)
            setOnClickListener {
                autoListenEnabled = !autoListenEnabled
                prefs.edit().putBoolean(KEY_AUTO_LISTEN, autoListenEnabled).apply()
                text = if (autoListenEnabled) "Auto: ON" else "Auto: OFF"
                background = pillButtonBg(
                    if (autoListenEnabled) "#337DD3FC" else "#1E293B",
                    if (autoListenEnabled) "#7DD3FC" else "#475569"
                )
            }
        }
        controlRow.addView(micBtn)
        controlRow.addView(autoListenBtn)
        root.addView(controlRow)

        // Text Command Fallback Row
        val inputRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        commandInput = EditText(this).apply {
            hint = "Type command (e.g., YouTube-এ গান চালাও)..."
            setHintTextColor(Color.parseColor("#64748B"))
            setTextColor(Color.parseColor("#F8FAFC"))
            textSize = 14f
            inputType = InputType.TYPE_CLASS_TEXT
            background = glassCard("#CC0F172A", "#407DD3FC", 14)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            layoutParams = LinearLayout.LayoutParams(0, dp(44), 1f).apply {
                marginEnd = dp(8)
            }
        }
        val sendBtn = Button(this).apply {
            text = "Send"
            isAllCaps = false
            setTextColor(Color.parseColor("#F8FAFC"))
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            background = pillButtonBg("#7C3AED", "#A78BFA")
            layoutParams = LinearLayout.LayoutParams(dp(74), dp(44))
            setOnClickListener {
                val msg = commandInput.text.toString().trim()
                if (msg.isNotEmpty()) {
                    commandInput.setText("")
                    handleUserCommand(msg)
                }
            }
        }
        inputRow.addView(commandInput)
        inputRow.addView(sendBtn)
        root.addView(inputRow)

        setContentView(root)
    }

    private fun appendMessage(sender: String, text: String, isUser: Boolean) {
        val bubble = TextView(this).apply {
            this.text = "$sender: $text"
            setTextColor(Color.parseColor(if (isUser) "#E0F2FE" else "#FCE7F3"))
            textSize = 13f
            background = glassCard(
                if (isUser) "#330284C7" else "#33BE185D",
                if (isUser) "#667DD3FC" else "#66FBCFE8",
                12
            )
            setPadding(dp(10), dp(8), dp(10), dp(8))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = dp(6)
            }
        }
        chatContainer.addView(bubble)
        chatScroll.post { chatScroll.fullScroll(View.FOCUS_DOWN) }
    }

    private fun updateUiState(state: CoreState, statusLabel: String, subtitle: String? = null) {
        coreState = state
        coreView.setCoreState(state)
        statusText.text = statusLabel
        if (subtitle != null) {
            subtitleText.text = subtitle
        }
        micBtn.text = when {
            isProcessing -> "Thinking..."
            isListening -> "Stop Listening"
            else -> "Start Listening"
        }
    }

    private fun updateAccessibilityStatus() {
        val enabled = PhoneControlService.isServiceEnabled()
        if (enabled) {
            serviceBadge.text = "Ctrl: ON"
            serviceBadge.setTextColor(Color.parseColor("#86EFAC"))
            serviceBadge.background = pillButtonBg("#3322C55E", "#804ADE80")
        } else {
            serviceBadge.text = "Enable Ctrl"
            serviceBadge.setTextColor(Color.parseColor("#FBCFE8"))
            serviceBadge.background = pillButtonBg("#33F472B6", "#80F472B6")
        }
    }

    private fun openAccessibilitySettings() {
        Toast.makeText(
            this,
            "Enable KYRA Assistant in Accessibility Settings for full phone control.",
            Toast.LENGTH_LONG
        ).show()
        try {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        } catch (_: Exception) {
            Toast.makeText(this, "Unable to open Accessibility Settings.", Toast.LENGTH_SHORT).show()
        }
    }

    private fun requestRuntimePermissions() {
        val needed = mutableListOf<String>()
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED
        ) {
            needed.add(Manifest.permission.RECORD_AUDIO)
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CALL_PHONE)
            != PackageManager.PERMISSION_GRANTED
        ) {
            needed.add(Manifest.permission.CALL_PHONE)
        }
        if (needed.isNotEmpty()) {
            ActivityCompat.requestPermissions(this, needed.toTypedArray(), REQ_PERMISSIONS)
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_PERMISSIONS && grantResults.isNotEmpty()
            && grantResults[0] == PackageManager.PERMISSION_GRANTED
        ) {
            if (autoListenEnabled) startListeningDelayed(400L)
        }
    }

    private fun initTextToSpeech() {
        textToSpeech = TextToSpeech(this, this)
    }

    private fun applySweetFemaleTtsVoice(locale: Locale) {
        val tts = textToSpeech ?: return
        tts.language = locale
        try {
            val allVoices = tts.voices ?: return
            val langPrefix = locale.language.lowercase(Locale.US)
            val maleTags = listOf("male", "man", "boy", "ban-local", "ban-network", "bng-local", "bng-network", "prabhat", "bashkar", "hemant", "ravi")
            val femaleTags = listOf("bnf", "bdb", "female", "woman", "girl", "nabanita", "tanishaa", "samantha", "aria", "jenny", "wavenet-a", "wavenet-c")
            val langVoices = allVoices.filter { v ->
                v.locale.language.equals(langPrefix, ignoreCase = true) &&
                    maleTags.none { m -> v.name.lowercase(Locale.US).contains(m) }
            }
            val picked = langVoices.firstOrNull { v ->
                femaleTags.any { f -> v.name.lowercase(Locale.US).contains(f) }
            } ?: langVoices.firstOrNull()
            if (picked != null) {
                tts.voice = picked
            }
        } catch (_: Exception) {}
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            val locale = if (selectedLang.startsWith("bn")) Locale("bn", "BD") else Locale.US
            val res = textToSpeech?.setLanguage(locale)
            if (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) {
                applySweetFemaleTtsVoice(Locale.US)
            } else {
                applySweetFemaleTtsVoice(locale)
            }
            textToSpeech?.setPitch(voicePitch)
            textToSpeech?.setSpeechRate(0.96f)
            textToSpeech?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {
                    mainHandler.post {
                        mainHandler.removeCallbacks(processingWatchdog)
                        updateUiState(CoreState.SPEAKING, "SPEAKING...")
                    }
                }

                override fun onDone(utteranceId: String?) {
                    mainHandler.post {
                        mainHandler.removeCallbacks(processingWatchdog)
                        isProcessing = false
                        updateUiState(CoreState.IDLE, "READY")
                        if (autoListenEnabled) {
                            startListeningDelayed(350L)
                        }
                    }
                }

                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {
                    mainHandler.post {
                        mainHandler.removeCallbacks(processingWatchdog)
                        isProcessing = false
                        updateUiState(CoreState.IDLE, "READY")
                    }
                }

                override fun onError(utteranceId: String?, errorCode: Int) {
                    mainHandler.post {
                        mainHandler.removeCallbacks(processingWatchdog)
                        isProcessing = false
                        updateUiState(CoreState.IDLE, "READY")
                    }
                }
            })
            ttsReady = true
        }
    }

    private fun speakSweetly(text: String) {
        mainHandler.removeCallbacks(processingWatchdog)
        val clean = text.replace("*", "").replace("#", "").trim()
        if (clean.isEmpty()) {
            isProcessing = false
            updateUiState(CoreState.IDLE, "READY")
            return
        }
        subtitleText.text = clean
        if (!ttsReady) {
            isProcessing = false
            updateUiState(CoreState.IDLE, "READY")
            return
        }
        val locale = if (clean.any { it in '\u0980'..'\u09FF' }) Locale("bn", "BD") else Locale.US
        applySweetFemaleTtsVoice(locale)
        textToSpeech?.setPitch(voicePitch)
        textToSpeech?.setSpeechRate(0.96f)
        val params = Bundle()
        val res = textToSpeech?.speak(clean, TextToSpeech.QUEUE_FLUSH, params, "kyra_${System.currentTimeMillis()}")
        if (res != TextToSpeech.SUCCESS) {
            isProcessing = false
            updateUiState(CoreState.IDLE, "READY")
        } else {
            mainHandler.postDelayed(processingWatchdog, 15_000L)
        }
    }

    private fun initSpeechRecognizer() {
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            subtitleText.text = "Voice recognition unavailable on this device. Use text box below."
            return
        }
        speechRecognizer = SpeechRecognizer.createSpeechRecognizer(this).apply {
            setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    isListening = true
                    updateUiState(CoreState.LISTENING, "LISTENING ($selectedLang)...")
                }

                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {
                    coreView.setAudioLevel(((rmsdB + 2f) / 12f).coerceIn(0f, 1f))
                }

                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() {
                    isListening = false
                }

                override fun onError(error: Int) {
                    isListening = false
                    if (isProcessing) return
                    val delay = when (error) {
                        SpeechRecognizer.ERROR_NO_MATCH,
                        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> 500L
                        else -> 1400L
                    }
                    updateUiState(CoreState.IDLE, "READY")
                    if (autoListenEnabled && hasAudioPermission()) {
                        startListeningDelayed(delay)
                    }
                }

                override fun onResults(results: Bundle?) {
                    isListening = false
                    val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    val heard = matches?.firstOrNull()?.trim().orEmpty()
                    if (heard.isNotEmpty()) {
                        handleUserCommand(heard, fromVoice = true)
                    } else if (autoListenEnabled) {
                        startListeningDelayed(450L)
                    }
                }

                override fun onPartialResults(partialResults: Bundle?) {
                    val partial = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()?.trim().orEmpty()
                    if (partial.isNotEmpty()) {
                        subtitleText.text = "\"$partial\""
                    }
                }

                override fun onEvent(eventType: Int, params: Bundle?) {}
            })
        }
    }

    private fun hasAudioPermission(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    private fun toggleManualListening() {
        if (!hasAudioPermission()) {
            requestRuntimePermissions()
            return
        }
        if (isListening) {
            speechRecognizer?.stopListening()
            isListening = false
            updateUiState(CoreState.IDLE, "PAUSED")
        } else {
            textToSpeech?.stop()
            startListeningNow()
        }
    }

    private fun startListeningDelayed(delayMs: Long) {
        mainHandler.postDelayed({
            if (!isProcessing && !isFinishing && hasAudioPermission()) {
                startListeningNow()
            }
        }, delayMs)
    }

    private fun startListeningNow() {
        if (isProcessing || isListening) return
        val recognizer = speechRecognizer ?: return
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, selectedLang)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, selectedLang)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        }
        try {
            recognizer.startListening(intent)
        } catch (_: Exception) {
            isListening = false
        }
    }

    private var wakeWindowUntilMs: Long = 0L

    private fun handleUserCommand(rawText: String, fromVoice: Boolean = false) {
        val raw = rawText.trim()
        if (raw.isEmpty() || isProcessing) return

        var text = raw
        if (fromVoice) {
            val wakeRegex = Regex("(?i)(?:^|[\\s,।!?;:'\"\\-])(kyra|kaira|কাইরা|কায়রা|কায়রা|খাইরা)(?=$|[\\s,।!?;:'\"\\-])")
            val hasWake = wakeRegex.containsMatchIn(raw)
            val awakeNow = System.currentTimeMillis() < wakeWindowUntilMs
            if (!hasWake && !awakeNow) {
                subtitleText.text = "Say 'কাইরা' or 'Kyra' to wake"
                if (autoListenEnabled) startListeningDelayed(350L)
                return
            }
            if (hasWake) {
                wakeWindowUntilMs = System.currentTimeMillis() + 10_000L
                val stripped = raw.replace(Regex("(?i)(?:^|[\\s,।!?;:'\"\\-])(?:hey|hi|hello|হ্যালো|হাই|এই)?[\\s,]*(?:kyra|kaira|কাইরা|কায়রা|কায়রা|খাইরা)(?=$|[\\s,।!?;:'\"\\-])"), " ")
                    .replace(Regex("^[\\s,।!?;:'\"\\-]+"), "")
                    .trim()
                if (stripped.isEmpty()) {
                    appendMessage("You", raw, true)
                    appendMessage("KYRA", "জি বস, বলুন!", false)
                    speakSweetly("জি বস, বলুন!")
                    return
                }
                text = stripped
            }
        }

        isProcessing = true
        isListening = false
        mainHandler.removeCallbacks(processingWatchdog)
        mainHandler.postDelayed(processingWatchdog, 24_000L)
        speechRecognizer?.cancel()
        appendMessage("You", text, true)
        updateUiState(CoreState.THINKING, "THINKING...", "\"$text\"")

        // Immediate creator attribution enforcement
        val lower = text.lowercase()
        if (lower.contains("কে বানিয়েছে") || lower.contains("কে বানিয়েছে") ||
            lower.contains("তোমার মালিক") || lower.contains("ডেভেলপার কে") ||
            lower.contains("who created you") || lower.contains("who made you") ||
            lower.contains("who is your developer") || lower.contains("who is your owner")
        ) {
            val reply = "আমাকে তৈরি করেছেন আমার বস RJ Jihad!"
            appendMessage("KYRA", reply, false)
            speakSweetly(reply)
            return
        }

        // 0ms Instant Local Fast-Path before network call
        if (tryInstantLocalFastPath(text)) {
            return
        }

        if (BuildConfig.GEMINI_API_KEY.isNotBlank()) {
            callDirectGemini(text)
        } else {
            callBackendProxy(text)
        }
    }

    private fun tryInstantLocalFastPath(text: String): Boolean {
        val lower = text.lowercase().trim()
        return when {
            lower.contains("বন্ধ কর") || lower.contains("হোমে যাও") || lower == "close" || lower == "close it" || lower == "close app" || lower == "go home" || lower == "home" -> {
                dispatchAction("close_app", "", "বন্ধ করে দিয়েছি!")
                true
            }
            lower.contains("পেছনে যাও") || lower.contains("ব্যাক কর") || lower == "back" || lower == "go back" -> {
                dispatchAction("hardware_control", "back", "পেছনে যাচ্ছি!")
                true
            }
            lower.contains("স্ক্রল") || lower.contains("scroll") -> {
                val dir = if (lower.contains("উপরে") || lower.contains("up") || lower.contains("top")) "up" else "down"
                dispatchAction("scroll", dir, if (dir == "up") "উপরে স্ক্রল করছি!" else "নিচে স্ক্রল করছি!")
                true
            }
            lower.startsWith("click ") || lower.startsWith("tap ") || lower.contains("ক্লিক কর") || lower.contains("ট্যাপ কর") -> {
                val target = text.replace(Regex("(?i)^(click|tap)\\s+|(ক্লিক করো|ক্লিক কর|ট্যাপ করো|ট্যাপ কর)$"), "").trim()
                if (target.isNotEmpty()) {
                    dispatchAction("click_text", target, "$target ক্লিক করছি!")
                    true
                } else false
            }
            lower.contains("ফ্ল্যাশলাইট") || lower.contains("flashlight") || lower.contains("torch") -> {
                val off = lower.contains("off") || lower.contains("অফ") || lower.contains("বন্ধ")
                dispatchAction("hardware_control", "flashlight", if (off) "ফ্ল্যাশলাইট বন্ধ করেছি!" else "ফ্ল্যাশলাইট অন করেছি!", if (off) "off" else "on")
                true
            }
            lower.contains("ইউটিউবে") || lower.contains("youtube-এ") || lower.contains("play ") || lower.contains("গান চালাও") -> {
                val query = text.replace(Regex("(?i)(youtube-এ|youtube এ|youtube|ইউটিউবে|ইউটিউব-এ|চালাও|প্লে করো|play|song|গান)"), " ").replace(Regex("\\s+"), " ").trim()
                if (query.length > 1) {
                    dispatchAction("play_song", query, "এখনি ইউটিউবে $query চালাচ্ছি!")
                    true
                } else false
            }
            lower.contains("open") || lower.contains("ওপেন") || lower.contains("চালু") || lower.contains("খুলো") || lower.contains("খোলো") -> {
                val app = when {
                    lower.contains("imo") || lower.contains("ইমো") -> "imo"
                    lower.contains("youtube") || lower.contains("ইউটিউব") -> "youtube"
                    lower.contains("whatsapp") || lower.contains("হোয়াটসঅ্যাপ") || lower.contains("হোয়াটসঅ্যাপ") -> "whatsapp"
                    lower.contains("messenger") || lower.contains("মেসেঞ্জার") -> "messenger"
                    lower.contains("facebook") || lower.contains("ফেসবুক") -> "facebook"
                    lower.contains("telegram") || lower.contains("টেলিগ্রাম") -> "telegram"
                    lower.contains("camera") || lower.contains("ক্যামেরা") -> "camera"
                    lower.contains("settings") || lower.contains("সেটিংস") -> "settings"
                    else -> ""
                }
                if (app.isNotEmpty()) {
                    dispatchAction("open_app", app, "$app ওপেন করছি!")
                    true
                } else false
            }
            else -> false
        }
    }

    private fun callDirectGemini(userText: String) {
        val url = "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent?key=${BuildConfig.GEMINI_API_KEY}"

        val screenMap = PhoneControlService.instance?.getScreenHierarchyJson()?.take(1800).orEmpty()
        val promptWithScreen = if (screenMap.isNotEmpty() && !screenMap.contains("\"nodes\":[]")) {
            "$userText\n[Current Screen Map: $screenMap]"
        } else {
            userText
        }

        val userTurn = JSONObject().apply {
            put("role", "user")
            put("parts", JSONArray().put(JSONObject().put("text", promptWithScreen)))
        }
        conversationHistory.put(userTurn)
        trimHistory()

        val payload = JSONObject().apply {
            put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", SYSTEM_INSTRUCTION))))
            put("contents", conversationHistory)
            put("generationConfig", JSONObject().apply {
                put("responseMimeType", "application/json")
                put("temperature", 0.7)
                put("maxOutputTokens", 220)
                put("thinkingConfig", JSONObject().put("thinkingBudget", 0))
            })
        }

        val req = Request.Builder()
            .url(url)
            .post(payload.toString().toRequestBody(JSON_MEDIA))
            .build()

        httpClient.newCall(req).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                mainHandler.post { handleLocalFallback(userText, e.message) }
            }

            override fun onResponse(call: Call, response: Response) {
                val bodyStr = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    val apiErr = try {
                        val errObj = JSONObject(bodyStr)
                        errObj.optJSONObject("error")?.optString("message", "")
                            ?.ifEmpty { errObj.optString("error", "") }
                            .orEmpty()
                    } catch (_: Exception) { "" }
                    val msg = if (apiErr.isNotEmpty()) "HTTP ${response.code}: $apiErr" else "HTTP ${response.code}"
                    mainHandler.post { handleLocalFallback(userText, msg) }
                    return
                }
                try {
                    val root = JSONObject(bodyStr)
                    val candidates = root.optJSONArray("candidates")
                    val textOut = candidates?.optJSONObject(0)
                        ?.optJSONObject("content")
                        ?.optJSONArray("parts")
                        ?.optJSONObject(0)
                        ?.optString("text", "")
                        .orEmpty()
                    mainHandler.post { processAiJsonResponse(textOut) }
                } catch (ex: Exception) {
                    mainHandler.post { handleLocalFallback(userText, ex.message) }
                }
            }
        })
    }

    private fun callBackendProxy(userText: String) {
        val cleanBase = backendUrl.trimEnd('/')
        val url = "$cleanBase/api/gemini/chat"

        val userTurn = JSONObject().apply {
            put("role", "user")
            put("parts", JSONArray().put(JSONObject().put("text", userText)))
        }
        conversationHistory.put(userTurn)
        trimHistory()

        val screenMap = PhoneControlService.instance?.getScreenHierarchyJson()?.take(1600).orEmpty()
        val ctx = buildString {
            append("Respond concisely for native Android autonomous voice agent by RJ Jihad.")
            if (screenMap.isNotEmpty() && !screenMap.contains("\"nodes\":[]")) {
                append(" ScreenHierarchy: ").append(screenMap)
            }
        }
        val payload = JSONObject().apply {
            put("contents", conversationHistory)
            put("model", "gemini-2.5-flash")
            put("userContext", ctx)
        }

        val req = Request.Builder()
            .url(url)
            .post(payload.toString().toRequestBody(JSON_MEDIA))
            .build()

        httpClient.newCall(req).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                mainHandler.post { handleLocalFallback(userText, e.message) }
            }

            override fun onResponse(call: Call, response: Response) {
                val bodyStr = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    val apiErr = try {
                        val errObj = JSONObject(bodyStr)
                        errObj.optString("error", "")
                            .ifEmpty { errObj.optJSONObject("error")?.optString("message", "").orEmpty() }
                    } catch (_: Exception) { "" }
                    val msg = if (apiErr.isNotEmpty()) "HTTP ${response.code}: $apiErr" else "HTTP ${response.code}"
                    mainHandler.post { handleLocalFallback(userText, msg) }
                    return
                }
                try {
                    val root = JSONObject(bodyStr)
                    val fnCalls = root.optJSONArray("functionCalls")
                    if (fnCalls != null && fnCalls.length() > 0) {
                        val firstCall = fnCalls.getJSONObject(0)
                        val fnName = firstCall.optString("name", "")
                        val args = firstCall.optJSONObject("args") ?: JSONObject()
                        val textOut = root.optString("text", "")
                        mainHandler.post { executeServerFunctionCall(fnName, args, textOut) }
                    } else {
                        val textOut = root.optString("text", "")
                        mainHandler.post { processAiJsonResponse(textOut) }
                    }
                } catch (ex: Exception) {
                    mainHandler.post { handleLocalFallback(userText, ex.message) }
                }
            }
        })
    }

    private fun trimHistory() {
        while (conversationHistory.length() > 14) {
            conversationHistory.remove(0)
        }
    }

    private fun executeServerFunctionCall(fnName: String, args: JSONObject, serverText: String) {
        var action = "chat"
        var target = ""
        var extraValue = ""
        var pressSend = false
        var defaultReply = serverText

        when (fnName) {
            "open_app" -> {
                action = "open_app"
                target = args.optString("app_name", "")
                if (defaultReply.isEmpty()) defaultReply = "$target ওপেন করছি বস!"
            }
            "play_song", "play_youtube" -> {
                action = "play_song"
                target = args.optString("query", "")
                if (defaultReply.isEmpty()) defaultReply = "ইউটিউবে $target চালিয়ে দিচ্ছি!"
            }
            "close_app", "close_current_app" -> {
                action = "close_app"
                if (defaultReply.isEmpty()) defaultReply = "বন্ধ করে দিয়েছি বস!"
            }
            "switch_app" -> {
                action = "switch_app"
                target = args.optString("app_name", "aether")
                if (defaultReply.isEmpty()) defaultReply = "$target-এ সুইচ করছি!"
            }
            "global_nav" -> {
                action = "global_nav"
                target = args.optString("action", "home")
                if (defaultReply.isEmpty()) defaultReply = "হয়ে গেছে বস!"
            }
            "hardware_control" -> {
                action = "hardware_control"
                target = args.optString("control", "")
                extraValue = args.optString("value", "")
                if (defaultReply.isEmpty()) defaultReply = "হয়ে গেছে বস!"
            }
            "tap_target", "tap_screen_text", "click_text" -> {
                action = "click_text"
                target = args.optString("text_or_id", args.optString("text", ""))
                if (defaultReply.isEmpty()) defaultReply = "$target ট্যাপ করছি!"
            }
            "type_and_submit" -> {
                action = "type_and_submit"
                target = args.optString("text", "")
                pressSend = args.optBoolean("press_send", true)
                if (defaultReply.isEmpty()) defaultReply = "টাইপ করে দিয়েছি!"
            }
            "type_text" -> {
                action = "type_text"
                target = args.optString("text", "")
                if (defaultReply.isEmpty()) defaultReply = "টাইপ করে দিয়েছি!"
            }
            "swipe_screen", "scroll_screen" -> {
                action = "scroll"
                target = args.optString("direction", "down")
                if (defaultReply.isEmpty()) defaultReply = "স্ক্রল করছি!"
            }
            "make_call" -> {
                action = "call"
                target = args.optString("phone_number", "")
                if (defaultReply.isEmpty()) defaultReply = "কল করছি!"
            }
        }

        dispatchAction(action, target, defaultReply, extraValue, pressSend)
    }

    private fun processAiJsonResponse(rawText: String) {
        val cleaned = rawText
            .removePrefix("```json")
            .removePrefix("```")
            .removeSuffix("```")
            .trim()

        conversationHistory.put(JSONObject().apply {
            put("role", "model")
            put("parts", JSONArray().put(JSONObject().put("text", cleaned)))
        })

        try {
            val json = JSONObject(cleaned)
            val action = json.optString("action", "chat").lowercase()
            val target = json.optString("target", "")
            val value = json.optString("value", "")
            val pressSend = json.optBoolean("press_send", false)
            val reply = json.optString("reply", "জি বস, বলুন!")
            dispatchAction(action, target, reply, value, pressSend)
        } catch (_: Exception) {
            val reply = cleaned.ifEmpty { "দুঃখিত বস, আবার বলবেন?" }
            appendMessage("KYRA", reply, false)
            speakSweetly(reply)
        }
    }

    private fun dispatchAction(action: String, target: String, reply: String, extraValue: String = "", pressSend: Boolean = false) {
        val service = PhoneControlService.instance
        var finalReply = reply

        when (action) {
            "open_app" -> {
                val opened = service?.launchInstalledApp(target)
                    ?: PhoneControlService.launchInstalledApp(this, target)
                if (!opened) {
                    finalReply = "$target অ্যাপটি ফোনে খুঁজে পাওয়া যায়নি।"
                }
            }
            "switch_app" -> {
                if (service != null) {
                    service.switchApp(target)
                } else if (target.isNotBlank() && target.lowercase() !in listOf("aether", "home", "assistant")) {
                    PhoneControlService.launchInstalledApp(this, target)
                }
            }
            "global_nav" -> {
                if (service != null) {
                    val ok = service.performGlobalByName(target)
                    if (!ok) finalReply = "$target নেভিগেশন কমান্ডটি চালু করা যায়নি।"
                } else {
                    finalReply = "নেভিগেশনের জন্য Accessibility Ctrl চালু করুন।"
                }
            }
            "hardware_control" -> {
                if (service != null) {
                    val ok = service.performHardwareControl(target, extraValue)
                    if (!ok) finalReply = "হার্ডওয়্যার কমান্ডটি ($target) চালু করা যায়নি।"
                } else {
                    finalReply = "হার্ডওয়্যার কন্ট্রোলের জন্য Accessibility Ctrl চালু করুন।"
                }
            }
            "play_song" -> {
                if (service != null) {
                    service.playSongDirectly(target)
                } else {
                    val ytIntent = Intent(Intent.ACTION_SEARCH).apply {
                        setPackage("com.google.android.youtube")
                        putExtra("query", target)
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    try {
                        startActivity(ytIntent)
                        finalReply = "$target ইউটিউবে খুঁজছি! অটো-প্লে চালু করতে Accessibility Ctrl ON করুন।"
                    } catch (_: Exception) {
                        finalReply = "ইউটিউব অ্যাপটি পাওয়া যায়নি।"
                    }
                }
            }
            "close_app" -> {
                if (service != null) {
                    service.closeCurrentApp()
                } else {
                    finalReply = "অ্যাপ বন্ধ করতে অনুগ্রহ করে উপরের Enable Ctrl থেকে Accessibility চালু করুন।"
                }
            }
            "tap_target", "click_text" -> {
                if (service != null) {
                    val clicked = service.clickTextOnScreen(target)
                    if (!clicked) finalReply = "স্ক্রিনে '$target' খুঁজে পাইনি।"
                } else {
                    finalReply = "স্ক্রিন কন্ট্রোলের জন্য Accessibility চালু করুন।"
                }
            }
            "type_and_submit" -> {
                if (service != null) {
                    val typed = service.typeAndSendOnScreen(target, pressSend)
                    if (!typed) finalReply = "টাইপ করার জন্য ইনপুট বক্স পাওয়া যায়নি।"
                } else {
                    finalReply = "টাইপ করার জন্য Accessibility চালু করুন।"
                }
            }
            "type_text" -> {
                if (service != null) {
                    val typed = service.typeTextOnScreen(target)
                    if (!typed) finalReply = "টাইপ করার জন্য ইনপুট বক্স পাওয়া যায়নি।"
                } else {
                    finalReply = "টাইপ করার জন্য Accessibility চালু করুন।"
                }
            }
            "swipe_screen", "scroll" -> {
                service?.scrollScreen(target)
            }
            "call" -> {
                val cleanNum = target.replace(Regex("[^0-9+]"), "")
                if (cleanNum.isNotEmpty()) {
                    val hasCallPerm = ContextCompat.checkSelfPermission(
                        this,
                        Manifest.permission.CALL_PHONE
                    ) == PackageManager.PERMISSION_GRANTED
                    val callIntent = Intent(
                        if (hasCallPerm) Intent.ACTION_CALL else Intent.ACTION_DIAL,
                        Uri.parse("tel:$cleanNum")
                    ).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    try {
                        startActivity(callIntent)
                    } catch (_: Exception) {
                        finalReply = "ফোন কল চালু করা যায়নি।"
                    }
                }
            }
        }

        appendMessage("KYRA", finalReply, false)
        speakSweetly(finalReply)
    }

    private fun handleLocalFallback(userText: String, errorHint: String?) {
        val lower = userText.lowercase()
        when {
            lower.contains("বন্ধ কর") || lower.contains("হোমে যাও") || lower.contains("close") || lower.contains("exit") || lower.contains("go home") -> {
                dispatchAction("close_app", "", "বন্ধ করে দিয়েছি!")
            }
            lower.contains("youtube") || lower.contains("ইউটিউব") || lower.contains("গান") || lower.contains("play ") -> {
                val query = userText
                    .replace(Regex("(?i)(youtube-এ|youtube এ|youtube|ইউটিউবে|ইউটিউব-এ|চালাও|play|on youtube)"), "")
                    .trim()
                    .ifEmpty { userText }
                dispatchAction("play_song", query, "এখনি ইউটিউবে $query চালিয়ে দিচ্ছি!")
            }
            lower.contains("imo") || lower.contains("ইমো") -> {
                dispatchAction("open_app", "imo", "ইমো ওপেন করছি!")
            }
            lower.contains("whatsapp") || lower.contains("হোয়াটসঅ্যাপ") -> {
                dispatchAction("open_app", "whatsapp", "হোয়াটসঅ্যাপ ওপেন করছি!")
            }
            lower.contains("messenger") || lower.contains("মেসেঞ্জার") -> {
                dispatchAction("open_app", "messenger", "মেসেঞ্জার ওপেন করছি!")
            }
            lower.contains("facebook") || lower.contains("ফেসবুক") -> {
                dispatchAction("open_app", "facebook", "ফেসবুক ওপেন করছি!")
            }
            lower.contains("telegram") || lower.contains("টেলিগ্রাম") -> {
                dispatchAction("open_app", "telegram", "টেলিগ্রাম ওপেন করছি!")
            }
            lower.contains("camera") || lower.contains("ক্যামেরা") -> {
                dispatchAction("open_app", "camera", "ক্যামেরা ওপেন করছি!")
            }
            lower.contains("settings") || lower.contains("সেটিংস") -> {
                dispatchAction("open_app", "settings", "সেটিংস ওপেন করছি!")
            }
            else -> {
                val msg = "নেটওয়ার্ক বা সার্ভার সংযোগে সমস্যা হয়েছে (${errorHint ?: "offline"})। Settings থেকে সার্ভার URL দেখে নিন।"
                appendMessage("KYRA", msg, false)
                speakSweetly(msg)
            }
        }
    }

    private fun showSettingsDialog() {
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(14), dp(20), dp(8))
        }

        val urlLabel = TextView(this).apply {
            text = "Backend Server URL (/api/gemini/chat):"
            textSize = 12f
        }
        val urlInput = EditText(this).apply {
            setText(backendUrl)
            inputType = InputType.TYPE_TEXT_VARIATION_URI
        }

        val langLabel = TextView(this).apply {
            text = "Voice Recognition & Speech Language:"
            textSize = 12f
            setPadding(0, dp(10), 0, dp(4))
        }
        val langSpinner = Spinner(this).apply {
            val langs = arrayOf("bn-BD (Bangla)", "en-US (English)")
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, langs)
            setSelection(if (selectedLang.startsWith("bn")) 0 else 1)
        }

        val pitchLabel = TextView(this).apply {
            text = "Sweet Female Voice Pitch (${String.format(Locale.US, "%.2f", voicePitch)}x):"
            textSize = 12f
            setPadding(0, dp(10), 0, dp(4))
        }
        val pitchSeek = SeekBar(this).apply {
            max = 55 // 0.95 to 1.50
            progress = ((voicePitch - 0.95f) * 100f).toInt().coerceIn(0, 55)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                    val v = 0.95f + p / 100f
                    pitchLabel.text = "Sweet Female Voice Pitch (${String.format(Locale.US, "%.2f", v)}x):"
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
        }

        val autoCheck = CheckBox(this).apply {
            text = "Continuous Zero-Tap Auto-Listen"
            isChecked = autoListenEnabled
            setPadding(0, dp(10), 0, 0)
        }

        layout.addView(urlLabel)
        layout.addView(urlInput)
        layout.addView(langLabel)
        layout.addView(langSpinner)
        layout.addView(pitchLabel)
        layout.addView(pitchSeek)
        layout.addView(autoCheck)

        AlertDialog.Builder(this)
            .setTitle("KYRA Settings")
            .setView(layout)
            .setPositiveButton("Save") { _, _ ->
                backendUrl = urlInput.text.toString().trim().ifEmpty { BuildConfig.DEFAULT_BACKEND_URL }
                selectedLang = if (langSpinner.selectedItemPosition == 0) "bn-BD" else "en-US"
                voicePitch = 0.95f + pitchSeek.progress / 100f
                autoListenEnabled = autoCheck.isChecked

                prefs.edit()
                    .putString(KEY_BACKEND_URL, backendUrl)
                    .putString(KEY_LANG, selectedLang)
                    .putFloat(KEY_PITCH, voicePitch)
                    .putBoolean(KEY_AUTO_LISTEN, autoListenEnabled)
                    .apply()

                autoListenBtn.text = if (autoListenEnabled) "Auto: ON" else "Auto: OFF"
                textToSpeech?.setPitch(voicePitch)
                Toast.makeText(this, "Settings saved!", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private class HolographicCoreView(context: Context) : View(context) {
        private var phase = 0f
        private var audioLevel = 0f
        private var state = CoreState.IDLE

        private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 3.5f
        }
        private val particlePaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val coreTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#F8FAFC")
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            textSize = 34f
        }

        private val animator = ValueAnimator.ofFloat(0f, (Math.PI * 2.0).toFloat()).apply {
            duration = 3200L
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener {
                phase = it.animatedValue as Float
                invalidate()
            }
        }

        override fun onAttachedToWindow() {
            super.onAttachedToWindow()
            animator.start()
        }

        override fun onDetachedFromWindow() {
            animator.cancel()
            super.onDetachedFromWindow()
        }

        fun setCoreState(newState: CoreState) {
            state = newState
            invalidate()
        }

        fun setAudioLevel(level: Float) {
            audioLevel = level
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val cx = width / 2f
            val cy = height / 2f
            val baseRadius = (minOf(width, height) * 0.28f)
            val pulse = sin(phase.toDouble()).toFloat() * 7f + audioLevel * 18f
            val r = baseRadius + pulse

            val primaryColor = when (state) {
                CoreState.IDLE -> Color.parseColor("#7DD3FC")
                CoreState.LISTENING -> Color.parseColor("#38BDF8")
                CoreState.THINKING -> Color.parseColor("#A78BFA")
                CoreState.SPEAKING -> Color.parseColor("#FBCFE8")
            }
            val secondaryColor = when (state) {
                CoreState.SPEAKING -> Color.parseColor("#F472B6")
                CoreState.THINKING -> Color.parseColor("#6366F1")
                else -> Color.parseColor("#38BDF8")
            }

            glowPaint.shader = RadialGradient(
                cx, cy, r * 1.75f,
                intArrayOf(
                    Color.argb(140, Color.red(primaryColor), Color.green(primaryColor), Color.blue(primaryColor)),
                    Color.argb(45, Color.red(secondaryColor), Color.green(secondaryColor), Color.blue(secondaryColor)),
                    Color.TRANSPARENT
                ),
                floatArrayOf(0.15f, 0.58f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawCircle(cx, cy, r * 1.75f, glowPaint)

            ringPaint.color = primaryColor
            ringPaint.alpha = 200
            canvas.drawCircle(cx, cy, r, ringPaint)

            ringPaint.color = secondaryColor
            ringPaint.alpha = 130
            canvas.drawCircle(cx, cy, r * 1.24f, ringPaint)

            particlePaint.color = primaryColor
            for (i in 0 until 6) {
                val angle = phase + (i * Math.PI / 3.0).toFloat()
                val px = cx + cos(angle) * (r * 1.24f)
                val py = cy + sin(angle) * (r * 1.24f)
                canvas.drawCircle(px, py, 5.5f, particlePaint)
            }

            coreTextPaint.textSize = baseRadius * 0.34f
            canvas.drawText("KYRA", cx, cy + coreTextPaint.textSize * 0.35f, coreTextPaint)
        }
    }
}
