package ir.melipayamak.messenger.notify

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.RingtoneManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import ir.melipayamak.messenger.MainActivity
import ir.melipayamak.messenger.R

object SmsNotifier {
    const val CHANNEL_ID = "melipayamak_incoming_sms"
    const val EXTRA_PHONE = "extra_open_phone"

    fun clearStale(context: Context, unread: Set<String>) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        for (item in manager.activeNotifications) {
            if (item.tag !in unread) manager.cancel(item.tag, item.id)
        }
    }

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "پیامک‌های دریافتی ملی پیامک",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "اعلان دریافت پیامک جدید از پنل ملی پیامک"
                enableVibration(true)
            }
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            manager.createNotificationChannel(channel)
        }
    }

    fun showIncomingNotification(
        context: Context,
        senderTitle: String,
        phone: String,
        body: String,
        soundEnabled: Boolean,
        test: Boolean,
        vibrateEnabled: Boolean
    ) {
        ensureChannel(context)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }

        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_PHONE, phone)
        }

        val pendingIntent = PendingIntent.getActivity(
            context,
            phone.hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_melipayamak)
            .setColor(0xFF0A8F6B.toInt())
            .setContentTitle("پیامک جدید از $senderTitle")
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)

        if (soundEnabled) {
            val soundUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            builder.setSound(soundUri)
        } else {
            builder.setSilent(true)
        }

        if (vibrateEnabled) {
            builder.setVibrate(longArrayOf(0, 220, 120, 220))
        }

        runCatching {
            val manager = NotificationManagerCompat.from(context)
            if (test) {
                manager.notify("test", 2, builder.setTimeoutAfter(5000L).build())
                android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ manager.cancel("test", 2) }, 5000L)
            } else manager.notify(phone, 1, builder.build())
        }
    }
}
