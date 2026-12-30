package com.sanayu.music.studio

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import androidx.annotation.StringRes
import com.sanayu.music.R
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.sin

// Everything that moves is worked out from the time alone, so the page on the screen and the
// video made of it show the same thing at the same moment.

/** Slows down towards the end. */
private fun ease(x: Float): Float = 1f - (1f - x.coerceIn(0f, 1f)).let { it * it * it }

/** How large the picture is at a moment, and how far it has gone as a part of its frame. */
internal data class Move(val scale: Float = 1f, val x: Float = 0f, val y: Float = 0f)

internal enum class StudioMotion(@param:StringRes val label: Int) {
    Still(R.string.studio_motion_still), ZoomIn(R.string.studio_motion_in), ZoomOut(R.string.studio_motion_out),
    Drift(R.string.studio_motion_drift), Pulse(R.string.studio_motion_pulse);

    /** [part] is how far through this picture's turn we are, 0 to 1. A move never shows the edge of the picture. */
    fun at(seconds: Float, part: Float): Move = when (this) {
        Still -> Move()
        ZoomIn -> Move(1f + 0.18f * part.coerceIn(0f, 1f))
        ZoomOut -> Move(1f + 0.18f * (1f - part.coerceIn(0f, 1f)))
        Drift -> Move(1.16f, 0.07f - 0.14f * part.coerceIn(0f, 1f), 0.02f * sin(part * PI.toFloat() * 2f))
        Pulse -> Move(1.02f + 0.07f * exp(-7f * (seconds % PulseEvery)))
    }

    private companion object { const val PulseEvery = 0.6f }
}

/** Which of [count] pictures is on at [seconds] of [length], and how far through its turn it is. */
internal fun turnAt(seconds: Float, length: Float, count: Int): Pair<Int, Float> {
    if (count <= 1) return 0 to (seconds / length).coerceIn(0f, 1f)
    val each = length / count
    val index = (seconds / each).toInt().coerceIn(0, count - 1)
    return index to ((seconds - index * each) / each).coerceIn(0f, 1f)
}

/** The motion, and the small jump a picture lands with when it follows another. */
internal fun moveAt(motion: StudioMotion, seconds: Float, length: Float, count: Int): Move {
    val (index, part) = turnAt(seconds, length, count)
    val move = motion.at(seconds, part)
    val since = part * length / count.coerceAtLeast(1)
    return if (index == 0) move else move.copy(scale = move.scale * (1f + 0.12f * (1f - ease(since / 0.4f))))
}

/** How the words stand at a moment: [rise] is how far below their place, in the page's dp. */
internal data class Pose(val alpha: Float = 1f, val scale: Float = 1f, val rise: Float = 0f)

internal enum class WordsIn(@param:StringRes val label: Int) {
    Still(R.string.studio_words_still), Fade(R.string.studio_words_fade), Rise(R.string.studio_words_rise), Pop(R.string.studio_words_pop);

    fun at(seconds: Float): Pose {
        val x = (seconds - 0.25f) / 0.8f
        return when (this) {
            Still -> Pose()
            Fade -> Pose(alpha = x.coerceIn(0f, 1f))
            Rise -> Pose(alpha = (x * 1.6f).coerceIn(0f, 1f), rise = 46f * (1f - ease(x)))
            Pop -> {
                val c = x.coerceIn(0f, 1f)
                Pose(alpha = (c * 4f).coerceIn(0f, 1f), scale = 0.5f + 0.5f * ease(c) + 0.12f * sin(c * PI.toFloat()))
            }
        }
    }
}

internal enum class StudioFx(@param:StringRes val label: Int, val count: Int) {
    None(R.string.studio_fx_none, 0), Hearts(R.string.studio_fx_hearts, 22), Petals(R.string.studio_fx_petals, 26), Sparkle(R.string.studio_fx_sparkle, 34),
    Snow(R.string.studio_fx_snow, 60), Lights(R.string.studio_fx_lights, 16), Rain(R.string.studio_fx_rain, 70),
}

/** A number from 0 to 1 that is always the same for the same [i] and [k]. */
private fun rnd(i: Int, k: Int): Float {
    var h = i * 374761393 + k * 668265263
    h = (h xor (h ushr 13)) * 1274126177
    return ((h xor (h ushr 16)) and 0xFFFFFF) / 16777216f
}

