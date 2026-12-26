package com.sanayu.music.avatar

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.lerp

/*
 * Drawn on a square of 100 by 100, whatever its size on the screen. The face is always in the same place, so
 * any hair goes with any head.
 */

internal val SkinColors = listOf(0xFFFFE3D1, 0xFFF9CFB0, 0xFFEDB98C, 0xFFD99B6C, 0xFFC07F50, 0xFF9C6038, 0xFF744426, 0xFF4E2D1A).map(::Color)
internal val HairColors = listOf(0xFF1B1716, 0xFF35231B, 0xFF5A3825, 0xFF8A5A34, 0xFFB9834A, 0xFFE3BD76, 0xFFA63F24, 0xFFB9B9BD, 0xFFF1EFEA, 0xFFE0669B, 0xFF6F63D9, 0xFF2F9FB0).map(::Color)
internal val ClothesColors = listOf(0xFF22262E, 0xFFF3F0EA, 0xFFE5484D, 0xFFE93D82, 0xFFF76B15, 0xFFFFC53D, 0xFF30A46C, 0xFF12A594, 0xFF0091FF, 0xFF3E63DD, 0xFF8E4EC6, 0xFF8D6E5A).map(::Color)
internal val Grounds = listOf(
    0xFF3A3F4B to 0xFF22262E, 0xFFFFB3C7 to 0xFFE93D82, 0xFFFFD6A5 to 0xFFF76B15, 0xFFFFF0B3 to 0xFFFFC53D, 0xFFB7F0CC to 0xFF30A46C, 0xFFB3ECF2 to 0xFF12A594,
    0xFFB8D8FF to 0xFF0091FF, 0xFFC4CCFF to 0xFF3E63DD, 0xFFE2CBFF to 0xFF8E4EC6, 0xFFFF9A8B to 0xFF8E4EC6, 0xFF43CBFF to 0xFF9708CC, 0xFFF6E7D8 to 0xFFCDB49B,
).map { (top, foot) -> Color(top) to Color(foot) }

private val Ink = Color(0xFF241A18)
private const val X = 50f
private const val EyeY = 47f

private fun stroke(width: Float) = Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round)
private fun path(build: Path.() -> Unit) = Path().apply(build)
private fun DrawScope.oval(color: Color, x: Float, y: Float, rx: Float, ry: Float) = drawOval(color, Offset(x - rx, y - ry), Size(rx * 2, ry * 2))
private fun DrawScope.block(color: Color, left: Float, top: Float, width: Float, height: Float, round: Float) = drawRoundRect(color, Offset(left, top), Size(width, height), CornerRadius(round))

/** [blink] shuts the eyes from 0 to 1, [sway] tilts the head by so many degrees. */
fun DrawScope.drawAvatar(avatar: Avatar, mood: Mood = avatar.mood, blink: Float = 0f, sway: Float = 0f, ground: Boolean = true) {
    val side = size.minDimension
    if (side <= 0f) return
    translate((size.width - side) / 2, (size.height - side) / 2) {
        scale(side / 100f, pivot = Offset.Zero) {
            if (ground) {
                val (top, foot) = Grounds[avatar[Part.Ground]]
                drawRect(Brush.verticalGradient(listOf(top, foot), 0f, 100f), Offset.Zero, Size(100f, 100f))
            }
            val skin = SkinColors[avatar[Part.Skin]]
            rotate(sway, Offset(X, 78f)) { hairBehind(avatar) }
            clothes(avatar, skin)
            rotate(sway, Offset(X, 78f)) {
                head(avatar, skin)
                features(avatar, skin, mood, blink)
                hairInFront(avatar)
                extras(avatar)
            }
        }
    }
}

/** Half the width of the head, half its height, and how angular it is. */
private fun headOf(avatar: Avatar): Triple<Float, Float, Float> = when (avatar[Part.Shape]) {
    1 -> Triple(21.5f, 22.5f, 21f)
    2 -> Triple(20f, 23f, 13f)
    3 -> Triple(18f, 25f, 18f)
    else -> Triple(19.5f, 23.5f, 19f)
}

