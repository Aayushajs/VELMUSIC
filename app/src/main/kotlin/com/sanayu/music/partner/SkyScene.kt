package com.sanayu.music.partner

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.unit.dp
import com.sanayu.music.ui.liquid.ArtworkTones
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.random.Random

private const val TAU = (2 * PI).toFloat()

/** Seconds since the scene appeared. Read it only while drawing, so a frame redraws and never recomposes. */
@Composable
fun rememberSceneTime(moving: Boolean): State<Float> = produceState(0f, moving) {
    if (!moving) return@produceState
    val offset = value
    val start = withFrameNanos { it }
    while (true) withFrameNanos { value = offset + (it - start) / 1_000_000_000f }
}

/** What one flake, drop or petal keeps for its whole life; where it is follows from the time. */
private class Bit(random: Random) {
    val x = random.nextFloat()
    val phase = random.nextFloat()
    /** 0 far away, 1 close: nearer ones are larger, faster and brighter. */
    val depth = random.nextFloat()
    val sway = random.nextFloat()
    val tint = random.nextInt(3)
}

private val PetalTints = listOf(Color(0xFFFFC9D6), Color(0xFFFFE3E8), Color(0xFFF79DB4))
private val LeafTints = listOf(Color(0xFFE08A3C), Color(0xFFC8553D), Color(0xFFE9B44C))
private val HeartTints = listOf(Color(0xFFFF8FA3), Color(0xFFFFC2CC), Color(0xFFFF5D7A))

/** The page's own colours when no song has lent it any. */
internal fun Season.tones(): ArtworkTones = when (this) {
    Season.Snow -> ArtworkTones(Color(0xFF1C2B45), Color(0xFF4F6D9A))
    Season.Petals -> ArtworkTones(Color(0xFF4A2438), Color(0xFFA9577A))
    Season.Fireflies -> ArtworkTones(Color(0xFF14283A), Color(0xFF2F6672))
    Season.Rain -> ArtworkTones(Color(0xFF1F2F3A), Color(0xFF4B6B78))
    Season.Leaves -> ArtworkTones(Color(0xFF3D2418), Color(0xFF99603A))
    Season.Hearts -> ArtworkTones(Color(0xFF4A1A30), Color(0xFFA63B5C))
}

/** The sky behind the page: the song's colour, going dark towards the ground, with weather in it. */
@Composable
internal fun SkyScene(
    season: Season?,
    tones: ArtworkTones,
    time: State<Float>,
    modifier: Modifier = Modifier,
    /** Snow lies along the foot. */
    ground: Boolean = true,
    /** False draws only the weather, over whatever is behind. */
    sky: Boolean = true,
) {
    val bits = remember(season) {
        val random = Random(season?.ordinal ?: 0)
        List(when (season) { Season.Snow -> 90; Season.Rain -> 70; Season.Fireflies -> 26; null -> 0; else -> 24 }) { Bit(random) }
    }
    val leaf = remember { Path() }
    val hill = remember { Path() }
    Canvas(modifier) {
        if (sky) {
            val (top, low) = tones.sky()
            drawRect(Brush.verticalGradient(0f to top, 1f to low))
        }
        val t = time.value
        when (season) {
            Season.Snow -> snow(bits, t)
            Season.Rain -> rain(bits, t)
            Season.Fireflies -> fireflies(bits, t)
            Season.Petals -> falling(bits, t, PetalTints, 7.dp.toPx(), 26f) { petal(leaf, it) }
            Season.Leaves -> falling(bits, t, LeafTints, 10.dp.toPx(), 34f) { leafShape(leaf, it) }
            Season.Hearts -> hearts(bits, t, leaf)
            null -> Unit
        }
        if (ground && season == Season.Snow) {
            drift(hill, 34.dp.toPx(), 0.0f, Color.White.copy(alpha = 0.10f))
            drift(hill, 20.dp.toPx(), 0.45f, Color.White.copy(alpha = 0.16f))
        }
    }
}

