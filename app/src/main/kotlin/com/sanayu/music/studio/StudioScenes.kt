package com.sanayu.music.studio

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.unit.dp
import com.sanayu.music.partner.heartShape
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

// Every scene is drawn, not a picture: nothing to download, no one else's work, sharp at any size.
// Heights are fractions of the page so the same scene fits a status and a post.

private fun DrawScope.at(x: Float, y: Float) = Offset(size.width * x, size.height * y)

private fun DrawScope.glow(color: Color, center: Offset, radius: Float) =
    drawCircle(Brush.radialGradient(listOf(color, color.copy(alpha = 0f)), center, radius), radius, center)

/** A rolling line of hills from [y] down to the foot of the page. */
private fun DrawScope.hills(color: Color, y: Float, rise: Float, phase: Float) {
    val path = Path().apply {
        moveTo(0f, size.height)
        val steps = 24
        for (i in 0..steps) {
            val x = i / steps.toFloat()
            lineTo(size.width * x, size.height * (y - rise * (0.6f * sin(x * 4.2f + phase) + 0.4f * sin(x * 9f + phase * 2.3f))))
        }
        lineTo(size.width, size.height)
        close()
    }
    drawPath(path, color)
}

private fun DrawScope.farBird(center: Offset, wing: Float, color: Color) {
    val path = Path().apply {
        moveTo(center.x - wing, center.y - wing * 0.25f)
        quadraticTo(center.x - wing * 0.45f, center.y - wing * 0.65f, center.x, center.y)
        quadraticTo(center.x + wing * 0.45f, center.y - wing * 0.65f, center.x + wing, center.y - wing * 0.25f)
    }
    drawPath(path, color, style = Stroke(1.8.dp.toPx(), cap = StrokeCap.Round))
}

/** Morning: the sun coming up behind the hills, and a cup of chai on the sill. */
internal fun DrawScope.sunrise() {
    drawRect(Brush.verticalGradient(0f to Color(0xFFFFE9C9), 0.42f to Color(0xFFFFCB94), 0.72f to Color(0xFFFF9E6D)))
    val sun = at(0.5f, 0.68f)
    glow(Color(0xB3FFF3D0), sun, size.width * 0.62f)
    drawCircle(Color(0xFFFFF2CF), size.width * 0.17f, sun)
    farBird(at(0.18f, 0.55f), 10.dp.toPx(), Color(0xFF8A4A32))
    farBird(at(0.27f, 0.52f), 7.dp.toPx(), Color(0xFF8A4A32))
    farBird(at(0.80f, 0.57f), 8.dp.toPx(), Color(0xFF8A4A32))
    hills(Color(0xFFE98A67), 0.735f, 0.030f, 0.4f)
    hills(Color(0xFFC96455), 0.80f, 0.026f, 2.2f)
    hills(Color(0xFF8E3F47), 0.875f, 0.016f, 4.1f)
    chai(Offset(size.width * 0.78f, size.height * 0.875f), 1f)
}

/** A clay cup of chai standing on [foot]. */
private fun DrawScope.chai(foot: Offset, scale: Float) {
    val w = 30.dp.toPx() * scale
    val h = 58.dp.toPx() * scale
    translate(foot.x, foot.y) {
        drawOval(Color(0x40300F14), Offset(-w * 1.1f, -h * 0.06f), Size(w * 2.2f, h * 0.16f))
        val cup = Path().apply {
            moveTo(-w, -h)
            cubicTo(-w * 0.92f, -h * 0.55f, -w * 0.72f, -h * 0.25f, -w * 0.62f, 0f)
            lineTo(w * 0.62f, 0f)
            cubicTo(w * 0.72f, -h * 0.25f, w * 0.92f, -h * 0.55f, w, -h)
            close()
        }
        drawPath(cup, Brush.horizontalGradient(listOf(Color(0xFFD97B4A), Color(0xFFA84E32)), -w, w))
        drawOval(Color(0xFFE99A66), Offset(-w, -h * 1.12f), Size(w * 2, h * 0.24f))
        drawOval(Color(0xFF9A5A33), Offset(-w * 0.84f, -h * 1.09f), Size(w * 1.68f, h * 0.17f))
        for (i in -1..1) {
            val x = i * w * 0.42f
            val steam = Path().apply {
                moveTo(x, -h * 1.12f)
                cubicTo(x - w * 0.35f, -h * 1.4f, x + w * 0.35f, -h * 1.6f, x, -h * (1.95f + 0.12f * (1 - i * i)))
            }
            drawPath(steam, Color.White.copy(alpha = 0.55f), style = Stroke(2.6.dp.toPx() * scale, cap = StrokeCap.Round))
        }
    }
}

