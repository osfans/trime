/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 *
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.crashreport

import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.osfans.trime.R

@SuppressLint("LogNotTimber")
object CrashNotification {
    private const val CHANNEL_ID = "trime-crash-report"

    @SuppressLint("MissingPermission") // POST_NOTIFICATIONS is runtime-only; notify is guarded
    fun show(
        context: Context,
        stackTrace: String,
        pid: Int?,
    ) {
        try {
            val intent = CrashReport.createIntent(context, stackTrace, pid)
            val pendingIntent =
                PendingIntent.getActivity(
                    context,
                    CrashReport.NOTIFICATION_ID,
                    intent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
            val manager = NotificationManagerCompat.from(context)
            if (!manager.areNotificationsEnabled()) return
            val channel =
                NotificationChannel(
                    CHANNEL_ID,
                    context.getString(R.string.crash_report_title),
                    NotificationManager.IMPORTANCE_HIGH,
                )
            manager.createNotificationChannel(channel)
            val notificationManager = context.getSystemService(NotificationManager::class.java)
            if (notificationManager.getNotificationChannel(CHANNEL_ID)?.importance == NotificationManager.IMPORTANCE_NONE) {
                return
            }
            val notification =
                NotificationCompat
                    .Builder(context, CHANNEL_ID)
                    .setSmallIcon(R.drawable.ic_baseline_warning_24)
                    .setContentTitle(context.getString(R.string.crash_report_title))
                    .setContentText(
                        context.getString(
                            R.string.crash_report_notification,
                            context.getString(R.string.trime_app_name),
                        ),
                    )
                    .setContentIntent(pendingIntent)
                    .setDeleteIntent(dismissIntent(context))
                    .setAutoCancel(true)
                    .build()
            manager.notify(CrashReport.NOTIFICATION_ID, notification)
        } catch (e: Exception) {
            Log.w("CrashNotification", "Failed to post crash report notification", e)
        }
    }

    fun cancel(context: Context) {
        try {
            NotificationManagerCompat.from(context).cancel(CrashReport.NOTIFICATION_ID)
        } catch (e: Exception) {
            Log.w("CrashNotification", "Failed to cancel crash report notification", e)
        }
    }

    private fun dismissIntent(context: Context): PendingIntent = PendingIntent.getBroadcast(
        context,
        CrashReport.NOTIFICATION_ID,
        Intent(context, CrashReportDismissReceiver::class.java),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
}
