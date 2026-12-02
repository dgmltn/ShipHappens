package com.dgmltn.shiphappens.design

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp

/** The small capitalised label above a section, card or field. Pass the text in sentence case. */
@Composable
fun SectionLabel(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = ShipColors.faint,
) {
    Text(
        text = text.uppercase(),
        modifier = modifier,
        color = color,
        style = ShipTheme.typography.overline,
    )
}

@Preview
@Composable
private fun Preview_SectionLabel() {
    ShipPreview {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SectionLabel("Tracking history")
            SectionLabel("From clipboard · UPS", color = ShipColors.brand)
        }
    }
}
