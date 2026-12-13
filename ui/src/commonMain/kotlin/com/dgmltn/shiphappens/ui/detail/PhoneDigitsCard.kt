package com.dgmltn.shiphappens.ui.detail

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.dgmltn.shiphappens.design.ShipColors
import com.dgmltn.shiphappens.design.ShipPreview
import com.dgmltn.shiphappens.design.ShipTheme
import com.dgmltn.shiphappens.design.colorFromHex

private const val DIGITS = 4

/**
 * Asks for the last four digits of the recipient's phone, which some carriers want before they show
 * every scan with its time and place. The digits belong to this one parcel.
 */
@Composable
fun PhoneDigitsCard(
    carrierName: String,
    rejected: Boolean,
    submitting: Boolean,
    accent: Color,
    onSubmit: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var digits by rememberSaveable { mutableStateOf("") }
    val ready = digits.length == DIGITS && !submitting
    val submit = { if (ready) onSubmit(digits) }
    val typography = ShipTheme.typography

    Column(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(ShipColors.card)
            .border(1.dp, ShipColors.hairline, RoundedCornerShape(18.dp))
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                "See every scan, with times and places",
                color = ShipColors.ink,
                style = typography.labelStrong,
            )
            Text(
                "$carrierName shows this package's full history and route once you enter the last 4 digits of the recipient's phone number.",
                color = ShipColors.muted,
                style = typography.caption,
            )
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BasicTextField(
                value = digits,
                onValueChange = { typed -> digits = typed.filter(Char::isDigit).take(DIGITS) },
                singleLine = true,
                textStyle = typography.mono.copy(color = ShipColors.ink),
                keyboardOptions =
                    KeyboardOptions(
                        keyboardType = KeyboardType.NumberPassword,
                        imeAction = ImeAction.Done,
                    ),
                keyboardActions = KeyboardActions(onDone = { submit() }),
                decorationBox = { inner ->
                    Box(contentAlignment = Alignment.CenterStart) {
                        if (digits.isEmpty())
                            Text(
                                "Last 4 digits",
                                color = ShipColors.faint,
                                style = typography.label,
                            )
                        inner()
                    }
                },
                modifier =
                    Modifier.weight(1f)
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(ShipColors.cardAlt)
                        .border(
                            1.dp,
                            if (rejected) ShipColors.urgent else ShipColors.hairlineStrong,
                            RoundedCornerShape(12.dp),
                        )
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                        .semantics { contentDescription = "Recipient's phone, last 4 digits" },
            )
            Box(
                Modifier.heightIn(min = 48.dp)
                    .widthIn(min = 80.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (ready) accent else ShipColors.toggleOff)
                    .clickable(
                        enabled = ready,
                        onClickLabel = "Show full tracking",
                        onClick = submit,
                    )
                    .padding(horizontal = 20.dp),
                contentAlignment = Alignment.Center,
            ) {
                if (submitting) {
                    CircularProgressIndicator(
                        Modifier.size(16.dp),
                        color = Color.White,
                        strokeWidth = 2.dp,
                    )
                } else {
                    Text("Show", color = Color.White, style = typography.labelStrong)
                }
            }
        }
        val note =
            if (rejected) "Those digits didn't match. Check them and try again."
            else "Only used for this package."
        Text(
            note,
            color = if (rejected) ShipColors.urgent else ShipColors.muted,
            style = typography.caption,
        )
    }
}

@Preview
@Composable
private fun Preview_PhoneDigitsCard() {
    ShipPreview {
        PhoneDigitsCard(
            carrierName = "SwiftX",
            rejected = false,
            submitting = false,
            accent = colorFromHex("#4A40A8"),
            onSubmit = {},
        )
    }
}

@Preview
@Composable
private fun Preview_PhoneDigitsCard_Submitting() {
    ShipPreview {
        PhoneDigitsCard(
            carrierName = "SwiftX",
            rejected = false,
            submitting = true,
            accent = colorFromHex("#4A40A8"),
            onSubmit = {},
        )
    }
}

@Preview
@Composable
private fun Preview_PhoneDigitsCard_Rejected() {
    ShipPreview {
        PhoneDigitsCard(
            carrierName = "SwiftX",
            rejected = true,
            submitting = false,
            accent = colorFromHex("#4A40A8"),
            onSubmit = {},
        )
    }
}
