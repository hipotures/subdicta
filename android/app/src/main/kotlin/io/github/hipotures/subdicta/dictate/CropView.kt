package io.github.hipotures.subdicta.dictate

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import io.github.hipotures.subdicta.ui.SharpButton
import themechanics.compose.Tm
import themechanics.compose.TmDimens
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Cutting out a part of the screenshot: a frame over the image; drag a
 * corner or an edge to resize it, drag inside to move it. [presets] set the
 * frame in one tap. Rectangles are in the bitmap's pixels.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CropView(
    bitmap: Bitmap,
    start: android.graphics.Rect,
    presets: List<Pair<String, android.graphics.Rect>>,
    onDone: (android.graphics.Rect) -> Unit,
    onCancel: () -> Unit,
) {
    val c = Tm.colors
    val image = remember(bitmap) { bitmap.asImageBitmap() }
    val bounds = Rect(0f, 0f, bitmap.width.toFloat(), bitmap.height.toFloat())
    var frame by remember { mutableStateOf(start.toCompose()) }

    Column(
        Modifier.fillMaxSize().background(c.canvas).statusBarsPadding().navigationBarsPadding().padding(TmDimens.space3),
        verticalArrangement = Arrangement.spacedBy(TmDimens.space2),
    ) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(TmDimens.space2)) {
            for ((label, r) in presets) SharpButton(label, { frame = r.toCompose() })
        }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val boxW = constraints.maxWidth.toFloat()
            val boxH = constraints.maxHeight.toFloat()
            val scale = minOf(boxW / bitmap.width, boxH / bitmap.height)
            val origin = Offset((boxW - bitmap.width * scale) / 2, (boxH - bitmap.height * scale) / 2)
            Canvas(
                Modifier.fillMaxSize().pointerInput(scale) {
                    val reach = 28.dp.toPx() / scale
                    var grab: Grab? = null
                    detectDragGestures(
                        onDragStart = { p -> grab = Grab.at(frame, (p - origin) / scale, reach) },
                        onDragEnd = { grab = null },
                        onDragCancel = { grab = null },
                    ) { change, drag ->
                        val g = grab ?: return@detectDragGestures
                        change.consume()
                        frame = g.apply(frame, drag / scale, bounds, MIN_SIDE)
                    }
                },
            ) {
                drawImage(
                    image,
                    dstOffset = IntOffset(origin.x.roundToInt(), origin.y.roundToInt()),
                    dstSize = IntSize((bitmap.width * scale).roundToInt(), (bitmap.height * scale).roundToInt()),
                )
                val img = Rect(origin, Size(bitmap.width * scale, bitmap.height * scale))
                val f = Rect(origin + frame.topLeft * scale, frame.size * scale)
                val dim = Color.Black.copy(alpha = 0.6f)
                drawRect(dim, img.topLeft, Size(img.width, f.top - img.top))
                drawRect(dim, Offset(img.left, f.bottom), Size(img.width, img.bottom - f.bottom))
                drawRect(dim, Offset(img.left, f.top), Size(f.left - img.left, f.height))
                drawRect(dim, Offset(f.right, f.top), Size(img.right - f.right, f.height))
                drawRect(c.accent, f.topLeft, f.size, style = Stroke(2.dp.toPx()))
                val h = 14.dp.toPx()
                for (p in listOf(f.topLeft, f.topRight, f.bottomLeft, f.bottomRight)) {
                    drawRect(c.accent, p - Offset(h / 2, h / 2), Size(h, h))
                }
            }
        }
        Text(
            "${frame.width.roundToInt()} × ${frame.height.roundToInt()} px",
            style = MaterialTheme.typography.bodySmall, color = c.text2,
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(TmDimens.space2)) {
            Spacer(Modifier.weight(1f))
            SharpButton("Cancel", onCancel)
            SharpButton("Done", { onDone(frame.toAndroid()) }, primary = true)
        }
    }
}

private const val MIN_SIDE = 48f

private fun android.graphics.Rect.toCompose() = Rect(left.toFloat(), top.toFloat(), right.toFloat(), bottom.toFloat())

private fun Rect.toAndroid() = android.graphics.Rect(left.roundToInt(), top.roundToInt(), right.roundToInt(), bottom.roundToInt())

/** Which sides a drag moves; all four = the whole frame. */
private class Grab(val left: Boolean, val top: Boolean, val right: Boolean, val bottom: Boolean) {
    fun apply(r: Rect, d: Offset, bounds: Rect, min: Float): Rect {
        if (left && top && right && bottom) {
            val dx = d.x.coerceIn(bounds.left - r.left, bounds.right - r.right)
            val dy = d.y.coerceIn(bounds.top - r.top, bounds.bottom - r.bottom)
            return r.translate(dx, dy)
        }
        return Rect(
            if (left) (r.left + d.x).coerceIn(bounds.left, r.right - min) else r.left,
            if (top) (r.top + d.y).coerceIn(bounds.top, r.bottom - min) else r.top,
            if (right) (r.right + d.x).coerceIn(r.left + min, bounds.right) else r.right,
            if (bottom) (r.bottom + d.y).coerceIn(r.top + min, bounds.bottom) else r.bottom,
        )
    }

    companion object {
        /** The sides near [p] (corners first), the whole frame inside it, or nothing. */
        fun at(r: Rect, p: Offset, reach: Float): Grab? {
            val inX = p.x in r.left - reach..r.right + reach
            val inY = p.y in r.top - reach..r.bottom + reach
            if (!inX || !inY) return null
            val l = abs(p.x - r.left) < reach
            val t = abs(p.y - r.top) < reach
            val rr = abs(p.x - r.right) < reach && !l
            val b = abs(p.y - r.bottom) < reach && !t
            if (l || t || rr || b) return Grab(l, t, rr, b)
            return if (r.contains(p)) Grab(true, true, true, true) else null
        }
    }
}
