package org.opencpn.compose.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.opencpn.compose.model.AisTarget
import org.opencpn.compose.model.ChartPalette
import org.opencpn.compose.model.DepthUnit
import org.opencpn.compose.model.EngineSnapshot
import org.opencpn.compose.model.NavPreferences
import org.opencpn.compose.model.PluginCompatStatus
import org.opencpn.compose.model.PluginSummary
import org.opencpn.compose.model.RouteSummary
import org.opencpn.compose.model.SpeedUnit
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NavBottomSheet(
    snapshot: EngineSnapshot,
    preferences: NavPreferences,
    onDismiss: () -> Unit,
    onAddWaypointAtCenter: () -> Unit,
    onDeleteWaypoint: (String) -> Unit,
    onToggleRouteActive: (String, Boolean) -> Unit,
    onCenterOnCoordinate: (Double, Double) -> Unit,
    onSetPluginEnabled: (String, Boolean) -> Unit,
    onUpdatePreferences: ((NavPreferences) -> NavPreferences) -> Unit,
) {
    var selectedTab by remember { mutableIntStateOf(0) }
    val tabs = listOf("Routes", "AIS", "Plugins", "Settings")

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
        ) {
            TabRow(selectedTabIndex = selectedTab) {
                tabs.forEachIndexed { idx, title ->
                    Tab(
                        selected = selectedTab == idx,
                        onClick = { selectedTab = idx },
                        text = { Text(title, fontWeight = FontWeight.SemiBold) },
                    )
                }
            }
            Spacer(modifier = Modifier.height(12.dp))

            when (selectedTab) {
                0 -> RoutesTab(
                    routes = snapshot.routes,
                    chartCount = snapshot.loadedChartCount,
                    onAddWaypointAtCenter = onAddWaypointAtCenter,
                    onDeleteWaypoint = onDeleteWaypoint,
                    onToggleRouteActive = onToggleRouteActive,
                    onCenterOnCoordinate = onCenterOnCoordinate,
                )
                1 -> AisTab(
                    targets = snapshot.aisTargets,
                    onCenterOnCoordinate = onCenterOnCoordinate,
                )
                2 -> PluginsTab(
                    plugins = snapshot.plugins,
                    onSetPluginEnabled = onSetPluginEnabled,
                )
                3 -> SettingsTab(
                    preferences = preferences,
                    onUpdatePreferences = onUpdatePreferences,
                )
            }
            Spacer(modifier = Modifier.height(24.dp))
        }
    }
}

@Composable
private fun RoutesTab(
    routes: List<RouteSummary>,
    chartCount: Int,
    onAddWaypointAtCenter: () -> Unit,
    onDeleteWaypoint: (String) -> Unit,
    onToggleRouteActive: (String, Boolean) -> Unit,
    onCenterOnCoordinate: (Double, Double) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Loaded Charts: $chartCount",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Button(onClick = onAddWaypointAtCenter) {
                Text("Drop WPT Here")
            }
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(routes, key = { it.guid }) { route ->
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column {
                                Text(route.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                Text(
                                    text = String.format(
                                        Locale.US,
                                        "%d waypoints • %.2f NM",
                                        route.waypoints.size,
                                        route.totalDistanceNm,
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Switch(
                                checked = route.active,
                                onCheckedChange = { onToggleRouteActive(route.guid, it) },
                            )
                        }
                        if (route.waypoints.isNotEmpty()) {
                            Spacer(modifier = Modifier.height(8.dp))
                            HorizontalDivider()
                            route.waypoints.forEach { wp ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = 6.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(wp.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                                        Text(
                                            text = String.format(Locale.US, "%.4f°, %.4f°", wp.latDeg, wp.lonDeg),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    Row {
                                        IconButton(onClick = { onCenterOnCoordinate(wp.latDeg, wp.lonDeg) }) {
                                            Icon(Icons.Default.MyLocation, contentDescription = "Center on waypoint")
                                        }
                                        IconButton(onClick = { onDeleteWaypoint(wp.guid) }) {
                                            Icon(Icons.Default.Delete, contentDescription = "Delete waypoint")
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AisTab(
    targets: List<AisTarget>,
    onCenterOnCoordinate: (Double, Double) -> Unit,
) {
    if (targets.isEmpty()) {
        Text(
            text = "No live AIS targets yet. Connect an NMEA 0183/2000 TCP/UDP or serial feed to populate targets.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(vertical = 16.dp),
        )
        return
    }
    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items(targets, key = { it.mmsi }) { target ->
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = target.name.ifBlank { "MMSI ${target.mmsi}" },
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                text = String.format(
                                    Locale.US,
                                    "MMSI %d • %s • SOG %.1f kn • COG %03.0f°",
                                    target.mmsi,
                                    if (target.transponderClass == 1) "Class B" else "Class A",
                                    target.sogKnots,
                                    target.cogDeg,
                                ),
                                style = MaterialTheme.typography.bodySmall,
                            )
                            Text(
                                text = String.format(Locale.US, "Pos %.4f°, %.4f°", target.latDeg, target.lonDeg),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        OutlinedButton(onClick = { onCenterOnCoordinate(target.latDeg, target.lonDeg) }) {
                            Text("Show")
                        }
                    }
                    if (target.cpaValid) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = String.format(
                                Locale.US,
                                "CPA %.2f NM • TCPA %.1f min",
                                target.cpaNm,
                                target.tcpaMin,
                            ),
                            style = MaterialTheme.typography.labelMedium,
                            color = if (target.alertState != 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.tertiary,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PluginsTab(
    plugins: List<PluginSummary>,
    onSetPluginEnabled: (String, Boolean) -> Unit,
) {
    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items(plugins, key = { it.id }) { plugin ->
            val quarantined = plugin.compatStatus == PluginCompatStatus.QUARANTINED ||
                plugin.compatStatus == PluginCompatStatus.LOAD_ERROR
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(plugin.commonName, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            AssistChip(
                                onClick = {},
                                label = { Text(plugin.compatStatus.label) },
                            )
                        }
                        if (!quarantined) {
                            Switch(
                                checked = plugin.overlayEnabled,
                                onCheckedChange = { onSetPluginEnabled(plugin.id, it) },
                            )
                        }
                    }
                    if (plugin.statusReason.isNotBlank()) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = plugin.statusReason,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (quarantined) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsTab(
    preferences: NavPreferences,
    onUpdatePreferences: ((NavPreferences) -> NavPreferences) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Depth Units", style = MaterialTheme.typography.labelLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DepthUnit.entries.forEach { unit ->
                FilterChip(
                    selected = preferences.depthUnit == unit,
                    onClick = { onUpdatePreferences { it.copy(depthUnit = unit) } },
                    label = { Text(unit.name) },
                )
            }
        }

        HorizontalDivider()
        Text("Speed Units", style = MaterialTheme.typography.labelLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SpeedUnit.entries.forEach { unit ->
                FilterChip(
                    selected = preferences.speedUnit == unit,
                    onClick = { onUpdatePreferences { it.copy(speedUnit = unit) } },
                    label = { Text(unit.name) },
                )
            }
        }

        HorizontalDivider()
        Text("Chart Palette", style = MaterialTheme.typography.labelLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ChartPalette.entries.forEach { palette ->
                FilterChip(
                    selected = preferences.palette == palette,
                    onClick = { onUpdatePreferences { it.copy(palette = palette) } },
                    label = { Text(palette.name) },
                )
            }
        }
    }
}