/** The page from top to bottom: the song's own colour throughout, deep enough for white type, never plain black. */
internal fun ArtworkTones.sky(): Pair<Color, Color> {
    val dusk = Color(0xFF1B1626)
    val lit = mix(vivid, dusk, if (vivid.luminance() > 0.25f) 0.55f else 0.25f)
    return lit to mix(lit, dusk, 0.55f)
}

private fun mix(a: Color, b: Color, f: Float) = androidx.compose.ui.graphics.lerp(a, b, f)

private fun DrawScope.snow(bits: List<Bit>, t: Float) {
    for (b in bits) {
        val fall = (b.phase + t * (0.030f + 0.055f * b.depth)) % 1f
        val x = b.x * size.width + sin(t * (0.5f + b.sway) + b.phase * TAU) * (8f + 14f * b.sway).dp.toPx()
        val y = fall * (size.height + 20.dp.toPx()) - 10.dp.toPx()
        val r = (1.1f + 2.5f * b.depth).dp.toPx()
        if (b.depth > 0.9f) {
            // The nearest few are real flakes, slowly turning.
            translate(x, y) {
                rotate(t * 20f * (b.sway - 0.5f) + b.phase * 360f, Offset.Zero) {
                    repeat(3) { arm ->
                        rotate(arm * 60f, Offset.Zero) {
                            val l = r * 1.7f
                            drawLine(Color.White.copy(alpha = 0.85f), Offset(0f, -l), Offset(0f, l), 1.dp.toPx(), StrokeCap.Round)
                        }
                    }
                }
            }
        } else {
            drawCircle(Color.White.copy(alpha = 0.25f + 0.55f * b.depth), r, Offset(x, y))
        }
    }
}

private fun DrawScope.rain(bits: List<Bit>, t: Float) {
    val ground = size.height * 0.985f
    for (b in bits) {
        val speed = 0.75f + 0.55f * b.depth
        val run = b.phase + t * speed
        val fall = run % 1f
        val length = (9f + 13f * b.depth).dp.toPx()
        val x = b.x * size.width * 1.1f - fall * 26.dp.toPx()
        val y = fall * ground
        val color = Color(0xFFD6EAF5).copy(alpha = 0.14f + 0.30f * b.depth)
        drawLine(color, Offset(x, y), Offset(x + length * 0.14f, y - length), (0.8f + 0.7f * b.depth).dp.toPx(), StrokeCap.Round)
        if (b.depth > 0.55f && fall < 0.22f) {
            // Where the last drop landed.
            val open = fall / 0.22f
            val w = (4f + 14f * open).dp.toPx()
            drawOval(
                Color(0xFFD6EAF5).copy(alpha = 0.32f * (1f - open)),
                Offset(b.x * size.width * 1.1f - 26.dp.toPx() - w / 2, ground - w * 0.16f),
                Size(w, w * 0.32f), style = Stroke(1.dp.toPx()),
            )
        }
    }
}

private fun DrawScope.fireflies(bits: List<Bit>, t: Float) {
    // A thin moon, out of the birds' way.
    val moon = Offset(size.width * 0.80f, size.height * 0.135f)
    drawCircle(Brush.radialGradient(listOf(Color(0x33FFF3C9), Color.Transparent), moon, 60.dp.toPx()), 60.dp.toPx(), moon)
    drawArc(Color(0xFFFFF3C9), -70f, 220f, false, moon - Offset(13.dp.toPx(), 13.dp.toPx()), Size(26.dp.toPx(), 26.dp.toPx()), style = Stroke(3.5.dp.toPx(), cap = StrokeCap.Round))
    for (b in bits) {
        val x = (b.x + 0.05f * sin(t * (0.20f + 0.2f * b.sway) + b.phase * TAU)) * size.width
        val y = (0.12f + 0.80f * b.phase + 0.03f * sin(t * (0.3f + 0.3f * b.depth) + b.x * TAU)) * size.height
        val glow = ((sin(t * (0.9f + b.sway) + b.phase * TAU * 3f) + 0.35f) / 1.35f).coerceIn(0f, 1f)
        if (glow <= 0f) continue
        val at = Offset(x, y)
        val r = (7f + 9f * b.depth).dp.toPx()
        drawCircle(Brush.radialGradient(listOf(Color(0xFFFFE08A).copy(alpha = 0.55f * glow), Color.Transparent), at, r), r, at)
        drawCircle(Color(0xFFFFF6CF).copy(alpha = glow), 1.4.dp.toPx(), at)
    }
}