private fun DrawScope.head(avatar: Avatar, skin: Color) {
    val (w, h, round) = headOf(avatar)
    val shade = lerp(skin, Color(0xFF7A3B22), 0.16f)
    oval(shade, X - w, 49f, 4f, 5.5f)
    oval(shade, X + w, 49f, 4f, 5.5f)
    drawRoundRect(skin, Offset(X - w, 47f - h), Size(w * 2, h * 2), CornerRadius(round, round * 1.15f))
}

private fun DrawScope.clothes(avatar: Avatar, skin: Color) {
    val color = ClothesColors[avatar[Part.ClothesColor]]
    val dark = lerp(color, Color.Black, 0.22f)
    val light = lerp(color, Color.White, 0.3f)
    val neck = lerp(skin, Color(0xFF7A3B22), 0.2f)
    block(neck, 42f, 62f, 16f, 20f, 7f)
    val shoulders = path {
        moveTo(12f, 104f)
        cubicTo(12f, 86f, 24f, 80f, 40f, 77f)
        quadraticTo(50f, 86f, 60f, 77f)
        cubicTo(76f, 80f, 88f, 86f, 88f, 104f)
        close()
    }
    drawPath(shoulders, color)
    when (avatar[Part.Clothes]) {
        0 -> drawPath(path { moveTo(39f, 77.5f); quadraticTo(50f, 88f, 61f, 77.5f) }, dark, style = stroke(2.4f))
        // A shirt with a collar.
        1 -> {
            drawPath(path { moveTo(40f, 76f); lineTo(50f, 86f); lineTo(41f, 91f); lineTo(34f, 79f); close(); moveTo(60f, 76f); lineTo(50f, 86f); lineTo(59f, 91f); lineTo(66f, 79f); close() }, light)
            drawLine(dark, Offset(50f, 88f), Offset(50f, 100f), 1.4f)
        }
        // A hood.
        2 -> {
            drawPath(path { moveTo(33f, 80f); cubicTo(36f, 70f, 64f, 70f, 67f, 80f); cubicTo(62f, 92f, 38f, 92f, 33f, 80f); close() }, dark)
            block(neck, 43f, 68f, 14f, 13f, 6f)
            drawLine(light, Offset(45f, 88f), Offset(45f, 97f), 1.4f, StrokeCap.Round)
            drawLine(light, Offset(55f, 88f), Offset(55f, 97f), 1.4f, StrokeCap.Round)
        }
        // A jacket over a shirt.
        3 -> {
            drawPath(path { moveTo(40f, 77f); lineTo(50f, 101f); lineTo(60f, 77f); quadraticTo(50f, 86f, 40f, 77f); close() }, Color(0xFFF7F4EF))
            drawPath(path { moveTo(39f, 77f); lineTo(49f, 101f); lineTo(38f, 101f); lineTo(32f, 82f); close(); moveTo(61f, 77f); lineTo(51f, 101f); lineTo(62f, 101f); lineTo(68f, 82f); close() }, dark)
        }
        4 -> for (y in listOf(86f, 92f, 98f)) drawPath(path { moveTo(20f + (98 - y) * 0.5f, y + 1); quadraticTo(50f, y + 7, 80f - (98 - y) * 0.5f, y + 1) }, light, style = stroke(2.6f))
        // A kurta: a band at the neck and buttons.
        5 -> {
            drawPath(path { moveTo(40f, 76f); quadraticTo(50f, 85f, 60f, 76f); lineTo(61f, 80f); quadraticTo(50f, 90f, 39f, 80f); close() }, light)
            block(dark, 48f, 86f, 4f, 15f, 2f)
            for (y in listOf(89f, 94f)) drawCircle(light, 0.9f, Offset(50f, y))
        }
        // A sari's fold over one shoulder.
        6 -> {
            drawPath(path { moveTo(61f, 77f); cubicTo(74f, 80f, 82f, 83f, 86f, 92f); lineTo(40f, 104f); lineTo(24f, 104f); cubicTo(36f, 95f, 52f, 90f, 61f, 77f); close() }, light)
            drawPath(path { moveTo(61f, 77f); cubicTo(52f, 90f, 36f, 95f, 24f, 104f) }, Color(0xFFFFD36B), style = stroke(1.8f))
        }
        7 -> drawPath(path { moveTo(50f, 98f); cubicTo(42f, 92f, 43f, 87f, 47f, 87f); cubicTo(49f, 87f, 50f, 89f, 50f, 89f); cubicTo(50f, 89f, 51f, 87f, 53f, 87f); cubicTo(57f, 87f, 58f, 92f, 50f, 98f); close() }, light)
    }
}

