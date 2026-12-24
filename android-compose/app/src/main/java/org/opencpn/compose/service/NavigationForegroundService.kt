package org.opencpn.compose.service

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.IBinder
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.opencpn.compose.MainActivity
import org.opencpn.compose.nativebridge.OpenCpnNative
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.SocketTimeoutException

/**
 * Pure Android platform foreground GNSS + NMEA 0183 UDP (port 10110) navigation service.
 * Uses android.location.LocationManager directly with zero Google Play Services dependencies.
 */
class NavigationForegroundService : Service(), LocationListener {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var locationManager: LocationManager? = null
    private var udpSocket: DatagramSocket? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }

        ensureNotificationChannel()
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION,
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }

        _isRunning.value = true
        startGnssUpdates()
        startNmeaUdpListener()
        return START_STICKY
    }

    override fun onDestroy() {
        _isRunning.value = false
        runCatching { locationManager?.removeUpdates(this) }
        runCatching { udpSocket?.close() }
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onLocationChanged(location: Location) {
        val cog = if (location.hasBearing()) location.bearing.toDouble() else Double.NaN
        val sogKnots = if (location.hasSpeed()) location.speed.toDouble() * MS_TO_KNOTS else Double.NaN
        OpenCpnNative.updateOwnshipFix(
            lat = location.latitude,
            lon = location.longitude,
            cog = cog,
            sog = sogKnots,
            depth = Double.NaN,
            timestampUtcMs = location.time,
        )
    }

    private fun startGnssUpdates() {
        val hasFine = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.ACCESS_FINE_LOCATION,
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasFine) return

        val lm = getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return
        locationManager = lm
        if (lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
            runCatching {
                lm.requestLocationUpdates(
                    LocationManager.GPS_PROVIDER,
                    1000L,
                    0f,
                    this,
                )
            }
        }
    }

    private fun startNmeaUdpListener() {
        serviceScope.launch {
            runCatching {
                val socket = DatagramSocket(DEFAULT_NMEA_UDP_PORT).apply {
                    reuseAddress = true
                    soTimeout = 1500
                }
                udpSocket = socket
                val buffer = ByteArray(1024)
                val packet = DatagramPacket(buffer, buffer.size)
                while (isActive && !socket.isClosed) {
                    try {
                        socket.receive(packet)
                        val text = String(packet.data, 0, packet.length, Charsets.US_ASCII)
                        text.lineSequence()
                            .map { it.trim() }
                            .filter { it.startsWith("$") || it.startsWith("!") }
                            .forEach { sentence ->
                                OpenCpnNative.ingestNmea0183Sentence(sentence)
                            }
                    } catch (_: SocketTimeoutException) {
                        // Keep polling until cancelled.
                    }
                }
            }
        }
    }

    private fun ensureNotificationChannel() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            CHANNEL_ID,
            "OpenCPN Navigation",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "Live GNSS and NMEA 0183/AIS background navigation feed"
        }
        nm.createNotificationChannel(channel)
    }

    private fun buildNotification(): Notification {
        val launchIntent = Intent(this, MainActivity::class.java)
        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            launchIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return Notification.Builder(this, CHANNEL_ID)
            .setContentTitle("OpenCPN Navigation Active")
            .setContentText("Receiving GNSS & NMEA 0183 UDP (port $DEFAULT_NMEA_UDP_PORT)")
            .setSmallIcon(android.R.drawable.ic_menu_compass)
            .setContentIntent(pendingIntent)
            .setOngoing(true)
            .build()
    }

    companion object {
        const val ACTION_START = "org.opencpn.compose.action.START_NAV"
        const val ACTION_STOP = "org.opencpn.compose.action.STOP_NAV"
        private const val CHANNEL_ID = "opencpn_navigation"
        private const val NOTIFICATION_ID = 5150
        private const val DEFAULT_NMEA_UDP_PORT = 10110
        private const val MS_TO_KNOTS = 1.9438444924406048

        private val _isRunning = MutableStateFlow(false)
        val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

        fun start(context: Context) {
            val intent = Intent(context, NavigationForegroundService::class.java).apply {
                action = ACTION_START
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, NavigationForegroundService::class.java).apply {
                action = ACTION_STOP
            }
            context.startService(intent)
        }
    }
}