private inline fun DrawScope.falling(bits: List<Bit>, t: Float, tints: List<Color>, unit: Float, drift: Float, shape: (Float) -> Path) {
    for (b in bits) {
        val fall = (b.phase + t * (0.028f + 0.030f * b.depth)) % 1f
        val swing = sin(t * (0.7f + 0.6f * b.sway) + b.phase * TAU)
        val x = b.x * size.width + swing * drift.dp.toPx()
        val y = fall * (size.height + unit * 4) - unit * 2
        val path = shape(unit * (0.7f + 0.6f * b.depth))
        translate(x, y) {
            rotate(swing * 45f + b.phase * 360f, Offset.Zero) {
                // Turning over in the air: narrow, then wide again.
                scale(0.35f + 0.65f * abs(sin(t * (0.8f + b.sway) + b.x * TAU)), 1f, Offset.Zero) {
                    drawPath(path, tints[b.tint].copy(alpha = 0.40f + 0.50f * b.depth))
                }
            }
        }
    }
}

private fun petal(path: Path, r: Float): Path = path.apply {
    rewind()
    moveTo(0f, r)
    cubicTo(-r * 1.1f, r * 0.2f, -r * 0.7f, -r, -r * 0.12f, -r * 0.85f)
    lineTo(0f, -r * 0.62f)
    lineTo(r * 0.12f, -r * 0.85f)
    cubicTo(r * 0.7f, -r, r * 1.1f, r * 0.2f, 0f, r)
}

private fun leafShape(path: Path, r: Float): Path = path.apply {
    rewind()
    moveTo(0f, -r)
    cubicTo(r * 0.95f, -r * 0.45f, r * 0.75f, r * 0.55f, 0f, r * 0.85f)
    cubicTo(-r * 0.75f, r * 0.55f, -r * 0.95f, -r * 0.45f, 0f, -r)
    moveTo(-r * 0.05f, r * 0.7f)
    lineTo(-r * 0.05f, r * 1.3f)
    lineTo(r * 0.05f, r * 1.3f)
    lineTo(r * 0.05f, r * 0.7f)
}

internal fun heartShape(path: Path, r: Float): Path = path.apply {
    rewind()
    moveTo(0f, r * 0.9f)
    cubicTo(-r * 1.5f, -r * 0.1f, -r * 0.8f, -r * 1.1f, 0f, -r * 0.4f)
    cubicTo(r * 0.8f, -r * 1.1f, r * 1.5f, -r * 0.1f, 0f, r * 0.9f)
}

private fun DrawScope.hearts(bits: List<Bit>, t: Float, path: Path) {
    for (b in bits) {
        val rise = (b.phase + t * (0.030f + 0.030f * b.depth)) % 1f
        val x = b.x * size.width + sin(t * (0.6f + b.sway) + b.phase * TAU) * 14.dp.toPx()
        val y = size.height * (1.02f - rise)
        val shape = heartShape(path, (4f + 7f * b.depth).dp.toPx())
        translate(x, y) {
            rotate(sin(t + b.phase * TAU) * 14f, Offset.Zero) {
                drawPath(shape, HeartTints[b.tint].copy(alpha = (0.25f + 0.45f * b.depth) * (1f - rise * 0.8f)))
            }
        }
    }
}

/** Lying snow: one long soft hill along the foot of the page. */
private fun DrawScope.drift(path: Path, height: Float, shift: Float, color: Color) {
    path.rewind()
    path.moveTo(0f, size.height)
    val steps = 24
    for (i in 0..steps) {
        val f = i / steps.toFloat()
        path.lineTo(f * size.width, size.height - height * (0.72f + 0.28f * sin((f * 1.4f + shift) * TAU)))
    }
    path.lineTo(size.width, size.height)
    path.close()
    drawPath(path, color)
}

/** One of the two on the wire. */
internal data class Bird(val body: Color, val belly: Color, val awake: Boolean)

