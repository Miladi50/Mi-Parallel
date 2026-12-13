package com.milad.micloner.core

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.milad.micloner.MainActivity
import com.milad.micloner.R

/** Notification channels + helpers. */
object Notifications {
    const val CH_SPACE = "space"
    const val CH_UPDATES = "updates"
    const val EXTRA_OPEN = "open"
    const val OPEN_UPDATES = "updates"
    /** Opens Settings → Logs; EXTRA_LOG_FILE optionally names a crash report to show. */
    const val OPEN_LOGS = "logs"
    const val EXTRA_LOG_FILE = "log_file"
    /** Opens Settings → Logs filtered to one app. */
    const val EXTRA_LOG_PKG = "log_pkg"
    const val ID_UPDATE = 46
    const val ID_CRASH_BASE = 6000

    fun createChannels(context: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        val nm = context.getSystemService(NotificationManager::class.java)
        // channels of 1.0 (jobs / install) are gone
        listOf("jobs", "install").forEach { runCatching { nm.deleteNotificationChannel(it) } }
        nm.createNotificationChannels(
            listOf(
                NotificationChannel(CH_SPACE, context.getString(R.string.ch_space), NotificationManager.IMPORTANCE_DEFAULT),
                NotificationChannel(CH_UPDATES, context.getString(R.string.ch_updates), NotificationManager.IMPORTANCE_DEFAULT),
            )
        )
    }

    fun canPost(context: Context): Boolean =
        (Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) &&
            NotificationManagerCompat.from(context).areNotificationsEnabled()

    fun openApp(context: Context, open: String, req: Int, logFile: String? = null): PendingIntent = PendingIntent.getActivity(
        context, req,
        Intent(context, MainActivity::class.java).setAction("$open:${logFile.orEmpty()}").putExtra(EXTRA_OPEN, open).apply { if (logFile != null) putExtra(EXTRA_LOG_FILE, logFile) }
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    @Suppress("MissingPermission")
    fun post(context: Context, id: Int, builder: NotificationCompat.Builder) {
        if (canPost(context)) runCatching { NotificationManagerCompat.from(context).notify(id, builder.build()) }
    }

    fun cancel(context: Context, id: Int) = NotificationManagerCompat.from(context).cancel(id)

    fun base(context: Context, channel: String): NotificationCompat.Builder =
        NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(0xFF2E4AA8.toInt())

    /** "<app> stopped in Mi Parallel" with a "View log" action (crash file name from SpaceLog). */
    fun postGuestCrash(context: Context, label: String, crashFile: String, pkg: String? = null) {
        val open = openApp(context, OPEN_LOGS, crashFile.hashCode(), crashFile)
        val b = base(context, CH_SPACE)
            .setContentTitle(context.getString(R.string.crash_notif_title, label))
            .setContentText(context.getString(R.string.crash_notif_body))
            .setContentIntent(open)
            .addAction(0, context.getString(R.string.logs_view), open)
            .setAutoCancel(true)
        post(context, ID_CRASH_BASE + (crashFile.hashCode() and 0x3ff), b)
    }
}

/** Whether a Mi Parallel activity is on screen. */
object AppVisibility {
    @Volatile var resumed: Int = 0
    val visible get() = resumed > 0
}
