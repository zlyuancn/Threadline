package cn.zly.threadline.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/**
 * 与桌面面板和 `tmp/proto/android-ui.html` 同一套色板。
 * v1 只做浅色（设计师原型只有浅色，深色留到有真实需求时再加）。
 */
object TlColors {
    val Bg = Color(0xFFEEF1F6)
    val Card = Color(0xFFFFFFFF)
    val Ink = Color(0xFF101828)
    val Muted = Color(0xFF667085)
    val Line = Color(0xFFE4E7EC)
    val Brand = Color(0xFF2563EB)
    val BrandSoft = Color(0xFFEFF4FF)
    val Ok = Color(0xFF12B76A)
    val Warn = Color(0xFFF79009)
    val Err = Color(0xFFF04438)
    val Wan = Color(0xFF7C3AED)
    val Off = Color(0xFF98A2B3)
}

private val TlScheme = lightColorScheme(
    primary = TlColors.Brand,
    onPrimary = Color.White,
    primaryContainer = TlColors.BrandSoft,
    onPrimaryContainer = TlColors.Brand,
    secondary = TlColors.Wan,
    onSecondary = Color.White,
    background = TlColors.Bg,
    onBackground = TlColors.Ink,
    surface = TlColors.Card,
    onSurface = TlColors.Ink,
    surfaceVariant = TlColors.Bg,
    onSurfaceVariant = TlColors.Muted,
    outline = TlColors.Line,
    outlineVariant = TlColors.Line,
    error = TlColors.Err,
)

@Composable
fun TlTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = TlScheme, content = content)
}
