package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.VirtualButtonId
import com.example.data.VirtualButtonLayout
import kotlin.math.roundToInt

/**
 * True multi-touch virtual keypad overlay supporting independent simultaneous pointer presses
 * (e.g. holding D-Pad Left/Right while pressing A / OK / FIRE).
 */
@Composable
fun VirtualControllerOverlay(
    buttons: List<VirtualButtonLayout>,
    globalOpacity: Float,
    globalScale: Float,
    onKeyDown: (Int) -> Unit,
    onKeyUp: (Int) -> Unit,
    onPauseRequested: () -> Unit,
    modifier: Modifier = Modifier
) {
    // Keep controller coordinates strictly LTR regardless of Arabic RTL app locale
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        BoxWithConstraints(modifier = modifier.fillMaxSize()) {
            val widthPx = constraints.maxWidth.toFloat().coerceAtLeast(1f)
            val heightPx = constraints.maxHeight.toFloat().coerceAtLeast(1f)
            val pressedState = remember { mutableStateMapOf<VirtualButtonId, Boolean>() }

            // Multi-touch pointer tracking across the overlay bounds
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(buttons, globalScale, widthPx, heightPx) {
                        val activePointerMap = hashMapOf<Long, VirtualButtonId>()
                        awaitPointerEventScope {
                            while (true) {
                                val event = awaitPointerEvent()
                                for (change in event.changes) {
                                    val pid = change.id.value
                                    if (change.pressed) {
                                        val hit = hitTestButton(
                                            x = change.position.x,
                                            y = change.position.y,
                                            widthPx = widthPx,
                                            heightPx = heightPx,
                                            buttons = buttons,
                                            globalScale = globalScale,
                                            density = density
                                        )
                                        val prev = activePointerMap[pid]
                                        if (prev != hit) {
                                            if (prev != null) {
                                                activePointerMap.remove(pid)
                                                if (!activePointerMap.containsValue(prev)) {
                                                    pressedState[prev] = false
                                                    if (prev != VirtualButtonId.PAUSE) onKeyUp(prev.j2meKeyCode)
                                                }
                                            }
                                            if (hit != null) {
                                                activePointerMap[pid] = hit
                                                if (pressedState[hit] != true) {
                                                    pressedState[hit] = true
                                                    if (hit == VirtualButtonId.PAUSE) onPauseRequested()
                                                    else onKeyDown(hit.j2meKeyCode)
                                                }
                                            }
                                        }
                                        if (hit != null) change.consume()
                                    } else {
                                        val prev = activePointerMap.remove(pid)
                                        if (prev != null && !activePointerMap.containsValue(prev)) {
                                            pressedState[prev] = false
                                            if (prev != VirtualButtonId.PAUSE) onKeyUp(prev.j2meKeyCode)
                                        }
                                    }
                                }
                            }
                        }
                    }
            ) {
                for (btn in buttons) {
                    if (!btn.visible) continue
                    val isPill = btn.buttonId in setOf(
                        VirtualButtonId.L, VirtualButtonId.R,
                        VirtualButtonId.SELECT, VirtualButtonId.START,
                        VirtualButtonId.MENU, VirtualButtonId.BACK,
                        VirtualButtonId.PAUSE
                    )
                    val baseW = if (isPill) 62f else 52f
                    val baseH = if (isPill) 32f else 52f
                    val wDp = (baseW * btn.scale * globalScale).dp
                    val hDp = (baseH * btn.scale * globalScale).dp
                    val isPressed = pressedState[btn.buttonId] == true
                    val btnColor = Color(btn.colorHex)
                    val shape = if (isPill) RoundedCornerShape(10.dp) else CircleShape
                    val effAlpha = (btn.alpha * globalOpacity).coerceIn(0.15f, 1f)

                    Box(
                        modifier = Modifier
                            .offset {
                                val wPx = wDp.toPx()
                                val hPx = hDp.toPx()
                                IntOffset(
                                    x = (btn.xFraction * widthPx - wPx / 2f).roundToInt(),
                                    y = (btn.yFraction * heightPx - hPx / 2f).roundToInt()
                                )
                            }
                            .size(wDp, hDp)
                            .alpha(if (isPressed) 1f else effAlpha)
                            .clip(shape)
                            .background(
                                if (isPressed) btnColor.copy(alpha = 0.55f)
                                else Color(0xAA0C061B)
                            )
                            .border(
                                width = if (isPressed) 2.2.dp else 1.4.dp,
                                color = if (isPressed) Color.White else btnColor,
                                shape = shape
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = btn.buttonId.defaultLabel,
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                            fontSize = if (isPill) 11.sp else 14.sp
                        )
                    }
                }
            }
        }
    }
}

private fun hitTestButton(
    x: Float,
    y: Float,
    widthPx: Float,
    heightPx: Float,
    buttons: List<VirtualButtonLayout>,
    globalScale: Float,
    density: Float
): VirtualButtonId? {
    for (btn in buttons.asReversed()) {
        if (!btn.visible) continue
        val isPill = btn.buttonId in setOf(
            VirtualButtonId.L, VirtualButtonId.R,
            VirtualButtonId.SELECT, VirtualButtonId.START,
            VirtualButtonId.MENU, VirtualButtonId.BACK,
            VirtualButtonId.PAUSE
        )
        val halfW = ((if (isPill) 34f else 29f) * btn.scale * globalScale) * density
        val halfH = ((if (isPill) 20f else 29f) * btn.scale * globalScale) * density
        val cx = btn.xFraction * widthPx
        val cy = btn.yFraction * heightPx
        if (x in (cx - halfW)..(cx + halfW) && y in (cy - halfH)..(cy + halfH)) {
            return btn.buttonId
        }
    }
    return null
}
