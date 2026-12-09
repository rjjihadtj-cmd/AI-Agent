package com.rjjihad.aiassistant

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.app.SearchManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Path
import android.graphics.Rect
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.provider.Settings
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

class PhoneControlService : AccessibilityService() {

    companion object {
        @Volatile
        var instance: PhoneControlService? = null

        private val KNOWN_APP_PACKAGES: Map<String, List<String>> = mapOf(
            "imo" to listOf("com.imo.android.imoim", "com.imo.android.imoimbeta", "com.imo.android.imoimhd"),
            "ইমো" to listOf("com.imo.android.imoim", "com.imo.android.imoimbeta", "com.imo.android.imoimhd"),
            "youtube" to listOf("com.google.android.youtube", "com.google.android.apps.youtube.music"),
            "ইউটিউব" to listOf("com.google.android.youtube"),
            "whatsapp" to listOf("com.whatsapp", "com.whatsapp.w4b"),
            "হোয়াটসঅ্যাপ" to listOf("com.whatsapp", "com.whatsapp.w4b"),
            "হোয়াটসঅ্যাপ" to listOf("com.whatsapp", "com.whatsapp.w4b"),
            "facebook" to listOf("com.facebook.katana", "com.facebook.lite"),
            "ফেসবুক" to listOf("com.facebook.katana", "com.facebook.lite"),
            "messenger" to listOf("com.facebook.orca", "com.facebook.mlite"),
            "মেসেঞ্জার" to listOf("com.facebook.orca", "com.facebook.mlite"),
            "telegram" to listOf("org.telegram.messenger", "org.telegram.messenger.web", "org.thunderdog.challegram"),
            "টেলিগ্রাম" to listOf("org.telegram.messenger", "org.telegram.messenger.web"),
            "instagram" to listOf("com.instagram.android"),
            "ইনস্টাগ্রাম" to listOf("com.instagram.android"),
            "spotify" to listOf("com.spotify.music"),
            "স্পটিফাই" to listOf("com.spotify.music"),
            "gmail" to listOf("com.google.android.gm"),
            "জিমেইল" to listOf("com.google.android.gm"),
            "maps" to listOf("com.google.android.apps.maps"),
            "ম্যাপস" to listOf("com.google.android.apps.maps"),
            "chrome" to listOf("com.android.chrome"),
            "ক্রোম" to listOf("com.android.chrome"),
            "calculator" to listOf("com.google.android.calculator", "com.sec.android.app.popupcalculator", "com.miui.calculator"),
            "ক্যালকুলেটর" to listOf("com.google.android.calculator", "com.sec.android.app.popupcalculator")
        )

        fun isServiceEnabled(): Boolean = instance != null

        fun launchInstalledApp(context: Context, rawAppName: String): Boolean {
            val query = rawAppName.trim().lowercase()
            if (query.isEmpty()) return false

            if (query == "camera" || query == "ক্যামেরা") {
                return try {
                    val camIntent = Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    context.startActivity(camIntent)
                    true
                } catch (_: Exception) {
                    false
                }
            }

            if (query == "settings" || query == "সেটিংস") {
                return try {
                    val settingsIntent = Intent(Settings.ACTION_SETTINGS).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    context.startActivity(settingsIntent)
                    true
                } catch (_: Exception) {
                    false
                }
            }

            if (query == "phone" || query == "dialer" || query == "ফোন") {
                return try {
                    val dialIntent = Intent(Intent.ACTION_DIAL).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    context.startActivity(dialIntent)
                    true
                } catch (_: Exception) {
                    false
                }
            }

            val pm = context.packageManager

            // 1. Check known app package mappings first
            for ((key, packages) in KNOWN_APP_PACKAGES) {
                if (query.contains(key) || key.contains(query)) {
                    for (pkg in packages) {
                        val launchIntent = pm.getLaunchIntentForPackage(pkg)
                        if (launchIntent != null) {
                            launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                            context.startActivity(launchIntent)
                            return true
                        }
                    }
                }
            }

            // 2. Dynamic fallback: scan installed app labels directly (never open browser)
            return try {
                val installedApps = pm.getInstalledApplications(PackageManager.GET_META_DATA)
                var bestPackage: String? = null
                for (appInfo in installedApps) {
                    val label = pm.getApplicationLabel(appInfo).toString().lowercase()
                    val pkg = appInfo.packageName.lowercase()
                    if (label == query) {
                        bestPackage = appInfo.packageName
                        break
                    }
                    if (bestPackage == null && (label.contains(query) || pkg.contains(query))) {
                        if (pm.getLaunchIntentForPackage(appInfo.packageName) != null) {
                            bestPackage = appInfo.packageName
                        }
                    }
                }
                if (bestPackage != null) {
                    val launchIntent = pm.getLaunchIntentForPackage(bestPackage)
                    if (launchIntent != null) {
                        launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                        context.startActivity(launchIntent)
                        return true
                    }
                }
                false
            } catch (_: Exception) {
                false
            }
        }
    }