/** Night: a full moon over sleeping houses, one window still lit. */
internal fun DrawScope.moonNight() {
    drawRect(Brush.verticalGradient(0f to Color(0xFF0C1236), 0.55f to Color(0xFF2B2C68), 1f to Color(0xFF6A4E86)))
    val random = Random(11)
    repeat(70) {
        val star = at(random.nextFloat(), random.nextFloat() * 0.66f)
        drawCircle(Color.White.copy(alpha = 0.25f + 0.6f * random.nextFloat()), (0.6f + 1.1f * random.nextFloat()).dp.toPx(), star)
    }
    val moon = at(0.73f, 0.15f)
    glow(Color(0x59FFF0C2), moon, size.width * 0.36f)
    drawCircle(Color(0xFFFFF1CC), size.width * 0.095f, moon)
    drawCircle(Color(0x1F9A7B4F), size.width * 0.022f, moon + Offset(-size.width * 0.03f, -size.width * 0.02f))
    drawCircle(Color(0x1F9A7B4F), size.width * 0.014f, moon + Offset(size.width * 0.035f, size.width * 0.03f))
    hills(Color(0xFF3A3570), 0.80f, 0.030f, 1.1f)
    hills(Color(0xFF231F4D), 0.86f, 0.018f, 3.0f)
    val night = Color(0xFF14122F)
    for ((x, w, h) in listOf(Triple(0.10f, 0.17f, 0.085f), Triple(0.30f, 0.13f, 0.060f), Triple(0.68f, 0.20f, 0.075f), Triple(0.90f, 0.14f, 0.095f))) {
        val left = size.width * (x - w / 2)
        val top = size.height * (0.93f - h)
        drawRect(night, Offset(left, top), Size(size.width * w, size.height - top))
        drawPath(Path().apply {
            moveTo(left - 6.dp.toPx(), top)
            lineTo(left + size.width * w / 2, top - 22.dp.toPx())
            lineTo(left + size.width * w + 6.dp.toPx(), top)
            close()
        }, night)
    }
    drawRect(night, at(0f, 0.93f), Size(size.width, size.height * 0.07f))
    val window = at(0.68f, 0.875f)
    glow(Color(0x66FFC76B), window, 34.dp.toPx())
    drawRoundRect(Color(0xFFFFD37E), window - Offset(8.dp.toPx(), 9.dp.toPx()), Size(16.dp.toPx(), 18.dp.toPx()), CornerRadius(2.dp.toPx()))
    drawLine(night, window - Offset(0f, 9.dp.toPx()), window + Offset(0f, 9.dp.toPx()), 1.6.dp.toPx())
    drawLine(night, window - Offset(8.dp.toPx(), 0f), window + Offset(8.dp.toPx(), 0f), 1.6.dp.toPx())
}

