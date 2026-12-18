package de.herzchronik.ui

import android.content.Context
import android.os.Build
import androidx.annotation.StringRes
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import de.herzchronik.R

enum class AppThemeMode(val key: String, @StringRes val labelRes: Int) {
    BLUE_TEAL("blue_teal", R.string.settings_theme_blue_teal),
    DYNAMIC("dynamic", R.string.settings_theme_dynamic);

    companion object {
        fun fromKey(key: String?): AppThemeMode = entries.firstOrNull { it.key == key } ?: BLUE_TEAL
        fun supportsDynamicColor(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    }
}

private val BlueTealLightScheme = lightColorScheme(
    primary = Color(0xFF1565C0),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFD6E4FF),
    onPrimaryContainer = Color(0xFF001B3E),
    secondary = Color(0xFF006A6A),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFA7F2F0),
    onSecondaryContainer = Color(0xFF002020),
    tertiary = Color(0xFF4E5B80),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFD8E2FF),
    onTertiaryContainer = Color(0xFF0A193A),
    background = Color(0xFFF5F8FC),
    onBackground = Color(0xFF181C22),
    surface = Color(0xFFF5F8FC),
    onSurface = Color(0xFF181C22),
    surfaceVariant = Color(0xFFE0E6F0),
    onSurfaceVariant = Color(0xFF444B56),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFEFF4FA),
    surfaceContainer = Color(0xFFE8EFF7),
    surfaceContainerHigh = Color(0xFFE0E9F3),
    surfaceContainerHighest = Color(0xFFD8E2EE),
    outline = Color(0xFF747C88),
    outlineVariant = Color(0xFFC5CDD9),
)

private val BlueTealDarkScheme = darkColorScheme(
    primary = Color(0xFFA9C7FF),
    onPrimary = Color(0xFF003063),
    primaryContainer = Color(0xFF00468C),
    onPrimaryContainer = Color(0xFFD6E4FF),
    secondary = Color(0xFF81D5D3),
    onSecondary = Color(0xFF003737),
    secondaryContainer = Color(0xFF004F4F),
    onSecondaryContainer = Color(0xFFA7F2F0),
    tertiary = Color(0xFFB7C4EB),
    onTertiary = Color(0xFF202D4F),
    tertiaryContainer = Color(0xFF374367),
    onTertiaryContainer = Color(0xFFD8E2FF),
    background = Color(0xFF0F141B),
    onBackground = Color(0xFFE2E7F0),
    surface = Color(0xFF0F141B),
    onSurface = Color(0xFFE2E7F0),
    surfaceVariant = Color(0xFF3E4756),
    onSurfaceVariant = Color(0xFFC1C9D6),
    surfaceContainerLowest = Color(0xFF0B0F15),
    surfaceContainerLow = Color(0xFF161C24),
    surfaceContainer = Color(0xFF1B232D),
    surfaceContainerHigh = Color(0xFF242D38),
    surfaceContainerHighest = Color(0xFF2E3845),
    outline = Color(0xFF8C94A2),
    outlineVariant = Color(0xFF3D4654),
)

@Composable
fun HerzChronikTheme(
    themeMode: AppThemeMode,
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val colorScheme = when {
        themeMode == AppThemeMode.DYNAMIC && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> BlueTealDarkScheme
        else -> BlueTealLightScheme
    }
    MaterialTheme(colorScheme = colorScheme, content = content)
}

fun loadThemeMode(context: Context): AppThemeMode =
    AppThemeMode.fromKey(
        context.getSharedPreferences("herzchronik", Context.MODE_PRIVATE).getString("app_theme", null),
    )

fun saveThemeMode(context: Context, mode: AppThemeMode) {
    context.getSharedPreferences("herzchronik", Context.MODE_PRIVATE)
        .edit().putString("app_theme", mode.key).apply()
}
