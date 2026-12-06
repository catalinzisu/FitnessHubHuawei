package ro.fitnesshub.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

// The app's own look: always dark, like gym-logging apps (easy to read between sets, saves battery
// on OLED screens), with one blue accent. Same colors on every phone: no wallpaper colors.

private val Blue = Color(0xFF3B8EF0)
private val Green = Color(0xFF34C759)

private val AppColors = darkColorScheme(
    primary = Blue,
    onPrimary = Color.White,
    primaryContainer = Color(0xFF16324F),
    onPrimaryContainer = Color(0xFFD6E6FF),
    secondary = Color(0xFF8E9BAE),
    onSecondary = Color(0xFF0E0E10),
    secondaryContainer = Color(0xFF26303C),
    onSecondaryContainer = Color(0xFFDCE3ED),
    tertiary = Green,
    onTertiary = Color(0xFF00210B),
    tertiaryContainer = Color(0xFF133A23),
    onTertiaryContainer = Color(0xFFB7F0C8),
    error = Color(0xFFFF5A5F),
    onError = Color.White,
    errorContainer = Color(0xFF4A1416),
    onErrorContainer = Color(0xFFFFDAD8),
    background = Color(0xFF0E0E10),
    onBackground = Color(0xFFF2F2F5),
    surface = Color(0xFF0E0E10),
    onSurface = Color(0xFFF2F2F5),
    surfaceVariant = Color(0xFF232327),
    onSurfaceVariant = Color(0xFF9A9AA2),
    surfaceContainerLowest = Color(0xFF09090A),
    surfaceContainerLow = Color(0xFF151518),
    surfaceContainer = Color(0xFF1A1A1D),
    surfaceContainerHigh = Color(0xFF202024),
    surfaceContainerHighest = Color(0xFF2A2A2F),
    outline = Color(0xFF3A3A40),
    outlineVariant = Color(0xFF26262B),
)

/** Rounder cards and dialogs than the Material default. */
private val AppShapes = Shapes(
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(20.dp),
)

/** Colors Material 3 has no slot for. Read them with `FitnessHubTheme.extra`. */
@Immutable
data class ExtraColors(
    /** Background of a set row that was logged (done). */
    val doneRow: Color,
    /** Personal records. */
    val record: Color,
)

private val AppExtraColors = ExtraColors(
    doneRow = Color(0xFF132A1C),
    record = Color(0xFFFFC94D),
)

private val LocalExtraColors = staticCompositionLocalOf { AppExtraColors }

object FitnessHubTheme {
    val extra: ExtraColors
        @Composable get() = LocalExtraColors.current
}

/** Material 3 theme with the app's fixed dark colors. */
@Composable
fun FitnessHubTheme(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalExtraColors provides AppExtraColors) {
        MaterialTheme(colorScheme = AppColors, shapes = AppShapes, content = content)
    }
}