/** Rings of petals, the way they are drawn on a doorstep. */
private fun DrawScope.mandala(center: Offset, radius: Float, ink: Color) {
    val line = Stroke(1.5.dp.toPx(), cap = StrokeCap.Round)
    for ((ring, petals) in listOf(0.38f to 8, 0.68f to 12, 1f to 18)) {
        val outer = radius * ring
        val inner = outer * 0.62f
        val half = (PI / petals).toFloat() * 0.92f
        repeat(petals) { i ->
            val angle = (2 * PI * i / petals).toFloat()
            fun point(r: Float, a: Float) = center + Offset(cos(a) * r, sin(a) * r)
            val foot = point(inner, angle)
            val tip = point(outer, angle)
            val left = point((inner + outer) / 2, angle - half)
            val right = point((inner + outer) / 2, angle + half)
            drawPath(Path().apply {
                moveTo(foot.x, foot.y)
                quadraticTo(left.x, left.y, tip.x, tip.y)
                quadraticTo(right.x, right.y, foot.x, foot.y)
            }, ink, style = line)
            drawCircle(ink, 1.6.dp.toPx(), point(outer * 1.05f, angle + half))
        }
        drawCircle(ink, inner * 0.94f, center, style = line)
    }
    drawCircle(ink, radius * 0.09f, center)
}

/** Suvichar: a page from an old book, with rangoli at its head and foot. */
internal fun DrawScope.oldPaper() {
    drawRect(Brush.radialGradient(listOf(Color(0xFFFFF8E9), Color(0xFFF6E3C2)), center, size.height * 0.62f))
    val ink = Color(0xFFB5503A)
    mandala(Offset(size.width / 2, 0f), size.width * 0.34f, ink.copy(alpha = 0.55f))
    mandala(Offset(size.width / 2, size.height), size.width * 0.34f, ink.copy(alpha = 0.55f))
    for ((inset, width) in listOf(16f to 2.2f, 22f to 0.9f)) {
        val edge = inset.dp.toPx()
        drawRect(ink.copy(alpha = 0.75f), Offset(edge, edge), Size(size.width - edge * 2, size.height - edge * 2), style = Stroke(width.dp.toPx()))
    }
}

/** Shayari: velvet the colour of wine, seen through a window arch. */
internal fun DrawScope.velvet() {
    drawRect(Brush.radialGradient(listOf(Color(0xFF7A1A35), Color(0xFF2C0716)), at(0.5f, 0.42f), size.height * 0.66f))
    val gold = Color(0xFFE2B66B)
    for ((inset, width) in listOf(22f to 2f, 29f to 0.8f)) {
        val e = inset.dp.toPx()
        val shoulder = size.height * 0.20f + (inset - 22f).dp.toPx()
        val arch = Path().apply {
            moveTo(e, size.height - e)
            lineTo(e, shoulder)
            // Two scallops up each side to a point, like a jharokha.
            quadraticTo(e + size.width * 0.02f, shoulder - size.height * 0.055f, size.width * 0.22f, shoulder - size.height * 0.055f)
            quadraticTo(size.width * 0.25f, shoulder - size.height * 0.105f, size.width * 0.40f, shoulder - size.height * 0.110f)
            quadraticTo(size.width * 0.46f, shoulder - size.height * 0.115f, size.width * 0.5f, e + 10.dp.toPx())
            quadraticTo(size.width * 0.54f, shoulder - size.height * 0.115f, size.width * 0.60f, shoulder - size.height * 0.110f)
            quadraticTo(size.width * 0.75f, shoulder - size.height * 0.105f, size.width * 0.78f, shoulder - size.height * 0.055f)
            quadraticTo(size.width - e - size.width * 0.02f, shoulder - size.height * 0.055f, size.width - e, shoulder)
            lineTo(size.width - e, size.height - e)
            close()
        }
        drawPath(arch, gold.copy(alpha = if (width > 1f) 0.95f else 0.6f), style = Stroke(width.dp.toPx()))
    }
    val random = Random(5)
    repeat(16) { i ->
        val x = if (i % 2 == 0) random.nextFloat() * 0.34f else 1f - random.nextFloat() * 0.34f
        val petal = at(0.06f + x * 0.88f, 0.80f + random.nextFloat() * 0.13f)
        val r = (6f + 6f * random.nextFloat()).dp.toPx()
        translate(petal.x, petal.y) {
            rotate(random.nextFloat() * 360f, Offset.Zero) {
                drawOval(Color(0xFFD23C57).copy(alpha = 0.65f + 0.35f * random.nextFloat()), Offset(-r, -r * 0.62f), Size(r * 2, r * 1.24f))
                drawOval(Color(0x33FFFFFF), Offset(-r * 0.6f, -r * 0.5f), Size(r * 0.9f, r * 0.4f))
            }
        }
    }
}