// Hair

private fun hairColor(avatar: Avatar) = HairColors[avatar[Part.HairColor]]

private fun DrawScope.hairBehind(avatar: Avatar) {
    val color = lerp(hairColor(avatar), Color.Black, 0.18f)
    val cloth = ClothesColors[avatar[Part.ClothesColor]]
    when (avatar[Part.Hair]) {
        5 -> oval(color, X, 38f, 32f, 29f)
        7 -> block(color, 25f, 22f, 50f, 66f, 22f)
        8 -> drawPath(path { moveTo(50f, 17f); cubicTo(18f, 17f, 27f, 48f, 22f, 60f); cubicTo(17f, 74f, 27f, 80f, 24f, 90f); lineTo(76f, 90f); cubicTo(73f, 80f, 83f, 74f, 78f, 60f); cubicTo(73f, 48f, 82f, 17f, 50f, 17f); close() }, color)
        9 -> block(color, 26f, 21f, 48f, 47f, 20f)
        10 -> drawCircle(color, 10.5f, Offset(50f, 15f))
        11 -> drawPath(path { moveTo(66f, 26f); cubicTo(92f, 24f, 88f, 60f, 80f, 74f); cubicTo(80f, 56f, 76f, 46f, 64f, 40f); close() }, color)
        12 -> for (side in listOf(-1, 1)) for (i in 0..4) drawCircle(color, 5.4f - i * 0.4f, Offset(X + side * (23f + i * 0.8f), 52f + i * 8f))
        14 -> drawPath(path { moveTo(50f, 15f); cubicTo(16f, 15f, 24f, 60f, 18f, 90f); lineTo(82f, 90f); cubicTo(76f, 60f, 84f, 15f, 50f, 15f); close() }, lerp(cloth, Color.Black, 0.2f))
    }
}

