package com.armageddon.yonetici.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.unit.Dp
import androidx.compose.foundation.layout.Spacer
import kotlin.math.abs
import kotlin.random.Random

private fun DrawScope.poly(s: Float, ox: Float, oy: Float, vararg p: Float) = Path().apply {
    moveTo(ox + p[0] * s, oy + p[1] * s)
    for (i in 2 until p.size step 2) lineTo(ox + p[i] * s, oy + p[i + 1] * s)
    close()
}

/** Logodaki kesik "A": açık sol bacak, koyu sağ yüz, iki yüzlü orta çizgi. */
fun DrawScope.logoA(ox: Float, oy: Float, side: Float) {
    val s = side / 205f
    fun v(top: Color, bottom: Color) = Brush.verticalGradient(listOf(top, bottom), oy, oy + side)
    drawPath(poly(s, ox, oy, 114f, 0f, 114f, 80f, 52f, 180f, 0f, 205f), v(Color(0xFF7CC0FF), Color(0xFF2E86FF)))
    drawPath(poly(s, ox, oy, 114f, 0f, 150f, 66f, 128f, 120f, 114f, 80f), v(Color(0xFF2F8BFF), Color(0xFF0644C8)))
    drawPath(poly(s, ox, oy, 104f, 133f, 176f, 116f, 80f, 169f), Color(0xFF5AAEFF))
    drawPath(poly(s, ox, oy, 176f, 116f, 200f, 167f, 80f, 169f), Color(0xFF1268F2))
}

@Composable
fun Logo(size: Dp, modifier: Modifier = Modifier) = Canvas(modifier.size(size)) { logoA(0f, 0f, this.size.minDimension) }

@Composable
fun BadgeLogo(size: Dp) = Canvas(Modifier.size(size)) {
    val w = this.size.width
    val tri = Path().apply { moveTo(w * .5f, w * .04f); lineTo(w * .97f, w * .92f); lineTo(w * .03f, w * .92f); close() }
    val round = PathEffect.cornerPathEffect(w * .09f)
    val paint = androidx.compose.ui.graphics.Paint().apply { color = Color(0xFF080B14); pathEffect = round }
    val edge = androidx.compose.ui.graphics.Paint().apply {
        style = androidx.compose.ui.graphics.PaintingStyle.Stroke; strokeWidth = w * .012f; pathEffect = round
        shader = androidx.compose.ui.graphics.LinearGradientShader(Offset(w * .5f, 0f), Offset(w * .5f, w), listOf(Color(0xFF8CC8FF), Color(0xFF12305F)))
    }
    drawContext.canvas.drawPath(tri, paint); drawContext.canvas.drawPath(tri, edge)
    logoA(w * .26f, w * .3f, w * .5f)
}

private fun ridge(seed: Int, base: FloatArray, rough: Float): FloatArray {
    // Orta nokta kaydırma: her adımda ayrıntı ekleyerek doğal sırt çizgisi üretir.
    var pts = base
    var r = rough
    val rnd = Random(seed)
    repeat(5) {
        val n = FloatArray(pts.size * 2 - 1)
        for (i in pts.indices) n[i * 2] = pts[i]
        for (i in 1 until n.size step 2) n[i] = (n[i - 1] + n[i + 1]) / 2 + (rnd.nextFloat() - .5f) * r
        pts = n; r *= .56f
    }
    return pts
}

