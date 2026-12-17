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
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R

private const val TAG = "TranslationNotifier"

/**
 * Posts accurate, high-clarity Android system notifications when a translation fails
 * (e.g., network disconnect, missing offline Google MT language pack, quota exhaustion,
 * timeout, or PDF processing error), respecting Android 13+ POST_NOTIFICATIONS runtime permission.
 */
object TranslationFailureNotifier {

    const val CHANNEL_ID = "translation_failure_alerts"
    private const val CHANNEL_NAME = "Pemberitahuan Kegagalan Terjemahan"
    private const val CHANNEL_DESCRIPTION =
        "Menampilkan pemberitahuan akurat beserta penyebab dan solusi saat proses penerjemahan gagal."
    private const val NOTIFICATION_ID_FAILURE = 4109

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return

        val channel = NotificationChannel(
            CHANNEL_ID,
            CHANNEL_NAME,
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = CHANNEL_DESCRIPTION
            enableVibration(true)
        }
        manager.createNotificationChannel(channel)
    }

    fun hasNotificationPermission(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun notifyFailure(context: Context, failure: TranslationFailureInfo): Boolean {
        val appContext = context.applicationContext
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            Log.d(TAG, "Skipping system notification (${failure.errorCode}): POST_NOTIFICATIONS not granted")
            return false
        }
        return try {
            ensureChannel(appContext)
            val launchIntent = Intent(appContext, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val pendingIntent = PendingIntent.getActivity(
                appContext,
                NOTIFICATION_ID_FAILURE,
                launchIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val location = failure.buildLocationLabel()
            val expandedBody = buildString {
                if (!failure.documentName.isNullOrBlank()) {
                    append("Dokumen: ").append(failure.documentName).append('\n')
                }
                if (location.isNotBlank()) {
                    append("Tahap: ").append(location).append('\n')
                }
                append("Penyebab: ").append(failure.causeSummary).append('\n')
                append("Saran: ").append(failure.actionableHint).append('\n')
                append("Kode: ").append(failure.errorCode).append(" • ").append(failure.formattedTime())
            }

            val notification = NotificationCompat.Builder(appContext, CHANNEL_ID)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle("${failure.title} (${failure.errorCode})")
                .setContentText(failure.causeSummary)
                .setStyle(NotificationCompat.BigTextStyle().bigText(expandedBody))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setCategory(NotificationCompat.CATEGORY_ERROR)
                .setAutoCancel(true)
                .setContentIntent(pendingIntent)
                .build()

            NotificationManagerCompat.from(appContext).notify(NOTIFICATION_ID_FAILURE, notification)
            true
        } catch (err: SecurityException) {
            Log.w(TAG, "Notification permission denied while posting failure alert", err)
            false
        } catch (err: Exception) {
            Log.w(TAG, "Unable to post translation failure notification", err)
            false
        }
    }

    fun cancelFailureNotification(context: Context) {
        runCatching {
            NotificationManagerCompat.from(context.applicationContext).cancel(NOTIFICATION_ID_FAILURE)
        }
    }
}