internal val MyBird = Color(0xFFFDEBDD)
internal val PartnerBird = Color(0xFFF3A6A0)

/**
 * Two small birds on a wire sharing one pair of earphones. Whoever is away sleeps; while music plays
 * the wire swings and those awake sing along. With no [partner] the other end of the earphones hangs free.
 */
@Composable
internal fun BirdsOnWire(
    me: Bird,
    partner: Bird?,
    season: Season?,
    playing: Boolean,
    time: State<Float>,
    modifier: Modifier = Modifier,
    /** After a quarrel they sit at either end of the wire; what was said shows in how each one sits. */
    mood: Mood? = null,
    /** Acted out once, when it changes. */
    moment: SceneMoment? = null,
) {
    val apart = mood != null
    val distance by animateFloatAsState(if (apart) 1f else 0f, tween(1500), label = "apart")
    val act = remember { Animatable(1f) }
    LaunchedEffect(moment?.key) {
        if (moment == null) return@LaunchedEffect
        act.snapTo(0f)
        act.animateTo(1f, tween(ACT_MS, easing = LinearEasing))
    }
    // The cloud and the flower fade with the mood they belong to.
    var shown by remember { mutableStateOf(mood) }
    LaunchedEffect(mood) { if (mood != null) shown = mood }
    val path = remember { Path() }
    Canvas(modifier) {
        val t = time.value
        val unit = minOf(size.height / 190f, size.width / 340f)
        val ends = size.height * 0.70f
        val sag = (20f + sin(t * if (playing) 3.2f else 0.9f) * if (playing) 3.5f else 1.4f) * unit
        fun wireY(f: Float) = ends + 4f * sag * f * (1f - f)
        path.rewind()
        path.moveTo(0f, ends)
        path.quadraticTo(size.width / 2, ends + 2f * sag, size.width, ends)
        drawPath(path, Color.Black.copy(alpha = 0.45f), style = Stroke(2.2f * unit, cap = StrokeCap.Round))

        // How far into the hug, the heart's flight or the good night.
        val acting = act.value
        val gesture = moment?.gesture.takeIf { acting < 1f }
        val held = if (gesture == null) 0f else (minOf(acting / 0.18f, (1f - acting) / 0.18f)).coerceIn(0f, 1f)
        val hug = if (gesture == Gesture.Hug.kind) held * (1f - distance) else 0f
        // They cross the wire in small hops, not by sliding.
        val hop = if (distance > 0.02f && distance < 0.98f) abs(sin(distance * PI.toFloat() * 4f)) * 11f * unit else 0f

        val gap = (50f + 74f * distance - 23f * hug) * unit / size.width
        val left = 0.5f - gap
        val right = 0.5f + gap
        val beat = if (playing) sin(t * 6.4f) else 0f
        val a = Offset(left * size.width, wireY(left) - hop)
        val b = Offset(right * size.width, wireY(right) - hop)

        if (season == Season.Rain && !apart) umbrella(Offset(size.width / 2, a.y - 96f * unit), unit, path)
        // Asking faces the other one; the one who was hurt, or wants quiet, looks away.
        val iAsk = mood?.mine == true
        val quiet = mood?.kind == Gesture.Space.kind
        val iLookAway = apart && iAsk == quiet
        val theyLookAway = apart && iAsk != quiet
        val dozing = gesture == Gesture.Night.kind && held > 0.5f
        val meNow = if (dozing) me.copy(awake = false) else me
        val sorry = shown?.takeIf { it.kind == Gesture.Sorry.kind && distance > 0.05f }
        bird(a, unit, meNow, beat, t, if (iLookAway) -1f else 1f, season, playing && !apart, path, bow = if (sorry?.mine == true) distance else 0f, lean = hug)
        if (partner != null) {
            val partnerNow = if (dozing) partner.copy(awake = false) else partner
            bird(b, unit, partnerNow, -beat, t, if (theyLookAway) 1f else -1f, season, playing && !apart, path, bow = if (sorry?.mine == false) distance else 0f, lean = hug)
        }
        if (gesture == Gesture.Hug.kind) lovingHearts(Offset(size.width / 2, a.y - 62f * unit), unit, acting, path)
        if (gesture == Gesture.Miss.kind || gesture == ChatMessage.KIND_HEART) {
            val mine = moment?.mine == true
            flyingHeart(if (mine) a else b, if (mine) b else a, unit, acting, path)
        }
        if (distance > 0.05f) {
            shown?.let { said ->
                val asker = if (said.mine) a else b
                val other = if (said.mine) b else a
                val inward = if (said.mine) 1f else -1f
                val under = if (said.kind == Gesture.Space.kind) asker else other
                cloud(under + Offset(0f, -88f * unit), unit * 0.72f, distance, t)
                if (said.kind == Gesture.Talk.kind) speech(asker + Offset(inward * 34f * unit, -78f * unit), unit, inward, distance, t)
            }
            return@Canvas
        }

        // The cord: ear to ear, meeting in a small heart.
        val earA = a + Offset(-4f * unit, -39f * unit)
        val earB = if (partner != null) b + Offset(4f * unit, -39f * unit) else b + Offset(-10f * unit, 26f * unit)
        val meet = Offset(size.width / 2, maxOf(a.y, b.y) + (24f + 1.5f * beat) * unit)
        val cord = Stroke(1.7f * unit, cap = StrokeCap.Round)
        path.rewind()
        path.moveTo(earA.x, earA.y)
        path.cubicTo(earA.x - 26f * unit, earA.y + 40f * unit, a.x - 8f * unit, meet.y, meet.x, meet.y)
        if (partner != null) path.cubicTo(b.x + 8f * unit, meet.y, earB.x + 26f * unit, earB.y + 40f * unit, earB.x, earB.y)
        else path.quadraticTo(b.x - 20f * unit, meet.y, earB.x, earB.y)
        drawPath(path, Color.White.copy(alpha = 0.92f), style = cord)
        drawCircle(Color.White, 3.6f * unit, earA)
        drawCircle(Color.White, 3.6f * unit, earB)
        translate(meet.x, meet.y + 3f * unit) { drawPath(heartShape(path, 7f * unit), Color(0xFFFF6B81)) }
        if (playing) notes(Offset(size.width / 2, a.y - 62f * unit), unit, t)
    }
}

