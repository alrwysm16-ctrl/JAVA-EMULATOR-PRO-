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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.VirtualButtonId
import com.example.data.VirtualButtonLayout
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/**
 * True multi-touch virtual keypad overlay supporting:
 * - Simultaneous independent pointer presses (e.g. holding D-Pad + pressing A/OK/FIRE)
 * - Continuous held key repeat events without stuttering
 * - Viewport-clamped geometry so no button ever clips outside screen bounds
 * - Immediate key release on pointer up, cancel, or overlay disposal
 */
@Composable
fun VirtualControllerOverlay(
    buttons: List<VirtualButtonLayout>,
    globalOpacity: Float,
    globalScale: Float,
    onKeyDown: (Int) -> Unit,
    onKeyUp: (Int) -> Unit,
    onPauseRequested: () -> Unit,
    modifier: Modifier = Modifier,
    onKeyRepeat: (Int) -> Unit = {}
) {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        BoxWithConstraints(modifier = modifier.fillMaxSize()) {
            val widthPx = constraints.maxWidth.toFloat().coerceAtLeast(1f)
            val heightPx = constraints.maxHeight.toFloat().coerceAtLeast(1f)
            val densityVal = androidx.compose.ui.platform.LocalDensity.current.density
            // Auto-adapt scale so dense Nokia layouts never overlap or clip on narrow screens
            val fitScale = minOf(widthPx / (360f * densityVal), heightPx / (250f * densityVal))
                .coerceIn(0.76f, 1.18f)
            val effectiveGlobalScale = (globalScale * fitScale).coerceIn(0.55f, 1.5f)

            val pressedState = remember { mutableStateMapOf<VirtualButtonId, Boolean>() }
            val holdStartedAt = remember { mutableMapOf<VirtualButtonId, Long>() }

            // Continuous held key repeat ticker while any button remains held
            LaunchedEffect(Unit) {
                while (true) {
                    delay(110L)
                    val now = System.currentTimeMillis()
                    for ((btnId, isHeld) in pressedState.entries) {
                        if (isHeld && btnId != VirtualButtonId.PAUSE) {
                            val started = holdStartedAt[btnId] ?: now
                            if (now - started >= 280L) {
                                onKeyRepeat(btnId.j2meKeyCode)
                            }
                        }
                    }
                }
            }

            // Guarantee no stuck key if user exits player or swaps controller modes mid-hold
            DisposableEffect(buttons) {
                onDispose {
                    pressedState.entries.filter { it.value }.map { it.key }.forEach { id ->
                        pressedState[id] = false
                        holdStartedAt.remove(id)
                        if (id != VirtualButtonId.PAUSE) onKeyUp(id.j2meKeyCode)
                    }
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(buttons, effectiveGlobalScale, widthPx, heightPx) {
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
                                            effectiveScale = effectiveGlobalScale,
                                            density = density
                                        )
                                        val prev = activePointerMap[pid]
                                        if (prev != hit) {
                                            if (prev != null) {
                                                activePointerMap.remove(pid)
                                                if (!activePointerMap.containsValue(prev)) {
                                                    pressedState[prev] = false
                                                    holdStartedAt.remove(prev)
                                                    if (prev != VirtualButtonId.PAUSE) onKeyUp(prev.j2meKeyCode)
                                                }
                                            }
                                            if (hit != null) {
                                                activePointerMap[pid] = hit
                                                if (pressedState[hit] != true) {
                                                    pressedState[hit] = true
                                                    holdStartedAt[hit] = System.currentTimeMillis()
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
                                            holdStartedAt.remove(prev)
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
                    val isPill = isPillButton(btn.buttonId)
                    val baseW = if (isPill) 58f else 48f
                    val baseH = if (isPill) 30f else 48f
                    val wDp = (baseW * btn.scale * effectiveGlobalScale).dp
                    val hDp = (baseH * btn.scale * effectiveGlobalScale).dp
                    val isPressed = pressedState[btn.buttonId] == true
                    val btnColor = Color(btn.colorHex)
                    val shape = if (isPill) RoundedCornerShape(10.dp) else CircleShape
                    val effAlpha = (btn.alpha * globalOpacity).coerceIn(0.20f, 1f)

                    Box(
                        modifier = Modifier
                            .testTag("vbtn_${btn.buttonId.name.lowercase()}")
                            .offset {
                                val wPx = wDp.toPx()
                                val hPx = hDp.toPx()
                                val maxOffX = (widthPx - wPx).coerceAtLeast(0f)
                                val maxOffY = (heightPx - hPx).coerceAtLeast(0f)
                                IntOffset(
                                    x = (btn.xFraction * widthPx - wPx / 2f).coerceIn(0f, maxOffX).roundToInt(),
                                    y = (btn.yFraction * heightPx - hPx / 2f).coerceIn(0f, maxOffY).roundToInt()
                                )
                            }
                            .size(wDp, hDp)
                            .alpha(if (isPressed) 1f else effAlpha)
                            .clip(shape)
                            .background(
                                if (isPressed) btnColor.copy(alpha = 0.60f)
                                else Color(0xBB100824)
                            )
                            .border(
                                width = if (isPressed) 2.2.dp else 1.5.dp,
                                color = if (isPressed) Color.White else btnColor,
                                shape = shape
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = btn.buttonId.defaultLabel,
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                            fontSize = if (isPill) 10.sp else 13.sp,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}

private fun isPillButton(id: VirtualButtonId): Boolean = id in setOf(
    VirtualButtonId.L, VirtualButtonId.R,
    VirtualButtonId.SELECT, VirtualButtonId.START,
    VirtualButtonId.MENU, VirtualButtonId.BACK,
    VirtualButtonId.CALL, VirtualButtonId.PAUSE
)

private fun hitTestButton(
    x: Float,
    y: Float,
    widthPx: Float,
    heightPx: Float,
    buttons: List<VirtualButtonLayout>,
    effectiveScale: Float,
    density: Float
): VirtualButtonId? {
    for (btn in buttons.asReversed()) {
        if (!btn.visible) continue
        val isPill = isPillButton(btn.buttonId)
        val wPx = (if (isPill) 58f else 48f) * btn.scale * effectiveScale * density
        val hPx = (if (isPill) 30f else 48f) * btn.scale * effectiveScale * density
        val maxOffX = (widthPx - wPx).coerceAtLeast(0f)
        val maxOffY = (heightPx - hPx).coerceAtLeast(0f)
        val left = (btn.xFraction * widthPx - wPx / 2f).coerceIn(0f, maxOffX)
        val top = (btn.yFraction * heightPx - hPx / 2f).coerceIn(0f, maxOffY)
        val pad = 4f * density
        if (x in (left - pad)..(left + wPx + pad) && y in (top - pad)..(top + hPx + pad)) {
            return btn.buttonId
        }
    }
    return null
}
