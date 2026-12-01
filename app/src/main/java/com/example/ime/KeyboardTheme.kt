package com.example.ime

import android.graphics.Color
import android.graphics.drawable.GradientDrawable

/**
 * Premium visual theme palettes for the VoicePilot Pro English Keyboard.
 */
enum class KeyboardThemeStyle(
    val id: String,
    val displayName: String,
    val bgColor: Int,
    val toolbarBgColor: Int,
    val keyBgColor: Int,
    val keyBorderColor: Int,
    val specialKeyBgColor: Int,
    val accentBgColor: Int,
    val listeningBgColor: Int,
    val keyTextColor: Int,
    val mutedTextColor: Int,
    val accentTextColor: Int,
    val mintAccentColor: Int
) {
    COBALT_GLASS(
        id = "cobalt",
        displayName = "Cobalt Glass",
        bgColor = Color.parseColor("#080F1E"),
        toolbarBgColor = Color.parseColor("#0F1A30"),
        keyBgColor = Color.parseColor("#182640"),
        keyBorderColor = Color.parseColor("#283B5E"),
        specialKeyBgColor = Color.parseColor("#111C31"),
        accentBgColor = Color.parseColor("#2563EB"),
        listeningBgColor = Color.parseColor("#EF4444"),
        keyTextColor = Color.parseColor("#F8FAFC"),
        mutedTextColor = Color.parseColor("#94A3B8"),
        accentTextColor = Color.parseColor("#93C5FD"),
        mintAccentColor = Color.parseColor("#34D399")
    ),
    AMOLED_OBSIDIAN(
        id = "amoled",
        displayName = "AMOLED Black",
        bgColor = Color.parseColor("#000000"),
        toolbarBgColor = Color.parseColor("#0B0D12"),
        keyBgColor = Color.parseColor("#181B22"),
        keyBorderColor = Color.parseColor("#272C37"),
        specialKeyBgColor = Color.parseColor("#101218"),
        accentBgColor = Color.parseColor("#0284C7"),
        listeningBgColor = Color.parseColor("#DC2626"),
        keyTextColor = Color.parseColor("#FFFFFF"),
        mutedTextColor = Color.parseColor("#9CA3AF"),
        accentTextColor = Color.parseColor("#38BDF8"),
        mintAccentColor = Color.parseColor("#10B981")
    ),
    DAYLIGHT_MINIMAL(
        id = "daylight",
        displayName = "Daylight Frost",
        bgColor = Color.parseColor("#E6ECF5"),
        toolbarBgColor = Color.parseColor("#DAE3F0"),
        keyBgColor = Color.parseColor("#FFFFFF"),
        keyBorderColor = Color.parseColor("#CBD5E1"),
        specialKeyBgColor = Color.parseColor("#CFD9E8"),
        accentBgColor = Color.parseColor("#2563EB"),
        listeningBgColor = Color.parseColor("#EF4444"),
        keyTextColor = Color.parseColor("#0F172A"),
        mutedTextColor = Color.parseColor("#475569"),
        accentTextColor = Color.parseColor("#1D4ED8"),
        mintAccentColor = Color.parseColor("#059669")
    ),
    /**
     * v3 FINAL keyboard (approved by Rio 2026-12-01) — rose gold / blush pink.
     * White keys, dusty-rose letters (#8a4a52), deep-pink numbers on the letter
     * keys (#db2777), pink send key. The background is a vertical gradient
     * #f6c9cf → #f3bcc7 (applied by the service, see renderAll).
     * Default theme for new installs (see VoicePilotPreferences).
     */
    // v3 Phase 2 fix #13: two more keyboard designs to choose from.
    // PINK_COMPACT is the same Pink Rose look, but tiny like Google's
    // default keyboard — the service shrinks key height for this theme.
    PINK_COMPACT(
        id = "pink_compact",
        displayName = "Pink Compact (Tiny)",
        bgColor = Color.parseColor("#F6C9CF"),
        toolbarBgColor = Color.parseColor("#F3BCC7"),
        keyBgColor = Color.parseColor("#FFFFFF"),
        keyBorderColor = Color.parseColor("#F3BCC7"),
        specialKeyBgColor = Color.parseColor("#FDE7F0"),
        accentBgColor = Color.parseColor("#DB2777"),
        listeningBgColor = Color.parseColor("#EC4899"),
        keyTextColor = Color.parseColor("#8A4A52"),
        mutedTextColor = Color.parseColor("#B0707C"),
        accentTextColor = Color.parseColor("#DB2777"),
        mintAccentColor = Color.parseColor("#DB2777")
    ),
    // PINK_SKY: pink + soft purple sky, like the Google keyboard Rio showed.
    PINK_SKY(
        id = "pink_sky",
        displayName = "Pink Sky",
        bgColor = Color.parseColor("#E9C6F0"),
        toolbarBgColor = Color.parseColor("#F3BCC7"),
        keyBgColor = Color.parseColor("#FFF7F9"),
        keyBorderColor = Color.parseColor("#E9C6F0"),
        specialKeyBgColor = Color.parseColor("#FDE7F0"),
        accentBgColor = Color.parseColor("#C026D3"),
        listeningBgColor = Color.parseColor("#EC4899"),
        keyTextColor = Color.parseColor("#6B2A5E"),
        mutedTextColor = Color.parseColor("#A06A9E"),
        accentTextColor = Color.parseColor("#C026D3"),
        mintAccentColor = Color.parseColor("#DB2777")
    ),
    PINK_ROSE(
        id = "pink_rose",
        displayName = "Pink Rose",
        bgColor = Color.parseColor("#F6C9CF"),
        toolbarBgColor = Color.parseColor("#F3BCC7"),
        keyBgColor = Color.parseColor("#FFFFFF"),
        keyBorderColor = Color.parseColor("#F3BCC7"),
        specialKeyBgColor = Color.parseColor("#FDE7F0"),
        accentBgColor = Color.parseColor("#DB2777"),
        listeningBgColor = Color.parseColor("#EC4899"),
        keyTextColor = Color.parseColor("#8A4A52"),
        mutedTextColor = Color.parseColor("#B0707C"),
        accentTextColor = Color.parseColor("#DB2777"),
        mintAccentColor = Color.parseColor("#DB2777")
    );

    fun next(): KeyboardThemeStyle {
        val all = entries
        return all[(ordinal + 1) % all.size]
    }

    fun roundedDrawable(
        fillColor: Int,
        radiusDp: Float,
        density: Float,
        strokeColor: Int? = null,
        strokeWidthDp: Float = 1f
    ): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = radiusDp * density
        setColor(fillColor)
        if (strokeColor != null) {
            setStroke((strokeWidthDp * density).toInt().coerceAtLeast(1), strokeColor)
        }
    }

    companion object {
        fun fromId(id: String): KeyboardThemeStyle =
            entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: COBALT_GLASS
    }
}
