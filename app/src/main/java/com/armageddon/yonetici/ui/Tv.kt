package com.armageddon.yonetici.ui

import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.interaction.FocusInteraction
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.input.key.type
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** TV görünümü açık mı? */
val LocalTv = staticCompositionLocalOf { false }

val TvBlue = Color(0xFF1267E6)

/** Kumandanın nerede olduğunu gösterir: koyu mavi zemin ve beyaz çerçeve. */
object TvFocus : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode = Node(interactionSource)
    override fun equals(other: Any?) = other === this
    override fun hashCode() = 7

    private class Node(private val i: InteractionSource) : Modifier.Node(), DrawModifierNode {
        private var focused = false
        private var pressed = false
        override fun onAttach() {
            coroutineScope.launch {
                i.interactions.collect {
                    when (it) {
                        is FocusInteraction.Focus -> focused = true
                        is FocusInteraction.Unfocus -> focused = false
                        is PressInteraction.Press -> pressed = true
                        is PressInteraction.Release, is PressInteraction.Cancel -> pressed = false
                    }
                    invalidateDraw()
                }
            }
        }
        override fun ContentDrawScope.draw() {
            val w = 3.dp.toPx()
            val r = CornerRadius(if (size.width == size.height) size.height / 2 else 12.dp.toPx())
            if (focused) drawRoundRect(if (pressed) TvBlue else Color(0xFF14397F), cornerRadius = r)
            drawContent()
            if (focused) drawRoundRect(Color.White, Offset(w / 2, w / 2), Size(size.width - w, size.height - w), r, Stroke(w))
        }
    }
}

/** Hazır Material düğmeleri kendi odak rengini kullanır; onlara beyaz çerçeveyi bu ekler. */
fun Modifier.tvRing(shape: Shape = RoundedCornerShape(16.dp)) = composed {
    if (!LocalTv.current) return@composed this
    var on by remember { mutableStateOf(false) }
    onFocusChanged { on = it.hasFocus }.then(if (on) Modifier.border(3.dp, Color.White, shape) else Modifier)
}

/** Dokunulacak bir şeyi olmayan bölüm: kumandayla üstüne gelinebilsin ki sayfa yukarı kayabilsin. */
fun Modifier.tvStop() = composed { if (LocalTv.current) tvRing().focusable() else this }

/** Yazı gibi düz içerikte yukarı ve aşağı tuşları sayfayı kaydırır. */
fun Modifier.tvScroll(state: ScrollableState, step: Float = 420f) = composed {
    if (!LocalTv.current) return@composed this
    val scope = rememberCoroutineScope()
    val f = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(100); runCatching { f.requestFocus() } }
    focusRequester(f).onPreviewKeyEvent {
        val d = when (it.key) { Key.DirectionDown, Key.PageDown, Key.ChannelDown -> step; Key.DirectionUp, Key.PageUp, Key.ChannelUp -> -step; else -> 0f }
        val can = if (d > 0) state.canScrollForward else state.canScrollBackward
        if (d == 0f || !can) false else { if (it.type == KeyEventType.KeyDown) scope.launch { state.animateScrollBy(d) }; true }
    }.focusable()
}

/** Tek satırlık yazı kutusu yukarı ve aşağı tuşlarını yutmasın; kumandayla sonraki kutuya geçilsin. */
fun Modifier.tvEdit() = composed {
    if (!LocalTv.current) return@composed this
    val focus = LocalFocusManager.current
    onPreviewKeyEvent {
        val d = when (it.key) { Key.DirectionDown -> FocusDirection.Down; Key.DirectionUp -> FocusDirection.Up; else -> return@onPreviewKeyEvent false }
        if (it.type == KeyEventType.KeyDown) focus.moveFocus(d)
        true
    }
}

fun isOk(k: Key) = k == Key.DirectionCenter || k == Key.Enter || k == Key.NumPadEnter || k == Key.ButtonA
