package com.example.myapplication.ui.theme

import androidx.compose.ui.graphics.Color

// ============================================================================
// Obsidian Logbook Design System Palette
// ============================================================================

enum class ObsidianAccent(
    val key: String,
    val label: String,
    val primaryDark: Color,
    val onPrimaryDark: Color,
    val primaryContainerDark: Color,
    val onPrimaryContainerDark: Color,
    val primaryLight: Color,
    val swatchColor: Color
) {
    BLUE(
        key = "blue",
        label = "Cobalt Blue (Default)",
        primaryDark = Color(0xFFADC6FF),
        onPrimaryDark = Color(0xFF002E6A),
        primaryContainerDark = Color(0xFF4D8EFF),
        onPrimaryContainerDark = Color(0xFF001C46),
        primaryLight = Color(0xFF2563EB),
        swatchColor = Color(0xFF4D8EFF)
    ),
    EMERALD(
        key = "emerald",
        label = "Mint Emerald",
        primaryDark = Color(0xFF4EDEA3),
        onPrimaryDark = Color(0xFF003824),
        primaryContainerDark = Color(0xFF10B981),
        onPrimaryContainerDark = Color(0xFF002114),
        primaryLight = Color(0xFF059669),
        swatchColor = Color(0xFF10B981)
    ),
    VIOLET(
        key = "violet",
        label = "Royal Violet",
        primaryDark = Color(0xFFD0BCFF),
        onPrimaryDark = Color(0xFF381E72),
        primaryContainerDark = Color(0xFF8B5CF6),
        onPrimaryContainerDark = Color(0xFF1E0052),
        primaryLight = Color(0xFF7C3AED),
        swatchColor = Color(0xFF8B5CF6)
    ),
    AMBER(
        key = "amber",
        label = "Electric Amber",
        primaryDark = Color(0xFFFFC174),
        onPrimaryDark = Color(0xFF472A00),
        primaryContainerDark = Color(0xFFF59E0B),
        onPrimaryContainerDark = Color(0xFF2A1700),
        primaryLight = Color(0xFFD97706),
        swatchColor = Color(0xFFF59E0B)
    ),
    ROSE(
        key = "rose",
        label = "Crimson Rose",
        primaryDark = Color(0xFFFFB2BE),
        onPrimaryDark = Color(0xFF670022),
        primaryContainerDark = Color(0xFFF43F5E),
        onPrimaryContainerDark = Color(0xFF400011),
        primaryLight = Color(0xFFE11D48),
        swatchColor = Color(0xFFF43F5E)
    );

    companion object {
        fun fromKey(key: String?): ObsidianAccent {
            return entries.firstOrNull { it.key.equals(key, ignoreCase = true) } ?: BLUE
        }
    }
}

// --- Obsidian Dark Surface Hierarchy ---
val ObsidianBackground = Color(0xFF111318)
val ObsidianSurface = Color(0xFF111318)
val ObsidianSurfaceDim = Color(0xFF111318)
val ObsidianSurfaceBright = Color(0xFF37393F)
val ObsidianSurfaceContainerLowest = Color(0xFF0C0E13)
val ObsidianSurfaceContainerLow = Color(0xFF1A1B21)
val ObsidianSurfaceContainer = Color(0xFF1E2025)
val ObsidianSurfaceContainerHigh = Color(0xFF282A2F)
val ObsidianSurfaceContainerHighest = Color(0xFF33353A)
val ObsidianSurfaceVariant = Color(0xFF2E3036)

val ObsidianOnSurface = Color(0xFFE2E2E9)
val ObsidianOnSurfaceVariant = Color(0xFFAAABB2)
val ObsidianOutline = Color(0xFF8C909F)
val ObsidianOutlineVariant = Color(0xFF2E3036)

val ObsidianInverseSurface = Color(0xFFE2E2E9)
val ObsidianInverseOnSurface = Color(0xFF2E3036)
val ObsidianInversePrimary = Color(0xFF005AC2)
val ObsidianScrim = Color(0xFF000000)

// --- Obsidian Secondary (Mint / Live Server Status) ---
val ObsidianSecondary = Color(0xFF4EDEA3)
val ObsidianOnSecondary = Color(0xFF003824)
val ObsidianSecondaryContainer = Color(0xFF00A572)
val ObsidianOnSecondaryContainer = Color(0xFF002114)

// --- Obsidian Tertiary (Amber / Attachments & URLs) ---
val ObsidianTertiary = Color(0xFFFFB786)
val ObsidianOnTertiary = Color(0xFF502400)
val ObsidianTertiaryContainer = Color(0xFFDF7412)
val ObsidianOnTertiaryContainer = Color(0xFF351600)

// --- Obsidian Error ---
val ObsidianError = Color(0xFFFFB4AB)
val ObsidianOnError = Color(0xFF690005)
val ObsidianErrorContainer = Color(0xFF93000A)
val ObsidianOnErrorContainer = Color(0xFFFFDAD6)

// --- Light Theme Surfaces (for LoginScreen Light Mode toggle) ---
val LightCanvas = Color(0xFFF5F5F4)
val LightSurface = Color(0xFFFFFFFF)
val LightSurfaceLow = Color(0xFFF4F4F5)
val LightSurfaceVariant = Color(0xFFEAEAEF)
val LightSurfaceHighest = Color(0xFFE2E2E8)
val LightBorderRefined = Color(0xFFD4D4DC)
val LightBorderSubtleRefined = Color(0xFFE4E4EA)
val TextPrimaryLight = Color(0xFF18181B)
val TextSecondaryLight = Color(0xFF52525B)

// --- Legacy / Compatibility Semantic Tokens ---
val BluePrimary = ObsidianAccent.BLUE.primaryDark
val BluePrimaryLight = ObsidianAccent.BLUE.primaryDark
val BluePrimaryDark = ObsidianAccent.BLUE.primaryLight
val BluePrimaryContainer = ObsidianAccent.BLUE.primaryContainerDark
val BlueOnPrimaryContainer = ObsidianAccent.BLUE.onPrimaryContainerDark

val EmeraldStatus = ObsidianSecondary
val EmeraldStatusContainer = Color(0xFF10B981)
val ColorError = ObsidianError

