package com.rjjihad.kyra

import android.app.Notification
import android.app.RemoteInput
import android.content.Intent
import android.os.Bundle
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import java.util.concurrent.ConcurrentHashMap

class KyraNotificationService : NotificationListenerService() {

    private data class ReplyTarget(
        val action: Notification.Action,
        val remoteInput: RemoteInput
    )

    companion object {
        @Volatile
        var instance: KyraNotificationService? = null

        private val WATCHED_PACKAGES = mapOf(
            "com.whatsapp" to "WhatsApp",
            "com.whatsapp.w4b" to "WhatsApp Business",
            "com.facebook.orca" to "Messenger",
            "com.facebook.mlite" to "Messenger Lite",
            "com.imo.android.imoim" to "IMO",
            "com.imo.android.imoimbeta" to "IMO",
            "org.telegram.messenger" to "Telegram",
            "com.instagram.android" to "Instagram",
            "com.google.android.apps.messaging" to "Messages"
        )

        private val replyTargets = ConcurrentHashMap<String, ReplyTarget>()

        fun replyToCachedNotification(appName: String, sender: String, replyText: String): Boolean {
            val cleanReply = replyText.trim()
            if (cleanReply.isEmpty()) return false
            val ctx = instance ?: return false
            val exactKey = "${appName.trim().lowercase()}|${sender.trim().lowercase()}"
            val target = replyTargets[exactKey]
                ?: replyTargets.entries.firstOrNull { it.key.endsWith("|${sender.trim().lowercase()}") }?.value
                ?: return false

            return try {
                val replyIntent = Intent()
                val bundle = Bundle().apply {
                    putCharSequence(target.remoteInput.resultKey, cleanReply)
                }
                RemoteInput.addResultsToIntent(arrayOf(target.remoteInput), replyIntent, bundle)
                target.action.actionIntent.send(ctx, 0, replyIntent)
                true
            } catch (_: Exception) {
                false
            }
        }
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        instance = this
    }

    override fun onListenerDisconnected() {
        if (instance === this) {
            instance = null
        }
        super.onListenerDisconnected()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null) return
        val pkg = sbn.packageName ?: return
        if (pkg == packageName || pkg == "android" || pkg == "com.android.systemui") return

        val notif = sbn.notification ?: return
        if ((notif.flags and Notification.FLAG_GROUP_SUMMARY) != 0) return

        val appLabel = WATCHED_PACKAGES[pkg] ?: resolveAppLabel(pkg)
        val extras = notif.extras ?: return
        val sender = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val message = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim().orEmpty()
        if (sender.isEmpty() || message.isEmpty()) return

        cacheReplyAction(appLabel, sender, notif)
        MainActivity.dispatchIncomingNotification(appLabel, sender, message)
    }

    private fun cacheReplyAction(appName: String, sender: String, notif: Notification) {
        val actions = notif.actions ?: return
        for (action in actions) {
            val inputs = action.remoteInputs ?: continue
            val ri = inputs.firstOrNull() ?: continue
            val key = "${appName.trim().lowercase()}|${sender.trim().lowercase()}"
            replyTargets[key] = ReplyTarget(action, ri)
            break
        }
    }

    private fun resolveAppLabel(pkg: String): String {
        return try {
            val info = packageManager.getApplicationInfo(pkg, 0)
            packageManager.getApplicationLabel(info).toString()
        } catch (_: Exception) {
            pkg
        }
    }
}