private fun DrawScope.marigold(center: Offset, r: Float, color: Color) {
    drawCircle(color, r, center)
    repeat(9) { i ->
        val a = (2 * PI * i / 9).toFloat()
        drawCircle(color, r * 0.34f, center + Offset(cos(a) * r * 0.86f, sin(a) * r * 0.86f))
    }
    drawCircle(Color(0x33A33A00), r * 0.66f, center, style = Stroke(r * 0.13f))
    drawCircle(Color(0x40A33A00), r * 0.30f, center)
}

/** A festival: marigolds over the door and lamps along the step. */
internal fun DrawScope.toran() {
    drawRect(Brush.verticalGradient(0f to Color(0xFF8E1D45), 1f to Color(0xFF3A0B2E)))
    glow(Color(0x40FFB347), at(0.5f, 0.98f), size.width * 0.85f)
    val r = 9.dp.toPx()
    val tints = listOf(Color(0xFFFF9A1F), Color(0xFFFFC83A))
    val strings = 9
    repeat(strings) { i ->
        val x = size.width * (i + 0.5f) / strings
        val middle = 1f - kotlin.math.abs(i - (strings - 1) / 2f) / ((strings - 1) / 2f)
        val flowers = 6 - (middle * 4f).toInt()
        drawLine(Color(0xFF4E7A35), Offset(x, 0f), Offset(x, flowers * r * 2f), 1.4.dp.toPx())
        repeat(flowers) { j -> marigold(Offset(x, r * 2.4f + j * r * 1.95f), r, tints[(i + j) % 2]) }
        val tip = Offset(x, r * 2.4f + flowers * r * 1.95f)
        drawPath(Path().apply {
            moveTo(tip.x, tip.y - r * 0.8f)
            quadraticTo(tip.x - r, tip.y + r * 0.7f, tip.x, tip.y + r * 2.3f)
            quadraticTo(tip.x + r, tip.y + r * 0.7f, tip.x, tip.y - r * 0.8f)
        }, Color(0xFF5E9440))
    }
    repeat(11) { i -> marigold(Offset(size.width * i / 10f, r * 0.7f), r * 1.15f, tints[(i + 1) % 2]) }
    for ((x, s) in listOf(0.5f to 1.25f, 0.24f to 0.85f, 0.76f to 0.85f, 0.05f to 0.65f, 0.95f to 0.65f)) diya(at(x, 0.885f), s)
}

private fun DrawScope.diya(foot: Offset, scale: Float) {
    val w = 32.dp.toPx() * scale
    translate(foot.x, foot.y) {
        glow(Color(0x80FFC04D), Offset(0f, -w * 1.1f), w * 2.1f)
        drawPath(Path().apply {
            moveTo(-w, -w * 0.55f)
            quadraticTo(-w * 0.55f, w * 0.30f, 0f, w * 0.30f)
            quadraticTo(w * 0.55f, w * 0.30f, w, -w * 0.55f)
            quadraticTo(0f, -w * 0.12f, -w, -w * 0.55f)
        }, Brush.verticalGradient(listOf(Color(0xFFE0813F), Color(0xFF9C4426)), -w * 0.55f, w * 0.3f))
        drawPath(Path().apply {
            moveTo(0f, -w * 1.65f)
            cubicTo(w * 0.42f, -w * 1.0f, w * 0.30f, -w * 0.42f, 0f, -w * 0.38f)
            cubicTo(-w * 0.30f, -w * 0.42f, -w * 0.42f, -w * 1.0f, 0f, -w * 1.65f)
        }, Color(0xFFFFB02E))
        drawOval(Color(0xFFFFF0B8), Offset(-w * 0.12f, -w * 0.98f), Size(w * 0.24f, w * 0.52f))
    }
}

