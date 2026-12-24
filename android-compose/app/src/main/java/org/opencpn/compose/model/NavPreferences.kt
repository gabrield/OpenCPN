package org.opencpn.compose.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
enum class DepthUnit { METERS, FEET, FATHOMS }

@Serializable
enum class SpeedUnit { KNOTS, KMH, MPH }

@Serializable
enum class ChartPalette { DAY, DUSK, NIGHT }

/**
 * Clean Kotlin/JSON settings model replacing legacy wxWidgets OpenCPN dialog trees.
 */
@Serializable
data class NavPreferences(
    val depthUnit: DepthUnit = DepthUnit.METERS,
    val speedUnit: SpeedUnit = SpeedUnit.KNOTS,
    val palette: ChartPalette = ChartPalette.DUSK,
    val depthOffsetMeters: Double = 0.0,
    val showAisVectors: Boolean = true,
    val chartDirectoryUri: String = "",
    val pluginDirectoryPath: String = "",
    val languageTag: String = "",          // "" = system default; "pt", "en", "es", "fr", "de"
    val selectedSerialPort: String = "",
    val serialBaudRate: Int = 38400,
) {
    fun toJson(): String = jsonFormat.encodeToString(this)

    companion object {
        private val jsonFormat = Json {
            prettyPrint = true
            ignoreUnknownKeys = true
            encodeDefaults = true
        }

        fun fromJson(raw: String): NavPreferences =
            runCatching { jsonFormat.decodeFromString<NavPreferences>(raw) }
                .getOrDefault(NavPreferences())
    }
}