private val HeartInks = intArrayOf(0xFFFF5C7A.toInt(), 0xFFFF8FA6.toInt(), 0xFFFFC2CE.toInt(), 0xFFE8274F.toInt())
private val PetalInks = intArrayOf(0xFFE23B57.toInt(), 0xFFF36C82.toInt(), 0xFFFFA9B4.toInt())
private val LightInks = intArrayOf(0xFFFFC46B.toInt(), 0xFFFF8A5C.toInt(), 0xFFFF9FC0.toInt(), 0xFFFFE9B8.toInt())

/** What falls, floats or glitters over a page, and the line that shows how far the song is. */
internal class FxPainter(private val fx: StudioFx, private val length: Float, private val bar: RectF?) {
    val draws: Boolean = fx != StudioFx.None || bar != null
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val heart = Path().apply {
        moveTo(0f, 0.9f)
        cubicTo(-1.5f, -0.15f, -0.75f, -1.15f, 0f, -0.38f)
        cubicTo(0.75f, -1.15f, 1.5f, -0.15f, 0f, 0.9f)
        close()
    }
    private val petal = Path().apply {
        moveTo(0f, -1f)
        cubicTo(0.95f, -0.6f, 0.75f, 0.7f, 0f, 1f)
        cubicTo(-0.75f, 0.7f, -0.95f, -0.6f, 0f, -1f)
        close()
    }
    private val glow = RadialGradient(0f, 0f, 1f, intArrayOf(-1, 0x66FFFFFF, 0x00FFFFFF), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)

    /** [unit] is one dp of the page; [bar] is in the page's dp. */
    fun draw(canvas: Canvas, seconds: Float, width: Float, height: Float) {
        val unit = width / 360f
        for (i in 0 until fx.count) one(canvas, i, seconds, width, height, unit)
        if (bar != null) {
            val y = bar.centerY() * unit
            val x = (bar.left + bar.width() * (seconds / length).coerceIn(0f, 1f)) * unit
            line.strokeWidth = bar.height() * unit
            line.color = 0xFFFFFFFF.toInt()
            canvas.drawLine(bar.left * unit, y, x, y, line)
            fill.color = 0xFFFFFFFF.toInt()
            canvas.drawCircle(x, y, bar.height() * 1.5f * unit, fill)
        }
    }