private fun DrawScope.hairInFront(avatar: Avatar) {
    val color = hairColor(avatar)
    val dark = lerp(color, Color.Black, 0.2f)
    val (w, h, _) = headOf(avatar)
    val top = 47f - h
    val left = X - w
    val right = X + w
    /** Over the crown and down to [low] beside the face; [brow] is where it ends on the forehead. */
    fun cap(low: Float, brow: Float, lift: Float = 4f) = path {
        moveTo(left - 1.6f, low)
        cubicTo(left - 4f, top - lift, right + 4f, top - lift, right + 1.6f, low)
        lineTo(right - 1.5f, low - 1f)
        cubicTo(right - 2.5f, brow, right - 8f, brow - 1f, X, brow - 1f)
        cubicTo(left + 8f, brow - 1f, left + 2.5f, brow, left + 1.5f, low - 1f)
        close()
    }
    when (avatar[Part.Hair]) {
        0 -> Unit
        1 -> drawPath(cap(41f, 33f, 1.5f), color.copy(alpha = 0.78f))
        // Parted at the side.
        2 -> {
            drawPath(cap(44f, 33f, 6f), color)
            drawPath(path { moveTo(left + 3f, 37f); cubicTo(left + 8f, 24f, right - 12f, 20f, right + 0.5f, 38f); cubicTo(right - 8f, 32f, X, 34f, left + 3f, 37f); close() }, color)
            drawPath(path { moveTo(left + 8f, 27f); quadraticTo(X, 21f, right - 5f, 29f) }, dark, style = stroke(1.1f))
        }
        3 -> {
            drawPath(cap(46f, 32f, 6f), color)
            for (i in 0..4) drawPath(path { val x = left + 3f + i * (w * 2 - 6f) / 5f; val s = (w * 2 - 6f) / 5f; moveTo(x, 28f); lineTo(x + s, 28f); lineTo(x + s * 0.4f, 40f); close() }, color)
        }
        4 -> {
            drawPath(cap(42f, 32f, 5f), color)
            for (i in 0..6) drawCircle(color, 6.4f, Offset(left + i * (w * 2) / 6f, 29f - 7.5f * (1f - ((i - 3) / 3f).let { it * it })))
        }
        5 -> drawPath(cap(42f, 32f, 9f), color)
        6 -> {
            drawPath(cap(41f, 32f, 4f), color)
            for (i in 0..5) { val x = left + i * (w * 2) / 6f; drawPath(path { moveTo(x - 1f, 31f); lineTo(x + 2f + (i - 2.5f) * 2f, 13f + kotlin.math.abs(i - 2.5f) * 2.4f); lineTo(x + 8f, 31f); close() }, color) }
        }
        // Long, and parted in the middle.
        7, 8, 12 -> {
            drawPath(path { moveTo(X, top + 4f); cubicTo(X - 8f, 34f, left + 3f, 34f, left + 0.5f, 56f); lineTo(left - 3.5f, 56f); cubicTo(left - 7f, 24f, X - 14f, top - 7f, X, top - 6f); close() }, color)
            drawPath(path { moveTo(X, top + 4f); cubicTo(X + 8f, 34f, right - 3f, 34f, right - 0.5f, 56f); lineTo(right + 3.5f, 56f); cubicTo(right + 7f, 24f, X + 14f, top - 7f, X, top - 6f); close() }, color)
            drawLine(dark, Offset(X, top - 5f), Offset(X, top + 4f), 0.9f)
        }
        9 -> {
            drawPath(cap(58f, 36f, 6f), color)
            drawPath(path { moveTo(left + 1f, 30f); lineTo(right - 1f, 30f); lineTo(right - 1f, 38f); quadraticTo(X, 41f, left + 1f, 38f); close() }, color)
        }
        10, 11 -> {
            drawPath(cap(43f, 31f, 5f), color)
            drawPath(path { moveTo(left + 6f, 30f); quadraticTo(X - 4f, 22f, X, top - 3f) }, dark, style = stroke(0.9f))
            drawPath(path { moveTo(right - 6f, 30f); quadraticTo(X + 4f, 22f, X, top - 3f) }, dark, style = stroke(0.9f))
        }
        13 -> drawPath(path { moveTo(43f, 31f); cubicTo(40f, 18f, 42f, 8f, 50f, 7f); cubicTo(58f, 8f, 60f, 18f, 57f, 31f); quadraticTo(50f, 27f, 43f, 31f); close() }, color)
        // A headscarf.
        14 -> {
            val cloth = ClothesColors[avatar[Part.ClothesColor]]
            val scarf = path {
                moveTo(X, 16f); cubicTo(left - 10f, 16f, left - 5f, 56f, left - 2f, 66f); cubicTo(left + 6f, 82f, right - 6f, 82f, right + 2f, 66f); cubicTo(right + 5f, 56f, right + 10f, 16f, X, 16f); close()
                // The face looks out of it.
                addOval(Rect(X - w + 1.5f, 27f, X + w - 1.5f, 71f))
                fillType = androidx.compose.ui.graphics.PathFillType.EvenOdd
            }
            drawPath(scarf, cloth)
            drawPath(path { moveTo(left, 68f); quadraticTo(X, 88f, right + 1f, 66f) }, lerp(cloth, Color.Black, 0.2f), style = stroke(1.4f))
        }
        // A turban.
        15 -> {
            val cloth = ClothesColors[avatar[Part.ClothesColor]]
            val fold = lerp(cloth, Color.Black, 0.2f)
            drawPath(path { moveTo(left - 5f, 37f); cubicTo(left - 9f, 6f, right + 9f, 6f, right + 5f, 37f); quadraticTo(X, 24f, left - 5f, 37f); close() }, cloth)
            drawPath(path { moveTo(left - 5f, 34f); quadraticTo(X - 4f, 22f, X + 8f, 10f) }, fold, style = stroke(1.3f))
            drawPath(path { moveTo(left - 3f, 26f); quadraticTo(X - 8f, 18f, X, 9.5f) }, fold, style = stroke(1.3f))
            drawPath(path { moveTo(right + 5f, 34f); quadraticTo(X + 10f, 25f, X - 2f, 26.5f) }, fold, style = stroke(1.3f))
        }
    }
}

