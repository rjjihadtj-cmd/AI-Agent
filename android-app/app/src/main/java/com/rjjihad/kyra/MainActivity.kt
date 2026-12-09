package com.rjjihad.kyra

import android.Manifest
import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.camera2.CameraManager
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.AlarmClock
import android.provider.MediaStore
import android.provider.Settings
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.view.WindowManager
import android.webkit.JavascriptInterface
import android.webkit.PermissionRequest
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import org.json.JSONObject
import java.util.Calendar
import java.util.Locale

class MainActivity : AppCompatActivity(), TextToSpeech.OnInitListener {

    companion object {
        private const val KYRA_WEB_URL = "https://ai-agent-4qqb.onrender.com"
        private const val REQ_RUNTIME_PERMISSIONS = 1001

        @Volatile
        private var activeActivity: MainActivity? = null

        fun dispatchIncomingNotification(appName: String, sender: String, message: String) {
            val act = activeActivity ?: return
            val jsCall = "window.onIncomingNotification && window.onIncomingNotification(" +
                "${JSONObject.quote(appName)}, ${JSONObject.quote(sender)}, ${JSONObject.quote(message)});"
            act.runOnUiThread {
                act.webView.evaluateJavascript(jsCall, null)
            }
        }
    }

    private lateinit var webView: WebView
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var duckFocusRequest: AudioFocusRequest? = null
    private val mainHandler = Handler(Looper.getMainLooper())

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        activeActivity = this
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        webView = WebView(this)
        setContentView(webView)

