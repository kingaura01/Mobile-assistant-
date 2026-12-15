package site.manimode.jarvis

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.os.Build
import android.os.IBinder

class JarvisForegroundService : Service() {
    companion object {
        private const val CHANNEL_ID = "jarvis_microphone_service"
        private const val NOTIFICATION_ID = 4101
        private const val ACTION_STOP = "site.manimode.jarvis.STOP"
    }

    override fun onCreate() {
        super.onCreate()
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        startForeground(NOTIFICATION_ID, buildNotification())
        // This service deliberately does NOT secretly capture audio.
        // A real continuous microphone implementation needs a foreground-started
        // SpeechRecognizer/AudioRecord pipeline, lifecycle handling, and testing.
        return START_NOT_STICKY
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(CHANNEL_ID, "Mobile Assistant background status", NotificationManager.IMPORTANCE_LOW)
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        val stopIntent = Intent(this, JarvisForegroundService::class.java).setAction(ACTION_STOP)
        val pending = PendingIntent.getService(this, 0, stopIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
                .setContentTitle("Mobile Assistant")
                .setContentText("Background service active — microphone capture is not implemented in this starter.")
                .setSmallIcon(android.R.drawable.ic_btn_speak_now)
                .addAction(Notification.Action.Builder(null, "STOP", pending).build())
                .setOngoing(true).build()
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
                .setContentTitle("Mobile Assistant")
                .setContentText("Background service active")
                .setSmallIcon(android.R.drawable.ic_btn_speak_now)
                .setOngoing(true).build()
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
