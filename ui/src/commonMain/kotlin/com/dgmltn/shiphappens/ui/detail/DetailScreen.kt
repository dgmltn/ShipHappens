package com.dgmltn.shiphappens.ui.detail

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.backhandler.BackHandler
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.dgmltn.shiphappens.design.*
import com.dgmltn.shiphappens.ui.StatusBarIconsForHeader
import com.dgmltn.shiphappens.ui.components.DelayNote
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf

@Composable
fun DetailScreen(parcelId: String, onBack: () -> Unit, onOpenWeb: () -> Unit = {}) {
    val vm: DetailViewModel = koinViewModel(key = parcelId) { parametersOf(parcelId) }
    val s by vm.state.collectAsState()
    StatusBarIconsForHeader(colorFromHex(s.accentHex))
    DetailContent(s, onBack, onOpenWeb, vm::onRename, vm::onSubmitPhoneLast4)
}

@Composable
fun DetailContent(
    state: DetailUiState,
    onBack: () -> Unit = {},
    onOpenWeb: () -> Unit = {},
    onRename: (String) -> Unit = {},
    onSubmitPhoneLast4: (String) -> Unit = {},
) {
    val accent = colorFromHex(state.accentHex)

    Column(Modifier.fillMaxSize().background(ShipColors.bg)) {
        // Carrier-colored header
        Column(
            Modifier.fillMaxWidth()
                .background(accent)
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top))
                .padding(start = 20.dp, end = 20.dp, top = 24.dp, bottom = 24.dp)
        ) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "‹ Back",
                    color = Color.White,
                    style = ShipTheme.typography.labelStrong,
                    modifier =
                        Modifier.clip(RoundedCornerShape(11.dp))
                            .background(Color.White.copy(alpha = .16f))
                            .clickable(onClick = onBack)
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (state.refreshing) {
                        CircularProgressIndicator(
                            Modifier.size(12.dp),
                            color = Color.White.copy(alpha = .9f),
                            strokeWidth = 1.5.dp,
                        )
                    }
                    Text(
                        state.carrierLabel,
                        color = Color.White.copy(alpha = .9f),
                        style = ShipTheme.typography.captionStrong,
                    )
                }
            }
            Spacer(Modifier.height(20.dp))
            EditableTitle(state.name, onRename)
            Spacer(Modifier.height(9.dp))
            Text(
                state.headline,
                color = Color.White.copy(alpha = .92f),
                style = ShipTheme.typography.bodyStrong,
            )
        }

        Column(
            Modifier.fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(start = 18.dp, end = 18.dp, top = 16.dp, bottom = 34.dp)
        ) {
            DetailCard {
                CardLabel(state.windowLabel)
                Text(state.windowText, color = ShipColors.ink, style = ShipTheme.typography.heading)
            }
            // Directly under the ETA it qualifies: the date stays the headline, the delay
            // explains it, rather than one replacing the other.
            state.delayNote?.let {
                Spacer(Modifier.height(10.dp))
                DelayNote(it)
            }
            Spacer(Modifier.height(14.dp))
            // Map card: the parcel's scanned stops when any resolved, otherwise a decorative pin.
            Box(
                Modifier.fillMaxWidth()
                    .height(152.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(Color(0xFFEEECE6))
                    .border(1.dp, ShipColors.hairline, RoundedCornerShape(18.dp))
            ) {
                val route = state.route
                if (route != null) {
                    RouteMap(route, accent, state.locationText)
                } else {
                    Box(
                        Modifier.align(Alignment.Center)
                            .size(20.dp)
                            .clip(CircleShape)
                            .background(accent)
                    )
                    Text(
                        state.locationText ?: "package location",
                        color = ShipColors.muted,
                        style = ShipTheme.typography.caption,
                        modifier =
                            Modifier.align(Alignment.BottomStart)
                                .padding(12.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(Color.White.copy(alpha = .72f))
                                .padding(horizontal = 7.dp, vertical = 3.dp),
                    )
                }
            }
            Spacer(Modifier.height(14.dp))
            DetailCard {
                CardLabel("Tracking history")
                Spacer(Modifier.height(8.dp))
                state.timeline.forEachIndexed { i, step ->
                    // IntrinsicSize.Min + weight(1f) stretches the connector to exactly meet the
                    // next dot, however tall the text column gets — no fixed-height gaps.
                    Row(Modifier.height(IntrinsicSize.Min)) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.width(14.dp).fillMaxHeight(),
                        ) {
                            val dotColor =
                                when (step.state) {
                                    StepState.DONE -> accent
                                    StepState.CURRENT -> Color.White
                                    StepState.TODO -> ShipColors.hairlineStrong
                                }
                            Box(
                                Modifier.size(13.dp)
                                    .clip(CircleShape)
                                    .background(dotColor)
                                    .then(
                                        if (step.state == StepState.CURRENT)
                                            Modifier.border(3.dp, accent, CircleShape)
                                        else Modifier
                                    )
                            )
                            if (i < state.timeline.lastIndex) {
                                Box(
                                    Modifier.width(2.dp)
                                        .weight(1f)
                                        .background(
                                            if (step.state == StepState.TODO) ShipColors.segmentBg
                                            else accent
                                        )
                                )
                            }
                        }
                        Spacer(Modifier.width(14.dp))
                        Column(
                            if (i < state.timeline.lastIndex)
                                Modifier.heightIn(min = 45.dp).padding(bottom = 4.dp)
                            else Modifier.padding(bottom = 4.dp)
                        ) {
                            Text(
                                step.label,
                                style = ShipTheme.typography.labelStrong,
                                color =
                                    if (step.state == StepState.TODO) Color(0xFFB4AFA5)
                                    else ShipColors.ink,
                            )
                            step.time?.let {
                                Text(
                                    it,
                                    style = ShipTheme.typography.caption,
                                    color = ShipColors.faint,
                                )
                            }
                            step.scans.forEach { scan ->
                                Row(
                                    Modifier.padding(top = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Text(
                                        scan.text,
                                        style = ShipTheme.typography.caption,
                                        color = ShipColors.muted,
                                        modifier = Modifier.weight(1f, fill = false),
                                    )
                                    scan.carrier?.let {
                                        Text(
                                            it,
                                            style = ShipTheme.typography.captionStrong,
                                            color = ShipColors.faint,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
            state.phoneDigits?.let { ask ->
                Spacer(Modifier.height(14.dp))
                PhoneDigitsCard(
                    carrierName = ask.carrierName,
                    rejected = ask.rejected,
                    submitting = state.refreshing,
                    accent = accent,
                    onSubmit = onSubmitPhoneLast4,
                )
            }
            Spacer(Modifier.height(14.dp))
            DetailCard {
                CardLabel("${state.carrierName} tracking number")
                TrackingNumberText(state.trackingNumber)
            }
            state.secondary?.let { secondary ->
                Spacer(Modifier.height(14.dp))
                DetailCard {
                    CardLabel("${secondary.carrierName} tracking number")
                    TrackingNumberText(secondary.trackingNumber)
                }
            }
            state.webCarrierName?.let { name ->
                Spacer(Modifier.height(14.dp))
                Row(
                    Modifier.fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .background(ShipColors.card)
                        .border(1.dp, ShipColors.hairline, RoundedCornerShape(18.dp))
                        .clickable(onClick = onOpenWeb)
                        .padding(horizontal = 18.dp, vertical = 16.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "More details on $name",
                        color = ShipColors.ink,
                        style = ShipTheme.typography.labelStrong,
                    )
                    Text("›", color = ShipColors.faint, style = ShipTheme.typography.body)
                }
            }
        }
    }
}

/** A tracking number in monospace; long-press copies it. */
@Composable
private fun TrackingNumberText(number: String) {
    // No portable ClipEntry(text) factory in CMP 1.11.1 commonMain (see ClipEntry.withPlainText,
    // iOS-only and @ExperimentalComposeUiApi) — LocalClipboardManager is deprecated but the only
    // cross-platform way to write plain text today.
    @Suppress("DEPRECATION") val clipboard = LocalClipboardManager.current
    val haptics = LocalHapticFeedback.current
    Text(
        number,
        color = ShipColors.ink,
        style = ShipTheme.typography.mono,
        modifier =
            Modifier.combinedClickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {},
                onLongClick = {
                    clipboard.setText(AnnotatedString(number))
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                },
            ),
    )
}

/** Idle title and edit field share one style, so committing an edit never shifts the header. */
private val titleTextStyle: TextStyle
    @Composable get() = ShipTheme.typography.title.copy(color = Color.White)

/**
 * The header title, renamed in place by tapping it. The draft lives here rather than in
 * [DetailUiState] so a refresh landing mid-edit can't overwrite what is being typed; a commit hands
 * the text up and the new name arrives back through the parcel flow like every other field.
 */
@Composable
private fun EditableTitle(name: String, onRename: (String) -> Unit, modifier: Modifier = Modifier) {
    var editing by rememberSaveable { mutableStateOf(false) }
    var draft by remember { mutableStateOf(TextFieldValue()) }

    if (editing) {
        TitleField(
            value = draft,
            onValueChange = { draft = it },
            onCommit = {
                onRename(draft.text)
                editing = false
            },
            onCancel = { editing = false },
            modifier = modifier,
        )
    } else {
        TitleText(
            name = name,
            onClick = {
                // Selected whole, so the first keystroke replaces a placeholder like "New package"
                // instead of appending to it.
                draft = TextFieldValue(name, selection = TextRange(0, name.length))
                editing = true
            },
            modifier = modifier,
        )
    }
}

@Composable
private fun TitleText(name: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(name, style = titleTextStyle, modifier = Modifier.weight(1f, fill = false))
        // A glyph, not a vector asset — matches the header's "‹ Back" and the add card's ✓/✕.
        // The only tappable text on this header, so the hint carries the whole affordance.
        Text("✎", color = Color.White.copy(alpha = .55f), style = ShipTheme.typography.body)
    }
}

// BackHandler is still @ExperimentalComposeUiApi in CMP 1.11.1; it is the only common-source
// way to make system back cancel the edit instead of leaving the screen.
@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun TitleField(
    value: TextFieldValue,
    onValueChange: (TextFieldValue) -> Unit,
    onCommit: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val focusRequester = remember { FocusRequester() }
    // Composed only while editing, so Unit is the whole lifetime of the edit.
    LaunchedEffect(Unit) { focusRequester.requestFocus() }
    // onFocusChanged fires unfocused once before requestFocus lands; committing on that would
    // close the editor before it ever opened.
    var everFocused by remember { mutableStateOf(false) }
    // Whichever of done / back / focus-loss happens first ends the edit, and the other two must
    // then do nothing: ending it removes this field, and the removal itself fires onFocusChanged,
    // so without this latch a cancel would immediately be overwritten by a commit and a Done
    // would write the name twice.
    var resolved by remember { mutableStateOf(false) }
    fun resolve(action: () -> Unit) {
        if (!resolved) {
            resolved = true
            action()
        }
    }

    BackHandler { resolve(onCancel) }

    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        singleLine = true,
        textStyle = titleTextStyle,
        cursorBrush = SolidColor(Color.White),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { resolve(onCommit) }),
        modifier =
            modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                // No horizontal padding: the text keeps the exact x it had idle, so opening the
                // editor lights up a highlight behind the title rather than nudging it sideways.
                .background(Color.White.copy(alpha = .16f))
                .padding(vertical = 2.dp)
                .focusRequester(focusRequester)
                .onFocusChanged {
                    if (it.isFocused) everFocused = true else if (everFocused) resolve(onCommit)
                },
    )
}

@Composable
private fun DetailCard(content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(ShipColors.card)
            .border(1.dp, ShipColors.hairline, RoundedCornerShape(18.dp))
            .padding(horizontal = 18.dp, vertical = 16.dp),
        content = content,
    )
}

@Composable
private fun CardLabel(text: String) {
    SectionLabel(text, Modifier.padding(bottom = 6.dp))
}

/**
 * Both title states render white-on-accent, so the previews supply a carrier header behind them.
 */
@Composable
private fun TitlePreviewFrame(content: @Composable () -> Unit) {
    ShipTheme { Box(Modifier.background(colorFromHex("#1E3A8F")).padding(20.dp)) { content() } }
}

@Preview
@Composable
private fun Preview_EditableTitle_Idle() {
    TitlePreviewFrame { EditableTitle(name = "Baseball cap", onRename = {}) }
}

@Preview
@Composable
private fun Preview_EditableTitle_UnnamedPlaceholder() {
    TitlePreviewFrame { EditableTitle(name = "New package", onRename = {}) }
}

@Preview
@Composable
private fun Preview_TitleField_Editing() {
    TitlePreviewFrame {
        TitleField(
            // Select-all is what the tap actually seeds, so the preview shows the real entry state.
            value = TextFieldValue("Baseball cap", selection = TextRange(0, "Baseball cap".length)),
            onValueChange = {},
            onCommit = {},
            onCancel = {},
        )
    }
}

@Preview
@Composable
private fun Preview_DetailContent_InTransit() {
    ShipTheme {
        DetailContent(
            DetailUiState(
                loaded = true,
                name = "Baseball cap",
                carrierName = "USPS",
                carrierLabel = "USPS",
                accentHex = "#1E3A8F",
                headline = "Arrives in 2 days",
                windowLabel = "Estimated delivery",
                windowText = "Sun, Jul 13 · by 8:00 PM",
                locationText = "Memphis, TN",
                trackingNumber = "1ZW463200377332024",
                timeline =
                    listOf(
                        TimelineStepUi("Label created", "Wed, Jul 9", StepState.DONE),
                        TimelineStepUi("Shipped", "Thu, Jul 10", StepState.DONE),
                        TimelineStepUi(
                            "In transit",
                            "Fri, Jul 11 · latest update",
                            StepState.CURRENT,
                        ),
                        TimelineStepUi("Out for delivery", null, StepState.TODO),
                        TimelineStepUi("Delivered", null, StepState.TODO),
                    ),
            )
        )
    }
}

@Preview
@Composable
private fun Preview_DetailContent_WantsPhoneDigits() {
    ShipTheme {
        DetailContent(
            DetailUiState(
                loaded = true,
                name = "Sneakers",
                carrierName = "SwiftX",
                carrierLabel = "SwiftX",
                accentHex = "#4A40A8",
                headline = "Out for delivery",
                windowLabel = "Estimated delivery",
                windowText = "—",
                trackingNumber = "SWX123456789012345678",
                timeline =
                    listOf(
                        TimelineStepUi("Label created", null, StepState.DONE),
                        TimelineStepUi("Shipped", null, StepState.DONE),
                        TimelineStepUi("In transit", null, StepState.DONE),
                        TimelineStepUi(
                            "Out for delivery",
                            "Fri, Dec 11 · latest update",
                            StepState.CURRENT,
                        ),
                        TimelineStepUi("Delivered", null, StepState.TODO),
                    ),
                phoneDigits = PhoneDigitsUi(carrierName = "SwiftX", rejected = false),
            )
        )
    }
}

@Preview
@Composable
private fun Preview_DetailContent_Handoff() {
    ShipTheme {
        DetailContent(
            DetailUiState(
                loaded = true,
                name = "Light bulbs",
                carrierName = "Amazon",
                carrierLabel = "Amazon via Amazon Logistics",
                secondary = SecondaryNumberUi("Amazon Logistics", "TBA335777783614"),
                accentHex = "#146EB4",
                headline = "Arriving today",
                windowLabel = "Estimated delivery",
                windowText = "Fri, Oct 23 · 12:45 – 4:45 PM",
                locationText = "Vista, US",
                trackingNumber = "112-0087174-7649828",
                timeline =
                    listOf(
                        TimelineStepUi("Label created", "Wed, Oct 21", StepState.DONE),
                        TimelineStepUi(
                            "Shipped",
                            "Thu, Oct 22",
                            StepState.DONE,
                            listOf(ScanUi("Departed San Bernardino, CA · Thu, Oct 22", null)),
                        ),
                        TimelineStepUi(
                            "In transit",
                            "Fri, Oct 23",
                            StepState.DONE,
                            listOf(
                                ScanUi("Arrived Vista, US · Fri, Oct 23", null),
                                ScanUi("Processed Vista, US · Fri, Oct 23", "Amazon Logistics"),
                            ),
                        ),
                        TimelineStepUi(
                            "Out for delivery",
                            "Fri, Oct 23 · latest update",
                            StepState.CURRENT,
                            listOf(
                                ScanUi(
                                    "Out for delivery, Vista, US · Fri, Oct 23",
                                    "Amazon Logistics",
                                )
                            ),
                        ),
                        TimelineStepUi("Delivered", null, StepState.TODO),
                    ),
                webCarrierName = "Amazon",
            )
        )
    }
}

@Preview
@Composable
private fun Preview_DetailContent_Delayed() {
    ShipTheme {
        DetailContent(
            DetailUiState(
                loaded = true,
                name = "Boots",
                carrierName = "UPS",
                carrierLabel = "UPS",
                accentHex = "#5A3A22",
                // The delay does NOT displace the ETA headline — that is the point of the state.
                headline = "Arrives tomorrow",
                windowLabel = "Estimated delivery",
                windowText = "Sat, Aug 29 · 2:00 – 6:00 PM",
                delayNote = "Due to weather, your package is delayed by one business day.",
                locationText = "Houston, TX",
                trackingNumber = "1ZX9Y8Z70311111111",
                timeline =
                    listOf(
                        TimelineStepUi("Label created", "Tue, Aug 25", StepState.DONE),
                        TimelineStepUi("Shipped", "Tue, Aug 25", StepState.DONE),
                        TimelineStepUi(
                            "In transit",
                            "Fri, Aug 28 · latest update",
                            StepState.CURRENT,
                        ),
                        TimelineStepUi("Out for delivery", null, StepState.TODO),
                        TimelineStepUi("Delivered", null, StepState.TODO),
                    ),
            )
        )
    }
}

@Preview
@Composable
private fun Preview_DetailContent_Refreshing() {
    ShipTheme {
        DetailContent(
            DetailUiState(
                loaded = true,
                name = "Trail running shoes",
                carrierName = "FedEx",
                carrierLabel = "FedEx",
                accentHex = "#5A1B9A",
                headline = "Arriving today",
                windowLabel = "Estimated delivery",
                windowText = "Fri, Jul 11 · by 9:00 PM",
                locationText = "On vehicle for delivery",
                trackingNumber = "FX 8823 0199 4422",
                refreshing = true,
                timeline =
                    listOf(
                        TimelineStepUi("Label created", "Tue, Jul 8", StepState.DONE),
                        TimelineStepUi("Shipped", "Wed, Jul 9", StepState.DONE),
                        TimelineStepUi("In transit", "Thu, Jul 10", StepState.DONE),
                        TimelineStepUi(
                            "Out for delivery",
                            "Fri, Jul 11 · latest update",
                            StepState.CURRENT,
                        ),
                        TimelineStepUi("Delivered", null, StepState.TODO),
                    ),
            )
        )
    }
}

@Preview
@Composable
private fun Preview_DetailContent_Delivered() {
    ShipTheme {
        DetailContent(
            DetailUiState(
                loaded = true,
                name = "Oat-blend coffee beans",
                carrierName = "USPS",
                carrierLabel = "USPS",
                accentHex = "#1E3A8F",
                headline = "Delivered",
                windowLabel = "Delivered",
                windowText = "Wed, Jul 9 · 2:14 PM",
                locationText = "Front porch",
                trackingNumber = "9400 1118 9922 3197 4284",
                timeline =
                    listOf(
                        TimelineStepUi("Label created", "Sat, Jul 5", StepState.DONE),
                        TimelineStepUi("Shipped", "Sun, Jul 6", StepState.DONE),
                        TimelineStepUi("In transit", "Mon, Jul 7", StepState.DONE),
                        TimelineStepUi("Out for delivery", "Wed, Jul 9", StepState.DONE),
                        TimelineStepUi("Delivered", "Wed, Jul 9 · 2:14 PM", StepState.DONE),
                    ),
            )
        )
    }
}
