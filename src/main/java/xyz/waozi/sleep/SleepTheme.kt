package xyz.waozi.sleep

import androidx.compose.foundation.background
import androidx.compose.foundation.Canvas
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import kotlin.math.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.*
import androidx.compose.ui.unit.*

internal val night = Color(0xff0a1023)
internal val panel = Color(0xff171f39)
internal val lilac = Color(0xffc5baff)
internal val mint = Color(0xff8de5d3)
internal val dim = Color(0xffb6bed8)
internal val dawn = Color(0xffffcd9e)
private val pearl = Color(0xfff6f4ff)
internal val sleepColors = darkColorScheme(
    primary = lilac, onPrimary = Color(0xff211846), primaryContainer = Color(0xff403768), onPrimaryContainer = pearl,
    secondary = mint, onSecondary = night, secondaryContainer = Color(0xff393558), onSecondaryContainer = pearl,
    tertiary = dawn, onTertiary = night, background = night, onBackground = pearl,
    surface = panel, surfaceTint = lilac, onSurface = pearl, onSurfaceVariant = dim,
    surfaceContainerLowest = night, surfaceContainerLow = Color(0xff11192e), surfaceContainer = panel,
    surfaceContainerHigh = Color(0xff202946), surfaceContainerHighest = Color(0xff303957),
    surfaceVariant = Color(0xff303957), outline = Color(0xff818bab), outlineVariant = Color(0xff394462),
)
private val base = Typography()
private val type = Typography(
    titleLarge = base.titleLarge.copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-.5).sp),
    titleMedium = base.titleMedium.copy(fontWeight = FontWeight.SemiBold, fontSize = 18.sp),
    bodyLarge = base.bodyLarge.copy(fontSize = 15.sp, lineHeight = 22.sp, letterSpacing = 0.sp),
    labelLarge = base.labelLarge.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp),
)
@Composable internal fun SleepTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = sleepColors, typography = type, shapes = Shapes(
        small = RoundedCornerShape(14.dp), medium = RoundedCornerShape(18.dp), large = RoundedCornerShape(24.dp),
        extraLarge = RoundedCornerShape(28.dp)), content = content)
}

@Composable internal fun Emblem(icon: ImageVector, color: Color = mint) {
    Box(Modifier.size(44.dp).background(color.copy(alpha = .12f), CircleShape), contentAlignment = Alignment.Center) {
        Icon(icon, null, tint = color, modifier = Modifier.size(23.dp))
    }
}

@Composable internal fun SectionLabel(text: String) {
    Text(text.uppercase(), color = lilac, fontSize = 11.sp, letterSpacing = 1.6.sp, fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(start = 6.dp, top = 8.dp))
}

@Composable internal fun EmptyPanel(icon: ImageVector, title: String, detail: String) {
    Column(Modifier.fillMaxWidth().padding(vertical = 20.dp, horizontal = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.size(190.dp, 112.dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.matchParentSize()) {
                val radius = size.height * .44f
                drawCircle(Brush.radialGradient(listOf(lilac.copy(alpha = .23f), Color.Transparent), radius = radius * 1.6f), radius * 1.6f)
                for (ring in 1..3) drawCircle(lilac.copy(alpha = .28f / ring), radius * (.48f + ring * .17f), style = Stroke(1.dp.toPx()))
                for (i in 0..12) {
                    val theta = i * 2.4f
                    val p = center + Offset(cos(theta) * size.width * (.24f + .06f * (i % 4)), sin(theta) * radius * .88f)
                    val ray = (if (i % 3 == 0) 3.5f else 1.5f).dp.toPx()
                    val ink = if (i % 3 == 0) dawn else lilac
                    drawLine(ink, p - Offset(ray, 0f), p + Offset(ray, 0f), 1.dp.toPx(), StrokeCap.Round)
                    drawLine(ink, p - Offset(0f, ray), p + Offset(0f, ray), 1.dp.toPx(), StrokeCap.Round)
                }
            }
            Icon(icon, null, tint = dawn, modifier = Modifier.size(40.dp))
        }
        Text(title, style = MaterialTheme.typography.titleMedium)
        Text(detail, color = dim, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    }
}