// The face

private fun DrawScope.features(avatar: Avatar, skin: Color, mood: Mood, blink: Float) {
    val shade = lerp(skin, Color(0xFF7A3B22), 0.32f)
    val brow = lerp(hairColor(avatar), Color.Black, 0.25f)
    if (avatar[Part.Cheeks] > 0 || mood == Mood.InLove || mood == Mood.Kiss) {
        val blush = Color(0xFFF2637E).copy(alpha = 0.32f)
        if (avatar[Part.Cheeks] != 2) for (s in listOf(-1, 1)) oval(blush, X + s * 12.5f, 55f, 4f, 2.6f)
        if (avatar[Part.Cheeks] >= 2) for (s in listOf(-1, 1)) for (i in 0..2) drawCircle(shade, 0.65f, Offset(X + s * (9.5f + i * 2.6f), 53.5f + (i % 2) * 2f))
    }
    beard(avatar)
    for (s in listOf(-1, 1)) {
        eye(avatar, X + s * 8.5f, s, mood, blink)
        // The inner and the outer end: a mood moves them.
        val (inner, outer) = when (mood) {
            Mood.Sad, Mood.Sleepy -> -2.2f to 1f
            Mood.Angry -> 2.6f to -1.2f
            Mood.Surprised -> -3f to -3f
            Mood.Laughing, Mood.Happy -> -1f to -1f
            else -> 0f to 0f
        }
        val y = EyeY - 7.5f
        val (width, arch) = when (avatar[Part.Brows]) {
            1 -> 2.8f to 1.6f
            2 -> 1.2f to 2.2f
            3 -> 2f to 0.2f
            4 -> 1.6f to 3.4f
            else -> 1.9f to 1.8f
        }
        drawPath(path { moveTo(X + s * 4.6f, y + inner); quadraticTo(X + s * 8.8f, y - arch + (inner + outer) / 2, X + s * 13f, y + outer + 0.6f) }, brow, style = stroke(width))
    }
    drawPath(path { moveTo(X + 0.6f, 50f); quadraticTo(X + 3f, 55.5f, X - 1.4f, 55.8f) }, shade, style = stroke(1.3f))
    mouth(avatar, mood)
    glasses(avatar)
}