    private fun one(canvas: Canvas, i: Int, t: Float, w: Float, h: Float, u: Float) {
        val a = rnd(i, 1); val b = rnd(i, 2); val c = rnd(i, 3); val d = rnd(i, 4)
        /** Goes from one end of the page to the other and starts again. */
        fun along(perSecond: Float) = (b + t * perSecond) % 1f
        fun shape(path: Path, x: Float, y: Float, size: Float, turn: Float, squeeze: Float, ink: Int, alpha: Float) {
            fill.shader = null
            fill.color = ink
            fill.alpha = (alpha.coerceIn(0f, 1f) * 255).toInt()
            val at = canvas.save()
            canvas.translate(x, y); canvas.rotate(turn); canvas.scale(size * squeeze, size)
            canvas.drawPath(path, fill)
            canvas.restoreToCount(at)
        }
        when (fx) {
            StudioFx.None -> Unit
            StudioFx.Hearts -> {
                val p = along(0.07f + 0.07f * c)
                shape(heart, w * a + sin(t * 1.3f + d * 6f) * 14f * u, h * (1.08f - 1.16f * p), (6f + 11f * c) * u, 16f * sin(t + d * 6f), 1f, HeartInks[i % HeartInks.size], min(1f, 2.4f * (1f - p)) * 0.9f)
            }
            StudioFx.Petals -> {
                val p = along(0.08f + 0.06f * c)
                shape(petal, w * a + sin(t * 1.1f + d * 6f) * 26f * u, h * (-0.06f + 1.12f * p), (6f + 6f * c) * u, t * (40f + 50f * d) + 360f * d, 0.35f + 0.65f * abs(sin(t * 1.7f + c * 6f)), PetalInks[i % PetalInks.size], 0.92f)
            }
            StudioFx.Snow -> {
                fill.shader = null
                fill.color = 0xFFFFFFFF.toInt()
                fill.alpha = (150 + 100 * c).toInt()
                canvas.drawCircle(w * a + sin(t * 0.9f + d * 6f) * 12f * u, h * (-0.02f + 1.04f * along(0.06f + 0.09f * c)), (1.3f + 2.6f * c) * u, fill)
            }
            StudioFx.Rain -> {
                line.strokeWidth = 1.2f * u
                line.color = 0xFFDCEBFF.toInt()
                line.alpha = (70 + 80 * c).toInt()
                val y = h * (-0.06f + 1.12f * along(0.9f + 0.5f * c))
                val long = (14f + 14f * d) * u
                val x = w * (a * 1.1f)
                canvas.drawLine(x, y, x - long * 0.18f, y + long, line)
            }
            StudioFx.Sparkle -> {
                val shine = sin(t * (1.6f + 1.6f * c) + d * 6.3f).coerceAtLeast(0f)
                if (shine < 0.05f) return
                val r = (3f + 8f * c) * u * shine
                line.color = 0xFFFFF4CF.toInt()
                line.alpha = (255 * shine).toInt()
                line.strokeWidth = 1.3f * u
                val x = w * a; val y = h * b
                canvas.drawLine(x - r, y, x + r, y, line)
                canvas.drawLine(x, y - r * 1.4f, x, y + r * 1.4f, line)
            }
            StudioFx.Lights -> {
                val r = (16f + 34f * c) * u
                val at = canvas.save()
                canvas.translate(w * a + sin(t * 0.4f + d * 6f) * 30f * u, h * b + sin(t * 0.33f + c * 6f) * 34f * u)
                canvas.scale(r, r)
                fill.color = 0xFFFFFFFF.toInt()
                fill.shader = glow
                fill.colorFilter = android.graphics.PorterDuffColorFilter(LightInks[i % LightInks.size], android.graphics.PorterDuff.Mode.SRC_IN)
                fill.alpha = (70 + 80 * abs(sin(t * 0.8f + d * 6f))).toInt()
                canvas.drawCircle(0f, 0f, 1f, fill)
                fill.shader = null
                fill.colorFilter = null
                canvas.restoreToCount(at)
            }
        }
    }
}

/** How fast a record turns on a page. */
internal const val RecordTurn = 60f

/** A black record with [cover] as its label, [size] pixels across. */
internal fun recordOf(cover: Bitmap?, size: Int): Bitmap {
    val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(out)
    val c = size / 2f
    val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    paint.color = 0xFF121013.toInt()
    canvas.drawCircle(c, c, c, paint)
    paint.style = Paint.Style.STROKE
    paint.strokeWidth = size / 400f
    var r = 0.50f
    while (r < 0.97f) {
        paint.color = if ((r * 100).toInt() % 3 == 0) 0x40FFFFFF else 0x1FFFFFFF
        canvas.drawCircle(c, c, c * r, paint)
        r += 0.025f
    }
    // Light on the grooves; it is what shows that the record turns.
    paint.strokeWidth = c * 0.42f
    paint.shader = android.graphics.SweepGradient(c, c, intArrayOf(0, 0x38FFFFFF, 0, 0, 0x38FFFFFF, 0, 0), floatArrayOf(0f, 0.08f, 0.17f, 0.5f, 0.58f, 0.67f, 1f))
    canvas.drawCircle(c, c, c * 0.74f, paint)
    paint.shader = null
    paint.style = Paint.Style.FILL
    val label = c * 0.46f
    paint.color = 0xFFD81B4A.toInt()
    if (cover != null) {
        val side = min(cover.width, cover.height)
        paint.shader = BitmapShader(cover, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
            val scale = label * 2f / side
            setLocalMatrix(Matrix().apply { postTranslate(-(cover.width - side) / 2f, -(cover.height - side) / 2f); postScale(scale, scale); postTranslate(c - label, c - label) })
        }
        paint.color = 0xFF000000.toInt()
    }
    canvas.drawCircle(c, c, label, paint)
    paint.shader = null
    paint.color = 0xFF121013.toInt()
    canvas.drawCircle(c, c, c * 0.045f, paint)
    return out
}
