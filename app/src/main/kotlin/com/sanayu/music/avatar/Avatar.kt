package com.sanayu.music.avatar

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.sanayu.music.utils.dataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlin.random.Random

/** What can be chosen of a face, in the order it is written down. New ones only ever go at the end. */
enum class Part(val choices: Int) {
    Skin(8), Shape(4), Hair(16), HairColor(12), Eyes(6), Brows(5), Mouth(6), Beard(6), Glasses(6), Extra(8), Clothes(8), ClothesColor(12), Ground(12), Cheeks(4), Mood(10)
}

/** A look of the face: chosen as one's mood, or put on for a sticker. The first is no particular one. */
enum class Mood { Own, Happy, Laughing, InLove, Sad, Surprised, Angry, Kiss, Sleepy, Wink }

/**
 * A drawn face, as the choices it is made of. Every phone draws it itself from a few numbers, so it costs
 * nothing to send and is sharp at any size.
 */
class Avatar private constructor(private val chosen: List<Int>) {
    operator fun get(part: Part): Int = chosen[part.ordinal]

    val mood: Mood get() = Mood.entries[this[Part.Mood]]

    fun with(part: Part, choice: Int) = Avatar(chosen.toMutableList().also { it[part.ordinal] = choice.coerceIn(0, part.choices - 1) })

    /** The same clothes and background as [other]: two who belong together. */
    fun matching(other: Avatar) = with(Part.Clothes, other[Part.Clothes]).with(Part.ClothesColor, other[Part.ClothesColor]).with(Part.Ground, other[Part.Ground])

    /** What goes over the wire: the version, then each choice. */
    val code: String get() = "1." + chosen.joinToString(".")

    override fun equals(other: Any?) = other is Avatar && other.chosen == chosen
    override fun hashCode() = chosen.hashCode()

    companion object {
        private val Pattern = Regex("""1(\.\d{1,2}){8,20}""")

        /** Null for something that isn't one. What a newer app added is left out, what an older one lacks is the first choice. */
        fun of(code: String?): Avatar? {
            if (code == null || !Pattern.matches(code)) return null
            val numbers = code.split('.').drop(1).map { it.toInt() }
            return Avatar(Part.entries.map { part -> numbers.getOrElse(part.ordinal) { 0 }.takeIf { it < part.choices } ?: 0 })
        }

        fun random(random: Random = Random.Default) = Avatar(
            Part.entries.map { part ->
                when (part) {
                    Part.Mood -> 0
                    // Most faces have neither.
                    Part.Beard, Part.Glasses, Part.Extra -> if (random.nextInt(3) == 0) random.nextInt(part.choices) else 0
                    else -> random.nextInt(part.choices)
                }
            },
        )

        val Default = Avatar(Part.entries.map { part -> when (part) { Part.Skin -> 3; Part.Hair -> 2; Part.ClothesColor -> 3; Part.Ground -> 1; else -> 0 } })
    }
}

private val AvatarKey = stringPreferencesKey("myAvatar")

/** One's own face, or null before one was made. */
val Context.myAvatar: Flow<String?> get() = dataStore.data.map { it[AvatarKey] }.distinctUntilChanged()

suspend fun Context.keepMyAvatar(avatar: Avatar?) {
    dataStore.edit { if (avatar == null) it.remove(AvatarKey) else it[AvatarKey] = avatar.code }
}