/** December: snow on the pines and a string of lights. */
internal fun DrawScope.winter() {
    drawRect(Brush.verticalGradient(0f to Color(0xFF0E2F3C), 1f to Color(0xFF2E6A66)))
    val random = Random(24)
    repeat(80) {
        drawCircle(Color.White.copy(alpha = 0.25f + 0.55f * random.nextFloat()), (0.8f + 2f * random.nextFloat()).dp.toPx(), at(random.nextFloat(), random.nextFloat() * 0.9f))
    }
    for ((x, s) in listOf(0.08f to 1.15f, 0.27f to 0.75f, 0.76f to 0.8f, 0.93f to 1.25f)) pine(at(x, 0.92f), 74.dp.toPx() * s)
    hills(Color(0xFFEAF6F6), 0.915f, 0.012f, 1.6f)
    val wire = Path().apply { moveTo(0f, size.height * 0.05f); quadraticTo(size.width * 0.25f, size.height * 0.11f, size.width * 0.5f, size.height * 0.05f); quadraticTo(size.width * 0.75f, size.height * 0.11f, size.width, size.height * 0.05f) }
    drawPath(wire, Color(0xFF0A2029), style = Stroke(1.8.dp.toPx()))
    val bulbs = listOf(Color(0xFFFF6B6B), Color(0xFFFFD166), Color(0xFF7BE0AD), Color(0xFF74C0FC))
    repeat(12) { i ->
        val x = (i + 0.5f) / 12
        val local = (x * 2) % 1f
        val bulb = at(x, 0.05f + 0.12f * local * (1 - local)) + Offset(0f, 8.dp.toPx())
        glow(bulbs[i % 4].copy(alpha = 0.6f), bulb, 18.dp.toPx())
        drawOval(bulbs[i % 4], bulb - Offset(4.dp.toPx(), 6.dp.toPx()), Size(8.dp.toPx(), 12.dp.toPx()))
    }
}

private fun DrawScope.pine(foot: Offset, height: Float) {
    drawRect(Color(0xFF4A2E22), foot - Offset(height * 0.05f, height * 0.16f), Size(height * 0.10f, height * 0.2f))
    for (layer in 0..2) {
        val base = foot.y - height * (0.14f + layer * 0.26f)
        val half = height * (0.40f - layer * 0.10f)
        val tip = base - height * 0.40f
        drawPath(Path().apply { moveTo(foot.x - half, base); lineTo(foot.x, tip); lineTo(foot.x + half, base); close() }, Color(0xFF14493F))
        drawPath(Path().apply { moveTo(foot.x - half * 0.42f, tip + (base - tip) * 0.42f); lineTo(foot.x, tip); lineTo(foot.x + half * 0.42f, tip + (base - tip) * 0.42f); quadraticTo(foot.x, tip + (base - tip) * 0.30f, foot.x - half * 0.42f, tip + (base - tip) * 0.42f) }, Color(0xFFF1FAFA))
    }
}

