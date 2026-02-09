package com.example.pushuplock.service

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.MutableLiveData

class PushUpService : LifecycleService() {

    companion object {
        const val CHANNEL_ID = "PushUpLockChannel"
        // LiveData allows the Activity to "observe" the count in real-time
        val pushUpCount = MutableLiveData<Int>(0)
        val isServiceRunning = MutableLiveData<Boolean>(false)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        
        createNotificationChannel()

        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("PushUpLock Active")
            .setContentText("Your workout is being tracked.")
            .setSmallIcon(android.R.drawable.ic_media_play) // Use your app icon
            .setOngoing(true) // User cannot swipe it away
            .build()

        // This makes the system treat your app as a priority
        startForeground(1, notification)
        isServiceRunning.postValue(true)

        return START_STICKY // Restart service if system kills it for RAM
    }

    override fun onDestroy() {
        super.onDestroy()
        isServiceRunning.postValue(false)
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID, "Workout Tracker",
                NotificationManager.IMPORTANCE_LOW
            )
            val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            manager.createNotificationChannel(channel)
        }
    }
}
