package com.rjjihad.kyra

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.app.SearchManager
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Path
import android.graphics.Rect
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.provider.Settings
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import org.json.JSONArray
import org.json.JSONObject

class AutoActionService : AccessibilityService() {

    companion object {
        @Volatile
        var instance: AutoActionService? = null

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
            "tiktok" to listOf("com.zhiliaoapp.musically", "com.ss.android.ugc.trill"),
            "টিকটক" to listOf("com.zhiliaoapp.musically", "com.ss.android.ugc.trill"),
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
    private var autoDismissUntilMs: Long = 0L
    private var lastPopupActionMs: Long = 0L

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        val pkg = event.packageName?.toString().orEmpty()
        if (pkg == packageName) return

        val now = System.currentTimeMillis()
        if (now - lastPopupActionMs < 1400L) return

        val root = rootInActiveWindow ?: return

        // Auto-skip YouTube ads seamlessly
        if (pkg == "com.google.android.youtube") {
            for (skipHint in listOf("skip ad", "skip ads", "skip")) {
                if (tryClickExactButton(root, skipHint)) {
                    lastPopupActionMs = now
                    return
                }
            }
        }

        // Auto-dismiss transient "Continue" / confirmation popups shortly after KYRA triggers an action
        if (now <= autoDismissUntilMs) {
            val isPermissionDialog = pkg.contains("permissioncontroller") || pkg.contains("packageinstaller")
            val candidateTexts = if (isPermissionDialog) {
                listOf("while using the app", "only this time", "allow", "continue")
            } else {
                listOf("continue", "got it", "not now", "ok")
            }
            for (hint in candidateTexts) {
                if (tryClickExactButton(root, hint)) {
                    lastPopupActionMs = now
                    return
                }
            }
        }
    }

    override fun onInterrupt() {
        // Required AccessibilityService lifecycle override
    }

