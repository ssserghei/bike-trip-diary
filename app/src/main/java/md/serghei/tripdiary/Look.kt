package md.serghei.tripdiary

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Colours of the app, taken from its icon: green hills and cream paper, the same on every phone. */
object Look {
    val light = lightColorScheme(
        primary = Color(0xFF2E5139), onPrimary = Color.White,
        primaryContainer = Color(0xFFDCE8DD), onPrimaryContainer = Color(0xFF14301F),
        inversePrimary = Color(0xFFA6D0B0),
        secondary = Color(0xFF6E5420), onSecondary = Color.White,
        secondaryContainer = Color(0xFFF1E4C8), onSecondaryContainer = Color(0xFF2B2210),
        tertiary = Color(0xFFB23A20), onTertiary = Color.White,
        tertiaryContainer = Color(0xFFFFDBD1), onTertiaryContainer = Color(0xFF3B0A00),
        background = Color(0xFFFFFCF5), onBackground = Color(0xFF1D1B16),
        surface = Color(0xFFFFFCF5), onSurface = Color(0xFF1D1B16),
        surfaceVariant = Color(0xFFF3ECDD), onSurfaceVariant = Color(0xFF4B473E),
        surfaceTint = Color(0xFF2E5139),
        outline = Color(0xFF6F6A5E), outlineVariant = Color(0xFFD8CDB6),
        error = Color(0xFFB3261E), onError = Color.White,
        errorContainer = Color(0xFFFBE3DC), onErrorContainer = Color(0xFF8C2413),
        surfaceBright = Color(0xFFFFFCF5), surfaceDim = Color(0xFFE4DCCA),
        surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFFBF6EA),
        surfaceContainer = Color(0xFFF6EEDD), surfaceContainerHigh = Color(0xFFF8F2E4),
        surfaceContainerHighest = Color(0xFFF6EEDD),
    )
    val dark = darkColorScheme(
        primary = Color(0xFFA6D0B0), onPrimary = Color(0xFF10371F),
        primaryContainer = Color(0xFF29452F), onPrimaryContainer = Color(0xFFD3EAD7),
        inversePrimary = Color(0xFF2E5139),
        secondary = Color(0xFFDDC48F), onSecondary = Color(0xFF3B2D09),
        secondaryContainer = Color(0xFF4A3D20), onSecondaryContainer = Color(0xFFF5E3BD),
        tertiary = Color(0xFFFFB4A0), onTertiary = Color(0xFF5F1604),
        tertiaryContainer = Color(0xFF7E2B16), onTertiaryContainer = Color(0xFFFFDBD1),
        background = Color(0xFF15160F), onBackground = Color(0xFFE9E3D5),
        surface = Color(0xFF15160F), onSurface = Color(0xFFE9E3D5),
        surfaceVariant = Color(0xFF38362D), onSurfaceVariant = Color(0xFFCFC8B7),
        surfaceTint = Color(0xFFA6D0B0),
        outline = Color(0xFF999281), outlineVariant = Color(0xFF4B473C),
        error = Color(0xFFFFB4AB), onError = Color(0xFF690005),
        errorContainer = Color(0xFF5C2217), onErrorContainer = Color(0xFFFFDAD2),
        surfaceBright = Color(0xFF3B3A31), surfaceDim = Color(0xFF15160F),
        surfaceContainerLowest = Color(0xFF0F100A), surfaceContainerLow = Color(0xFF1D1D16),
        surfaceContainer = Color(0xFF22221A), surfaceContainerHigh = Color(0xFF2C2B22),
        surfaceContainerHighest = Color(0xFF2F2E25),
    )
}

/** An emoji in a round spot of the entry type's colour. */
@Composable
fun RoundIcon(emoji: String, color: Color, size: Dp = 38.dp, onClick: (() -> Unit)? = null) {
    Box(
        Modifier.size(size).clip(CircleShape).background(color.copy(alpha = if (Night.dark) 0.4f else 0.18f))
            .let { if (onClick != null) it.clickable { onClick() } else it },
        contentAlignment = Alignment.Center,
    ) { androidx.compose.material3.Text(emoji, fontSize = (size.value * 0.48f).sp) }
}
