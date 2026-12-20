package id.pindai.app

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.unit.dp

val accents = listOf(0xFF3B82F6, 0xFFF97316, 0xFF10B981, 0xFF8B5CF6, 0xFFEF4444).map { Color(it) }
fun onCol(c: Color) = if (c.luminance() > 0.18f) Color(0xFF06140F) else Color.White
val Warn = Color(0xFFF5B942)

@Composable fun MqrTheme(theme: Int, accent: Int, content: @Composable () -> Unit) {
    val dark = if (theme == 0) isSystemInDarkTheme() else theme == 2
    val a = accents[accent.coerceIn(0, 4)]
    val cs = if (dark) darkColorScheme(primary = a, onPrimary = onCol(a), secondaryContainer = a, onSecondaryContainer = onCol(a),
        background = Color(0xFF0E1621), onBackground = Color(0xFFE6EDF5), surface = Color(0xFF172131), onSurface = Color(0xFFE6EDF5),
        surfaceVariant = Color(0xFF1F2C3F), onSurfaceVariant = Color(0xFF9FB0C3), outline = Color(0xFF3A4C63), error = Color(0xFFFFB4AB))
    else lightColorScheme(primary = a, onPrimary = onCol(a), secondaryContainer = a, onSecondaryContainer = onCol(a),
        background = Color(0xFFF2F6F7), onBackground = Color(0xFF0F1B22), surface = Color.White, onSurface = Color(0xFF0F1B22),
        surfaceVariant = Color(0xFFE6EEEF), onSurfaceVariant = Color(0xFF4A5B64), outline = Color(0xFFB9C7CC), error = Color(0xFFB3261E))
    MaterialTheme(colorScheme = cs, shapes = Shapes(small = RoundedCornerShape(12.dp), medium = RoundedCornerShape(16.dp), large = RoundedCornerShape(24.dp), extraLarge = RoundedCornerShape(28.dp))) {
        CompositionLocalProvider(LocalContentColor provides cs.onBackground, content = content)
    }
}

@Composable fun Card2(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) =
    Surface(modifier, shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surface) { Column(Modifier.padding(16.dp), content = content) }

@Composable fun Pill(text: String, bg: Color = MaterialTheme.colorScheme.primary.copy(alpha = .18f), fg: Color = MaterialTheme.colorScheme.primary) =
    Surface(shape = CircleShape, color = bg) { Text(text, Modifier.padding(horizontal = 12.dp, vertical = 5.dp), color = fg, style = MaterialTheme.typography.labelMedium) }

@Composable fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit, sub: String? = null) =
    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).toggleable(checked, role = Role.Switch, onValueChange = onChange), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) { Text(label); sub?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) } }
        Switch(checked, null)
    }

fun kindIcon(k: Kind): ImageVector = when (k) {
    Kind.URL -> Icons.Default.Language; Kind.QRIS -> Icons.Default.Payments; Kind.PASSKEY -> Icons.Default.Key
    Kind.WIFI -> Icons.Default.Wifi; Kind.CONTACT -> Icons.Default.Person; Kind.EMAIL -> Icons.Default.Email
    Kind.PHONE -> Icons.Default.Phone; Kind.SMS -> Icons.Default.Sms; Kind.GEO -> Icons.Default.Place; Kind.EVENT -> Icons.Default.Event
    Kind.PRODUCT -> Icons.Default.ViewWeek; Kind.TEXT -> Icons.Default.TextSnippet
}