        tts = TextToSpeech(this, this)
        requestNecessaryPermissions()
        configureWebView()

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (this@MainActivity::webView.isInitialized && webView.canGoBack()) {
                    webView.goBack()
                } else {
                    moveTaskToBack(true)
                }
            }
        })

        webView.loadUrl(KYRA_WEB_URL)
        handleIncomingVoiceExtra(intent)
    }

    override fun onResume() {
        super.onResume()
        activeActivity = this
        if (this::webView.isInitialized) {
            webView.onResume()
            webView.resumeTimers()
        }
    }

    override fun onPause() {
        // Keep WebView JS & SpeechRecognition timers alive while YouTube/music runs in foreground
        super.onPause()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingVoiceExtra(intent)
    }

    override fun onDestroy() {
        if (activeActivity === this) {
            activeActivity = null
        }
        mainHandler.removeCallbacksAndMessages(null)
        abandonDuckAudioFocus()
        try {
            tts?.stop()
            tts?.shutdown()
        } catch (_: Exception) {}
        if (this::webView.isInitialized) {
            webView.destroy()
        }
        super.onDestroy()
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            ttsReady = true
            tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {}
                override fun onDone(utteranceId: String?) { abandonDuckAudioFocus() }
                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) { abandonDuckAudioFocus() }
                override fun onError(utteranceId: String?, errorCode: Int) { abandonDuckAudioFocus() }
                override fun onStop(utteranceId: String?, interrupted: Boolean) { abandonDuckAudioFocus() }
            })
            applySweetFemaleVoice(Locale("bn", "BD"))
            tts?.setPitch(1.32f)
            tts?.setSpeechRate(0.98f)
        }
    }

    private fun requestDuckAudioFocus() {
        try {
            val am = getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val attrs = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANT)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
                val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                    .setAudioAttributes(attrs)
                    .setWillPauseWhenDucked(false)
                    .build()
                duckFocusRequest = req
                am.requestAudioFocus(req)
            } else {
                @Suppress("DEPRECATION")
                am.requestAudioFocus(null, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            }
        } catch (_: Exception) {}
    }

    private fun abandonDuckAudioFocus() {
        try {
            val am = getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                duckFocusRequest?.let { am.abandonAudioFocusRequest(it) }
                duckFocusRequest = null
            } else {
                @Suppress("DEPRECATION")
                am.abandonAudioFocus(null)
            }
        } catch (_: Exception) {}
    }

    private fun applySweetFemaleVoice(locale: Locale) {
        val engine = tts ?: return
        engine.language = locale
        try {
            val allVoices = engine.voices ?: return
            val langPrefix = locale.language.lowercase(Locale.US)
            val maleTags = listOf(
                "male", "man", "boy", "ban-local", "ban-network",
                "bng-local", "bng-network", "prabhat", "bashkar", "hemant", "ravi"
            )
            val femaleTags = listOf(
                "bnf", "bdb", "female", "woman", "girl", "nabanita",
                "tanishaa", "samantha", "aria", "jenny", "wavenet-a", "wavenet-c"
            )
            val candidates = allVoices.filter { v ->
                v.locale.language.equals(langPrefix, ignoreCase = true) &&
                    maleTags.none { m -> v.name.lowercase(Locale.US).contains(m) }
            }
            val picked = candidates.firstOrNull { v ->
                femaleTags.any { f -> v.name.lowercase(Locale.US).contains(f) }
            } ?: candidates.firstOrNull()
            if (picked != null) engine.voice = picked
        } catch (_: Exception) {}
    }

    private fun handleIncomingVoiceExtra(intent: Intent?) {
        val cmd = intent?.getStringExtra("voice_command")?.trim().orEmpty()
        if (cmd.isEmpty()) return
        mainHandler.postDelayed({
            if (this::webView.isInitialized) {
                val safeText = JSONObject.quote("কাইরা $cmd")
                webView.evaluateJavascript("window.processUserCommand && window.processUserCommand($safeText);", null)
            }
        }, 700L)
    }

    private fun requestNecessaryPermissions() {
        val needed = mutableListOf(
            Manifest.permission.RECORD_AUDIO,
            Manifest.permission.CAMERA,
            Manifest.permission.CALL_PHONE
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            needed.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        val missing = needed.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isNotEmpty()) {
            ActivityCompat.requestPermissions(this, missing.toTypedArray(), REQ_RUNTIME_PERMISSIONS)
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun configureWebView() {
        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            mediaPlaybackRequiresUserGesture = false
            allowFileAccess = true
            allowContentAccess = true
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            useWideViewPort = true
            loadWithOverviewMode = true
        }

        webView.addJavascriptInterface(AndroidBridge(), "AndroidBridge")

        webView.webChromeClient = object : WebChromeClient() {
            override fun onPermissionRequest(request: PermissionRequest?) {
                runOnUiThread {
                    request?.grant(request.resources)
                }
            }
        }

        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                val uri = request?.url ?: return false
                val scheme = uri.scheme?.lowercase().orEmpty()
                if (scheme == "http" || scheme == "https") {
                    return false
                }
                return try {
                    val external = if (scheme == "intent") {
                        Intent.parseUri(uri.toString(), Intent.URI_INTENT_SCHEME)
                    } else {
                        Intent(Intent.ACTION_VIEW, uri)
                    }
                    external.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    startActivity(external)
                    true
                } catch (_: Exception) {
                    true
                }
            }
        }
    }

    inner class AndroidBridge {

        @JavascriptInterface
        fun openApp(appName: String): Boolean {
            return AutoActionService.instance?.launchInstalledApp(appName)
                ?: AutoActionService.launchInstalledApp(this@MainActivity, appName)
        }

        @JavascriptInterface
        fun playSongDirectly(songQuery: String): Boolean {
            val svc = AutoActionService.instance
            if (svc != null) {
                return svc.playSongDirectly(songQuery)
            }
            return try {
                val ytIntent = Intent(Intent.ACTION_SEARCH).apply {
                    setPackage("com.google.android.youtube")
                    putExtra(android.app.SearchManager.QUERY, songQuery.trim())
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                }
                startActivity(ytIntent)
                true
            } catch (_: Exception) {
                AutoActionService.launchInstalledApp(this@MainActivity, "youtube")
            }
        }

        @JavascriptInterface
        fun autoClickFirstVideo(songQuery: String): Boolean {
            return AutoActionService.instance?.autoClickFirstVideo(songQuery) ?: false
        }

        @JavascriptInterface
        fun closeCurrentApp(): Boolean {
            return AutoActionService.instance?.closeCurrentApp() ?: run {
                val intent = Intent(this@MainActivity, MainActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
                }
                startActivity(intent)
                true
            }
        }

        @JavascriptInterface
        fun switchApp(target: String): Boolean {
            return AutoActionService.instance?.switchApp(target)
                ?: if (target.trim().equals("kyra", ignoreCase = true) || target.trim() == "কাইরা") {
                    val intent = Intent(this@MainActivity, MainActivity::class.java).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
                    }
                    startActivity(intent)
                    true
                } else {
                    AutoActionService.launchInstalledApp(this@MainActivity, target)
                }
        }

        @JavascriptInterface
        fun tapText(target: String): Boolean {
            return AutoActionService.instance?.clickTextOnScreen(target) ?: false
        }

        @JavascriptInterface
        fun typeAndSend(text: String, pressSend: Boolean): Boolean {
            return AutoActionService.instance?.typeAndSendOnScreen(text, pressSend) ?: false
        }

        @JavascriptInterface
        fun typeText(text: String): Boolean {
            return AutoActionService.instance?.typeTextOnScreen(text) ?: false
        }

        @JavascriptInterface
        fun scrollScreen(direction: String): Boolean {
            return AutoActionService.instance?.scrollScreen(direction) ?: false
        }

        @JavascriptInterface
        fun performGlobal(action: String): Boolean {
            return AutoActionService.instance?.performGlobalByName(action) ?: false
        }

        @JavascriptInterface
        fun toggleFlashlight(turnOn: Boolean): Boolean {
            return AutoActionService.instance?.performHardwareControl("flashlight", if (turnOn) "on" else "off")
                ?: try {
                    val cm = getSystemService(Context.CAMERA_SERVICE) as? CameraManager
                    val id = cm?.cameraIdList?.firstOrNull() ?: return false
                    cm.setTorchMode(id, turnOn)
                    true
                } catch (_: Exception) {
                    false
                }
        }

        @JavascriptInterface
        fun adjustVolume(direction: String): Boolean {
            return AutoActionService.instance?.performHardwareControl("volume", direction) ?: run {
                val am = getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return@run false
                when (direction.trim().lowercase()) {
                    "up" -> am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI)
                    "down" -> am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI)
                    "mute" -> am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_MUTE, AudioManager.FLAG_SHOW_UI)
                    "max" -> {
                        val maxVol = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                        am.setStreamVolume(AudioManager.STREAM_MUSIC, maxVol, AudioManager.FLAG_SHOW_UI)
                    }
                    else -> am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_SAME, AudioManager.FLAG_SHOW_UI)
                }
                true
            }
        }

        @JavascriptInterface
        fun openSystemSetting(settingName: String): Boolean {
            return AutoActionService.instance?.performHardwareControl(settingName, "open") ?: try {
                val action = when (settingName.trim().lowercase()) {
                    "wifi" -> Settings.ACTION_WIFI_SETTINGS
                    "bluetooth" -> Settings.ACTION_BLUETOOTH_SETTINGS
                    "display", "brightness" -> Settings.ACTION_DISPLAY_SETTINGS
                    else -> Settings.ACTION_SETTINGS
                }
                startActivity(Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                true
            } catch (_: Exception) {
                false
            }
        }

        @JavascriptInterface
        fun hardwareControl(control: String, value: String): Boolean {
            return AutoActionService.instance?.performHardwareControl(control, value) ?: when (control.trim().lowercase()) {
                "flashlight", "torch" -> toggleFlashlight(value.trim().lowercase() != "off")
                "volume" -> adjustVolume(value)
                "wifi", "bluetooth", "settings" -> openSystemSetting(control)
                "camera" -> openCamera()
                else -> false
            }
        }

        @JavascriptInterface
        fun takeScreenshot(): Boolean {
            return AutoActionService.instance?.performGlobalByName("screenshot") ?: false
        }

        @JavascriptInterface
        fun getScreenHierarchy(): String {
            return AutoActionService.instance?.getScreenHierarchyJson() ?: "{\"package\":\"\",\"nodes\":[]}"
        }

        @JavascriptInterface
        fun getScreenText(): String {
            return AutoActionService.instance?.getScreenText().orEmpty()
        }

        @JavascriptInterface
        fun readScreen(): String {
            return getScreenText()
        }

        @JavascriptInterface
        fun callNumber(phoneNumber: String): Boolean {
            val cleaned = phoneNumber.replace(Regex("[^+0-9*#]"), "")
            if (cleaned.isEmpty()) return false
            val hasCallPerm = ContextCompat.checkSelfPermission(
                this@MainActivity,
                Manifest.permission.CALL_PHONE
            ) == PackageManager.PERMISSION_GRANTED
            val action = if (hasCallPerm) Intent.ACTION_CALL else Intent.ACTION_DIAL
            return try {
                startActivity(Intent(action, Uri.parse("tel:$cleaned")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                true
            } catch (_: Exception) {
                false
            }
        }

        @JavascriptInterface
        fun autoPost(platform: String, content: String): Boolean {
            val plat = platform.trim().lowercase()
            val text = content.trim()
            return try {
                when (plat) {
                    "whatsapp" -> {
                        val waIntent = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            setPackage("com.whatsapp")
                            putExtra(Intent.EXTRA_TEXT, text)
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        startActivity(waIntent)
                        true
                    }
                    "telegram" -> {
                        val tgIntent = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            setPackage("org.telegram.messenger")
                            putExtra(Intent.EXTRA_TEXT, text)
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        startActivity(tgIntent)
                        true
                    }
                    else -> {
                        val share = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_TEXT, text)
                        }
                        startActivity(Intent.createChooser(share, "Share via KYRA").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        true
                    }
                }
            } catch (_: Exception) {
                false
            }
        }

        @JavascriptInterface
        fun openCamera(): Boolean {
            return try {
                startActivity(Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                true
            } catch (_: Exception) {
                false
            }
        }

        @JavascriptInterface
        fun openSettings(): Boolean {
            return try {
                startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                true
            } catch (_: Exception) {
                false
            }
        }

        @JavascriptInterface
        fun isFullAccessGranted(): Boolean {
            return AutoActionService.isServiceEnabled()
        }

        @JavascriptInterface
        fun requestFullAccess(): Boolean {
            return try {
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                true
            } catch (_: Exception) {
                false
            }
        }

        @JavascriptInterface
        fun setAlarm(minutesFromNow: Int, label: String): Boolean {
            return try {
                val cal = Calendar.getInstance()
                cal.add(Calendar.MINUTE, minutesFromNow.coerceAtLeast(1))
                val intent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
                    putExtra(AlarmClock.EXTRA_HOUR, cal.get(Calendar.HOUR_OF_DAY))
                    putExtra(AlarmClock.EXTRA_MINUTES, cal.get(Calendar.MINUTE))
                    putExtra(AlarmClock.EXTRA_MESSAGE, label.ifBlank { "KYRA Reminder" })
                    putExtra(AlarmClock.EXTRA_SKIP_UI, true)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                startActivity(intent)
                true
            } catch (_: Exception) {
                false
            }
        }

        @JavascriptInterface
        fun copyText(text: String): Boolean {
            return try {
                val cm = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return false
                cm.setPrimaryClip(ClipData.newPlainText("KYRA", text))
                true
            } catch (_: Exception) {
                false
            }
        }

        @JavascriptInterface
        fun pasteText(): Boolean {
            return AutoActionService.instance?.pasteIntoFocusedField() ?: false
        }

        @JavascriptInterface
        fun replyNotification(appName: String, sender: String, replyText: String): Boolean {
            return KyraNotificationService.replyToCachedNotification(appName, sender, replyText)
        }

        @JavascriptInterface
        fun startBackgroundService(): Boolean {
            return try {
                val intent = Intent(this@MainActivity, KyraOverlayService::class.java)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    startForegroundService(intent)
                } else {
                    startService(intent)
                }
                true
            } catch (_: Exception) {
                false
            }
        }

        @JavascriptInterface
        fun stopBackgroundService(): Boolean {
            return try {
                stopService(Intent(this@MainActivity, KyraOverlayService::class.java))
                true
            } catch (_: Exception) {
                false
            }
        }

        @JavascriptInterface
        fun speakSweetly(text: String): Boolean {
            if (!ttsReady || text.isBlank()) return false
            mainHandler.post {
                requestDuckAudioFocus()
                val locale = if (text.any { it in '\u0980'..'\u09FF' }) Locale("bn", "BD") else Locale.US
                applySweetFemaleVoice(locale)
                tts?.setPitch(1.32f)
                tts?.setSpeechRate(0.98f)
                tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "kyra_ui_${System.currentTimeMillis()}")
            }
            return true
        }
    }
}
