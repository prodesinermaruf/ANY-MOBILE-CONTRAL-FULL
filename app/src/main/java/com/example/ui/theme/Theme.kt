package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

enum class ThemeMode(val key: String, val label: String) {
    DARK("dark", "Midnight Neon"),
    SYSTEM("system", "System"),
    LIGHT("light", "Crisp Ivory");

    companion object {
        fun fromKey(raw: String?): ThemeMode =
            entries.firstOrNull { it.key == raw } ?: DARK
    }
}

enum class DashboardAtmosphere(val key: String, val label: String, val accentColor: Color) {
    COBALT("cobalt", "Neon Blue", GuardianCobaltDark),
    INDIGO("indigo", "Neon Purple", AtmosphereIndigo),
    EMERALD("emerald", "Shield Emerald", ShieldEmeraldDark),
    ORANGE("orange", "Vibrant Orange", AtmosphereOrange),
    TEAL("teal", "Signal Teal", AtmosphereTeal);

    companion object {
        fun fromKey(raw: String?): DashboardAtmosphere =
            entries.firstOrNull { it.key == raw } ?: COBALT
    }
}

data class SemanticTelemetryColors(
    val online: Color,
    val onlineContainer: Color,
    val warning: Color,
    val warningContainer: Color,
    val danger: Color,
    val dangerContainer: Color,
    val surfaceBorder: Color,
    val heroGlowStart: Color,
    val heroGlowEnd: Color,
    val isDark: Boolean = true,
    val glassSurface: Color = LayeredSlateSurface,
    val glassBorder: Color = SubtleHairlineDark,
    val accentGlow: Color = GuardianCobaltDark
)

val LocalTelemetryColors = staticCompositionLocalOf {
    SemanticTelemetryColors(
        online = ShieldEmeraldDark,
        onlineContainer = ShieldEmeraldContainerDark,
        warning = SignalAmberDark,
        warningContainer = SignalAmberContainerDark,
        danger = AlertCrimsonDark,
        dangerContainer = AlertCrimsonContainerDark,
        surfaceBorder = SubtleHairlineDark,
        heroGlowStart = Color(0xFF142458),
        heroGlowEnd = DeepObsidian,
        isDark = true,
        glassSurface = LayeredSlateSurface,
        glassBorder = SubtleHairlineDark,
        accentGlow = GuardianCobaltDark
    )
}

private val LightColorScheme = lightColorScheme(
    primary = GuardianCobaltLight,
    onPrimary = Color.White,
    primaryContainer = GuardianCobaltContainerLight,
    onPrimaryContainer = OnGuardianCobaltContainerLight,
    secondary = ShieldEmeraldLight,
    onSecondary = Color.White,
    secondaryContainer = ShieldEmeraldContainerLight,
    onSecondaryContainer = OnShieldEmeraldContainerLight,
    tertiary = SignalAmberLight,
    onTertiary = Color.White,
    tertiaryContainer = SignalAmberContainerLight,
    onTertiaryContainer = OnSignalAmberContainerLight,
    error = AlertCrimsonLight,
    onError = Color.White,
    errorContainer = AlertCrimsonContainerLight,
    onErrorContainer = OnAlertCrimsonContainerLight,
    background = CrispAlabaster,
    onBackground = MidnightSlateInk,
    surface = PureElevatedSurface,
    onSurface = MidnightSlateInk,
    surfaceVariant = SoftSlateContainer,
    onSurfaceVariant = MutedSteelInk,
    surfaceContainerLow = Color(0xFFF8FAFC),
    surfaceContainer = PureElevatedSurface,
    surfaceContainerHigh = SoftSlateContainer,
    surfaceContainerHighest = SoftSlateHighest,
    outline = SubtleHairlineLight,
    outlineVariant = Color(0xFFE2E8F0)
)