    private val mainHandler = Handler(Looper.getMainLooper())

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Window state monitored passively for voice-driven commands
    }

    override fun onInterrupt() {
        // Required AccessibilityService override
    }

    override fun onDestroy() {
        if (instance === this) {
            instance = null
        }
        super.onDestroy()
    }

    fun launchInstalledApp(appName: String): Boolean {
        return launchInstalledApp(this, appName)
    }

    fun playSongDirectly(songQuery: String): Boolean {
        val cleanQuery = songQuery.trim()
        if (cleanQuery.isEmpty()) return false

        val ytPackage = "com.google.android.youtube"
        return try {
            val ytIntent = Intent(Intent.ACTION_SEARCH).apply {
                setPackage(ytPackage)
                putExtra(SearchManager.QUERY, cleanQuery)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            }
            startActivity(ytIntent)

            // Wait 2.8 seconds for YouTube search results to render, then tap top video result
            mainHandler.postDelayed({
                tapTopYouTubeResult()
            }, 2800L)
            true
        } catch (_: Exception) {
            launchInstalledApp("youtube")
        }
    }

    private fun tapTopYouTubeResult() {
        val metrics = resources.displayMetrics
        val x = metrics.widthPixels * 0.45f
        val y = metrics.heightPixels * 0.34f
        dispatchTap(x, y)
    }

    fun closeCurrentApp(): Boolean {
        val backOk = performGlobalAction(GLOBAL_ACTION_BACK)
        mainHandler.postDelayed({
            performGlobalAction(GLOBAL_ACTION_HOME)
        }, 160L)
        mainHandler.postDelayed({
            try {
                val intent = Intent(this, MainActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
                }
                startActivity(intent)
            } catch (_: Exception) {}
        }, 420L)
        return backOk
    }

    fun switchApp(appName: String): Boolean {
        val key = appName.trim().lowercase()
        if (key.isEmpty() || key == "kyra" || key == "কাইরা" || key == "aether" || key == "home" || key == "assistant") {
            return try {
                val intent = Intent(this, MainActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
                }
                startActivity(intent)
                true
            } catch (_: Exception) {
                false
            }
        }
        return launchInstalledApp(key)
    }

    fun performHardwareControl(control: String, value: String): Boolean {
        val ctrl = control.trim().lowercase()
        val valLower = value.trim().lowercase()
        return when (ctrl) {
            "back" -> performGlobalAction(GLOBAL_ACTION_BACK)
            "home" -> performGlobalAction(GLOBAL_ACTION_HOME)
            "recents" -> performGlobalAction(GLOBAL_ACTION_RECENTS)
            "flashlight", "torch" -> try {
                val cm = getSystemService(Context.CAMERA_SERVICE) as? CameraManager
                val id = cm?.cameraIdList?.firstOrNull()
                if (id != null) {
                    cm.setTorchMode(id, valLower != "off")
                    true
                } else {
                    false
                }
            } catch (_: Exception) {
                false
            }
            "volume" -> {
                val am = getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return false
                when (valLower) {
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
            "media" -> {
                val am = getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return false
                val keyCode = when (valLower) {
                    "next" -> KeyEvent.KEYCODE_MEDIA_NEXT
                    "previous", "prev" -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
                    "pause" -> KeyEvent.KEYCODE_MEDIA_PAUSE
                    "play" -> KeyEvent.KEYCODE_MEDIA_PLAY
                    else -> KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
                }
                am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
                am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
                true
            }
            "wifi" -> try {
                startActivity(Intent(Settings.ACTION_WIFI_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                true
            } catch (_: Exception) { false }
            "bluetooth" -> try {
                startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                true
            } catch (_: Exception) { false }
            "camera" -> launchInstalledApp("camera")
            "settings" -> launchInstalledApp("settings")
            else -> false
        }
    }

    fun clickTextOnScreen(targetText: String): Boolean {
        val query = targetText.trim()
        if (query.isEmpty()) return false

        val root = rootInActiveWindow ?: return false
        val matches = root.findAccessibilityNodeInfosByText(query)
        if (!matches.isNullOrEmpty()) {
            for (node in matches) {
                if (clickNodeOrParent(node)) return true
            }
        }

        val found = findNodeByTextRecursive(root, query.lowercase())
        if (found != null) {
            return clickNodeOrParent(found)
        }
        return false
    }

    fun typeTextOnScreen(textToType: String): Boolean {
        val root = rootInActiveWindow ?: return false
        val focused = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
        val targetNode = if (focused != null && focused.isEditable) {
            focused
        } else {
            findEditableNode(root)
        } ?: return false

        targetNode.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, textToType)
        }
        return targetNode.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    }

    fun scrollScreen(direction: String): Boolean {
        val metrics = resources.displayMetrics
        val centerX = metrics.widthPixels * 0.5f
        val startY: Float
        val endY: Float
        when (direction.lowercase()) {
            "up", "top", "উপরে" -> {
                startY = metrics.heightPixels * 0.35f
                endY = metrics.heightPixels * 0.78f
            }
            else -> {
                startY = metrics.heightPixels * 0.75f
                endY = metrics.heightPixels * 0.30f
            }
        }
        val path = Path().apply {
            moveTo(centerX, startY)
            lineTo(centerX, endY)
        }
        val stroke = GestureDescription.StrokeDescription(path, 0L, 320L)
        return dispatchGesture(GestureDescription.Builder().addStroke(stroke).build(), null, null)
    }

    private fun clickNodeOrParent(node: AccessibilityNodeInfo): Boolean {
        var current: AccessibilityNodeInfo? = node
        while (current != null) {
            if (current.isClickable) {
                if (current.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                    return true
                }
            }
            current = current.parent
        }

        val bounds = Rect()
        node.getBoundsInScreen(bounds)
        if (!bounds.isEmpty) {
            return dispatchTap(bounds.exactCenterX(), bounds.exactCenterY())
        }
        return false
    }

    private fun findNodeByTextRecursive(node: AccessibilityNodeInfo?, queryLower: String): AccessibilityNodeInfo? {
        if (node == null) return null
        val text = node.text?.toString()?.lowercase() ?: ""
        val desc = node.contentDescription?.toString()?.lowercase() ?: ""
        if (text.contains(queryLower) || desc.contains(queryLower)) {
            return node
        }
        for (i in 0 until node.childCount) {
            val match = findNodeByTextRecursive(node.getChild(i), queryLower)
            if (match != null) return match
        }
        return null
    }

    private fun findEditableNode(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
        if (node == null) return null
        if (node.isEditable && node.isVisibleToUser) return node
        for (i in 0 until node.childCount) {
            val found = findEditableNode(node.getChild(i))
            if (found != null) return found
        }
        return null
    }

    private fun dispatchTap(x: Float, y: Float): Boolean {
        val path = Path().apply {
            moveTo(x.coerceAtLeast(1f), y.coerceAtLeast(1f))
        }
        val stroke = GestureDescription.StrokeDescription(path, 0L, 65L)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        return dispatchGesture(gesture, null, null)
    }
}
