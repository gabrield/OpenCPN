package org.opencpn.compose.nativebridge

import org.opencpn.compose.model.AisTarget
import org.opencpn.compose.model.OwnshipState
import org.opencpn.compose.model.PluginSummary
import org.opencpn.compose.model.RouteSummary

/**
 * Minimal JNI bridge to libopencpn_core.so (upstream C++ core + plugin compat layer).
 *
 * Threading contract:
 * - onSurfaceCreated / onSurfaceDraw: MUST be invoked on the EGL / GLSurfaceView render thread.
 * - initEngine / state queries / route commands: thread-safe in native C++ core.
 */
object OpenCpnNative {
    init {
        System.loadLibrary("opencpn_core")
    }

    external fun initEngine(chartDir: String, dataDir: String, pluginDir: String): Boolean
    external fun shutdownEngine()

    external fun onSurfaceCreated()
    external fun onSurfacePaused()
    external fun onSurfaceResumed()
    external fun onSurfaceDraw(
        width: Int,
        height: Int,
        lat: Double,
        lon: Double,
        zoom: Double,
    )

    external fun getOwnshipState(): OwnshipState
    external fun getAisTargets(): Array<AisTarget>
    external fun getPlugins(): Array<PluginSummary>
    external fun getRoutes(): Array<RouteSummary>
    external fun getLoadedChartCount(): Int

    external fun dispatchRouteCommand(
        type: Int,
        routeGuid: String,
        waypointGuid: String,
        name: String,
        lat: Double,
        lon: Double,
        gpxPath: String,
    ): Boolean

    external fun setPluginEnabled(pluginId: String, enabled: Boolean): Boolean

    // Hooks for Android foreground GNSS / NMEA / AIS service (human-wired).
    external fun ingestNmea0183Sentence(sentence: String)
    external fun updateOwnshipFix(
        lat: Double,
        lon: Double,
        cog: Double,
        sog: Double,
        depth: Double,
        timestampUtcMs: Long,
    )
}
