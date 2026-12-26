package xyz.waozi.sleep

import androidx.compose.foundation.background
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
        Emblem(icon, dawn)
        Text(title, style = MaterialTheme.typography.titleMedium)
        Text(detail, color = dim, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    }
}