private const val ACT_MS = 4200

private fun DrawScope.bird(
    feet: Offset, u: Float, bird: Bird, beat: Float, t: Float, facing: Float, season: Season?, playing: Boolean, path: Path,
    /** Head lowered over a flower, 0 to 1. */
    bow: Float = 0f,
    /** Into the other one, 0 to 1. */
    lean: Float = 0f,
) {
    val dance = if (bird.awake) beat else 0f
    translate(feet.x, feet.y) {
        scale(facing, 1f, Offset.Zero) {
            for (x in floatArrayOf(-6f, 5f)) drawLine(Color(0xFFE59A4F), Offset(x * u, 2f * u), Offset(x * u, -7f * u), 2.4f * u, StrokeCap.Round)
            rotate(dance * 4f * (1f - lean) + bow * (7f + 2f * sin(t * 1.6f)) + lean * (9f + 1.5f * sin(t * 2.4f)), Offset.Zero) {
                // Breathing: a hair wider as it gets lower.
                val breath = 1f + 0.018f * sin(t * 2f + facing)
                scale(breath, 2f - breath, Offset.Zero) {
                    path.rewind()
                    path.moveTo(-17f * u, -14f * u)
                    path.lineTo(-41f * u, -2f * u)
                    path.lineTo(-37f * u, -13f * u)
                    path.lineTo(-22f * u, -27f * u)
                    path.close()
                    drawPath(path, shade(bird.body, 0.16f))
                    // One egg-shaped outline for head and body, the way small round birds look.
                    path.rewind()
                    path.moveTo(0f, -4f * u)
                    path.cubicTo(-31f * u, -4f * u, -29f * u, -34f * u, -20f * u, -47f * u)
                    path.cubicTo(-12f * u, -61f * u, 14f * u, -61f * u, 21f * u, -46f * u)
                    path.cubicTo(29f * u, -30f * u, 29f * u, -4f * u, 0f, -4f * u)
                    drawPath(path, bird.body)
                    drawOval(bird.belly, Offset(-6f * u, -31f * u), Size(28f * u, 25f * u))
                    path.rewind()
                    path.moveTo(-20f * u, -33f * u)
                    path.cubicTo(-4f * u, -35f * u, 0f, -17f * u, -11f * u, -11f * u)
                    path.cubicTo(-21f * u, -9f * u, -27f * u, -19f * u, -20f * u, -33f * u)
                    drawPath(path, shade(bird.body, 0.12f))
                    if (bow > 0.05f) flower(Offset(33f * u, -42f * u), u * bow, path)
                    beak(u, path, open = playing && bird.awake && beat > 0.25f && lean == 0f)
                    drawCircle(Color(0xFFFF8E8E).copy(alpha = 0.55f + 0.4f * lean), (4f + 1.4f * lean) * u, Offset(8f * u, -36f * u))
                    val ink = Color(0xFF3A2A2E)
                    if (lean > 0.5f) {
                        // Eyes shut and smiling.
                        drawArc(ink, 200f, 140f, false, Offset(8.5f * u, -47f * u), Size(7.5f * u, 6f * u), style = Stroke(1.8f * u, cap = StrokeCap.Round))
                    } else if (bird.awake) {
                        val blink = (t + facing) % 4.6f < 0.13f
                        if (blink) drawLine(ink, Offset(9f * u, -45f * u), Offset(15f * u, -45f * u), 1.8f * u, StrokeCap.Round)
                        else {
                            drawCircle(ink, 3.3f * u, Offset(12f * u, -45f * u))
                            drawCircle(Color.White, 1.1f * u, Offset(13.2f * u, -46.3f * u))
                        }
                    } else {
                        drawArc(ink, 10f, 160f, false, Offset(8.5f * u, -48f * u), Size(7f * u, 5f * u), style = Stroke(1.7f * u, cap = StrokeCap.Round))
                    }
                    wear(season, u, path)
                }
            }
        }
        if (!bird.awake) sleeping(u, t, facing)
    }
}

