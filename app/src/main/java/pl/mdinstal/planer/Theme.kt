package pl.mdinstal.planer

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val LightColors = lightColorScheme(
    primary = Color(0xFF1D4ED8),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDCE6FF),
    onPrimaryContainer = Color(0xFF0B2A7A),
    secondaryContainer = Color(0xFFE6EBF5),
    onSecondaryContainer = Color(0xFF1B2640),
    background = Color(0xFFF5F6FA),
    onBackground = Color(0xFF151A27),
    surface = Color.White,
    onSurface = Color(0xFF151A27),
    surfaceVariant = Color(0xFFE9ECF3),
    onSurfaceVariant = Color(0xFF5B6478),
    outline = Color(0xFF9AA3B5),
    outlineVariant = Color(0xFFD9DEE9),
    error = Color(0xFFD92D20),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF8AB0FF),
    onPrimary = Color(0xFF0A1F5C),
    primaryContainer = Color(0xFF1E3A8A),
    onPrimaryContainer = Color(0xFFDCE6FF),
    secondaryContainer = Color(0xFF2A3350),
    onSecondaryContainer = Color(0xFFDDE4F5),
    background = Color(0xFF0E1220),
    onBackground = Color(0xFFE8EBF4),
    surface = Color(0xFF171C2E),
    onSurface = Color(0xFFE8EBF4),
    surfaceVariant = Color(0xFF232A40),
    onSurfaceVariant = Color(0xFFA3ADC4),
    outline = Color(0xFF6C7692),
    outlineVariant = Color(0xFF2E3650),
    error = Color(0xFFFF8A80),
)

private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

private val base = Typography()
private val AppTypography = Typography(
    titleLarge = base.titleLarge.copy(fontWeight = FontWeight.Bold, fontSize = 22.sp),
    titleMedium = base.titleMedium.copy(fontWeight = FontWeight.SemiBold, fontSize = 17.sp),
    titleSmall = base.titleSmall.copy(fontWeight = FontWeight.SemiBold),
    bodyLarge = base.bodyLarge.copy(fontSize = 16.sp, lineHeight = 22.sp),
    bodyMedium = base.bodyMedium.copy(fontSize = 14.sp, lineHeight = 20.sp),
    labelMedium = base.labelMedium.copy(fontWeight = FontWeight.Medium, letterSpacing = 0.4.sp),
    labelSmall = base.labelSmall.copy(fontSize = 11.sp),
)

@Composable
fun PlanerTheme(dark: Boolean, content: @Composable () -> Unit) = MaterialTheme(
    colorScheme = if (dark) DarkColors else LightColors,
    shapes = AppShapes,
    typography = AppTypography,
    content = content,
)
