package com.dgmltn.shiphappens.design

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.dgmltn.shiphappens.design.res.Res
import com.dgmltn.shiphappens.design.res.hanken_400
import com.dgmltn.shiphappens.design.res.hanken_700
import com.dgmltn.shiphappens.design.res.mono_400
import org.jetbrains.compose.resources.Font

/**
 * Every text style in the app: six sizes, and Regular plus [Emphasis] as the only weights. A
 * `Strong` style is its namesake in the emphasis weight.
 */
@Immutable
class ShipTypography(
    val display: TextStyle,
    val title: TextStyle,
    val heading: TextStyle,
    val body: TextStyle,
    val bodyStrong: TextStyle,
    val label: TextStyle,
    val labelStrong: TextStyle,
    val caption: TextStyle,
    val captionStrong: TextStyle,
    /** Tracked for capitals; rendered through [SectionLabel]. */
    val overline: TextStyle,
    val mono: TextStyle,
)

val LocalShipTypography = staticCompositionLocalOf<ShipTypography> { error("No ShipTheme") }

private val Emphasis = FontWeight.Bold

@Composable
private fun hankenFamily(): FontFamily =
    FontFamily(
        Font(Res.font.hanken_400, FontWeight.Normal),
        Font(Res.font.hanken_700, Emphasis),
    )

@Composable
private fun monoFamily(): FontFamily = FontFamily(Font(Res.font.mono_400, FontWeight.Normal))

private fun style(
    family: FontFamily,
    size: Int,
    lineHeight: Int,
    weight: FontWeight = FontWeight.Normal,
    letterSpacing: TextUnit = 0.sp,
): TextStyle =
    TextStyle(
        fontFamily = family,
        fontSize = size.sp,
        lineHeight = lineHeight.sp,
        fontWeight = weight,
        letterSpacing = letterSpacing,
    )

@Composable
internal fun shipTypography(): ShipTypography {
    val hanken = hankenFamily()
    val mono = monoFamily()
    return remember(hanken, mono) {
        ShipTypography(
            display = style(hanken, 32, 40, Emphasis),
            title = style(hanken, 24, 32, Emphasis),
            heading = style(hanken, 20, 28, Emphasis),
            body = style(hanken, 16, 24),
            bodyStrong = style(hanken, 16, 24, Emphasis),
            label = style(hanken, 14, 24),
            labelStrong = style(hanken, 14, 24, Emphasis),
            caption = style(hanken, 12, 20),
            captionStrong = style(hanken, 12, 20, Emphasis),
            overline = style(hanken, 12, 20, Emphasis, letterSpacing = 0.08.em),
            mono = style(mono, 14, 24),
        )
    }
}

/**
 * Material's own slots, for the stock components that read them (buttons, menus, the time picker).
 * They keep Material's sizes and take the app's family and weights.
 */
@Composable
internal fun materialTypography(): Typography {
    val hanken = hankenFamily()
    return remember(hanken) {
        val base = Typography()
        fun TextStyle.regular() = copy(fontFamily = hanken, fontWeight = FontWeight.Normal)
        fun TextStyle.strong() = copy(fontFamily = hanken, fontWeight = Emphasis)
        Typography(
            displayLarge = base.displayLarge.regular(),
            displayMedium = base.displayMedium.regular(),
            displaySmall = base.displaySmall.strong(),
            headlineLarge = base.headlineLarge.strong(),
            headlineMedium = base.headlineMedium.strong(),
            headlineSmall = base.headlineSmall.strong(),
            titleLarge = base.titleLarge.strong(),
            titleMedium = base.titleMedium.strong(),
            titleSmall = base.titleSmall.strong(),
            bodyLarge = base.bodyLarge.regular(),
            bodyMedium = base.bodyMedium.regular(),
            bodySmall = base.bodySmall.regular(),
            labelLarge = base.labelLarge.strong(),
            labelMedium = base.labelMedium.strong(),
            labelSmall = base.labelSmall.strong(),
        )
    }
}

@Preview
@Composable
private fun Preview_TypeRamp() {
    ShipPreview {
        val t = ShipTheme.typography
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(
                    "display" to t.display,
                    "title" to t.title,
                    "heading" to t.heading,
                    "body" to t.body,
                    "bodyStrong" to t.bodyStrong,
                    "label" to t.label,
                    "labelStrong" to t.labelStrong,
                    "caption" to t.caption,
                    "captionStrong" to t.captionStrong,
                    "overline" to t.overline,
                    "mono" to t.mono,
                )
                .forEach { (name, style) ->
                    Text("$name · ${style.fontSize.value.toInt()}", style = style)
                }
        }
    }
}