private fun shade(color: Color, by: Float) = mix(color, Color(0xFF4A2630), by)

private fun DrawScope.beak(u: Float, path: Path, open: Boolean) {
    val orange = Color(0xFFF2A24E)
    val lift = if (open) 3f else 0f
    path.rewind()
    path.moveTo(21f * u, -46f * u)
    path.lineTo(32f * u, (-42f - lift) * u)
    path.lineTo(22f * u, -40f * u)
    path.close()
    drawPath(path, orange)
    if (open) {
        path.rewind()
        path.moveTo(22f * u, -41f * u)
        path.lineTo(30f * u, -37f * u)
        path.lineTo(21.5f * u, -37f * u)
        path.close()
        drawPath(path, shade(orange, 0.2f))
    }
}

/** Something small for the weather. */
private fun DrawScope.wear(season: Season?, u: Float, path: Path) {
    when (season) {
        Season.Snow -> {
            val wool = Color(0xFFD64550)
            drawRoundRect(wool, Offset(-23f * u, -34f * u), Size(47f * u, 7.5f * u), CornerRadius(4f * u))
            drawRoundRect(wool, Offset(-3f * u, -30f * u), Size(8f * u, 17f * u), CornerRadius(3f * u))
            drawLine(Color.White.copy(alpha = 0.8f), Offset(-2f * u, -17f * u), Offset(4f * u, -17f * u), 1.6f * u, StrokeCap.Round)
            drawArc(wool, 180f, 180f, true, Offset(-15f * u, -68f * u), Size(28f * u, 24f * u))
            drawRoundRect(Color.White, Offset(-17f * u, -58f * u), Size(32f * u, 5f * u), CornerRadius(3f * u))
            drawCircle(Color.White, 4f * u, Offset(-1f * u, -69f * u))
        }
        Season.Petals -> {
            for (i in 0 until 5) rotate(i * 72f, Offset(-6f * u, -57f * u)) { drawCircle(Color(0xFFFF9DB5), 3.4f * u, Offset(-6f * u, -61f * u)) }
            drawCircle(Color(0xFFFFD66B), 2.6f * u, Offset(-6f * u, -57f * u))
        }
        Season.Leaves -> translate(-4f * u, -60f * u) { rotate(65f, Offset.Zero) { drawPath(leafShape(path, 8f * u), LeafTints[0]) } }
        else -> Unit
    }
}

