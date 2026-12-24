package org.opencpn.compose

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.opencpn.compose.data.OpenCpnRepository
import org.opencpn.compose.ui.ChartSurfaceView
import org.opencpn.compose.ui.HudOverlay
import org.opencpn.compose.ui.NavBottomSheet
import org.opencpn.compose.ui.theme.OpenCpnTheme

class MainActivity : ComponentActivity() {

    private lateinit var repository: OpenCpnRepository

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        repository = OpenCpnRepository(applicationContext)

        setContent {
            val snapshot by repository.snapshot.collectAsStateWithLifecycle()
            val preferences by repository.preferences.collectAsStateWithLifecycle()
            var showSheet by remember { mutableStateOf(false) }

            LaunchedEffect(Unit) {
                repository.initializeEngine()
            }

            OpenCpnTheme(palette = preferences.palette) {
                Box(modifier = Modifier.fillMaxSize()) {
                    ChartSurfaceView(
                        viewport = snapshot.viewport,
                        onPan = { dLat, dLon -> repository.panViewport(dLat, dLon) },
                        onZoom = { factor -> repository.zoomViewport(factor) },
                    )

                    HudOverlay(
                        ownship = snapshot.ownship,
                        preferences = preferences,
                        aisCount = snapshot.aisTargets.size,
                        onZoomIn = { repository.zoomViewport(1.35) },
                        onZoomOut = { repository.zoomViewport(0.74) },
                        onCenterOwnship = { repository.centerOnOwnship() },
                        onOpenSheet = { showSheet = true },
                    )

                    if (showSheet) {
                        NavBottomSheet(
                            snapshot = snapshot,
                            preferences = preferences,
                            onDismiss = { showSheet = false },
                            onAddWaypointAtCenter = {
                                repository.addWaypointAtViewportCenter("WPT")
                            },
                            onDeleteWaypoint = { wpGuid ->
                                repository.deleteWaypoint(wpGuid)
                            },
                            onToggleRouteActive = { guid, active ->
                                repository.toggleRouteActive(guid, active)
                            },
                            onCenterOnCoordinate = { lat, lon ->
                                repository.centerOnCoordinate(lat, lon)
                                showSheet = false
                            },
                            onSetPluginEnabled = { id, enabled ->
                                repository.setPluginEnabled(id, enabled)
                            },
                            onUpdatePreferences = { transform ->
                                repository.updatePreferences(transform)
                            },
                        )
                    }
                }
            }
        }
    }
}
