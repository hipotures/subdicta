package io.github.hipotures.subdicta.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import themechanics.compose.Tm
import themechanics.compose.TmDimens
import themechanics.compose.tmHardShadow

// The Mechanics components, the same as b-ring's ui/Components.kt (keep them
// in sync); only the ones this app uses, plus SwitchRow / CheckRow.

/** Controls and badges: 2 dp radius. Regions and panels are square. */
val ControlShape = RoundedCornerShape(TmDimens.radiusControl)

/** Level 3 separator: rows inside a list or panel. */
@Composable
fun RowDivider() = HorizontalDivider(thickness = TmDimens.bw3, color = Tm.colors.line3)

/**
 * Level 2 panel: 1 dp `line2` frame, `head2` header band with a 1 dp rule,
 * `surface` body. [trailing] holds a small status plate or a quiet action.
 */
@Composable
fun Panel(
    modifier: Modifier = Modifier,
    title: String? = null,
    trailing: @Composable RowScope.() -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    val c = Tm.colors
    Column(
        modifier
            .fillMaxWidth()
            .border(TmDimens.bw2, c.line2, RectangleShape)
            .background(c.surface),
    ) {
        if (title != null) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(c.head2)
                    .heightIn(min = TmDimens.toolbarH)
                    .padding(horizontal = TmDimens.panelPad, vertical = TmDimens.space1),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(TmDimens.space2),
            ) {
                Text(title, style = MaterialTheme.typography.titleMedium, color = c.text, modifier = Modifier.weight(1f))
                trailing()
            }
            HorizontalDivider(thickness = TmDimens.bw2, color = c.line2)
        }
        Column(
            Modifier.padding(TmDimens.panelPad),
            verticalArrangement = Arrangement.spacedBy(TmDimens.gapPanel),
            content = content,
        )
    }
}

/**
 * Level 3 group nested in a panel: 1 dp `line3` frame and a `sunken` band
 * with an eyebrow label, never stronger than the panel header above it.
 */
@Composable
fun Group(
    modifier: Modifier = Modifier,
    title: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val c = Tm.colors
    Column(modifier.fillMaxWidth().border(TmDimens.bw3, c.line3, RectangleShape)) {
        if (title != null) {
            Text(
                title.uppercase(),
                style = Tm.text.eyebrow,
                color = c.text2,
                modifier = Modifier
                    .fillMaxWidth()
                    .background(c.sunken)
                    .padding(horizontal = TmDimens.cellPadX, vertical = TmDimens.space1_5),
            )
            HorizontalDivider(thickness = TmDimens.bw3, color = c.line3)
        }
        Column(content = content)
    }
}

/**
 * A control: 2 dp `ink` frame, 2 dp radius, `surface` fill; [primary] is
 * filled with `accent`. Visually 40 dp tall, 48 dp touch target.
 */