private fun DrawScope.eye(avatar: Avatar, x: Float, side: Int, mood: Mood, blink: Float) {
    fun lid(up: Boolean) = drawPath(path { moveTo(x - 3.4f, EyeY + if (up) 1.2f else -0.4f); quadraticTo(x, EyeY + if (up) -3.4f else 3f, x + 3.4f, EyeY + if (up) 1.2f else -0.4f) }, Ink, style = stroke(1.7f))
    when (mood) {
        Mood.Laughing, Mood.Happy -> return lid(up = true)
        Mood.Sleepy, Mood.Kiss -> return lid(up = false)
        Mood.Wink -> if (side == 1) return lid(up = true)
        Mood.InLove -> return drawPath(
            path { moveTo(x, EyeY + 4.2f); cubicTo(x - 7f, EyeY - 0.8f, x - 3.6f, EyeY - 5f, x, EyeY - 1.8f); cubicTo(x + 3.6f, EyeY - 5f, x + 7f, EyeY - 0.8f, x, EyeY + 4.2f); close() }, Color(0xFFE5344F),
        )
        else -> Unit
    }
    if (blink > 0.85f) return lid(up = false)
    val open = 1f - blink
    val big = if (mood == Mood.Surprised) 1.3f else 1f
    val style = avatar[Part.Eyes]
    val white = Color.White
    val iris = when (style) { 1 -> Color(0xFF4F7A3A); 2 -> Color(0xFF3B73B9); 3 -> Color(0xFF7A4A21); else -> Ink }
    when (style) {
        // Simply dots.
        0 -> oval(Ink, x, EyeY, 2.2f * big, 2.8f * big * open)
        5 -> {
            oval(white, x, EyeY, 4.4f * big, 2.6f * big * open)
            drawCircle(Ink, 2f * open, Offset(x, EyeY))
        }
        else -> {
            oval(white, x, EyeY, 4f * big, 3.9f * big * open)
            oval(iris, x, EyeY + 0.2f, 2.6f, 2.6f * open)
            oval(Ink, x, EyeY + 0.2f, 1.4f, 1.4f * open)
        }
    }
    if (open > 0.5f) drawCircle(white, 0.8f, Offset(x + 0.9f, EyeY - 1.1f))
    // Lashes.
    if (style == 4) for (i in 0..2) drawLine(Ink, Offset(x + side * (2f + i), EyeY - 3.2f + i * 0.9f), Offset(x + side * (3.2f + i * 1.3f), EyeY - 5.4f + i * 1.1f), 0.9f, StrokeCap.Round)
    if (mood == Mood.Sad && side == 1) drawPath(path { moveTo(x + 1.5f, EyeY + 4f); quadraticTo(x - 1f, EyeY + 9f, x + 1.5f, EyeY + 9.4f); quadraticTo(x + 4f, EyeY + 9f, x + 1.5f, EyeY + 4f); close() }, Color(0xFF7CC4F5))
}

private fun DrawScope.mouth(avatar: Avatar, mood: Mood) {
    val lip = Color(0xFFB4413F)
    val inside = Color(0xFF6B1F24)
    fun smile(width: Float, depth: Float, y: Float = 60.5f, color: Color = Ink) = drawPath(path { moveTo(X - width, y); quadraticTo(X, y + depth, X + width, y) }, color, style = stroke(1.7f))
    fun open(width: Float, depth: Float) {
        drawPath(path { moveTo(X - width, 59.5f); quadraticTo(X, 61f, X + width, 59.5f); quadraticTo(X + width * 0.7f, 59.5f + depth, X, 59.5f + depth); quadraticTo(X - width * 0.7f, 59.5f + depth, X - width, 59.5f); close() }, inside)
        drawPath(path { moveTo(X - width + 1.2f, 60f); quadraticTo(X, 61.2f, X + width - 1.2f, 60f); lineTo(X + width - 2f, 62f); quadraticTo(X, 63.2f, X - width + 2f, 62f); close() }, Color.White)
    }
    when (mood) {
        Mood.Happy, Mood.InLove, Mood.Wink -> return smile(7f, 6.5f)
        Mood.Laughing -> return open(8f, 8.5f)
        Mood.Sad -> return smile(5.5f, -4.5f, 64f)
        Mood.Surprised -> return oval(inside, X, 62.5f, 3f, 4f)
        Mood.Angry -> return drawLine(Ink, Offset(X - 5f, 62.5f), Offset(X + 5f, 62f), 1.8f, StrokeCap.Round)
        Mood.Kiss -> return drawPath(path { moveTo(X - 1.5f, 59f); quadraticTo(X + 3.5f, 59.6f, X, 61.8f); quadraticTo(X + 3.5f, 63.6f, X - 1.5f, 64.6f) }, lip, style = stroke(1.9f))
        Mood.Sleepy -> return oval(inside, X, 62.5f, 2.1f, 2.4f)
        Mood.Own -> Unit
    }
    when (avatar[Part.Mouth]) {
        0 -> smile(5.5f, 4.5f)
        1 -> open(6.5f, 6f)
        2 -> drawPath(path { moveTo(X - 4.5f, 61.5f); quadraticTo(X + 2f, 63.5f, X + 5.5f, 59.6f) }, Ink, style = stroke(1.7f))
        3 -> drawLine(Ink, Offset(X - 4.2f, 61.6f), Offset(X + 4.2f, 61.6f), 1.7f, StrokeCap.Round)
        // Full lips.
        4 -> {
            drawPath(path { moveTo(X - 6f, 61f); quadraticTo(X - 2.5f, 57.4f, X, 59f); quadraticTo(X + 2.5f, 57.4f, X + 6f, 61f); quadraticTo(X, 67f, X - 6f, 61f); close() }, lip)
            drawPath(path { moveTo(X - 5f, 61f); quadraticTo(X, 62.6f, X + 5f, 61f) }, inside, style = stroke(0.9f))
        }
        5 -> {
            smile(5.5f, 4.5f)
            drawPath(path { moveTo(X - 0.5f, 62.6f); lineTo(X + 4f, 61.8f); quadraticTo(X + 4f, 67f, X + 1.6f, 66.6f); quadraticTo(X - 0.6f, 66f, X - 0.5f, 62.6f); close() }, Color(0xFFEF7D8A))
        }
    }
}

