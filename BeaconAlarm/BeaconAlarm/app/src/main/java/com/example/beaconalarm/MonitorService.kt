package com.example.beaconalarm

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.Vibrator
import android.widget.Toast

class MonitorService : Service() {

    companion object {
        const val ACTION_STOP = "com.example.beaconalarm.STOP"
        const val ACTION_STATUS = "com.example.beaconalarm.STATUS"
        const val ACTION_SILENCE = "com.example.beaconalarm.SILENCE"
        const val CHANNEL_ID = "monitor"
        const val NOTIF_ID = 1
        @Volatile var isRunning = false
            private set
    }

    private lateinit var prefs: android.content.SharedPreferences
    private var targetMac = ""
    private var timeoutMs = 120_000L
    @Volatile private var lastSeen = 0L
    private var serviceStart = 0L
    private var alarmPlaying = false
    private var alarmSnoozedUntil = 0L

    private var scanner: android.bluetooth.le.BluetoothLeScanner? = null
    private val handler = Handler(Looper.getMainLooper())
    private var mediaPlayer: MediaPlayer? = null
    private var wakeLock: PowerManager.WakeLock? = null

    private val scanCallback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            if (result.device.address.equals(targetMac, ignoreCase = true)) {
                lastSeen = System.currentTimeMillis()
            }
        }
        override fun onScanFailed(errorCode: Int) {
            // Scanner can stop on some devices when BLE toggles; retry shortly.
            handler.postDelayed({ if (isRunning) startScanning() }, 5_000)
        }
    }

    private val checker = object : Runnable {
        override fun run() {
            if (!isRunning) return
            val now = System.currentTimeMillis()
            val silentFor = if (lastSeen > 0) now - lastSeen else now - serviceStart
            if (silentFor > timeoutMs && now >= alarmSnoozedUntil) triggerAlarm()
            updateNotification(silentFor / 1000)
            handler.postDelayed(this, 10_000)
        }
    }

    override fun onCreate() {
        super.onCreate()
        prefs = getSharedPreferences("cfg", MODE_PRIVATE)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> { stopSelf(); return START_NOT_STICKY }
            ACTION_SILENCE -> { silenceAlarm(); return START_STICKY }
        }
        if (isRunning) return START_STICKY

        targetMac = prefs.getString("mac", "") ?: ""
        timeoutMs = prefs.getInt("timeoutSec", 120) * 1000L
        if (targetMac.isEmpty()) { stopSelf(); return START_NOT_STICKY }

        isRunning = true
        serviceStart = System.currentTimeMillis()
        lastSeen = 0

        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "beaconalarm:scan")
            .apply { acquire(10 * 60 * 60 * 1000L) } // 10h safety timeout, re-acquired in checker

        startForeground(NOTIF_ID, buildNotification("Looking for beacon $targetMac …"))
        startScanning()
        handler.post(checker)
        return START_STICKY
    }

    @SuppressLint("MissingPermission")
    private fun startScanning() {
        val bm = getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
        val adapter = bm.adapter ?: return
        scanner = adapter.bluetoothLeScanner ?: return
        val filter = ScanFilter.Builder().setDeviceAddress(targetMac).build()
        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .build()
        try { scanner?.stopScan(scanCallback) } catch (_: Exception) {}
        try { scanner?.startScan(listOf(filter), settings, scanCallback) } catch (e: Exception) {
            toast("Scan failed to start: ${e.message}")
        }
    }

    @SuppressLint("MissingPermission")
    private fun stopScanning() {
        try { scanner?.stopScan(scanCallback) } catch (_: Exception) {}
    }

    private fun triggerAlarm() {
        if (alarmPlaying) return
        alarmPlaying = true

        // Screen on + show the app so the user can silence it
        val full = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        startActivity(full)

        val uri: Uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        mediaPlayer = MediaPlayer().apply {
            setDataSource(this@MonitorService, uri)
            setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build())
            isLooping = true
            prepare()
            start()
        }
        val vib = getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
        if (Build.VERSION.SDK_INT >= 26) {
            vib.vibrate(android.os.VibrationEffect.createWaveform(longArrayOf(0, 500, 500), 0))
        } else @Suppress("DEPRECATION") { vib.vibrate(longArrayOf(0, 500, 500), 0) }

        updateNotificationAlarm()
    }

    private fun silenceAlarm() {
        alarmPlaying = false
        alarmSnoozedUntil = System.currentTimeMillis() + 60_000 // re-alarm if still silent after 1 min
        try { mediaPlayer?.stop(); mediaPlayer?.release() } catch (_: Exception) {}
        mediaPlayer = null
        val vib = getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
        vib.cancel()
    }

    private fun buildNotification(text: String): Notification {
        createChannel()
        val pi = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val builder = Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle("Beacon Alarm")
            .setContentText(text)
            .setContentIntent(pi)
            .setOngoing(true)
        return builder.build()
    }

    private fun updateNotification(secondsSilent: Long) {
        val heard = if (lastSeen > 0) "last heard ${secondsSilent}s ago" else "not heard yet"
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(NOTIF_ID, buildNotification("Monitoring $targetMac — $heard"))
    }

    private fun updateNotificationAlarm() {
        val silencePi = PendingIntent.getService(
            this, 1, Intent(this, MonitorService::class.java).setAction(ACTION_SILENCE),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val n = Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle("BEACON LOST!")
            .setContentText("Tap SILENCE to stop the alarm.")
            .addAction(Notification.Action.Builder(null, "SILENCE", silencePi).build())
            .setOngoing(true)
            .build()
        nm.notify(NOTIF_ID, n)
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Beacon monitoring",
                    NotificationManager.IMPORTANCE_HIGH))
        }
    }

    private fun toast(msg: String) = handler.post {
        Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
    }

    override fun onDestroy() {
        isRunning = false
        handler.removeCallbacks(checker)
        silenceAlarm()
        stopScanning()
        try { wakeLock?.release() } catch (_: Exception) {}
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
