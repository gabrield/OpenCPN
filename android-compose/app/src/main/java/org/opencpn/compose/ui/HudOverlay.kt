package org.opencpn.compose.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.opencpn.compose.R
import org.opencpn.compose.model.DepthUnit
import org.opencpn.compose.model.NavPreferences
import org.opencpn.compose.model.OwnshipState
import org.opencpn.compose.model.SpeedUnit
import java.util.Locale

@Composable
fun HudOverlay(
    ownship: OwnshipState,
    preferences: NavPreferences,
    aisCount: Int,
    onZoomIn: () -> Unit,
    onZoomOut: () -> Unit,
    onCenterOwnship: () -> Unit,
    onOpenSheet: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(14.dp),
    ) {
        // Top floating high-contrast marine instrument pills (Depth / COG / SOG).
        Row(
            modifier = Modifier.align(Alignment.TopStart),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            HudPill(
                label = stringResource(R.string.hud_depth),
                value = formatDepth(ownship.depthMeters + preferences.depthOffsetMeters, preferences.depthUnit),
                unit = when (preferences.depthUnit) {
                    DepthUnit.METERS -> "m"
                    DepthUnit.FEET -> "ft"
                    DepthUnit.FATHOMS -> "fm"
                },
            )
            HudPill(
                label = stringResource(R.string.hud_cog),
                value = if (ownship.cogDeg.isFinite()) String.format(Locale.US, "%03.0f", ownship.cogDeg) else "---",
                unit = "°T",
            )
            HudPill(
                label = stringResource(R.string.hud_sog),
                value = formatSpeed(ownship.sogKnots, preferences.speedUnit),
                unit = when (preferences.speedUnit) {
                    SpeedUnit.KNOTS -> "kn"
                    SpeedUnit.KMH -> "km/h"
                    SpeedUnit.MPH -> "mph"
                },
            )
        }

        // Top-right GNSS / AIS status badge.
        Surface(
            modifier = Modifier.align(Alignment.TopEnd),
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.90f),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
            shadowElevation = 6.dp,
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.Explore,
                    contentDescription = stringResource(R.string.cd_gnss_status),
                    tint = if (ownship.gpsValid) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.secondary,
                )
                Text(
                    text = if (ownship.gpsValid) {
                        stringResource(R.string.hud_gnss_status, aisCount)
                    } else {
                        stringResource(R.string.hud_sim_status, aisCount)
                    },
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }

        // Right-side touch-first zoom & recenter stack.
        Column(
            modifier = Modifier.align(Alignment.BottomEnd),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            horizontalAlignment = Alignment.End,
        ) {
            FilledTonalIconButton(onClick = onZoomIn, shape = CircleShape) {
                Icon(Icons.Default.Add, contentDescription = stringResource(R.string.cd_zoom_in))
            }
            FilledTonalIconButton(onClick = onZoomOut, shape = CircleShape) {
                Icon(Icons.Default.Remove, contentDescription = stringResource(R.string.cd_zoom_out))
            }
            FilledTonalIconButton(onClick = onCenterOwnship, shape = CircleShape) {
                Icon(Icons.Default.MyLocation, contentDescription = stringResource(R.string.cd_center_ownship))
            }
        }

        // Bottom-left quick drawer button for Routes, AIS, Plugins & Settings.
        Surface(
            onClick = onOpenSheet,
            modifier = Modifier.align(Alignment.BottomStart),
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
            shadowElevation = 8.dp,
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 18.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(Icons.Default.Menu, contentDescription = stringResource(R.string.cd_nav_menu))
                Text(
                    text = stringResource(R.string.hud_nav_menu),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }
}

@Composable
private fun HudPill(
    label: String,
    value: String,
    unit: String,
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.40f)),
        shadowElevation = 6.dp,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.Start,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.Bold,
            )
            Row(
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Text(
                    text = value,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.ExtraBold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = unit,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 3.dp),
                )
            }
        }
    }
}

private fun formatDepth(depthMeters: Double, unit: DepthUnit): String {
    if (!depthMeters.isFinite()) return "--.-"
    val converted = when (unit) {
        DepthUnit.METERS -> depthMeters
        DepthUnit.FEET -> depthMeters * 3.28084
        DepthUnit.FATHOMS -> depthMeters * 0.546807
    }
    return String.format(Locale.US, "%.1f", converted)
}

private fun formatSpeed(sogKnots: Double, unit: SpeedUnit): String {
    if (!sogKnots.isFinite()) return "--.-"
    val converted = when (unit) {
        SpeedUnit.KNOTS -> sogKnots
        SpeedUnit.KMH -> sogKnots * 1.852
        SpeedUnit.MPH -> sogKnots * 1.15078
    }
    return String.format(Locale.US, "%.1f", converted)
}