/** Gece dağları. Noktalarda 0 üst, 1 alt demektir. */
@Composable
fun Mountains(modifier: Modifier, far: FloatArray, near: FloatArray, glowX: Float, glowY: Float) {
    val dark = ak.dark
    val f = remember(far) { ridge(7, far, .07f) }
    val n = remember(near) { ridge(21, near, .085f) }
    val bg = ak.bg
    Spacer(modifier.drawWithCache {
        val w = size.width; val h = size.height
        fun line(p: FloatArray) = Path().apply { p.forEachIndexed { i, y -> val x = w * i / (p.size - 1); if (i == 0) moveTo(x, y * h) else lineTo(x, y * h) } }
        fun fill(p: FloatArray) = line(p).apply { lineTo(w, h); lineTo(0f, h); close() }
        // Tepelerden inen yamaçlar: sol yüz ışıklı, sağ yüz gölgeli. Sırtın içinde kalacak biçimde kırpılır.
        fun slopes(p: FloatArray, side: Float, len: Float, seed: Int) = Path().apply {
            val rnd = Random(seed)
            for (i in 3 until p.size - 3 step 3) {
                val top = p[i] < p[i - 2] || p[i] < p[i + 2]
                if (!top) continue
                val x = w * i / (p.size - 1); val y = p[i] * h; val l = len * h * (.5f + rnd.nextFloat())
                val k = side * (.35f + rnd.nextFloat() * .3f)
                moveTo(x, y); lineTo(x + l * k * .5f, y + l * .34f); lineTo(x + l * k * .7f, y + l * .62f); lineTo(x + l * k * 1.1f, y + l); lineTo(x + l * k * .4f, y + l * .58f); lineTo(x + l * k * .12f, y + l * .3f); close()
            }
        }
        val deep = if (dark) Color(0xFF0B2B73) else Color(0xFFA9CBFF)
        val sky = Brush.verticalGradient(0f to bg, .35f to androidx.compose.ui.graphics.lerp(bg, deep, .35f), 1f to deep, startY = 0f, endY = h * .85f)
        val g = if (dark) Color(0xFF3B86FF) else Color.White
        val glow = Brush.radialGradient(0f to g.copy(alpha = .62f), .35f to g.copy(alpha = .3f), .7f to g.copy(alpha = .08f), 1f to g.copy(alpha = 0f), center = Offset(w * glowX, h * glowY), radius = w * .55f)
        val farB = Brush.verticalGradient(if (dark) listOf(Color(0xFF14306E), Color(0xFF081127)) else listOf(Color(0xFF86ADEB), Color(0xFFC4D9F8)), h * .2f, h)
        val nearB = Brush.verticalGradient(if (dark) listOf(Color(0xFF0C1732), Color(0xFF04070F)) else listOf(Color(0xFF4877C2), Color(0xFFA9C6EF)), h * .2f, h)
        val rim = if (dark) Color(0xFF6AAEFF) else Color.White
        val fp = fill(f); val np = fill(n); val nl = line(n); val fl = line(f)
        val lit = slopes(n, -1f, .24f, 5); val shade = slopes(n, 1f, .3f, 11)
        val fade = Brush.verticalGradient(listOf(bg.copy(alpha = 0f), bg), h * .6f, h)
        val left = Brush.horizontalGradient(listOf(bg, bg.copy(alpha = 0f)), 0f, w * .5f)
        val px = density
        onDrawBehind {
            clipRect {
                drawRect(sky); drawRect(glow)
                drawPath(fp, farB); drawPath(fl, rim.copy(alpha = .35f), style = Stroke(px))
                drawPath(np, nearB)
                clipPath(np) { drawPath(shade, Color.Black.copy(alpha = if (dark) .45f else .1f)); drawPath(lit, rim.copy(alpha = if (dark) .13f else .25f)) }
                drawPath(nl, rim.copy(alpha = .14f), style = Stroke(5 * px)); drawPath(nl, rim.copy(alpha = .6f), style = Stroke(px))
                drawRect(fade)
                if (glowX > .6f) drawRect(left)
            }
        }
    })
}

val HomeFar = floatArrayOf(.9f, .86f, .8f, .7f, .56f, .62f, .5f, .4f, .44f)
val HomeNear = floatArrayOf(1f, 1f, .96f, .86f, .6f, .46f, .64f, .6f, .36f)
val AboutFar = floatArrayOf(.52f, .44f, .56f, .66f, .7f, .62f, .5f, .52f, .4f)
val AboutNear = floatArrayOf(.5f, .32f, .48f, .72f, .84f, .8f, .62f, .56f, .38f)

/** Seri verisini yumuşatılmış alan grafiğine çevirir. xs 0..1 konumlardır. */
@Composable
fun AreaChart(xs: List<Float>, ys: List<Float>, modifier: Modifier) {
    val c = ak
    Spacer(modifier.drawWithCache {
        val w = size.width; val h = size.height
        val pts = xs.zip(ys).map { (x, y) -> Offset(x * w, h - y.coerceIn(0f, 1f) * h) }
        val line = Path().apply {
            pts.forEachIndexed { i, p ->
                if (i == 0) moveTo(p.x, p.y) else { val q = pts[i - 1]; val m = (q.x + p.x) / 2; cubicTo(m, q.y, m, p.y, p.x, p.y) }
            }
        }
        val area = Path().apply { if (pts.isNotEmpty()) { addPath(line); lineTo(pts.last().x, h); lineTo(pts.first().x, h); close() } }
        val fill = Brush.verticalGradient(listOf(c.blue.copy(alpha = .75f), c.blue.copy(alpha = .08f)))
        onDrawBehind {
            for (y in listOf(0f, h / 2, h)) drawLine(c.line, Offset(0f, y), Offset(w, y), 1.dp.toPx())
            if (pts.size > 1) { drawPath(area, fill); drawPath(line, c.blueText, style = Stroke(2.dp.toPx())) }
            pts.lastOrNull()?.let { drawCircle(c.blueText, 4.dp.toPx(), it) }
        }
    })
}

private val Int.dp get() = Dp(toFloat())

/** parts: toplamın payı ve rengi. */
@Composable
fun Donut(parts: List<Pair<Float, Color>>, modifier: Modifier) {
    val track = ak.track
    Canvas(modifier.aspectRatio(1f)) {
        val t = size.width * .125f
        val o = Offset(t / 2, t / 2); val s = Size(size.width - t, size.width - t)
        drawArc(track, 0f, 360f, false, o, s, style = Stroke(t))
        var a = -90f
        parts.forEach { (p, c) ->
            val sweep = p * 360f
            if (abs(sweep) > .8f) drawArc(c, a + .6f, sweep - 1.2f, false, o, s, style = Stroke(t))
            a += sweep
        }
    }
}