    override fun onDestroy() {
        if (instance === this) {
            instance = null
        }
        mainHandler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    fun armAutoPopupDismiss(durationMs: Long = 8000L) {
        autoDismissUntilMs = System.currentTimeMillis() + durationMs
    }

    fun launchInstalledApp(appName: String): Boolean {
        armAutoPopupDismiss(7000L)
        return launchInstalledApp(this, appName)
    }

    fun playSongDirectly(songQuery: String): Boolean {
        val cleanQuery = songQuery.trim()
        if (cleanQuery.isEmpty()) return false

        armAutoPopupDismiss(10000L)
        val ytPackage = "com.google.android.youtube"
        return try {
            val ytIntent = Intent(Intent.ACTION_SEARCH).apply {
                setPackage(ytPackage)
                putExtra(SearchManager.QUERY, cleanQuery)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            }
            startActivity(ytIntent)

            mainHandler.postDelayed({
                if (!autoClickFirstVideo(cleanQuery)) {
                    mainHandler.postDelayed({
                        if (!autoClickFirstVideo(cleanQuery)) {
                            tapTopYouTubeResultFallback()
                        }
                    }, 950L)
                }
            }, 1800L)
            true
        } catch (_: Exception) {
            try {
                val webYt = Intent(
                    Intent.ACTION_VIEW,
                    Uri.parse("https://www.youtube.com/results?search_query=${Uri.encode(cleanQuery)}")
                ).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                startActivity(webYt)
                mainHandler.postDelayed({ autoClickFirstVideo(cleanQuery) }, 1800L)
                true
            } catch (_: Exception) {
                launchInstalledApp("youtube")
            }
        }
    }

    fun autoClickFirstVideo(songQuery: String = ""): Boolean {
        val root = rootInActiveWindow ?: return false
        val pkg = root.packageName?.toString().orEmpty()
        if (pkg.isNotEmpty() && !pkg.contains("youtube", ignoreCase = true)) {
            return false
        }
        val queryTokens = songQuery.lowercase()
            .split(Regex("\\s+"))
            .filter { it.length >= 3 }
        val node = findFirstPlayableYouTubeNode(root, 0, queryTokens)
        return if (node != null) {
            clickNodeOrParent(node)
        } else {
            false
        }
    }

    private fun isYouTubeExcludedContainer(node: AccessibilityNodeInfo): Boolean {
        val cls = node.className?.toString()?.lowercase().orEmpty()
        val resId = node.viewIdResourceName?.substringAfterLast("/")?.lowercase().orEmpty()
        val desc = node.contentDescription?.toString()?.trim()?.lowercase().orEmpty()
        val txt = node.text?.toString()?.trim()?.lowercase().orEmpty()

        // Skip search bars, toolbars, filter chip strips, and tabs
        if (cls.contains("edittext") || cls.contains("horizontalscrollview")) return true
        if (resId.contains("search") || resId.contains("chip") || resId.contains("filter") ||
            resId.contains("toolbar") || resId.contains("top_bar") || resId.contains("ad_badge") ||
            resId.contains("promoted") || resId.contains("tab")
        ) {
            return true
        }
        val chipLabels = setOf("all", "shorts", "videos", "unwatched", "watched", "recently uploaded", "live", "filters", "explore")
        if (txt in chipLabels || desc in chipLabels) return true
        if (txt == "sponsored" || desc == "sponsored" || desc.startsWith("sponsored ") || txt == "ad" || desc.startsWith("ad ")) {
            return true
        }
        return false
    }

    private fun nodeTreeHasSponsoredLabel(node: AccessibilityNodeInfo?, depth: Int = 0): Boolean {
        if (node == null || depth > 4) return false
        val txt = node.text?.toString()?.trim()?.lowercase().orEmpty()
        val desc = node.contentDescription?.toString()?.trim()?.lowercase().orEmpty()
        val resId = node.viewIdResourceName?.substringAfterLast("/")?.lowercase().orEmpty()
        if (txt == "sponsored" || txt == "ad" || desc.startsWith("sponsored") || resId.contains("ad_badge") || resId.contains("promoted")) {
            return true
        }
        for (i in 0 until node.childCount) {
            if (nodeTreeHasSponsoredLabel(node.getChild(i), depth + 1)) return true
        }
        return false
    }

    private fun findFirstPlayableYouTubeNode(
        node: AccessibilityNodeInfo?,
        depth: Int,
        queryTokens: List<String> = emptyList()
    ): AccessibilityNodeInfo? {
        if (node == null || depth > 16) return null
        if (isYouTubeExcludedContainer(node)) return null

        val desc = node.contentDescription?.toString()?.trim().orEmpty()
        val descLower = desc.lowercase()
        val txt = node.text?.toString()?.trim().orEmpty()
        val txtLower = txt.lowercase()
        val resId = node.viewIdResourceName?.substringAfterLast("/")?.lowercase().orEmpty()

        val rect = Rect()
        node.getBoundsInScreen(rect)
        val screenH = resources.displayMetrics.heightPixels
        val inFeedArea = rect.top > (screenH * 0.17f) && rect.bottom < (screenH * 0.94f) && rect.height() > 110

        if (inFeedArea && node.isVisibleToUser && node.isClickable) {
            if (nodeTreeHasSponsoredLabel(node)) return null
            val looksLikeVideo = resId.contains("thumbnail") ||
                resId.contains("video_info") ||
                resId.contains("title") ||
                descLower.contains("minutes") ||
                descLower.contains("seconds") ||
                descLower.contains("views") ||
                descLower.contains("ago") ||
                descLower.contains("play video") ||
                (queryTokens.isNotEmpty() && queryTokens.any { t -> descLower.contains(t) || txtLower.contains(t) }) ||
                desc.length > 22 ||
                txt.length > 18
            if (looksLikeVideo) {
                return node
            }
        }
        for (i in 0 until node.childCount) {
            val match = findFirstPlayableYouTubeNode(node.getChild(i), depth + 1, queryTokens)
            if (match != null) return match
        }
        return null
    }

    private fun tapTopYouTubeResultFallback() {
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

    fun performGlobalByName(action: String): Boolean {
        val act = action.trim().lowercase()
        return when (act) {
            "back", "go_back", "পেছনে" -> performGlobalAction(GLOBAL_ACTION_BACK)
            "home", "go_home", "হোম" -> performGlobalAction(GLOBAL_ACTION_HOME)
            "recents", "recent", "apps", "রিসেন্ট" -> performGlobalAction(GLOBAL_ACTION_RECENTS)
            "notifications", "notification", "নোটিফিকেশন" -> performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS)
            "quick_settings", "quicksettings", "settings_panel" -> performGlobalAction(GLOBAL_ACTION_QUICK_SETTINGS)
            "screenshot", "স্ক্রিনশট" -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    performGlobalAction(GLOBAL_ACTION_TAKE_SCREENSHOT)
                } else {
                    false
                }
            }
            "lock", "lock_screen", "screen_lock", "লক" -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN)
                } else {
                    false
                }
            }
            else -> false
        }
    }

    fun performHardwareControl(control: String, value: String): Boolean {
        val ctrl = control.trim().lowercase()
        val valLower = value.trim().lowercase()
        return when (ctrl) {
            "back" -> performGlobalAction(GLOBAL_ACTION_BACK)
            "home" -> performGlobalAction(GLOBAL_ACTION_HOME)
            "recents" -> performGlobalAction(GLOBAL_ACTION_RECENTS)
            "notifications" -> performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS)
            "quick_settings" -> performGlobalAction(GLOBAL_ACTION_QUICK_SETTINGS)
            "screenshot" -> performGlobalByName("screenshot")
            "lock_screen" -> performGlobalByName("lock_screen")
            "flashlight", "torch" -> try {
                val cm = getSystemService(Context.CAMERA_SERVICE) as? CameraManager
                val id = cm?.cameraIdList?.firstOrNull()
                if (id != null) {
                    cm.setTorchMode(id, valLower != "off" && valLower != "false")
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
                    "up", "increase" -> am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI)
                    "down", "decrease" -> am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI)
                    "mute" -> am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_MUTE, AudioManager.FLAG_SHOW_UI)
                    "unmute" -> am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_UNMUTE, AudioManager.FLAG_SHOW_UI)
                    "max", "full" -> {
                        val maxVol = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                        am.setStreamVolume(AudioManager.STREAM_MUSIC, maxVol, AudioManager.FLAG_SHOW_UI)
                    }
                    else -> am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_SAME, AudioManager.FLAG_SHOW_UI)
                }
                true
            }
            "brightness" -> {
                try {
                    if (Settings.System.canWrite(this)) {
                        if (valLower == "auto") {
                            Settings.System.putInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC)
                        } else {
                            Settings.System.putInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
                            val cur = Settings.System.getInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS, 128)
                            val target = when {
                                valLower == "up" || valLower == "increase" -> (cur + 45).coerceIn(15, 255)
                                valLower == "down" || valLower == "decrease" || valLower == "low" -> (cur - 45).coerceIn(15, 255)
                                valLower == "max" || valLower == "full" -> 255
                                valLower == "min" -> 20
                                valLower.toIntOrNull() != null -> ((valLower.toInt().coerceIn(5, 100) / 100f) * 255f).toInt().coerceIn(15, 255)
                                else -> 160
                            }
                            Settings.System.putInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS, target)
                        }
                        true
                    } else {
                        startActivity(Intent(Settings.ACTION_DISPLAY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        true
                    }
                } catch (_: Exception) {
                    try {
                        startActivity(Intent(Settings.ACTION_DISPLAY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        true
                    } catch (_: Exception) {
                        false
                    }
                }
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

    fun getScreenHierarchyJson(): String {
        val root = rootInActiveWindow ?: return "{\"package\":\"\",\"nodes\":[]}"
        val out = JSONObject()
        out.put("package", root.packageName?.toString().orEmpty())
        val nodes = JSONArray()
        collectScreenNodes(root, nodes, 0)
        out.put("nodes", nodes)
        return out.toString()
    }

    fun getScreenText(): String {
        val root = rootInActiveWindow ?: return ""
        val lines = LinkedHashSet<String>()
        collectReadableText(root, lines, 0)
        return lines.take(45).joinToString(" | ")
    }

    private fun collectReadableText(node: AccessibilityNodeInfo?, lines: MutableSet<String>, depth: Int) {
        if (node == null || depth > 14 || lines.size >= 45) return
        val txt = node.text?.toString()?.trim().orEmpty()
        val desc = node.contentDescription?.toString()?.trim().orEmpty()
        if (txt.isNotEmpty()) lines.add(txt)
        else if (desc.isNotEmpty()) lines.add(desc)
        for (i in 0 until node.childCount) {
            collectReadableText(node.getChild(i), lines, depth + 1)
        }
    }

    private fun collectScreenNodes(node: AccessibilityNodeInfo?, arr: JSONArray, depth: Int) {
        if (node == null || depth > 14 || arr.length() >= 85) return
        val txt = node.text?.toString()?.trim().orEmpty()
        val desc = node.contentDescription?.toString()?.trim().orEmpty()
        val resId = node.viewIdResourceName?.substringAfterLast("/")?.trim().orEmpty()
        val meaningful = node.isVisibleToUser && (txt.isNotEmpty() || desc.isNotEmpty() || node.isClickable || node.isEditable)
        if (meaningful) {
            val bounds = Rect()
            node.getBoundsInScreen(bounds)
            val obj = JSONObject().apply {
                if (resId.isNotEmpty()) put("id", resId)
                if (txt.isNotEmpty()) put("text", txt.take(90))
                if (desc.isNotEmpty() && desc != txt) put("desc", desc.take(90))
                put("cls", node.className?.toString()?.substringAfterLast(".") ?: "")
                if (node.isClickable) put("clickable", true)
                if (node.isEditable) put("editable", true)
                if (node.isScrollable) put("scrollable", true)
                if (node.isFocused) put("focused", true)
                put("center", "${bounds.centerX()},${bounds.centerY()}")
            }
            arr.put(obj)
        }
        for (i in 0 until node.childCount) {
            if (arr.length() >= 85) break
            collectScreenNodes(node.getChild(i), arr, depth + 1)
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
        return typeAndSendOnScreen(textToType, false)
    }

    fun typeAndSendOnScreen(textToType: String, pressSend: Boolean): Boolean {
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
        val typed = targetNode.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)

        if (typed && pressSend) {
            mainHandler.postDelayed({
                var sent = false
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    sent = targetNode.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
                }
                if (!sent) {
                    for (hint in listOf("send", "search", "submit", "go", "done", "পাঠান", "খুঁজুন")) {
                        if (clickTextOnScreen(hint)) break
                    }
                }
            }, 140L)
        }
        return typed
    }

    fun pasteIntoFocusedField(): Boolean {
        val root = rootInActiveWindow ?: return false
        val focused = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
        val targetNode = if (focused != null && focused.isEditable) {
            focused
        } else {
            findEditableNode(root)
        } ?: return false

        if (targetNode.performAction(AccessibilityNodeInfo.ACTION_PASTE)) {
            return true
        }
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        val clipText = cm?.primaryClip?.getItemAt(0)?.coerceToText(this)?.toString().orEmpty()
        if (clipText.isNotEmpty()) {
            return typeTextOnScreen(clipText)
        }
        return false
    }

    fun scrollScreen(direction: String): Boolean {
        val metrics = resources.displayMetrics
        val centerX = metrics.widthPixels * 0.5f
        val centerY = metrics.heightPixels * 0.5f
        val dir = direction.trim().lowercase()
        val path = Path()
        when (dir) {
            "up", "top", "উপরে" -> {
                path.moveTo(centerX, metrics.heightPixels * 0.30f)
                path.lineTo(centerX, metrics.heightPixels * 0.80f)
            }
            "left", "বামে" -> {
                path.moveTo(metrics.widthPixels * 0.82f, centerY)
                path.lineTo(metrics.widthPixels * 0.18f, centerY)
            }
            "right", "ডানে" -> {
                path.moveTo(metrics.widthPixels * 0.18f, centerY)
                path.lineTo(metrics.widthPixels * 0.82f, centerY)
            }
            else -> {
                path.moveTo(centerX, metrics.heightPixels * 0.78f)
                path.lineTo(centerX, metrics.heightPixels * 0.26f)
            }
        }
        val stroke = GestureDescription.StrokeDescription(path, 0L, 320L)
        return dispatchGesture(GestureDescription.Builder().addStroke(stroke).build(), null, null)
    }

    private fun tryClickExactButton(root: AccessibilityNodeInfo, labelLower: String): Boolean {
        val matches = root.findAccessibilityNodeInfosByText(labelLower)
        if (!matches.isNullOrEmpty()) {
            for (node in matches) {
                val t = node.text?.toString()?.trim()?.lowercase().orEmpty()
                val d = node.contentDescription?.toString()?.trim()?.lowercase().orEmpty()
                if (t == labelLower || d == labelLower || t.startsWith("$labelLower ")) {
                    if (clickNodeOrParent(node)) return true
                }
            }
        }
        return false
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
        val text = node.text?.toString()?.lowercase().orEmpty()
        val desc = node.contentDescription?.toString()?.lowercase().orEmpty()
        val resId = node.viewIdResourceName?.substringAfterLast("/")?.lowercase().orEmpty()
        if (text.contains(queryLower) || desc.contains(queryLower) || (resId.isNotEmpty() && resId.contains(queryLower))) {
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
