package com.example.util

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.example.MainActivity
import com.example.R
import com.example.domain.models.StockAlertItem
import com.example.domain.models.StockAlertLevel

object NotificationHelper {
    private const val TAG = "NotificationHelper"
    const val CHANNEL_ID = "pharmacy_stock_updates_v2"
    const val CHANNEL_NAME = "Stock Updates"
    const val CHANNEL_DESC = "Subtle notifications when medicines run low or out of stock"
    private const val ACCENT_EMERALD = 0xFF0E6B50.toInt()

    fun createNotificationChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                CHANNEL_NAME,
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = CHANNEL_DESC
                enableVibration(false)
                enableLights(false)
                setShowBadge(true)
            }

            val notificationManager =
                context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            notificationManager?.createNotificationChannel(channel)
        }
    }

    fun canPostNotifications(context: Context): Boolean {
        if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) {
            return false
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            return ActivityCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        }
        return true
    }

    fun sendLowStockNotification(context: Context, alert: StockAlertItem) {
        try {
            createNotificationChannel(context)

            if (!canPostNotifications(context)) {
                Log.w(TAG, "Notification permission not granted or notifications disabled by user.")
                return
            }

            val intent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra("NAV_DESTINATION", "inventory")
                putExtra("ALERT_PRODUCT_ID", alert.productId)
            }

            val pendingIntent = PendingIntent.getActivity(
                context,
                alert.productId.hashCode(),
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val isCritical = alert.alertLevel == StockAlertLevel.CRITICAL || alert.currentStock <= 0
            val title = if (isCritical) {
                "Out of stock · ${alert.productName}"
            } else {
                "Low stock · ${alert.productName}"
            }

            val content = if (isCritical) {
                "0 left (min ${alert.threshold}) — tap to restock"
            } else {
                "${alert.currentStock} left (min ${alert.threshold}) — tap to view"
            }

            val builder = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notif_pharmacy)
                .setColor(ACCENT_EMERALD)
                .setContentTitle(title)
                .setContentText(content)
                .setSubText("Stock")
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .setCategory(NotificationCompat.CATEGORY_STATUS)
                .setOnlyAlertOnce(true)
                .setAutoCancel(true)
                .setContentIntent(pendingIntent)

            val notificationManager = NotificationManagerCompat.from(context)
            notificationManager.notify(alert.productId.hashCode(), builder.build())

            Log.d(TAG, "Posted clean notification for ${alert.productName}")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to post notification: ${e.message}", e)
        }
    }

    fun sendSubscriptionExpiryWarningNotification(
        context: Context,
        storeName: String,
        daysRemaining: Int,
        tenantId: String
    ) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val subChannel = NotificationChannel(
                    "pharmacy_subscription_updates_v1",
                    "Subscription Reminders",
                    NotificationManager.IMPORTANCE_DEFAULT
                ).apply {
                    description = "Advance reminders 5 days before your PharmacyOS trial or plan ends"
                    enableVibration(false)
                    enableLights(false)
                    setShowBadge(true)
                }
                val mgr = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                mgr?.createNotificationChannel(subChannel)
            }

            if (!canPostNotifications(context)) {
                Log.w(TAG, "Cannot post subscription reminder: notification permission disabled.")
                return
            }

            val intent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra("OPEN_RENEWAL_SHEET", true)
            }
            val pendingIntent = PendingIntent.getActivity(
                context,
                ("sub_expiry_$tenantId").hashCode(),
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val title = if (daysRemaining <= 1) {
                "Subscription ending soon"
            } else {
                "Subscription ends in $daysRemaining days"
            }
            val content = "$storeName · Tap to renew early via QR before pause"

            val builder = NotificationCompat.Builder(context, "pharmacy_subscription_updates_v1")
                .setSmallIcon(R.drawable.ic_notif_pharmacy)
                .setColor(ACCENT_EMERALD)
                .setContentTitle(title)
                .setContentText(content)
                .setSubText("Plan")
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .setCategory(NotificationCompat.CATEGORY_REMINDER)
                .setOnlyAlertOnce(true)
                .setAutoCancel(true)
                .setContentIntent(pendingIntent)

            NotificationManagerCompat.from(context)
                .notify(("sub_expiry_$tenantId").hashCode(), builder.build())
        } catch (e: Exception) {
            Log.e(TAG, "Failed to post subscription warning notification: ${e.message}", e)
        }
    }
}

