package org.opencpn.compose.model

data class OwnshipState(
    val latDeg: Double = 41.5236,
    val lonDeg: Double = -70.6731,
    val cogDeg: Double = Double.NaN,
    val sogKnots: Double = Double.NaN,
    val hdtDeg: Double = Double.NaN,
    val depthMeters: Double = Double.NaN,
    val gpsValid: Boolean = false,
    val timestampUtcMs: Long = 0L,
)

data class AisTarget(
    val mmsi: Int,
    val name: String,
    val callsign: String,
    val latDeg: Double,
    val lonDeg: Double,
    val cogDeg: Double,
    val sogKnots: Double,
    val headingDeg: Double,
    val navStatus: Int,
    val transponderClass: Int,
    val cpaNm: Double,
    val tcpaMin: Double,
    val cpaValid: Boolean,
    val alertState: Int,
    val lastUpdateUtcMs: Long,
)

data class WaypointSummary(
    val guid: String,
    val name: String,
    val latDeg: Double,
    val lonDeg: Double,
)

data class RouteSummary(
    val guid: String,
    val name: String,
    val active: Boolean,
    val totalDistanceNm: Double,
    val waypoints: Array<WaypointSummary>,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is RouteSummary) return false
        return guid == other.guid &&
            name == other.name &&
            active == other.active &&
            totalDistanceNm == other.totalDistanceNm &&
            waypoints.contentEquals(other.waypoints)
    }

    override fun hashCode(): Int {
        var result = guid.hashCode()
        result = 31 * result + name.hashCode()
        result = 31 * result + active.hashCode()
        result = 31 * result + totalDistanceNm.hashCode()
        result = 31 * result + waypoints.contentHashCode()
        return result
    }
}

enum class PluginCompatStatus(val code: Int, val label: String) {
    ACTIVE_HEADLESS(0, "Active (Headless)"),
    ACTIVE_PROXIED(1, "Active (Proxied)"),
    DISABLED(2, "Disabled"),
    QUARANTINED(3, "Quarantined"),
    LOAD_ERROR(4, "Load Error");

    companion object {
        fun fromCode(code: Int): PluginCompatStatus =
            entries.firstOrNull { it.code == code } ?: DISABLED
    }
}

data class PluginSummary(
    val id: String,
    val commonName: String,
    val version: String,
    val statusCode: Int,
    val statusReason: String,
    val overlayEnabled: Boolean,
) {
    val compatStatus: PluginCompatStatus
        get() = PluginCompatStatus.fromCode(statusCode)
}

data class ViewportState(
    val centerLatDeg: Double = 41.5236,
    val centerLonDeg: Double = -70.6731,
    val zoomScale: Double = 35000.0,
)

data class EngineSnapshot(
    val initialized: Boolean = false,
    val loadedChartCount: Int = 0,
    val ownship: OwnshipState = OwnshipState(),
    val viewport: ViewportState = ViewportState(),
    val aisTargets: List<AisTarget> = emptyList(),
    val routes: List<RouteSummary> = emptyList(),
    val plugins: List<PluginSummary> = emptyList(),
)

object RouteCommandType {
    const val CREATE_WAYPOINT = 0
    const val DELETE_WAYPOINT = 1
    const val ACTIVATE_ROUTE = 2
    const val DEACTIVATE_ROUTE = 3
    const val APPEND_ROUTE_POINT = 4
    const val IMPORT_GPX_FILE = 5
}
