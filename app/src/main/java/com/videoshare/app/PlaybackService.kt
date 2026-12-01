package com.videoshare.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Binder
import android.os.Build
import android.os.IBinder
import androidx.media3.exoplayer.ExoPlayer

/**
 * Owns the ExoPlayer instance so playback is not tied to MainActivity's lifecycle.
 * WhatsApp remains responsible for its own screen-capture session.
 */
class PlaybackService : Service() {
    private lateinit var player: ExoPlayer
    private val binder = PlaybackBinder()

    inner class PlaybackBinder : Binder() {
        fun getPlayer(): ExoPlayer = player
    }

    override fun onCreate() {
        super.onCreate()
        player = ExoPlayer.Builder(this).build()
        createNotificationChannel()
    }

    override fun onBind(intent: Intent?): IBinder = binder

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf(startId)
                return START_NOT_STICKY
            }
            ACTION_START, null -> {
                val notification = buildNotification()
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    startForeground(
                        NOTIFICATION_ID,
                        notification,
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
                    )
                } else {
                    startForeground(NOTIFICATION_ID, notification)
                }
                return START_STICKY
            }
            else -> return START_NOT_STICKY
        }
    }

    override fun onDestroy() {
        player.release()
        super.onDestroy()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "VideoShare playback",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Keeps VideoShare video playback active while screen sharing"
                setShowBadge(false)
            }
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }
        val openApp = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return builder
            .setContentIntent(openApp)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle("VideoShare playback")
            .setContentText("Video playback is active")
            .setCategory(Notification.CATEGORY_TRANSPORT)
            .setOngoing(true)
            .build()
    }

    companion object {
        const val ACTION_START = "com.videoshare.app.action.START_PLAYBACK"
        const val ACTION_STOP = "com.videoshare.app.action.STOP_PLAYBACK"
        private const val CHANNEL_ID = "videoshare_playback"
        private const val NOTIFICATION_ID = 2101
    }
}