@Composable
fun SharpButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    primary: Boolean = false,
    danger: Boolean = false,
) {
    val c = Tm.colors
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val focused by interaction.collectIsFocusedAsState()
    val (fill, frame, fg) = when {
        !enabled -> Triple(c.sunken, c.lineDisabled, c.textDisabled)
        primary && danger -> Triple(c.danger, c.ink, c.textInverse)
        primary -> Triple(if (pressed) c.accentPress else c.accent, c.ink, c.accentText)
        else -> Triple(if (pressed) c.press else c.surface, c.ink, if (danger) c.danger else c.text)
    }
    Box(
        modifier
            .minimumInteractiveComponentSize()
            .then(if (focused && enabled) Modifier.tmHardShadow(c.focus, TmDimens.focusLift) else Modifier)
            .border(TmDimens.bwControl, frame, ControlShape)
            .background(fill, ControlShape)
            .clickable(interaction, indication = null, enabled = enabled, onClick = onClick)
            .heightIn(min = TmDimens.controlLg)
            .padding(horizontal = TmDimens.controlPadXLg),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = MaterialTheme.typography.labelLarge, color = fg, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/**
 * One-of-N choice: 2 dp ink frame, 1 dp ink dividers, the chosen cell in
 * the selection fill. Weight never changes, so nothing shifts.
 */
@Composable
fun <T> Segmented(
    options: List<T>,
    selected: T,
    onSelect: (T) -> Unit,
    label: (T) -> String,
    modifier: Modifier = Modifier,
) {
    val c = Tm.colors
    Row(
        modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .border(TmDimens.bwControl, c.ink, ControlShape)
            .padding(TmDimens.bwControl),
    ) {
        options.forEachIndexed { i, o ->
            if (i > 0) VerticalDivider(thickness = TmDimens.bw2, color = c.ink)
            Column(
                Modifier
                    .weight(1f)
                    .background(if (o == selected) c.selectBg else c.surface)
                    .clickable { onSelect(o) }
                    .heightIn(min = TmDimens.controlLg)
                    .padding(horizontal = TmDimens.space1, vertical = TmDimens.space1_5),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text(label(o), style = MaterialTheme.typography.labelLarge, color = c.text, maxLines = 1)
            }
        }
    }
}

/** A setting with an on/off switch; [hint] is a quiet second line. */
@Composable
fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit, hint: String? = null) {
    Row(
        Modifier.fillMaxWidth().clickable { onChange(!checked) }.heightIn(min = TmDimens.rowComfortable),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = TmDimens.space3)) {
            Text(label, style = MaterialTheme.typography.bodyLarge, color = Tm.colors.text)
            if (hint != null) Text(hint, style = MaterialTheme.typography.bodySmall, color = Tm.colors.text2)
        }
        TmSwitch(checked)
    }
}

/** A setting picked among several: a checkbox and a label. */
@Composable
fun CheckRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable { onChange(!checked) }.heightIn(min = TmDimens.rowComfortable),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TmCheck(checked)
        Spacer(Modifier.width(TmDimens.space3))
        Text(label, style = MaterialTheme.typography.bodyLarge, color = Tm.colors.text)
    }
}

/** Switch: 2 dp ink frame, square knob; on = accent track, knob at the end. The row handles the click. */
@Composable
private fun TmSwitch(on: Boolean) {
    val c = Tm.colors
    Box(
        Modifier
            .size(TmDimens.switchW + 8.dp, TmDimens.switchH + 4.dp)
            .border(TmDimens.bwControl, c.ink, ControlShape)
            .background(if (on) c.accent else c.sunken, ControlShape)
            .padding(TmDimens.bwControl + 2.dp),
        contentAlignment = if (on) Alignment.CenterEnd else Alignment.CenterStart,
    ) {
        Box(Modifier.size(TmDimens.switchH - 4.dp).background(if (on) c.ink else c.text2, RoundedCornerShape(1.dp)))
    }
}

/** Checkbox: 18 dp, 2 dp ink frame; checked = accent fill with an ink tick. The row handles the click. */
@Composable
private fun TmCheck(on: Boolean) {
    val c = Tm.colors
    Box(
        Modifier
            .size(TmDimens.checkSize)
            .border(TmDimens.bwControl, c.ink, ControlShape)
            .background(if (on) c.accent else c.surface, ControlShape),
    ) {
        if (on) {
            Canvas(Modifier.size(TmDimens.checkSize)) {
                val w = size.width
                drawPath(
                    Path().apply { moveTo(w * 0.25f, w * 0.52f); lineTo(w * 0.43f, w * 0.7f); lineTo(w * 0.76f, w * 0.32f) },
                    c.ink, style = Stroke(w * 0.14f, cap = StrokeCap.Square, join = StrokeJoin.Miter),
                )
            }
        }
    }
}

/** Marker of a status plate: ✓ complete, dot active, triangle warning, ! error, ring pending. */
enum class PlateMark { COMPLETE, ACTIVE, WARNING, ERROR, PENDING }

/**
 * Standalone status (panel head): control height, `ink` frame, `surface`
 * fill; the state is carried by the drawn [mark].
 */