private val DarkColorScheme = darkColorScheme(
    primary = GuardianCobaltDark,
    onPrimary = Color.White,
    primaryContainer = GuardianCobaltContainerDark,
    onPrimaryContainer = OnGuardianCobaltContainerDark,
    secondary = ShieldEmeraldDark,
    onSecondary = Color(0xFF042F21),
    secondaryContainer = ShieldEmeraldContainerDark,
    onSecondaryContainer = OnShieldEmeraldContainerDark,
    tertiary = SignalAmberDark,
    onTertiary = Color(0xFF3E1D00),
    tertiaryContainer = SignalAmberContainerDark,
    onTertiaryContainer = OnSignalAmberContainerDark,
    error = AlertCrimsonDark,
    onError = Color.White,
    errorContainer = AlertCrimsonContainerDark,
    onErrorContainer = OnAlertCrimsonContainerDark,
    background = DeepObsidian,
    onBackground = CrispSnowInk,
    surface = LayeredSlateSurface,
    onSurface = CrispSnowInk,
    surfaceVariant = ElevatedCockpitContainer,
    onSurfaceVariant = CoolMistInk,
    surfaceContainerLow = MidnightNavyBase,
    surfaceContainer = LayeredSlateSurface,
    surfaceContainerHigh = ElevatedCockpitContainer,
    surfaceContainerHighest = ElevatedCockpitHigh,
    outline = SubtleHairlineDark,
    outlineVariant = Color(0xFF1B2B57)
)

val FamilyGuardShapes = Shapes(
    extraSmall = RoundedCornerShape(10.dp),
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun FamilyGuardTheme(
    themeMode: ThemeMode = ThemeMode.DARK,
    atmosphere: DashboardAtmosphere = DashboardAtmosphere.COBALT,
    content: @Composable () -> Unit
) {
    val isDark = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }

    val baseScheme = if (isDark) DarkColorScheme else LightColorScheme
    val accentGlow = when (atmosphere) {
        DashboardAtmosphere.COBALT -> if (isDark) Color(0xFF3B82F6) else GuardianCobaltLight
        DashboardAtmosphere.INDIGO -> if (isDark) Color(0xFF8B5CF6) else AtmosphereIndigo
        DashboardAtmosphere.EMERALD -> if (isDark) ShieldEmeraldDark else ShieldEmeraldLight
        DashboardAtmosphere.ORANGE -> if (isDark) Color(0xFFF97316) else Color(0xFFEA580C)
        DashboardAtmosphere.TEAL -> if (isDark) Color(0xFF2DD4BF) else AtmosphereTeal
    }

    val colorScheme = baseScheme.copy(primary = accentGlow)

    val telemetryColors = if (isDark) {
        SemanticTelemetryColors(
            online = ShieldEmeraldDark,
            onlineContainer = ShieldEmeraldContainerDark,
            warning = SignalAmberDark,
            warningContainer = SignalAmberContainerDark,
            danger = AlertCrimsonDark,
            dangerContainer = AlertCrimsonContainerDark,
            surfaceBorder = SubtleHairlineDark,
            heroGlowStart = when (atmosphere) {
                DashboardAtmosphere.COBALT -> Color(0xFF14265E)
                DashboardAtmosphere.INDIGO -> Color(0xFF27175E)
                DashboardAtmosphere.EMERALD -> Color(0xFF0A3442)
                DashboardAtmosphere.ORANGE -> Color(0xFF3D1F18)
                DashboardAtmosphere.TEAL -> Color(0xFF0D334A)
            },
            heroGlowEnd = DeepObsidian,
            isDark = true,
            glassSurface = LayeredSlateSurface.copy(alpha = 0.88f),
            glassBorder = accentGlow.copy(alpha = 0.34f),
            accentGlow = accentGlow
        )
    } else {
        SemanticTelemetryColors(
            online = ShieldEmeraldLight,
            onlineContainer = ShieldEmeraldContainerLight,
            warning = SignalAmberLight,
            warningContainer = SignalAmberContainerLight,
            danger = AlertCrimsonLight,
            dangerContainer = AlertCrimsonContainerLight,
            surfaceBorder = SubtleHairlineLight,
            heroGlowStart = Color(0xFF0F254A),
            heroGlowEnd = Color(0xFF1E3A8A),
            isDark = false,
            glassSurface = PureElevatedSurface,
            glassBorder = SubtleHairlineLight,
            accentGlow = accentGlow
        )
    }

    CompositionLocalProvider(LocalTelemetryColors provides telemetryColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = FamilyGuardTypography,
            shapes = FamilyGuardShapes
        ) {
            CompositionLocalProvider(
                androidx.compose.material3.LocalContentColor provides colorScheme.onBackground,
                content = content
            )
        }
    }
}
