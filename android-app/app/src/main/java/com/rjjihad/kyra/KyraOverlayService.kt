package com.rjjihad.kyra

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.TextView
import java.util.Locale

class KyraOverlayService : Service(), TextToSpeech.OnInitListener {

    companion object {
        @Volatile
        var isRunning: Boolean = false

        private const val CHANNEL_ID = "kyra_bg_agent_channel"
        private const val NOTIF_ID = 4091
        private val WAKE_RE = Regex("(?i)(?:^|[\\s,।!?;:'\"\\-])(kyra|kaira|কাইরা|কায়রা|কায়রা|খাইরা)(?=$|[\\s,।!?;:'\"\\-])")
        private val SLEEP_RE = Regex("(?i)(?:ঘুমাও|ঘুমান|sleep|go to sleep|sleep mode)")
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private var windowManager: WindowManager? = null
    private var overlayBubble: TextView? = null
    private var mediaSession: MediaSession? = null
    private var speechRecognizer: SpeechRecognizer? = null
    private var textToSpeech: TextToSpeech? = null
    private var ttsReady = false
    private var isListening = false
    private var sessionAwake = false
    private var duckFocusRequest: AudioFocusRequest? = null

    override fun onCreate() {
        super.onCreate()
        isRunning = true
        createNotificationChannel()
        startPersistentForeground()
        setupMediaSession()
        textToSpeech = TextToSpeech(this, this)
        attachFloatingBubbleIfPermitted()
        initBackgroundRecognizer()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        isRunning = true
        attachFloatingBubbleIfPermitted()
        scheduleListen(350L)
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        isRunning = false
        sessionAwake = false
        mainHandler.removeCallbacksAndMessages(null)
        abandonDuckAudioFocus()
        try { speechRecognizer?.destroy() } catch (_: Exception) {}
        try {
            textToSpeech?.stop()
            textToSpeech?.shutdown()
        } catch (_: Exception) {}
        try {
            mediaSession?.isActive = false
            mediaSession?.release()
        } catch (_: Exception) {}
        try {
            if (overlayBubble != null) {
                windowManager?.removeView(overlayBubble)
                overlayBubble = null
            }
        } catch (_: Exception) {}
        super.onDestroy()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            val channel = NotificationChannel(
                CHANNEL_ID,
                "KYRA Background Voice Agent",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Keeps KYRA awake in the background for hands-free voice commands"
                setShowBadge(false)
            }
            nm.createNotificationChannel(channel)
        }
    }