/** A birthday: bunting, balloons and the cake. */
internal fun DrawScope.party() {
    drawRect(Brush.verticalGradient(0f to Color(0xFFFFEFF3), 1f to Color(0xFFFFD3DC)))
    val tints = listOf(Color(0xFFF0607E), Color(0xFFFFB84D), Color(0xFF5BB8A6), Color(0xFF7C74D8))
    val random = Random(8)
    repeat(46) { i ->
        val bit = at(random.nextFloat(), 0.12f + random.nextFloat() * 0.62f)
        rotate(random.nextFloat() * 180f, bit) { drawRoundRect(tints[i % 4].copy(alpha = 0.5f), bit, Size(9.dp.toPx(), 3.5.dp.toPx()), CornerRadius(2.dp.toPx())) }
    }
    val flags = 9
    repeat(flags) { i ->
        val x = i / flags.toFloat()
        fun sag(f: Float) = size.height * 0.015f + size.height * 0.16f * f * (1 - f)
        val left = Offset(size.width * x, sag(x))
        val right = Offset(size.width * (x + 1f / flags), sag(x + 1f / flags))
        drawPath(Path().apply { moveTo(left.x, left.y); lineTo(right.x, right.y); lineTo((left.x + right.x) / 2, maxOf(left.y, right.y) + 34.dp.toPx()); close() }, tints[i % 4])
    }
    for ((i, b) in listOf(Triple(0.13f, 0.69f, 1f), Triple(0.24f, 0.63f, 0.8f), Triple(0.88f, 0.66f, 1f)).withIndex()) {
        val r = 25.dp.toPx() * b.third
        val c = at(b.first, b.second)
        drawPath(Path().apply { moveTo(c.x, c.y + r * 1.2f); cubicTo(c.x - r * 0.5f, c.y + r * 2.2f, c.x + r * 0.5f, c.y + r * 3f, c.x, c.y + r * 4f) }, Color(0x66803050), style = Stroke(1.2.dp.toPx()))
        drawOval(tints[(i * 2 + 1) % 4], c - Offset(r * 0.9f, r * 1.1f), Size(r * 1.8f, r * 2.25f))
        drawOval(Color(0x66FFFFFF), c - Offset(r * 0.55f, r * 0.75f), Size(r * 0.4f, r * 0.65f))
    }
    val foot = at(0.5f, 0.925f)
    val w = 74.dp.toPx()
    drawOval(Color(0xFFFFFFFF), foot - Offset(w * 1.18f, 7.dp.toPx()), Size(w * 2.36f, 16.dp.toPx()))
    drawRoundRect(Color(0xFFB5643F), foot - Offset(w, 48.dp.toPx()), Size(w * 2, 48.dp.toPx()), CornerRadius(8.dp.toPx()))
    drawRoundRect(Color(0xFFFFF6EE), foot - Offset(w, 54.dp.toPx()), Size(w * 2, 20.dp.toPx()), CornerRadius(9.dp.toPx()))
    repeat(7) { i -> drawCircle(Color(0xFFFFF6EE), 9.dp.toPx(), foot + Offset(-w + w * 2 * (i + 0.5f) / 7, -36.dp.toPx() + (i % 2) * 5.dp.toPx())) }
    for (i in -2..2) {
        val candle = foot + Offset(i * 25.dp.toPx(), -54.dp.toPx())
        drawRoundRect(tints[(i + 6) % 4], candle - Offset(3.dp.toPx(), 24.dp.toPx()), Size(6.dp.toPx(), 26.dp.toPx()), CornerRadius(2.dp.toPx()))
        glow(Color(0x80FFC14D), candle - Offset(0f, 32.dp.toPx()), 14.dp.toPx())
        drawOval(Color(0xFFFFA41C), candle - Offset(3.5.dp.toPx(), 39.dp.toPx()), Size(7.dp.toPx(), 14.dp.toPx()))
    }
}

/** Attitude: one flat colour, a heavy quote mark and nothing else in the way. */
internal fun DrawScope.poster() {
    drawRect(Color(0xFFF4B52E))
    val ink = Color(0xFF1C1712)
    val r = 21.dp.toPx()
    for (i in 0..1) {
        val c = Offset(48.dp.toPx() + i * r * 2.5f, size.height * 0.15f)
        drawCircle(ink, r, c)
        drawPath(Path().apply { moveTo(c.x - r, c.y); cubicTo(c.x - r, c.y - r * 1.5f, c.x - r * 0.1f, c.y - r * 2f, c.x + r * 0.8f, c.y - r * 2.1f); lineTo(c.x + r * 0.5f, c.y - r * 1.3f); quadraticTo(c.x - r * 0.1f, c.y - r * 1.1f, c.x, c.y); close() }, ink)
    }
    val band = 26.dp.toPx()
    val top = size.height - band
    drawRect(ink, Offset(0f, top), Size(size.width, band))
    var x = -band
    while (x < size.width) {
        drawPath(Path().apply { moveTo(x, size.height); lineTo(x + band, top); lineTo(x + band * 1.6f, top); lineTo(x + band * 0.6f, size.height); close() }, Color(0xFFF4B52E))
        x += band * 1.3f
    }
}

