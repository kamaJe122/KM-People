package com.kamaje122.kmpeople.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kamaje122.kmpeople.data.AppSettings
import com.kamaje122.kmpeople.km

/** 聊天室專用的顏色：壁紙、對方的泡泡、我的泡泡。 */
@Immutable
data class ChatColors(val wall: Color, val theirs: Color, val onTheirs: Color, val mine: Color, val onMine: Color, val onWall: Color, val dark: Boolean)

val LocalChat = staticCompositionLocalOf { LightChat }
val LocalKm = staticCompositionLocalOf { AppSettings() }

private val LightChat = ChatColors(Color(0xFFD3DFEB), Color.White, Color(0xFF16201B), Color(0xFFA9EC8C), Color(0xFF10260A), Color(0xFF43525F), false)
private val DarkChat = ChatColors(Color(0xFF0D1417), Color(0xFF263238), Color(0xFFECF1EF), Color(0xFF1D6B45), Color.White, Color(0xFFA9B8C0), true)

private val Light = lightColorScheme(
    primary = Color(0xFF087A4A), onPrimary = Color.White, primaryContainer = Color(0xFFCDF2DC), onPrimaryContainer = Color(0xFF00301B),
    secondary = Color(0xFF3F6351), onSecondary = Color.White, secondaryContainer = Color(0xFFE0EEE6), onSecondaryContainer = Color(0xFF12291E),
    tertiary = Color(0xFFB04A00), onTertiary = Color.White, tertiaryContainer = Color(0xFFFFE3D0), onTertiaryContainer = Color(0xFF3A1800),
    background = Color.White, onBackground = Color(0xFF16201B), surface = Color.White, onSurface = Color(0xFF16201B),
    surfaceVariant = Color(0xFFE6ECE8), onSurfaceVariant = Color(0xFF505F57), outline = Color(0xFF7C8B83), outlineVariant = Color(0xFFD5DED9),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFF7FAF8), surfaceContainer = Color(0xFFF1F5F3), surfaceContainerHigh = Color(0xFFEAF0ED), surfaceContainerHighest = Color(0xFFE3EAE6),
    error = Color(0xFFB3261E),
)
private val Dark = darkColorScheme(
    primary = Color(0xFF6FDCA1), onPrimary = Color(0xFF003920), primaryContainer = Color(0xFF0E5234), onPrimaryContainer = Color(0xFFC9F7DB),
    secondary = Color(0xFFA9CDB9), onSecondary = Color(0xFF14352A), secondaryContainer = Color(0xFF263A31), onSecondaryContainer = Color(0xFFD3EADD),
    tertiary = Color(0xFFFFB68A), onTertiary = Color(0xFF512400), tertiaryContainer = Color(0xFF5B2F10), onTertiaryContainer = Color(0xFFFFDCC7),
    background = Color(0xFF101614), onBackground = Color(0xFFE8EEEA), surface = Color(0xFF101614), onSurface = Color(0xFFE8EEEA),
    surfaceVariant = Color(0xFF2A3330), onSurfaceVariant = Color(0xFFB0BEB7), outline = Color(0xFF84938B), outlineVariant = Color(0xFF35403B),
    surfaceContainerLowest = Color(0xFF0B100E), surfaceContainerLow = Color(0xFF151C19), surfaceContainer = Color(0xFF1A221F), surfaceContainerHigh = Color(0xFF222B27), surfaceContainerHighest = Color(0xFF2B3531),
    error = Color(0xFFFFB4AB), errorContainer = Color(0xFF5C1A15), onErrorContainer = Color(0xFFFFDAD6),
)

@Composable
fun KmTheme(content: @Composable () -> Unit) {
    val s by LocalContext.current.km.settings.state.collectAsStateWithLifecycle()
    val dark = when (s.theme) { 1 -> false; 2 -> true; else -> isSystemInDarkTheme() }
    val d = LocalDensity.current
    CompositionLocalProvider(LocalKm provides s, LocalChat provides if (dark) DarkChat else LightChat, LocalDensity provides Density(d.density, d.fontScale * s.fontScale)) {
        MaterialTheme(colorScheme = if (dark) Dark else Light, content = content)
    }
}
