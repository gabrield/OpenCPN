package org.opencpn.compose.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.opencpn.compose.R
import org.opencpn.compose.model.AisTarget
import org.opencpn.compose.model.ChartPalette
import org.opencpn.compose.model.DepthUnit
import org.opencpn.compose.model.EngineSnapshot
import org.opencpn.compose.model.NavPreferences
import org.opencpn.compose.model.PluginCompatStatus
import org.opencpn.compose.model.PluginSummary
import org.opencpn.compose.model.RouteSummary
import org.opencpn.compose.model.SpeedUnit
import org.opencpn.compose.serial.SerialPortInfo
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NavBottomSheet(
    snapshot: EngineSnapshot,
    preferences: NavPreferences,
    serialPorts: List<SerialPortInfo>,
    navServiceRunning: Boolean,
    onDismiss: () -> Unit,
    onAddWaypointAtCenter: () -> Unit,
    onDeleteWaypoint: (String) -> Unit,
    onToggleRouteActive: (String, Boolean) -> Unit,
    onCenterOnCoordinate: (Double, Double) -> Unit,
    onSetPluginEnabled: (String, Boolean) -> Unit,
    onSelectSafChartDir: () -> Unit,
    onToggleNavService: (Boolean) -> Unit,
    onRefreshSerialPorts: () -> Unit,
    onSelectSerialPort: (SerialPortInfo) -> Unit,
    onUpdatePreferences: ((NavPreferences) -> NavPreferences) -> Unit,
) {
    var selectedTab by remember { mutableIntStateOf(0) }
    val tabs = listOf(
        stringResource(R.string.tab_routes),
        stringResource(R.string.tab_ais),
        stringResource(R.string.tab_plugins),
        stringResource(R.string.tab_settings),
    )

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
                    serialPorts = serialPorts,
                    navServiceRunning = navServiceRunning,
                    onSelectSafChartDir = onSelectSafChartDir,
                    onToggleNavService = onToggleNavService,
                    onRefreshSerialPorts = onRefreshSerialPorts,
                    onSelectSerialPort = onSelectSerialPort,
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
                text = stringResource(R.string.routes_loaded_charts, chartCount),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Button(onClick = onAddWaypointAtCenter) {
                Text(stringResource(R.string.routes_drop_wpt))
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
                                    text = stringResource(R.string.routes_summary, route.waypoints.size, route.totalDistanceNm),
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
                                            Icon(
                                                Icons.Default.MyLocation,
                                                contentDescription = stringResource(R.string.cd_center_waypoint),
                                            )
                                        }
                                        IconButton(onClick = { onDeleteWaypoint(wp.guid) }) {
                                            Icon(
                                                Icons.Default.Delete,
                                                contentDescription = stringResource(R.string.cd_delete_waypoint),
                                            )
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
            text = stringResource(R.string.ais_empty),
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
                            val clsLabel = if (target.transponderClass == 1) {
                                stringResource(R.string.ais_class_b)
                            } else {
                                stringResource(R.string.ais_class_a)
                            }
                            Text(
                                text = String.format(
                                    Locale.US,
                                    "MMSI %d • %s • SOG %.1f kn • COG %03.0f°",
                                    target.mmsi,
                                    clsLabel,
                                    target.sogKnots,
                                    target.cogDeg,
                                ),
                                style = MaterialTheme.typography.bodySmall,
                            )
                            Text(
                                text = String.format(Locale.US, "%.4f°, %.4f°", target.latDeg, target.lonDeg),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        OutlinedButton(onClick = { onCenterOnCoordinate(target.latDeg, target.lonDeg) }) {
                            Text(stringResource(R.string.ais_show))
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SettingsTab(
    preferences: NavPreferences,
    serialPorts: List<SerialPortInfo>,
    navServiceRunning: Boolean,
    onSelectSafChartDir: () -> Unit,
    onToggleNavService: (Boolean) -> Unit,
    onRefreshSerialPorts: () -> Unit,
    onSelectSerialPort: (SerialPortInfo) -> Unit,
    onUpdatePreferences: ((NavPreferences) -> NavPreferences) -> Unit,
) {
    val languageOptions = listOf(
        "" to stringResource(R.string.settings_language_system),
        "pt" to "Português",
        "en" to "English",
        "es" to "Español",
        "fr" to "Français",
        "de" to "Deutsch",
    )
    val baudRates = listOf(4800, 9600, 38400, 115200)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Language selector
        Text(stringResource(R.string.settings_language), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            languageOptions.forEach { (tag, label) ->
                FilterChip(
                    selected = preferences.languageTag == tag,
                    onClick = { onUpdatePreferences { it.copy(languageTag = tag) } },
                    label = { Text(label) },
                )
            }
        }

        HorizontalDivider()

        // Serial ports (USB Host / TTY)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(stringResource(R.string.settings_serial_title), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            OutlinedButton(onClick = onRefreshSerialPorts) {
                Text(stringResource(R.string.settings_serial_scan))
            }
        }
        if (serialPorts.isEmpty()) {
            Text(
                text = stringResource(R.string.settings_serial_empty),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            serialPorts.forEach { port ->
                val isSelected = preferences.selectedSerialPort == port.devicePath
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(port.displayName, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                            Text(
                                text = "${port.driverType} • ${port.devicePath}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        OutlinedButton(onClick = { onSelectSerialPort(port) }) {
                            val btnText = when {
                                port.isUsb && !port.hasPermission -> stringResource(R.string.settings_serial_grant)
                                isSelected -> stringResource(R.string.settings_serial_selected)
                                else -> stringResource(R.string.settings_serial_select)
                            }
                            Text(btnText)
                        }
                    }
                }
            }
        }

        Text(stringResource(R.string.settings_serial_baud), style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            baudRates.forEach { baud ->
                FilterChip(
                    selected = preferences.serialBaudRate == baud,
                    onClick = { onUpdatePreferences { it.copy(serialBaudRate = baud) } },
                    label = { Text("$baud") },
                )
            }
        }

        HorizontalDivider()

        // GNSS & NMEA UDP Service
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(stringResource(R.string.settings_gnss_title), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Text(
                    text = stringResource(R.string.settings_gnss_subtitle),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(
                checked = navServiceRunning,
                onCheckedChange = onToggleNavService,
            )
        }

        HorizontalDivider()

        // SAF Chart Directory
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(stringResource(R.string.settings_saf_title), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Text(
                    text = preferences.chartDirectoryUri.ifBlank { stringResource(R.string.settings_saf_default) },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
            OutlinedButton(onClick = onSelectSafChartDir) {
                Text(stringResource(R.string.settings_pick_folder))
            }
        }

        HorizontalDivider()
        Text(stringResource(R.string.settings_depth_units), style = MaterialTheme.typography.labelLarge)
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
        Text(stringResource(R.string.settings_speed_units), style = MaterialTheme.typography.labelLarge)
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
        Text(stringResource(R.string.settings_chart_palette), style = MaterialTheme.typography.labelLarge)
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