/** Love: dusk the colour of a blush, with hearts let go like lanterns. */
internal fun DrawScope.lanterns() {
    drawRect(Brush.verticalGradient(0f to Color(0xFF43204F), 0.6f to Color(0xFFB8446B), 1f to Color(0xFFF08A7B)))
    val random = Random(14)
    val path = Path()
    repeat(20) { i ->
        val depth = random.nextFloat()
        val edge = random.nextFloat() * 0.30f
        val c = at(if (i % 2 == 0) edge else 1f - edge, 0.04f + 0.84f * random.nextFloat())
        val r = (5f + 13f * depth).dp.toPx()
        glow(Color(0xFFFFD1A6).copy(alpha = 0.35f * depth), c, r * 3f)
        translate(c.x, c.y) { rotate(random.nextFloat() * 36f - 18f, Offset.Zero) { drawPath(heartShape(path, r), Color(0xFFFFC2B8).copy(alpha = 0.35f + 0.6f * depth)) } }
    }
    hills(Color(0xFF5E2650), 0.90f, 0.018f, 0.9f)
    hills(Color(0xFF3A1838), 0.945f, 0.012f, 2.9f)
}

/** Stands where a photo will go, and is good enough to send if none is picked. */
internal fun DrawScope.mountains() {
    drawRect(Brush.verticalGradient(0f to Color(0xFF8CC7E8), 0.65f to Color(0xFFFCE3C0)))
    drawCircle(Color(0xFFFFF6DC), size.minDimension * 0.09f, at(0.74f, 0.27f))
    fun peak(x: Float, top: Float, half: Float, color: Color, snow: Boolean) {
        val tip = at(x, top)
        drawPath(Path().apply { moveTo(tip.x, tip.y); lineTo(tip.x + size.width * half, size.height); lineTo(tip.x - size.width * half, size.height); close() }, color)
        if (!snow) return
        val d = (size.height - tip.y) * 0.22f
        val w = size.width * half * 0.22f
        drawPath(Path().apply { moveTo(tip.x, tip.y); lineTo(tip.x + w, tip.y + d); lineTo(tip.x + w * 0.35f, tip.y + d * 0.72f); lineTo(tip.x, tip.y + d * 1.08f); lineTo(tip.x - w * 0.4f, tip.y + d * 0.70f); lineTo(tip.x - w, tip.y + d); close() }, Color.White)
    }
    peak(0.30f, 0.34f, 0.52f, Color(0xFF6E8FB5), true)
    peak(0.72f, 0.44f, 0.46f, Color(0xFF557A9E), true)
    peak(0.50f, 0.58f, 0.60f, Color(0xFF3F6274), false)
    hills(Color(0xFF2F5B4C), 0.84f, 0.03f, 1.2f)
    hills(Color(0xFF214437), 0.92f, 0.02f, 3.4f)
}

/** The striped edge of an airmail letter, just inside [rect]. */
internal fun DrawScope.airmailEdge(rect: Rect, width: Float) {
    val step = width * 2.4f
    val tints = listOf(Color(0xFFD4483F), Color(0xFF2F5E9E))
    fun stripe(x: Float, y: Float, i: Int, across: Boolean) {
        val lean = width * 0.8f
        drawPath(Path().apply {
            if (across) { moveTo(x + lean, y); lineTo(x + lean + step * 0.55f, y); lineTo(x + step * 0.55f, y + width); lineTo(x, y + width) }
            else { moveTo(x, y + lean); lineTo(x, y + lean + step * 0.55f); lineTo(x + width, y + step * 0.55f); lineTo(x + width, y) }
            close()
        }, tints[i % 2])
    }
    val columns = ((rect.width - width) / step).toInt()
    repeat(columns) { i -> stripe(rect.left + i * step, rect.top, i, true); stripe(rect.left + i * step, rect.bottom - width, i + 1, true) }
    val rows = ((rect.height - width * 3) / step).toInt()
    repeat(rows) { i -> stripe(rect.left, rect.top + width * 1.5f + i * step, i + 1, false); stripe(rect.right - width, rect.top + width * 1.5f + i * step, i, false) }
}
