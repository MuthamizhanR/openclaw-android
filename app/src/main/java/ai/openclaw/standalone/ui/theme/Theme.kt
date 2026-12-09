package ai.openclaw.standalone.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val DarkColors = darkColorScheme(
    primary = Color(0xFFFF5A47),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFF4D1A14),
    onPrimaryContainer = Color(0xFFFFDAD4),
    secondary = Color(0xFFFF9A76),
    onSecondary = Color(0xFF2B1209),
    secondaryContainer = Color(0xFF3A241E),
    onSecondaryContainer = Color(0xFFFFDBD0),
    tertiary = Color(0xFF4ADE80),
    onTertiary = Color(0xFF062915),
    background = Color(0xFF0F1219),
    onBackground = Color(0xFFECEFF4),
    surface = Color(0xFF161B26),
    onSurface = Color(0xFFECEFF4),
    surfaceVariant = Color(0xFF212838),
    onSurfaceVariant = Color(0xFFB0BACB),
    outline = Color(0xFF343E54),
    error = Color(0xFFFF6B6B),
    onError = Color(0xFF2C0B0B),
)

private val LightColors = lightColorScheme(
    primary = Color(0xFFD93829),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFFFDAD4),
    onPrimaryContainer = Color(0xFF410002),
    secondary = Color(0xFF8C4A33),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFFFDBD0),
    onSecondaryContainer = Color(0xFF360F02),
    tertiary = Color(0xFF16803C),
    onTertiary = Color(0xFFFFFFFF),
    background = Color(0xFFF6F7FB),
    onBackground = Color(0xFF141821),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF141821),
    surfaceVariant = Color(0xFFE9ECF4),
    onSurfaceVariant = Color(0xFF475066),
    outline = Color(0xFFC5CCD9),
    error = Color(0xFFBA1A1A),
    onError = Color(0xFFFFFFFF),
)

@Composable
fun OpenClawTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        content = content,
    )
}
