package org.opencpn.compose

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.hardware.usb.UsbManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.opencpn.compose.data.OpenCpnRepository
import org.opencpn.compose.serial.SerialPortManager
import org.opencpn.compose.service.NavigationForegroundService
import org.opencpn.compose.ui.ChartSurfaceView
import org.opencpn.compose.ui.HudOverlay
import org.opencpn.compose.ui.NavBottomSheet
import org.opencpn.compose.ui.theme.OpenCpnTheme
import java.util.Locale

class MainActivity : ComponentActivity() {

    private lateinit var repository: OpenCpnRepository

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        repository = OpenCpnRepository(applicationContext)

        setContent {
            val snapshot by repository.snapshot.collectAsStateWithLifecycle()
            val preferences by repository.preferences.collectAsStateWithLifecycle()
            val serialPorts by repository.serialPorts.collectAsStateWithLifecycle()
            val navServiceRunning by NavigationForegroundService.isRunning.collectAsStateWithLifecycle()
            val scope = rememberCoroutineScope()
            var showSheet by remember { mutableStateOf(false) }

            val baseContext = LocalContext.current
            val localizedContext = remember(baseContext, preferences.languageTag) {
                if (preferences.languageTag.isBlank()) {
                    baseContext
                } else {
                    val locale = Locale.forLanguageTag(preferences.languageTag)
                    Locale.setDefault(locale)
                    val config = Configuration(baseContext.resources.configuration)
                    config.setLocale(locale)
                    baseContext.createConfigurationContext(config)
                }
            }

            // Refresh USB-serial list automatically when devices are attached/detached or granted.
            DisposableEffect(baseContext) {
                val filter = IntentFilter().apply {
                    addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
                    addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
                    addAction(SerialPortManager.ACTION_USB_PERMISSION)
                }
                val receiver = object : BroadcastReceiver() {
                    override fun onReceive(context: Context?, intent: Intent?) {
                        repository.refreshSerialPorts()
                    }
                }
                ContextCompat.registerReceiver(
                    baseContext,
                    receiver,
                    filter,
                    ContextCompat.RECEIVER_NOT_EXPORTED,
                )
                onDispose {
                    runCatching { baseContext.unregisterReceiver(receiver) }
                }
            }

            val safPickerLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.OpenDocumentTree(),
            ) { treeUri ->
                if (treeUri != null) {
                    scope.launch {
                        repository.importSafChartDirectory(treeUri)
                    }
                }
            }

            val navPermissionLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.RequestMultiplePermissions(),
            ) { grants ->
                if (grants[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
                    grants[Manifest.permission.ACCESS_COARSE_LOCATION] == true
                ) {
                    NavigationForegroundService.start(applicationContext)
                }
            }

            LaunchedEffect(Unit) {
                repository.initializeEngine()
            }

            LaunchedEffect(navServiceRunning) {
                while (navServiceRunning) {
                    repository.refreshSnapshot()
                    delay(1000L)
                }
            }

            CompositionLocalProvider(LocalContext provides localizedContext) {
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
                            onOpenSheet = {
                                repository.refreshSerialPorts()
                                showSheet = true
                            },
                        )

                        if (showSheet) {
                            NavBottomSheet(
                                snapshot = snapshot,
                                preferences = preferences,
                                serialPorts = serialPorts,
                                navServiceRunning = navServiceRunning,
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
                                onSelectSafChartDir = {
                                    safPickerLauncher.launch(null)
                                },
                                onToggleNavService = { enable ->
                                    if (enable) {
                                        val perms = buildList {
                                            add(Manifest.permission.ACCESS_FINE_LOCATION)
                                            add(Manifest.permission.ACCESS_COARSE_LOCATION)
                                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                                add(Manifest.permission.POST_NOTIFICATIONS)
                                            }
                                        }.toTypedArray()
                                        navPermissionLauncher.launch(perms)
                                    } else {
                                        NavigationForegroundService.stop(applicationContext)
                                    }
                                },
                                onRefreshSerialPorts = {
                                    repository.refreshSerialPorts()
                                },
                                onSelectSerialPort = { port ->
                                    repository.selectSerialPort(port)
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
}