@Composable
fun StatusPlate(
    text: String,
    mark: PlateMark,
    modifier: Modifier = Modifier,
    small: Boolean = false,
    onClick: (() -> Unit)? = null,
) {
    val c = Tm.colors
    Row(
        modifier
            .then(if (onClick != null) Modifier.minimumInteractiveComponentSize() else Modifier)
            .border(TmDimens.bwControl, c.ink, ControlShape)
            .background(c.surface, ControlShape)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .heightIn(min = if (small) TmDimens.controlSm else TmDimens.controlMd)
            .padding(horizontal = if (small) TmDimens.controlPadXSm else TmDimens.controlPadXMd),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PlateMarkIcon(mark, if (small) 14.dp else TmDimens.iconMd)
        Spacer(Modifier.width(TmDimens.space2))
        Text(
            text,
            style = if (small) MaterialTheme.typography.labelMedium else MaterialTheme.typography.labelLarge,
            color = c.text,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun PlateMarkIcon(mark: PlateMark, size: Dp) {
    val c = Tm.colors
    val ground = c.surface
    Canvas(Modifier.size(size)) {
        val w = this.size.width
        val r = w / 2
        val sw = w * 0.12f
        when (mark) {
            PlateMark.COMPLETE -> {
                drawCircle(c.success, r)
                drawPath(
                    Path().apply { moveTo(w * 0.27f, w * 0.52f); lineTo(w * 0.44f, w * 0.68f); lineTo(w * 0.74f, w * 0.34f) },
                    ground, style = Stroke(w * 0.14f, cap = StrokeCap.Square, join = StrokeJoin.Miter),
                )
            }
            PlateMark.ACTIVE -> {
                drawCircle(c.info, r - sw / 2, style = Stroke(sw))
                drawCircle(c.info, r * 0.45f)
            }
            PlateMark.WARNING -> {
                drawCircle(c.warning, r - sw / 2, style = Stroke(sw))
                drawPath(
                    Path().apply { moveTo(r, w * 0.24f); lineTo(w * 0.76f, w * 0.7f); lineTo(w * 0.24f, w * 0.7f); close() },
                    c.warning,
                )
            }
            PlateMark.ERROR -> {
                drawCircle(c.danger, r)
                drawExclamation(ground, w)
            }
            PlateMark.PENDING -> drawCircle(c.text3, r - sw / 2, style = Stroke(sw))
        }
    }
}

/** "!" drawn as shapes, with a clear gap between stem and dot. */
private fun DrawScope.drawExclamation(color: Color, w: Float) {
    val sw = w * 0.15f
    drawRoundRect(color, Offset(w / 2 - sw / 2, w * 0.2f), Size(sw, w * 0.36f), CornerRadius(sw / 4))
    drawRect(color, Offset(w / 2 - sw / 2, w * 0.66f), Size(sw, sw))
}

/** An error message: danger text after a solid "!" mark. */
@Composable
fun ErrorLine(text: String) {
    Row(verticalAlignment = Alignment.Top) {
        Box(Modifier.padding(top = 3.dp)) { PlateMarkIcon(PlateMark.ERROR, 14.dp) }
        Spacer(Modifier.width(TmDimens.space2))
        Text(text, color = Tm.colors.danger, style = MaterialTheme.typography.bodyMedium)
    }
}

/** A confirmation message: normal text after a green "✓" mark. */
@Composable
fun InfoLine(text: String) {
    Row(verticalAlignment = Alignment.Top) {
        Box(Modifier.padding(top = 3.dp)) { PlateMarkIcon(PlateMark.COMPLETE, 14.dp) }
        Spacer(Modifier.width(TmDimens.space2))
        Text(text, color = Tm.colors.text, style = MaterialTheme.typography.bodyMedium)
    }
}

/** Text fields: `inset` well, `lineInput` frame, `ink` when focused (no accent ring). */
@Composable
fun tmFieldColors() = Tm.colors.let { c ->
    OutlinedTextFieldDefaults.colors(
        focusedContainerColor = c.inset,
        unfocusedContainerColor = c.inset,
        focusedBorderColor = c.ink,
        unfocusedBorderColor = c.lineInput,
        focusedLabelColor = c.text,
        unfocusedLabelColor = c.text2,
        cursorColor = c.text,
    )
}
