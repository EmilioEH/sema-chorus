package com.emilioeh.semachorus.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.emilioeh.semachorus.R
import com.emilioeh.semachorus.Signal

/** Quiet neutral surfaces. Color only ever means status, except on the pearl, which is Sema. */
class Paint(
    val dark: Boolean,
    val back: Color, val panel: Color, val card: Color, val raised: Color,
    val line: Color, val edge: Color,
    val text: Color, val muted: Color, val faint: Color,
)

private val Dark = Paint(true, Color(0xFF0E0F11), Color(0xFF121316), Color(0xFF16171B), Color(0xFF212329), Color(0xFF26282E), Color(0xFF4A4D56), Color(0xFFF2F3F5), Color(0xFF9A9DA6), Color(0xFF7D808A))
private val Light = Paint(false, Color(0xFFFAFAFA), Color(0xFFF3F4F6), Color(0xFFFFFFFF), Color(0xFFE9EBEF), Color(0xFFE3E6EC), Color(0xFFB4B9C3), Color(0xFF111317), Color(0xFF5A606A), Color(0xFF6D737E))

val LocalPaint = staticCompositionLocalOf { Dark }
/** Off while taking test pictures, so nothing moves. */
val LocalMotion = staticCompositionLocalOf { true }
val paint @Composable get() = LocalPaint.current

val Sage = Color(0xFF6B9074)
val Ochre = Color(0xFFE9A131)
val Lilac = Color(0xFFA593BF)
val Brick = Color(0xFFE05432)

@Composable
fun Signal.color() = when (this) {
    Signal.PROBLEM -> Brick
    Signal.DECIDE -> Ochre
    Signal.WORKING -> Lilac
    Signal.READY -> Sage
    Signal.NONE -> if (paint.dark) Color(0xFF34373F) else Color(0xFFD0D4DC)
}

/** For screen readers, since a dot says nothing out loud. */
val Signal.spoken get() = when (this) {
    Signal.PROBLEM -> "Has a problem"
    Signal.DECIDE -> "Needs your decision"
    Signal.WORKING -> "Working"
    Signal.READY -> "Ready"
    Signal.NONE -> "Not started"
}

val Inter = FontFamily(Font(R.font.inter_regular), Font(R.font.inter_medium, FontWeight.Medium), Font(R.font.inter_semibold, FontWeight.SemiBold))

object Type {
    val title = TextStyle(fontFamily = Inter, fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold)
    val big = TextStyle(fontFamily = Inter, fontSize = 24.sp, lineHeight = 31.sp, fontWeight = FontWeight.SemiBold)
    val row = TextStyle(fontFamily = Inter, fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium)
    val body = TextStyle(fontFamily = Inter, fontSize = 15.sp, lineHeight = 21.sp)
    val small = TextStyle(fontFamily = Inter, fontSize = 13.sp, lineHeight = 18.sp)
    val button = TextStyle(fontFamily = Inter, fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium)
}

@Composable
fun Paper(dark: Boolean, content: @Composable () -> Unit) {
    val p = if (dark) Dark else Light
    val scheme = if (dark) darkColorScheme(primary = p.text, background = p.back, surface = p.back, onSurface = p.text)
    else lightColorScheme(primary = p.text, background = p.back, surface = p.back, onSurface = p.text)
    MaterialTheme(colorScheme = scheme) { CompositionLocalProvider(LocalPaint provides p, content = content) }
}