    private fun startPersistentForeground() {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
        }
        val pi = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }
        val notif = builder
            .setContentTitle("KYRA Autonomous Agent Active")
            .setContentText("Say 'কাইরা' or 'Kyra' anytime • By RJ Jihad")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentIntent(pi)
            .setOngoing(true)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        } else {
            startForeground(NOTIF_ID, notif)
        }
    }

    private fun setupMediaSession() {
        try {
            val session = MediaSession(this, "KyraVoiceAgentSession")
            val state = PlaybackState.Builder()
                .setActions(
                    PlaybackState.ACTION_PLAY or
                        PlaybackState.ACTION_PAUSE or
                        PlaybackState.ACTION_PLAY_PAUSE
                )
                .setState(PlaybackState.STATE_PLAYING, 0L, 1.0f)
                .build()
            session.setPlaybackState(state)
            session.setCallback(object : MediaSession.Callback() {
                override fun onPlay() {
                    sessionAwake = true
                    speakSweetly("জি বস, শুনছি বলুন!")
                    scheduleListen(250L)
                }

                override fun onPause() {
                    textToSpeech?.stop()
                    abandonDuckAudioFocus()
                }
            })
            session.isActive = true
            mediaSession = session
        } catch (_: Exception) {}
    }

    private fun attachFloatingBubbleIfPermitted() {
        if (overlayBubble != null) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
            return
        }
        try {
            val wm = getSystemService(Context.WINDOW_SERVICE) as? WindowManager ?: return
            windowManager = wm
            val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            } else {
                @Suppress("DEPRECATION")
                WindowManager.LayoutParams.TYPE_PHONE
            }
            val lp = WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.END
                x = 24
                y = 220
            }

            val bubble = TextView(this).apply {
                text = "KYRA"
                setTextColor(Color.parseColor("#E0F2FE"))
                textSize = 11f
                setPadding(28, 18, 28, 18)
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Color.parseColor("#D90F172A"))
                    setStroke(3, Color.parseColor("#7DD3FC"))
                }
            }

            var startX = 0
            var startY = 0
            var touchX = 0f
            var touchY = 0f
            var moved = false
            bubble.setOnTouchListener { _: View, ev: MotionEvent ->
                when (ev.action) {
                    MotionEvent.ACTION_DOWN -> {
                        startX = lp.x
                        startY = lp.y
                        touchX = ev.rawX
                        touchY = ev.rawY
                        moved = false
                        true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val dx = (touchX - ev.rawX).toInt()
                        val dy = (ev.rawY - touchY).toInt()
                        if (kotlin.math.abs(dx) > 10 || kotlin.math.abs(dy) > 10) moved = true
                        lp.x = startX + dx
                        lp.y = startY + dy
                        try { wm.updateViewLayout(bubble, lp) } catch (_: Exception) {}
                        true
                    }
                    MotionEvent.ACTION_UP -> {
                        if (!moved) {
                            sessionAwake = true
                            speakSweetly("জি বস, শুনছি বলুন!")
                            scheduleListen(250L)
                        }
                        true
                    }
                    else -> false
                }
            }
            wm.addView(bubble, lp)
            overlayBubble = bubble
        } catch (_: Exception) {}
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            ttsReady = true
            textToSpeech?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {}
                override fun onDone(utteranceId: String?) { abandonDuckAudioFocus() }
                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) { abandonDuckAudioFocus() }
                override fun onError(utteranceId: String?, errorCode: Int) { abandonDuckAudioFocus() }
                override fun onStop(utteranceId: String?, interrupted: Boolean) { abandonDuckAudioFocus() }
            })
            applySweetFemaleVoice(Locale("bn", "BD"))
            textToSpeech?.setPitch(1.32f)
            textToSpeech?.setSpeechRate(0.98f)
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
        val tts = textToSpeech ?: return
        tts.language = locale
        try {
            val allVoices = tts.voices ?: return
            val langPrefix = locale.language.lowercase(Locale.US)
            val maleTags = listOf("male", "man", "boy", "ban-local", "ban-network", "bng-local", "bng-network", "prabhat", "bashkar", "hemant", "ravi")
            val femaleTags = listOf("bnf", "bdb", "female", "woman", "girl", "nabanita", "tanishaa", "samantha", "aria", "jenny", "wavenet-a", "wavenet-c")
            val candidates = allVoices.filter { v ->
                v.locale.language.equals(langPrefix, ignoreCase = true) &&
                    maleTags.none { m -> v.name.lowercase(Locale.US).contains(m) }
            }
            val picked = candidates.firstOrNull { v ->
                femaleTags.any { f -> v.name.lowercase(Locale.US).contains(f) }
            } ?: candidates.firstOrNull()
            if (picked != null) tts.voice = picked
        } catch (_: Exception) {}
    }

    private fun speakSweetly(text: String) {
        if (!ttsReady || text.isBlank()) return
        requestDuckAudioFocus()
        val locale = if (text.any { it in '\u0980'..'\u09FF' }) Locale("bn", "BD") else Locale.US
        applySweetFemaleVoice(locale)
        textToSpeech?.setPitch(1.32f)
        textToSpeech?.setSpeechRate(0.98f)
        textToSpeech?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "kyra_bg_${System.currentTimeMillis()}")
    }

    private fun initBackgroundRecognizer() {
        if (!SpeechRecognizer.isRecognitionAvailable(this)) return
        speechRecognizer = SpeechRecognizer.createSpeechRecognizer(this).apply {
            setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) { isListening = true }
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() { isListening = false }
                override fun onError(error: Int) {
                    isListening = false
                    scheduleListen(if (sessionAwake) 250L else 600L)
                }
                override fun onResults(results: Bundle?) {
                    isListening = false
                    val heard = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim().orEmpty()
                    if (heard.isNotEmpty()) {
                        processBackgroundVoice(heard)
                    }
                    scheduleListen(250L)
                }
                override fun onPartialResults(partialResults: Bundle?) {}
                override fun onEvent(eventType: Int, params: Bundle?) {}
            })
        }
    }

    private fun scheduleListen(delayMs: Long) {
        mainHandler.postDelayed({
            if (!isRunning || isListening) return@postDelayed
            val rec = speechRecognizer ?: return@postDelayed
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "bn-BD")
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            }
            try {
                rec.startListening(intent)
            } catch (_: Exception) {
                isListening = false
                if (sessionAwake) scheduleListen(250L)
            }
        }, delayMs)
    }

    private fun processBackgroundVoice(raw: String) {
        val hasWake = WAKE_RE.containsMatchIn(raw)
        if (!hasWake && !sessionAwake) return

        val cmd = raw.replace(Regex("(?i)(?:hey|hi|hello|হ্যালো|হাই)?[\\s,]*(?:kyra|kaira|কাইরা|কায়রা|কায়রা|খাইরা)"), " ").trim()
        if (SLEEP_RE.containsMatchIn(raw) || SLEEP_RE.containsMatchIn(cmd)) {
            sessionAwake = false
            speakSweetly("ঠিক আছে বস, ঘুমাতে গেলাম!")
            return
        }

        sessionAwake = true
        if (cmd.isEmpty()) {
            speakSweetly("জি বস, শুনছি বলুন!")
            return
        }

        val lower = cmd.lowercase()
        val svc = AutoActionService.instance
        when {
            lower.contains("থামো") || lower == "stop" -> {
                textToSpeech?.stop()
                abandonDuckAudioFocus()
            }
            lower.contains("হোম") || lower == "home" || lower == "go home" -> {
                svc?.performGlobalByName("home")
                speakSweetly("হোমে যাচ্ছি!")
            }
            lower.contains("ব্যাক") || lower.contains("পেছনে") || lower == "back" -> {
                svc?.performGlobalByName("back")
                speakSweetly("পেছনে যাচ্ছি!")
            }
            lower.contains("রিসেন্ট") || lower.contains("recents") -> {
                svc?.performGlobalByName("recents")
                speakSweetly("রিসেন্ট অ্যাপস দেখাচ্ছি!")
            }
            lower.contains("স্ক্রিনশট") || lower.contains("screenshot") -> {
                svc?.performGlobalByName("screenshot")
                speakSweetly("স্ক্রিনশট নিয়েছি বস!")
            }
            lower.contains("স্ক্রিন লক") || lower.contains("lock screen") -> {
                svc?.performGlobalByName("lock_screen")
            }
            lower.contains("স্ক্রল") || lower.contains("scroll") || lower.contains("swipe") -> {
                val dir = when {
                    lower.contains("উপরে") || lower.contains("up") -> "up"
                    lower.contains("বামে") || lower.contains("left") -> "left"
                    lower.contains("ডানে") || lower.contains("right") -> "right"
                    else -> "down"
                }
                svc?.scrollScreen(dir)
                speakSweetly("স্ক্রল করছি!")
            }
            lower.contains("চালাও") || lower.contains("শোনাও") || lower.startsWith("play ") -> {
                val songQuery = cmd.replace(Regex("(?i)(?:ইউটিউবে|ইউটিউব|youtube|গান|চালাও|শোনাও|প্লে করো|play|song)"), " ").trim()
                if (songQuery.isNotEmpty() && svc != null) {
                    speakSweetly("এক্ষুনি ইউটিউবে $songQuery চালিয়ে দিচ্ছি বস~")
                    svc.playSongDirectly(songQuery)
                }
            }
            lower.contains("ওপেন") || lower.contains("open") -> {
                val clean = cmd.replace(Regex("(?i)(open|ওপেন|করো|কর|খুলো|খোলো)"), " ").trim()
                if (clean.isNotEmpty() && AutoActionService.launchInstalledApp(this, clean)) {
                    speakSweetly("$clean ওপেন করছি!")
                }
            }
            else -> {
                val forward = Intent(this, MainActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
                    putExtra("voice_command", cmd)
                }
                try { startActivity(forward) } catch (_: Exception) {}
            }
        }
    }
}