private fun DrawScope.umbrella(top: Offset, u: Float, path: Path) {
    drawLine(Color(0xFFEBD8C3), top, top + Offset(0f, 98f * u), 2.6f * u, StrokeCap.Round)
    val w = 88f * u
    val h = 44f * u
    path.rewind()
    path.moveTo(top.x - w, top.y + h)
    path.cubicTo(top.x - w * 0.9f, top.y - h * 0.5f, top.x + w * 0.9f, top.y - h * 0.5f, top.x + w, top.y + h)
    val scallop = w * 2 / 4
    for (i in 1..4) path.quadraticTo(top.x + w - scallop * (i - 0.5f), top.y + h - 11f * u, top.x + w - scallop * i, top.y + h)
    path.close()
    drawPath(path, Color(0xFFE8606B))
    path.rewind()
    path.moveTo(top.x - scallop, top.y + h)
    path.quadraticTo(top.x - scallop * 0.6f, top.y - h * 0.1f, top.x, top.y - h * 0.11f)
    path.quadraticTo(top.x + scallop * 0.6f, top.y - h * 0.1f, top.x + scallop, top.y + h)
    path.quadraticTo(top.x + scallop * 0.5f, top.y + h - 11f * u, top.x, top.y + h)
    path.quadraticTo(top.x - scallop * 0.5f, top.y + h - 11f * u, top.x - scallop, top.y + h)
    path.close()
    drawPath(path, Color(0xFFFFD9CF))
    drawCircle(Color(0xFFEBD8C3), 3f * u, Offset(top.x, top.y - h * 0.14f))
}

private fun DrawScope.cloud(at: Offset, u: Float, shown: Float, t: Float) {
    val grey = Color(0xFFC9CEDB).copy(alpha = 0.9f * shown)
    val drift = Offset(sin(t * 0.7f) * 5f * u, 0f)
    drawCircle(grey, 13f * u, at + drift + Offset(-17f * u, 3f * u))
    drawCircle(grey, 18f * u, at + drift + Offset(0f, -4f * u))
    drawCircle(grey, 12f * u, at + drift + Offset(18f * u, 4f * u))
    drawRoundRect(grey, at + drift + Offset(-30f * u, 3f * u), Size(60f * u, 13f * u), CornerRadius(7f * u))
    for (i in -1..1) {
        val fall = (t * 0.9f + (i + 1) * 0.33f) % 1f
        val from = at + drift + Offset(i * 14f * u, (20f + 20f * fall) * u)
        drawLine(Color(0xFF9FC3E0).copy(alpha = shown * (1f - fall)), from, from + Offset(0f, 7f * u), 2f * u, StrokeCap.Round)
    }
}

/** A little daisy held out in the beak. */
private fun DrawScope.flower(at: Offset, u: Float, path: Path) {
    path.rewind()
    path.moveTo(at.x - 3f * u, at.y)
    path.quadraticTo(at.x + 5f * u, at.y + 5f * u, at.x + 5f * u, at.y + 17f * u)
    drawPath(path, Color(0xFF7DB87A), style = Stroke(1.9f * u, cap = StrokeCap.Round))
    val bloom = at + Offset(3f * u, -4f * u)
    for (i in 0 until 6) rotate(i * 60f, bloom) { drawOval(Color.White, bloom + Offset(-2.6f * u, -9f * u), Size(5.2f * u, 8f * u)) }
    drawCircle(Color(0xFFFFC94D), 3f * u, bloom)
}

