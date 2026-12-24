package org.opencpn.compose.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.opencpn.compose.model.EngineSnapshot
import org.opencpn.compose.model.NavPreferences
import org.opencpn.compose.model.RouteCommandType
import org.opencpn.compose.model.ViewportState
import org.opencpn.compose.nativebridge.OpenCpnNative
import java.io.File

/**
 * StateFlow-backed repository mediating between Jetpack Compose UI and libopencpn_core.so.
 */
class OpenCpnRepository(private val appContext: Context) {

    private val _snapshot = MutableStateFlow(EngineSnapshot())
    val snapshot: StateFlow<EngineSnapshot> = _snapshot.asStateFlow()

    private val _preferences = MutableStateFlow(loadPreferences())
    val preferences: StateFlow<NavPreferences> = _preferences.asStateFlow()

    private val prefsFile: File
        get() = File(appContext.filesDir, "nav_preferences.json")

    fun initializeEngine() {
        // TODO(maintainer): Wire Android Storage Access Framework (SAF) / DocumentFile
        // tree URI resolution for user-selected external chart and plugin directories.
        val chartDir = File(appContext.getExternalFilesDir(null) ?: appContext.filesDir, "charts")
            .apply { mkdirs() }
        val dataDir = File(appContext.filesDir, "data").apply { mkdirs() }
        val pluginDir = File(appContext.filesDir, "plugins").apply { mkdirs() }

        val ok = OpenCpnNative.initEngine(
            chartDir = chartDir.absolutePath,
            dataDir = dataDir.absolutePath,
            pluginDir = pluginDir.absolutePath,
        )
        if (ok) {
            refreshSnapshot()
        }
    }

    fun refreshSnapshot() {
        val ownship = OpenCpnNative.getOwnshipState()
        val aisTargets = OpenCpnNative.getAisTargets().toList()
        val routes = OpenCpnNative.getRoutes().toList()
        val plugins = OpenCpnNative.getPlugins().toList()
        val chartCount = OpenCpnNative.getLoadedChartCount()

        _snapshot.update { current ->
            val vp = if (!current.initialized) {
                ViewportState(
                    centerLatDeg = ownship.latDeg,
                    centerLonDeg = ownship.lonDeg,
                    zoomScale = current.viewport.zoomScale,
                )
            } else {
                current.viewport
            }
            current.copy(
                initialized = true,
                loadedChartCount = chartCount,
                ownship = ownship,
                viewport = vp,
                aisTargets = aisTargets,
                routes = routes,
                plugins = plugins,
            )
        }
    }

    fun panViewport(deltaLatDeg: Double, deltaLonDeg: Double) {
        _snapshot.update { current ->
            val nextLat = (current.viewport.centerLatDeg + deltaLatDeg).coerceIn(-85.0, 85.0)
            val nextLon = ((current.viewport.centerLonDeg + deltaLonDeg + 540.0) % 360.0) - 180.0
            current.copy(
                viewport = current.viewport.copy(
                    centerLatDeg = nextLat,
                    centerLonDeg = nextLon,
                ),
            )
        }
    }

    fun zoomViewport(factor: Double) {
        _snapshot.update { current ->
            val nextScale = (current.viewport.zoomScale / factor).coerceIn(1000.0, 20_000_000.0)
            current.copy(viewport = current.viewport.copy(zoomScale = nextScale))
        }
    }

    fun centerOnOwnship() {
        _snapshot.update { current ->
            current.copy(
                viewport = current.viewport.copy(
                    centerLatDeg = current.ownship.latDeg,
                    centerLonDeg = current.ownship.lonDeg,
                ),
            )
        }
    }

    fun centerOnCoordinate(latDeg: Double, lonDeg: Double) {
        _snapshot.update { current ->
            current.copy(
                viewport = current.viewport.copy(
                    centerLatDeg = latDeg.coerceIn(-85.0, 85.0),
                    centerLonDeg = lonDeg,
                ),
            )
        }
    }

    fun addWaypointAtViewportCenter(name: String) {
        val vp = _snapshot.value.viewport
        OpenCpnNative.dispatchRouteCommand(
            type = RouteCommandType.CREATE_WAYPOINT,
            routeGuid = "",
            waypointGuid = "",
            name = name,
            lat = vp.centerLatDeg,
            lon = vp.centerLonDeg,
            gpxPath = "",
        )
        refreshSnapshot()
    }

    fun deleteWaypoint(waypointGuid: String) {
        OpenCpnNative.dispatchRouteCommand(
            type = RouteCommandType.DELETE_WAYPOINT,
            routeGuid = "",
            waypointGuid = waypointGuid,
            name = "",
            lat = 0.0,
            lon = 0.0,
            gpxPath = "",
        )
        refreshSnapshot()
    }

    fun toggleRouteActive(routeGuid: String, activate: Boolean) {
        OpenCpnNative.dispatchRouteCommand(
            type = if (activate) RouteCommandType.ACTIVATE_ROUTE else RouteCommandType.DEACTIVATE_ROUTE,
            routeGuid = routeGuid,
            waypointGuid = "",
            name = "",
            lat = 0.0,
            lon = 0.0,
            gpxPath = "",
        )
        refreshSnapshot()
    }

    fun setPluginEnabled(pluginId: String, enabled: Boolean) {
        OpenCpnNative.setPluginEnabled(pluginId, enabled)
        refreshSnapshot()
    }

    fun updatePreferences(transform: (NavPreferences) -> NavPreferences) {
        val updated = transform(_preferences.value)
        _preferences.value = updated
        runCatching { prefsFile.writeText(updated.toJson()) }
    }

    // TODO(maintainer): Call from Android LocationManager / foreground GPS/AIS Service
    // (pure android.location.LocationManager, zero Google Play Services FusedLocationProvider).
    fun onNmea0183Received(sentence: String) {
        OpenCpnNative.ingestNmea0183Sentence(sentence)
        refreshSnapshot()
    }

    private fun loadPreferences(): NavPreferences {
        return runCatching {
            if (prefsFile.exists()) NavPreferences.fromJson(prefsFile.readText())
            else NavPreferences()
        }.getOrDefault(NavPreferences())
    }
}
