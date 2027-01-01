@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package app.mediaauto

import android.provider.Settings
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

private val Light = lightColorScheme(
    primary = Color(0xFF006A68), onPrimary = Color.White,
    primaryContainer = Color(0xFF9CF1ED), onPrimaryContainer = Color(0xFF00201F),
    secondary = Color(0xFF4A6362), onSecondary = Color.White,
    secondaryContainer = Color(0xFFCCE8E6), onSecondaryContainer = Color(0xFF051F1F),
    tertiary = Color(0xFF8A5100), onTertiary = Color.White,
    tertiaryContainer = Color(0xFFFFDCBA), onTertiaryContainer = Color(0xFF2C1600),
    background = Color(0xFFF5FAF9), onBackground = Color(0xFF161D1D),
    surface = Color(0xFFF5FAF9), onSurface = Color(0xFF161D1D),
    surfaceVariant = Color(0xFFDAE5E3), onSurfaceVariant = Color(0xFF3F4948),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFEFF5F4),
    surfaceContainer = Color(0xFFE9EFEE), surfaceContainerHigh = Color(0xFFE3E9E8),
    surfaceContainerHighest = Color(0xFFDEE4E3), outline = Color(0xFF6F7978),
    outlineVariant = Color(0xFFBEC9C7),
)

private val Dark = darkColorScheme(
    primary = Color(0xFF80D4D1), onPrimary = Color(0xFF003736),
    primaryContainer = Color(0xFF00504E), onPrimaryContainer = Color(0xFF9CF1ED),
    secondary = Color(0xFFB0CCCA), onSecondary = Color(0xFF1B3534),
    secondaryContainer = Color(0xFF324B4A), onSecondaryContainer = Color(0xFFCCE8E6),
    tertiary = Color(0xFFFFB868), onTertiary = Color(0xFF492900),
    tertiaryContainer = Color(0xFF683C00), onTertiaryContainer = Color(0xFFFFDCBA),
    background = Color(0xFF0E1515), onBackground = Color(0xFFDEE4E3),
    surface = Color(0xFF0E1515), onSurface = Color(0xFFDEE4E3),
    surfaceVariant = Color(0xFF3F4948), onSurfaceVariant = Color(0xFFBEC9C7),
    surfaceContainerLowest = Color(0xFF090F0F), surfaceContainerLow = Color(0xFF161D1D),
    surfaceContainer = Color(0xFF1A2121), surfaceContainerHigh = Color(0xFF252B2B),
    surfaceContainerHighest = Color(0xFF2F3636), outline = Color(0xFF899392),
    outlineVariant = Color(0xFF3F4948),
)

/** The system "remove animations" setting. Compose snaps finite animations itself; endless ones check this. */
@Composable
fun reduceMotion(): Boolean {
    val resolver = LocalContext.current.contentResolver
    return remember { Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }
}

@Composable
fun AppTheme(content: @Composable () -> Unit) {
    MaterialExpressiveTheme(
        colorScheme = if (isSystemInDarkTheme()) Dark else Light,
        motionScheme = MotionScheme.expressive(),
        shapes = Shapes(medium = RoundedCornerShape(16.dp), large = RoundedCornerShape(20.dp)),
        content = content,
    )
}
