package com.example.notifications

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
import com.example.MainActivity
import com.example.R

/**
 * Lightweight local notification helper alerting the user when a backgrounded tab needs
 * manual CAPTCHA solving or receives a fresh OTP code.
 */
object VaultNotificationHelper {
    private const val CHANNEL_ID = "vmos_vault_alerts"
    private const val CHANNEL_NAME = "VMOS Vault Alerts"
    private const val NOTIF_ID_CAPTCHA = 2101
    private const val NOTIF_ID_OTP = 2102

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                CHANNEL_NAME,
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = "Thông báo khi có tab chờ kéo CAPTCHA hoặc nhận mã OTP mới"
            }
            val nm = context.getSystemService(NotificationManager::class.java)
            nm?.createNotificationChannel(channel)
        }
    }

    fun hasPermission(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            NotificationManagerCompat.from(context).areNotificationsEnabled()
        }
    }

    fun notifyCaptchaNeeded(context: Context, tabLabel: String, queueCount: Int) {
        if (!hasPermission(context)) return
        ensureChannel(context)
        val body = if (queueCount > 1) {
            "$tabLabel cần kéo CAPTCHA ($queueCount tab đang chờ)."
        } else {
            "$tabLabel đã hiện CAPTCHA — chạm để kéo xác minh."
        }
        post(
            context = context,
            notificationId = NOTIF_ID_CAPTCHA,
            title = "Cần kéo CAPTCHA",
            body = body,
        )
    }

    fun notifyOtpReceived(context: Context, tabLabel: String, otp: String) {
        if (!hasPermission(context)) return
        ensureChannel(context)
        post(
            context = context,
            notificationId = NOTIF_ID_OTP,
            title = "Đã nhận OTP · $otp",
            body = "$tabLabel vừa nhận mã xác minh mới.",
        )
    }

    private fun post(context: Context, notificationId: Int, title: String, body: String) {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pending = PendingIntent.getActivity(
            context,
            notificationId,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_vault)
            .setContentTitle(title)
            .setContentText(body)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(pending)
            .build()

        runCatching {
            NotificationManagerCompat.from(context).notify(notificationId, notification)
        }
    }
}
