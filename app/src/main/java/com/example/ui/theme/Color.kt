package com.example.ui.theme

import androidx.compose.ui.graphics.Color

// Luma Vault — Optical Obsidian & Brass Gold Liquid Glass Palette
val ObsidianBlack = Color(0xFF07070A)
val ObsidianSurface = Color(0xFF101015)
val ObsidianElevated = Color(0xFF18181F)
val ObsidianGlass = Color(0x9E14141A)
val ObsidianGlassDense = Color(0xCC121218)
val ObsidianGlassLight = Color(0x521E1E26)

// Specular Hairline Glass Borders
val GlassHighlightTop = Color(0x52FFFFFF)
val GlassHighlightMid = Color(0x1EFFFFFF)
val GlassBorderSubtle = Color(0x28FFFFFF)
val GlassRimActive: Color get() = LumaGold.copy(alpha = 0.7f)

// The accent, gold unless another is chosen in Settings (see Accent.kt)
val LumaGold: Color get() = Accent.current.base
val LumaGoldBright: Color get() = Accent.current.bright
val LumaGoldDeep: Color get() = Accent.current.deep
val LumaGoldSoft: Color get() = Accent.current.base.copy(alpha = 0.18f)

// Text & Icon Hierarchy
val IvoryWhite = Color(0xFFF6F6F9)
val SilverText = Color(0xFFB5B5C0)
val MutedSteel = Color(0xFF7D7D89)

// Functional Optical Indicators
val AuraWarmAmber = Color(0xFFFFCA85)
val AuraDaylightWhite = Color(0xFFFFF8EE)
val AuraCoolIce = Color(0xFFCFE6FF)
val StatusEmerald = Color(0xFF4ADE80)
val StatusCoral = Color(0xFFFF6B6B)
val StatusCyan = Color(0xFF56CCF2)
