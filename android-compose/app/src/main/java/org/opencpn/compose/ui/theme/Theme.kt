package org.opencpn.compose.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import org.opencpn.compose.model.ChartPalette

private val DuskScheme = darkColorScheme(
    primary = Color(0xFF38BDF8),
    onPrimary = Color(0xFF001E2E),
    secondary = Color(0xFFF59E0B),
    onSecondary = Color(0xFF1F1300),
    tertiary = Color(0xFF34D399),
    background = Color(0xFF0A1929),
    surface = Color(0xFF0F2238),
    surfaceVariant = Color(0xFF17324F),
    onSurface = Color(0xFFF1F5F9),
    onSurfaceVariant = Color(0xFFB6C8DC),
    error = Color(0xFFF87171),
)

private val NightScheme = darkColorScheme(
    primary = Color(0xFFEF4444),
    onPrimary = Color(0xFF1F0000),
    secondary = Color(0xFFF97316),
    onSecondary = Color(0xFF1F0D00),
    tertiary = Color(0xFFDC2626),
    background = Color(0xFF05070A),
    surface = Color(0xFF110A0C),
    surfaceVariant = Color(0xFF221114),
    onSurface = Color(0xFFFECACA),
    onSurfaceVariant = Color(0xFFDCA5A5),
    error = Color(0xFFFF5252),
)

private val DayScheme = lightColorScheme(
    primary = Color(0xFF0284C7),
    onPrimary = Color.White,
    secondary = Color(0xFFD97706),
    onSecondary = Color.White,
    tertiary = Color(0xFF059669),
    background = Color(0xFFEFF6FF),
    surface = Color(0xFFFFFFFF),
    surfaceVariant = Color(0xFFE2ECF8),
    onSurface = Color(0xFF0F172A),
    onSurfaceVariant = Color(0xFF334155),
    error = Color(0xFFDC2626),
)

@Composable
fun OpenCpnTheme(
    palette: ChartPalette,
    content: @Composable () -> Unit,
) {
    val colors = when (palette) {
        ChartPalette.DAY -> DayScheme
        ChartPalette.DUSK -> DuskScheme
        ChartPalette.NIGHT -> NightScheme
    }
    MaterialTheme(
        colorScheme = colors,
        content = content,
    )
}
