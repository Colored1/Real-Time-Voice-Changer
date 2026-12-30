package com.capji.voicechanger

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.provider.Settings

/** Keeps the microphone running while the user is in other apps. */
class VoiceService : Service() {
    private var widget: FloatingWidget? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        VoiceController.init(this)
        val action = intent?.action
        // startForeground must be called for every startForegroundService.
        val foreground = runCatching { goForeground() }.isSuccess
        if (!foreground || action == null || action == ACTION_STOP) {
            shutdown()
            return START_NOT_STICKY
        }
        if (action == ACTION_GAME) {
            VoiceController.startInjection()
            return START_NOT_STICKY
        }
        val state = VoiceController.state.value
        // In game mode the microphone already belongs to the injector.
        if (!state.game && !state.gameStarting && !VoiceController.onServiceStart()) {
            shutdown()
            return START_NOT_STICKY
        }
        if (action == ACTION_WIDGET) toggleWidget()
        return START_NOT_STICKY
    }

    private fun toggleWidget() {
        val current = widget
        if (current != null) {
            current.remove()
            widget = null
        } else if (Settings.canDrawOverlays(this)) {
            widget = FloatingWidget(this) { toggleWidget() }.also { it.show() }
        }
        VoiceController.setWidgetVisible(widget != null)
    }

    private fun shutdown() {
        widget?.remove()
        widget = null
        VoiceController.onServiceStop()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        widget?.remove()
        widget = null
        VoiceController.onServiceStop()
        super.onDestroy()
    }

    private fun goForeground() {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, "Voice changer", NotificationManager.IMPORTANCE_LOW),
        )
        val arabic = VoiceController.state.value.arabic
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        val stop = PendingIntent.getService(
            this, 1, Intent(this, VoiceService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_mic)
            .setContentTitle(if (arabic) "مغيّر الصوت يعمل" else "Voice changer is running")
            .setContentIntent(open)
            .addAction(Notification.Action.Builder(null, if (arabic) "إيقاف" else "Stop", stop).build())
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= 30) {
            startForeground(1, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        } else {
            startForeground(1, notification)
        }
    }

    companion object {
        const val ACTION_START = "com.capji.voicechanger.START"
        const val ACTION_STOP = "com.capji.voicechanger.STOP"
        const val ACTION_WIDGET = "com.capji.voicechanger.WIDGET"
        const val ACTION_GAME = "com.capji.voicechanger.GAME"
        private const val CHANNEL = "voice"
    }
}
