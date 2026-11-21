package dev.horizon.android.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import java.io.File

/**
 * The four colours a launcher theme is made of. Everything else (panels, rims, tracks) is derived from them in
 * [HzColor], so a theme pack only has to ship these four values and its artwork.
 */
@Immutable
data class HzThemeColors(val violet: Color, val accent: Color, val accent2: Color, val background: Color)

/** Files of a downloaded theme pack, all inside the app's private storage. */
@Immutable
data class HzThemeAssets(
    val wall: File,
    val hero: File,
    val portrait: File,
    val heroStill: File,
    val portraitStill: File
)

/** The theme in use. [assets] is null for the built-in Galaxy theme, whose artwork ships in the APK. */
@Immutable
data class HzActiveTheme(val id: String, val name: String, val colors: HzThemeColors, val assets: HzThemeAssets?) {
    companion object {
        const val BUILT_IN_ID = "galaxy"
        val Galaxy = HzActiveTheme(
            id = BUILT_IN_ID,
            name = "Galaxy",
            colors = HzThemeColors(
                violet = Color(0xFF6A4BFF),
                accent = Color(0xFFB388FF),
                accent2 = Color(0xFFFF63C8),
                background = Color(0xFF0B0724)
            ),
            assets = null
        )
    }
}

/** Snapshot state: reading [active] in composition or in a draw block re-runs it when the theme changes. */
object HzThemeState {
    var active by mutableStateOf(HzActiveTheme.Galaxy)
}
