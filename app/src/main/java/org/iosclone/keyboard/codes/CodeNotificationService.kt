package org.iosclone.keyboard.codes

import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import org.iosclone.keyboard.settings.KeyboardPreferences

/**
 * Settings › Clipboard › Codes from Notifications (off by default): looks for a login code in
 * notifications as they arrive and hands it to the prediction bar. Android only starts this
 * once the user has allowed notification access, and with the switch off it lets go again.
 */
class CodeNotificationService : NotificationListenerService() {
    private val prefs by lazy { KeyboardPreferences(this) }

    override fun onListenerConnected() {
        if (!prefs.codesFromNotifications) try { requestUnbind() } catch (_: Exception) {}
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val n = sbn?.notification ?: return
        if (!prefs.codesFromNotifications || sbn.packageName == packageName) return
        // Music, downloads, calls and the summary of a group never carry a code.
        if (sbn.isOngoing || n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return
        take(textOf(n))
    }

    companion object {
        /** All the words a notification shows (the newest message of a chat). */
        fun textOf(n: Notification): String {
            val e = n.extras ?: return ""
            val parts = LinkedHashSet<String>()
            fun add(c: CharSequence?) { if (!c.isNullOrBlank()) parts += c.toString() }
            add(e.getCharSequence(Notification.EXTRA_TITLE))
            add(e.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: e.getCharSequence(Notification.EXTRA_TEXT))
            try {
                @Suppress("DEPRECATION")
                val last = e.getParcelableArray(Notification.EXTRA_MESSAGES)?.lastOrNull() as? android.os.Bundle
                add(last?.getCharSequence("text"))
                add(e.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)?.firstOrNull())
            } catch (_: RuntimeException) {}
            return parts.joinToString("\n")
        }

        fun take(text: String) {
            val code = CodeFinder.find(text) ?: return
            CodeBox.put(code)
            Handler(Looper.getMainLooper()).post { CodeBox.onNew?.invoke() }
        }

        private fun component(c: Context) = ComponentName(c, CodeNotificationService::class.java)

        fun allowed(c: Context): Boolean =
            Settings.Secure.getString(c.contentResolver, "enabled_notification_listeners").orEmpty().split(':')
                .any { ComponentName.unflattenFromString(it) == component(c) }

        /** Switched on again while the access was still there: Android has to be asked to start it. */
        fun wake(c: Context) { if (allowed(c)) try { requestRebind(component(c)) } catch (_: Exception) {} }

        /** Android's own page for this permission. */
        fun openAccess(c: Context) {
            val pages = listOfNotNull(
                if (Build.VERSION.SDK_INT >= 30) Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                    .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, component(c).flattenToString()) else null,
                Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
            )
            for (i in pages) try { c.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); return } catch (_: Exception) {}
        }
    }
}
