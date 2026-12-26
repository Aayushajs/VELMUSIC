package com.sanayu.music.avatar

import android.graphics.Bitmap
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.sanayu.music.ui.liquid.appearance.rememberReducedMotion
import kotlinx.coroutines.delay
import kotlin.random.Random

/** A face that stands still, for lists: drawn once and kept as a picture while its size stays the same. */
@Composable
fun AvatarFace(avatar: Avatar, modifier: Modifier = Modifier, mood: Mood = avatar.mood) = Spacer(
    modifier.drawWithCache {
        val picture = avatarPicture(avatar, mood, maxOf(1, size.minDimension.toInt()), ground = true)
        onDrawBehind { drawImage(picture) }
    },
)

/** A face that blinks and moves a little with its mood. One at a time: it draws on every frame while it moves. */
@Composable
fun LivingAvatar(avatar: Avatar, modifier: Modifier = Modifier, mood: Mood = avatar.mood, ground: Boolean = true) {
    if (rememberReducedMotion()) return Canvas(modifier) { drawAvatar(avatar, mood, ground = ground) }
    val blink = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(Random.nextLong(2_200, 5_200))
            blink.animateTo(1f, tween(70))
            blink.animateTo(0f, tween(110))
        }
    }
    val (reach, beat) = when (mood) {
        Mood.Laughing -> 4f to 260
        Mood.Happy, Mood.InLove, Mood.Wink -> 2.6f to 900
        Mood.Sleepy, Mood.Sad -> 2f to 2_200
        Mood.Angry -> 1f to 120
        else -> 1.2f to 1_800
    }
    val sway = rememberInfiniteTransition(label = "avatar").animateFloat(-reach, reach, infiniteRepeatable(tween(beat, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "sway")
    Canvas(modifier) { drawAvatar(avatar, mood, blink.value, sway.value, ground) }
}

internal fun avatarPicture(avatar: Avatar, mood: Mood, side: Int, ground: Boolean): ImageBitmap {
    val picture = ImageBitmap(side, side)
    CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(picture), Size(side.toFloat(), side.toFloat())) { drawAvatar(avatar, mood, ground = ground) }
    return picture
}

/** To send as a sticker: the face alone, on nothing. */
fun avatarSticker(avatar: Avatar, mood: Mood): Bitmap = avatarPicture(avatar, mood, 420, ground = false).asAndroidBitmap()
