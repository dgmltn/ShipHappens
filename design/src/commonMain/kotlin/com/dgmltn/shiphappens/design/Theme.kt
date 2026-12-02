package com.dgmltn.shiphappens.design

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.dgmltn.shiphappens.domain.Carrier
import com.dgmltn.shiphappens.domain.fallbackAccentColor

object ShipColors {
    val bg = Color(0xFFF7F6F3)
    val card = Color(0xFFFFFFFF)
    val cardAlt = Color(0xFFFBFAF7)
    val ink = Color(0xFF17150F)
    val brand = Color(0xFF1E3A8F)
    val muted = Color(0xFF8A857C)
    val faint = Color(0xFFA8A296)
    val hairline = Color(0xFFECEAE3)
    val hairlineStrong = Color(0xFFE2DFD8)
    val segmentBg = Color(0xFFEAE7E0)
    val urgent = Color(0xFFC2410C)
    val ringAccent = Color(0xFF2563EB)
    val archiveAccent = Color(0xFF2563EB)
    val delivered = Color(0xFF1F7A4D)
    val deliveredBg = Color(0xFFE7F3EC)
    val delayed = Color(0xFFB45309)
    val delayedBg = Color(0xFFFBF0DE)
    val toggleOff = Color(0xFFDAD6CE)
}

fun colorFromHex(hex: String?): Color {
    val h = hex?.removePrefix("#") ?: return ShipColors.ink
    val v = h.toLongOrNull(16) ?: return ShipColors.ink
    return Color(0xFF000000 or v)
}

fun Carrier.accentHex(): String = accentColorHex ?: fallbackAccentColor(code)

object ShipTheme {
    val typography: ShipTypography
        @Composable @ReadOnlyComposable get() = LocalShipTypography.current
}

@Composable
fun ShipTheme(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalShipTypography provides shipTypography()) {
        MaterialTheme(
            colorScheme = lightColorScheme(
                primary = ShipColors.ink,
                background = ShipColors.bg,
                surface = ShipColors.card,
                surfaceVariant = ShipColors.cardAlt,
                onBackground = ShipColors.ink,
                onSurface = ShipColors.ink,
                outline = ShipColors.hairline,
            ),
            typography = materialTypography(),
            content = content,
        )
    }
}

@Composable
fun ShipPreview(
    contentPadding: Dp = 16.dp,
    content: @Composable () -> Unit
) {
    ShipTheme {
        Surface {
            Box(modifier = Modifier.padding(contentPadding)) {
                content()
            }
        }
    }
}