private fun DrawScope.beard(avatar: Avatar) {
    val style = avatar[Part.Beard]
    if (style == 0) return
    val color = lerp(hairColor(avatar), Color.Black, 0.12f)
    val (w, h, _) = headOf(avatar)
    val foot = 47f + h
    fun full(low: Float) = path {
        moveTo(X - w - 0.3f, 50f); cubicTo(X - w + 0.5f, foot + low * 0.6f, X - 9f, foot + low, X, foot + low); cubicTo(X + 9f, foot + low, X + w - 0.5f, foot + low * 0.6f, X + w + 0.3f, 50f)
        cubicTo(X + w - 4f, 56f, X + 9f, 57f, X, 57f); cubicTo(X - 9f, 57f, X - w + 4f, 56f, X - w - 0.3f, 50f); close()
    }
    fun moustache() = drawPath(path { moveTo(X, 57f); cubicTo(X + 4f, 55.4f, X + 8f, 57.4f, X + 9f, 60f); quadraticTo(X + 4f, 59.8f, X, 58.9f); quadraticTo(X - 4f, 59.8f, X - 9f, 60f); cubicTo(X - 8f, 57.4f, X - 4f, 55.4f, X, 57f); close() }, color)
    when (style) {
        1 -> drawPath(full(0f), color.copy(alpha = 0.28f))
        2 -> moustache()
        3 -> { moustache(); block(color, X - 3.5f, 66f, 7f, foot - 64.5f, 3f) }
        4 -> drawPath(full(1.5f), color)
        5 -> drawPath(full(9f), color)
    }
    // The mouth stays free.
    if (style >= 4) oval(SkinColors[avatar[Part.Skin]], X, 61.8f, 6.8f, 3.4f)
}