/** Three dots in a bubble, waiting for an answer. */
private fun DrawScope.speech(at: Offset, u: Float, inward: Float, shown: Float, t: Float) {
    val paper = Color.White.copy(alpha = 0.92f * shown)
    val w = 36f * u
    val h = 22f * u
    drawRoundRect(paper, at + Offset(-w / 2, -h / 2), Size(w, h), CornerRadius(11f * u))
    drawCircle(paper, 3.4f * u, at + Offset(-inward * 13f * u, h / 2 + 3f * u))
    drawCircle(paper, 1.9f * u, at + Offset(-inward * 17f * u, h / 2 + 9f * u))
    for (i in -1..1) {
        val lift = maxOf(0f, sin(t * 4f - i * 0.9f)) * 2.6f * u
        drawCircle(Color(0xFF7A5566).copy(alpha = shown), 2.2f * u, at + Offset(i * 8f * u, -lift))
    }
}

/** Hearts rising from where the two meet. */
private fun DrawScope.lovingHearts(from: Offset, u: Float, acting: Float, path: Path) {
    for (i in 0 until 12) {
        val f = (acting - 0.14f - i * 0.045f) / 0.36f
        if (f <= 0f || f >= 1f) continue
        val side = sin(i * 2.4f)
        val at = from + Offset((side * 46f * f + sin(f * TAU + i) * 5f) * u, -58f * u * f + 8f * u)
        translate(at.x, at.y) {
            rotate(side * 22f, Offset.Zero) {
                drawPath(heartShape(path, (4.5f + 4.5f * abs(sin(i * 1.7f))) * u * minOf(1f, f * 5f)), HeartTints[i % 3].copy(alpha = 1f - f * f))
            }
        }
    }
}

/** One heart thrown in an arc from one bird to the other, which bursts softly when it lands. */
private fun DrawScope.flyingHeart(from: Offset, to: Offset, u: Float, acting: Float, path: Path) {
    val f = (acting / 0.42f).coerceAtMost(1f)
    val top = Offset(0f, -58f * u)
    if (f < 1f) {
        val ease = f * f * (3f - 2f * f)
        val at = from + top + (to - from) * ease + Offset(0f, -46f * u * sin(f * PI.toFloat()))
        translate(at.x, at.y) { drawPath(heartShape(path, 9f * u * minOf(1f, f * 6f)), Color(0xFFFF5D7A)) }
        return
    }
    val open = ((acting - 0.42f) / 0.4f).coerceAtMost(1f)
    for (i in 0 until 7) rotate(i * 360f / 7 - 90f, to + top) {
        translate(to.x + (8f + 26f * open) * u, to.y + top.y) { drawPath(heartShape(path, 4.2f * u), HeartTints[i % 3].copy(alpha = 1f - open)) }
    }
}

private fun DrawScope.sleeping(u: Float, t: Float, facing: Float) {
    for (i in 0 until 2) {
        val f = (t * 0.32f + i * 0.5f) % 1f
        val s = (4f + 4f * f) * u
        val at = Offset(facing * (20f + 12f * f) * u, (-62f - 24f * f) * u)
        val ink = Color.White.copy(alpha = 0.8f * (1f - f))
        val w = 1.6f * u
        drawLine(ink, at, at + Offset(s, 0f), w, StrokeCap.Round)
        drawLine(ink, at + Offset(s, 0f), at + Offset(0f, s), w, StrokeCap.Round)
        drawLine(ink, at + Offset(0f, s), at + Offset(s, s), w, StrokeCap.Round)
    }
}

private fun DrawScope.notes(from: Offset, u: Float, t: Float) {
    for (i in 0 until 3) {
        val f = (t * 0.30f + i / 3f) % 1f
        val at = from + Offset(sin(f * TAU + i * 2f) * 15f * u, -46f * u * f + 8f * u)
        val ink = Color.White.copy(alpha = (0.85f * (1f - f)).coerceAtLeast(0f))
        drawOval(ink, at, Size(6.5f * u, 5f * u))
        drawLine(ink, at + Offset(6f * u, 2f * u), at + Offset(6f * u, -11f * u), 1.6f * u, StrokeCap.Round)
        drawLine(ink, at + Offset(6f * u, -11f * u), at + Offset(10.5f * u, -7f * u), 1.6f * u, StrokeCap.Round)
    }
}
