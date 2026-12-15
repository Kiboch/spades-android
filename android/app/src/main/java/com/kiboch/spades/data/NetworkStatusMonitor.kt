package com.kiboch.spades.data

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.TrafficStats
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.kiboch.spades.MainActivity

/** Posts a quiet notification when the device's validated default network changes quality. */
class NetworkStatusMonitor(context: Context) {
    private val app = context.applicationContext
    private val connectivity = app.getSystemService(ConnectivityManager::class.java)
    private val notifications = NotificationManagerCompat.from(app)
    private val mainHandler = Handler(Looper.getMainLooper())
    private var callback: ConnectivityManager.NetworkCallback? = null
    private var lastStateKey: String? = null
    private var lastUidRxBytes = TrafficStats.getUidRxBytes(Process.myUid())
    private var lastSampleAt = SystemClock.elapsedRealtime()
    private var measuredDownloadKbps: Int? = null

    private val refreshTask = Runnable { postCurrentState() }
    private val throughputTask = object : Runnable {
        override fun run() {
            sampleUidThroughput()
            scheduleRefresh()
            mainHandler.postDelayed(this, SAMPLE_INTERVAL_MS)
        }
    }

    fun start() {
        if (callback != null) return
        createChannel()
        val listener = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) = scheduleRefresh()
            override fun onLost(network: Network) = scheduleRefresh()
            override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) = scheduleRefresh()
        }
        callback = listener
        try {
            connectivity.registerDefaultNetworkCallback(listener)
            refresh()
        } catch (_: RuntimeException) {
            callback = null
        }
    }

    fun refresh() {
        lastUidRxBytes = TrafficStats.getUidRxBytes(Process.myUid())
        lastSampleAt = SystemClock.elapsedRealtime()
        mainHandler.removeCallbacks(throughputTask)
        mainHandler.postDelayed(throughputTask, SAMPLE_INTERVAL_MS)
        scheduleRefresh()
    }

    fun stop() {
        mainHandler.removeCallbacks(refreshTask)
        mainHandler.removeCallbacks(throughputTask)
        callback?.let { listener -> runCatching { connectivity.unregisterNetworkCallback(listener) } }
        callback = null
        notifications.cancel(NOTIFICATION_ID)
    }

    private fun scheduleRefresh() {
        mainHandler.removeCallbacks(refreshTask)
        mainHandler.postDelayed(refreshTask, 400L)
    }

    private fun sampleUidThroughput() {
        val now = SystemClock.elapsedRealtime()
        val bytesNow = TrafficStats.getUidRxBytes(Process.myUid())
        val elapsed = now - lastSampleAt
        val previous = lastUidRxBytes
        measuredDownloadKbps = if (previous >= 0L && bytesNow >= previous && elapsed >= MIN_SAMPLE_INTERVAL_MS) {
            val deltaBytes = bytesNow - previous
            if (deltaBytes >= MIN_SAMPLE_BYTES) ((deltaBytes * 8L) / elapsed).coerceAtMost(Int.MAX_VALUE.toLong()).toInt() else null
        } else null
        lastUidRxBytes = bytesNow
        lastSampleAt = now
    }

    private fun postCurrentState() {
        val capabilities = connectivity.activeNetwork?.let(connectivity::getNetworkCapabilities)
        val hasInternet = capabilities?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true &&
            capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        val transport = when {
            capabilities?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true -> "Wi-Fi"
            capabilities?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true -> "Mobile data"
            capabilities?.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) == true -> "Ethernet"
            hasInternet -> "Network"
            else -> null
        }
        val downstreamKbps = capabilities?.linkDownstreamBandwidthKbps ?: 0
        val measuredKbps = measuredDownloadKbps
        val displayedKbps = measuredKbps ?: downstreamKbps.takeIf { it > 0 }
        val state = if (!hasInternet) NetworkQuality.OFFLINE
            else displayedKbps?.let { classifyNetwork(true, it) } ?: NetworkQuality.UNKNOWN
        // Notify only for meaningful status or transport transitions, not each speed sample.
        val key = "${state.name}|$transport"
        if (key == lastStateKey) return

        val details = when (state) {
            NetworkQuality.OFFLINE -> "Offline · internet unavailable"
            NetworkQuality.UNKNOWN -> "Internet connected · measuring app speed"
            NetworkQuality.SLOW -> "Slow network · ${transport ?: "Network"} · ${if (measuredKbps != null) "measured" else "estimated"} ${displayedKbps?.let(::formatSpeed).orEmpty()}"
            NetworkQuality.STABLE -> "Stable network · ${transport ?: "internet"} · ${if (measuredKbps != null) "measured" else "estimated"} ${displayedKbps?.let(::formatSpeed).orEmpty()}"
        }
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(app, android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) return
        if (!notifications.areNotificationsEnabled()) return

        val openApp = PendingIntent.getActivity(
            app,
            REQUEST_CODE,
            Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        runCatching {
            notifications.notify(
                NOTIFICATION_ID,
                NotificationCompat.Builder(app, CHANNEL_ID)
                    .setSmallIcon(android.R.drawable.ic_dialog_info)
                    .setContentTitle("SPADES network")
                    .setContentText(details)
                    .setStyle(NotificationCompat.BigTextStyle().bigText(details))
                    .setContentIntent(openApp)
                    .setCategory(NotificationCompat.CATEGORY_STATUS)
                    .setPriority(NotificationCompat.PRIORITY_LOW)
                    .setOnlyAlertOnce(true)
                    .setAutoCancel(false)
                    .setTimeoutAfter(NOTIFICATION_TIMEOUT_MS)
                    .build(),
            )
            lastStateKey = key
        }
    }

    private fun formatSpeed(kbps: Int): String = if (kbps >= 1000) "${"%.1f".format(java.util.Locale.US, kbps / 1000f)} Mbps" else "$kbps kbps"

    private fun createChannel() {
        val manager = app.getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            manager.createNotificationChannel(NotificationChannel(CHANNEL_ID, "Network status", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Shows when the internet is offline, slow, or stable"
                setShowBadge(false)
            })
        }
    }

    private companion object {
        const val CHANNEL_ID = "spades_network_status"
        const val NOTIFICATION_ID = 7391
        const val REQUEST_CODE = 7391
        const val NOTIFICATION_TIMEOUT_MS = 30 * 60 * 1000L
        const val SAMPLE_INTERVAL_MS = 2000L
        const val MIN_SAMPLE_INTERVAL_MS = 1000L
        const val MIN_SAMPLE_BYTES = 8 * 1024L
    }
}