private fun DrawScope.glasses(avatar: Avatar) {
    val style = avatar[Part.Glasses]
    if (style == 0) return
    val frame = if (style == 3) Color(0xFFC79A3B) else Ink
    val dark = style == 4 || style == 5
    val lens = if (dark) Color(0xE6181A20) else Color.White.copy(alpha = 0.16f)
    for (s in listOf(-1, 1)) {
        val x = X + s * 8.8f
        when (style) {
            2, 4 -> {
                block(lens, x - 6.4f, EyeY - 4.8f, 12.8f, 9.8f, 3f)
                drawRoundRect(frame, Offset(x - 6.4f, EyeY - 4.8f), Size(12.8f, 9.8f), CornerRadius(3f), style = Stroke(1.4f))
            }
            5 -> drawPath(path { moveTo(x, EyeY + 6f); cubicTo(x - 11f, EyeY - 1f, x - 5.6f, EyeY - 8f, x, EyeY - 3f); cubicTo(x + 5.6f, EyeY - 8f, x + 11f, EyeY - 1f, x, EyeY + 6f); close() }, Color(0xE6D3225B))
            else -> {
                drawCircle(lens, 6.3f, Offset(x, EyeY))
                drawCircle(frame, 6.3f, Offset(x, EyeY), style = Stroke(if (style == 3) 1f else 1.4f))
            }
        }
        if (style != 5) drawLine(frame, Offset(x + s * 6.3f, EyeY - 1f), Offset(X + s * 20f, EyeY - 2f), 1.2f)
        if (dark && style != 5) drawLine(Color.White.copy(alpha = 0.35f), Offset(x - 3f, EyeY + 1f), Offset(x, EyeY - 2.6f), 1f, StrokeCap.Round)
    }
    drawPath(path { moveTo(X - 2.6f, EyeY - 0.6f); quadraticTo(X, EyeY - 2.4f, X + 2.6f, EyeY - 0.6f) }, if (style == 5) Color(0xE6D3225B) else frame, style = stroke(1.3f))
}

private fun DrawScope.extras(avatar: Avatar) {
    val (w, _, _) = headOf(avatar)
    val color = ClothesColors[avatar[Part.ClothesColor]]
    val gold = Color(0xFFF2C14E)
    when (avatar[Part.Extra]) {
        1 -> for (s in listOf(-1, 1)) drawCircle(gold, 1.7f, Offset(X + s * (w + 1.6f), 55.5f))
        2 -> for (s in listOf(-1, 1)) drawCircle(gold, 3.4f, Offset(X + s * (w + 2f), 58f), style = Stroke(1.2f))
        // A bindi.
        3 -> drawCircle(Color(0xFFD1213F), 1.5f, Offset(X, EyeY - 9.6f))
        // A cap with a peak.
        4 -> {
            drawPath(path { moveTo(X - w - 3f, 33f); cubicTo(X - w - 4f, 9f, X + w + 4f, 9f, X + w + 3f, 33f); close() }, color)
            drawPath(path { moveTo(X - w - 3f, 32f); quadraticTo(X, 26f, X + w + 3f, 32f); quadraticTo(X + w + 8f, 38f, X + w - 2f, 36f); quadraticTo(X, 30f, X - w + 2f, 36f); quadraticTo(X - w - 8f, 38f, X - w - 3f, 32f); close() }, lerp(color, Color.Black, 0.25f))
        }
        // Headphones.
        5 -> {
            drawPath(path { moveTo(X - w - 3f, 46f); cubicTo(X - w - 7f, 8f, X + w + 7f, 8f, X + w + 3f, 46f) }, Ink, style = stroke(3f))
            for (s in listOf(-1, 1)) block(color, X + s * (w + 3f) - 4f, 42f, 8f, 14f, 3.6f)
        }
        // Flowers.
        6 -> for ((x, y) in listOf(X - 15f to 25f, X - 5f to 20.5f, X + 5f to 20.5f, X + 15f to 25f)) {
            for (i in 0..4) { val a = i * 1.2566f; drawCircle(Color(0xFFFF8FB1), 2.3f, Offset(x + 2.5f * kotlin.math.cos(a), y + 2.5f * kotlin.math.sin(a))) }
            drawCircle(gold, 1.6f, Offset(x, y))
        }
        // A crown.
        7 -> {
            drawPath(path { moveTo(X - 14f, 26f); lineTo(X - 16f, 11f); lineTo(X - 7.5f, 18f); lineTo(X, 8f); lineTo(X + 7.5f, 18f); lineTo(X + 16f, 11f); lineTo(X + 14f, 26f); quadraticTo(X, 22f, X - 14f, 26f); close() }, gold)
            for ((x, c) in listOf(-9f to 0xFFE5484D, 0f to 0xFF0091FF, 9f to 0xFF30A46C)) drawCircle(Color(c), 1.4f, Offset(X + x, 20.6f))
        }
    }
}
