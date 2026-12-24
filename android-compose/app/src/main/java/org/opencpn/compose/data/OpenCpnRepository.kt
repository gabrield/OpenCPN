package org.opencpn.compose.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import org.opencpn.compose.model.EngineSnapshot
import org.opencpn.compose.model.NavPreferences
import org.opencpn.compose.model.RouteCommandType
import org.opencpn.compose.model.ViewportState
import org.opencpn.compose.nativebridge.OpenCpnNative
import org.opencpn.compose.serial.SerialPortInfo
import org.opencpn.compose.serial.SerialPortManager
import java.io.File

/**
 * StateFlow-backed repository mediating between Jetpack Compose UI and libopencpn_core.so.
 */
class OpenCpnRepository(private val appContext: Context) {

    private val serialPortManager = SerialPortManager(appContext)

    private val _snapshot = MutableStateFlow(EngineSnapshot())
    val snapshot: StateFlow<EngineSnapshot> = _snapshot.asStateFlow()

    private val _preferences = MutableStateFlow(loadPreferences())
    val preferences: StateFlow<NavPreferences> = _preferences.asStateFlow()

    private val _serialPorts = MutableStateFlow<List<SerialPortInfo>>(emptyList())
    val serialPorts: StateFlow<List<SerialPortInfo>> = _serialPorts.asStateFlow()

    private val prefsFile: File
        get() = File(appContext.filesDir, "nav_preferences.json")

    private val chartCacheDir: File
        get() = File(appContext.getExternalFilesDir(null) ?: appContext.filesDir, "charts")
            .apply { mkdirs() }

    private val dataDir: File
        get() = File(appContext.filesDir, "data").apply { mkdirs() }

    private val pluginDir: File
        get() = File(appContext.filesDir, "plugins").apply { mkdirs() }

    fun initializeEngine() {
        refreshSerialPorts()
        val ok = OpenCpnNative.initEngine(
            chartDir = chartCacheDir.absolutePath,
            dataDir = dataDir.absolutePath,
            pluginDir = pluginDir.absolutePath,
        )
        if (ok) {
            refreshSnapshot()
        }
    }

    fun refreshSerialPorts() {
        _serialPorts.value = serialPortManager.listSerialPorts()
    }

    fun selectSerialPort(port: SerialPortInfo) {
        if (port.isUsb && !port.hasPermission) {
            serialPortManager.requestUsbPermission(port.devicePath)
        }
        updatePreferences { it.copy(selectedSerialPort = port.devicePath) }
        refreshSerialPorts()
    }

    /**
     * Syncs charts (.000/.kap/.bsb) and GPX routes from a user-selected Android
     * Storage Access Framework (SAF) DocumentFile tree into app-scoped storage,
     * then reloads the native chart engine.
     */
    suspend fun importSafChartDirectory(treeUri: Uri) = withContext(Dispatchers.IO) {
        runCatching {
            appContext.contentResolver.takePersistableUriPermission(
                treeUri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION,
            )
        }
        val root = DocumentFile.fromTreeUri(appContext, treeUri) ?: return@withContext
        val gpxFiles = mutableListOf<File>()

        fun syncTree(dir: DocumentFile, targetDir: File) {
            targetDir.mkdirs()
            for (child in dir.listFiles()) {
                val name = child.name ?: continue
                if (child.isDirectory) {
                    syncTree(child, File(targetDir, name))
                } else if (child.isFile) {
                    val lower = name.lowercase()
                    val supported = lower.endsWith(".000") ||
                        lower.endsWith(".kap") ||
                        lower.endsWith(".bsb") ||
                        lower.endsWith(".cm93") ||
                        lower == "cm93dictionary.dic" ||
                        lower.endsWith(".gpx")
                    if (!supported) continue
                    val outFile = File(targetDir, name)
                    runCatching {
                        appContext.contentResolver.openInputStream(child.uri)?.use { input ->
                            outFile.outputStream().use { output -> input.copyTo(output) }
                        }
                        if (lower.endsWith(".gpx")) gpxFiles.add(outFile)
                    }
                }
            }
        }

        syncTree(root, chartCacheDir)
        updatePreferences { it.copy(chartDirectoryUri = treeUri.toString()) }
        initializeEngine()
        for (gpx in gpxFiles) {
            OpenCpnNative.dispatchRouteCommand(
                type = RouteCommandType.IMPORT_GPX_FILE,
                routeGuid = "",
                waypointGuid = "",
                name = "",
                lat = 0.0,
                lon = 0.0,
                gpxPath = gpx.absolutePath,
            )
        }
        refreshSnapshot()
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
