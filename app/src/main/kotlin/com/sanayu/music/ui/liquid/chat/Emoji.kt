package com.sanayu.music.ui.liquid.chat

import androidx.annotation.StringRes
import com.sanayu.music.R

/** The six a long press offers first. */
internal val QuickReactions = listOf("❤️", "😂", "😮", "😢", "🙏", "👍")

internal enum class EmojiGroup(val sign: String, @param:StringRes val label: Int, emoji: String) {
    Faces(
        "😀", R.string.emoji_faces,
        "😀 😃 😄 😁 😆 😅 🤣 😂 🙂 🙃 😉 😊 😇 🥰 😍 🤩 😘 😗 😚 😙 🥲 😋 😛 😜 🤪 😝 🤑 🤗 🤭 🤫 🤔 🤐 🤨 😐 😑 😶 😏 😒 🙄 😬 🤥 😌 😔 😪 🤤 😴 😷 🤒 🤕 🤢 🤮 🤧 🥵 🥶 🥴 😵 🤯 🤠 🥳 😎 🤓 🧐 😕 😟 🙁 😮 😯 😲 😳 🥺 😦 😧 😨 😰 😥 😢 😭 😱 😖 😣 😞 😓 😩 😫 🥱 😤 😡 😠 🤬 😈 👿 💀 💩 🤡 👻 👽 🤖 😺 😸 😹 😻 😼 😽 🙀 😿 😾 🙈 🙉 🙊",
    ),
    Love(
        "❤️", R.string.emoji_love,
        "❤️ 🧡 💛 💚 💙 💜 🤎 🖤 🤍 💔 💕 💞 💓 💗 💖 💘 💝 💟 💋 💌 💍 💐 🌹 🥀 👩‍❤️‍👨 💏 💑 👫 👭 👬 🫂 ✨ ⭐ 🌟 💫 🔥 💯 💢 💥 💦 💤",
    ),
    People(
        "👋", R.string.emoji_people,
        "👋 🤚 🖐️ ✋ 🖖 👌 🤏 ✌️ 🤞 🤟 🤘 🤙 👈 👉 👆 👇 ☝️ 👍 👎 ✊ 👊 🤛 🤜 👏 🙌 👐 🤲 🤝 🙏 ✍️ 💅 🤳 💪 👂 👀 👅 👄 👶 👧 👦 👩 👨 👵 👴 🙅 🙆 💁 🙋 🙇 🤦 🤷 💃 🕺 🚶 🏃 👑 🎓 🕶️ 👗 👠 👟 🎒",
    ),
    Nature(
        "🐶", R.string.emoji_nature,
        "🐶 🐱 🐭 🐹 🐰 🦊 🐻 🐼 🐨 🐯 🦁 🐮 🐷 🐸 🐵 🐔 🐧 🐦 🐤 🦄 🐝 🦋 🐢 🐍 🐙 🐬 🐳 🐘 🌸 🌺 🌻 🌼 🌷 🌱 🌳 🌴 🌵 🍀 🍁 🍂 🌍 🌙 🌚 🌝 ☀️ ⛅ ☁️ 🌧️ ⛈️ ❄️ ☃️ 🌈 🌊 ☔",
    ),
    Food(
        "🍕", R.string.emoji_food,
        "🍏 🍎 🍐 🍊 🍋 🍌 🍉 🍇 🍓 🍒 🍑 🥭 🍍 🥥 🍅 🥑 🌽 🌶️ 🍞 🧀 🥚 🍳 🥞 🍔 🍟 🍕 🌭 🥪 🌮 🌯 🥗 🍝 🍜 🍲 🍛 🍣 🍱 🥟 🍚 🍦 🍩 🍪 🎂 🍰 🧁 🍫 🍬 🍭 🍿 ☕ 🍵 🥤 🍼 🍹 🥂",
    ),
    Fun(
        "🎵", R.string.emoji_fun,
        "🎵 🎶 🎧 🎤 🎸 🎹 🥁 🎷 🎺 🎻 📻 🎬 🎨 🎮 🎲 🎯 ⚽ 🏀 🏏 🏸 🏆 🥇 🎉 🎊 🎁 🎈 🪔 🎄 🎆 🎇 🚗 🏍️ 🚌 🚆 ✈️ 🚀 🏠 🏖️ 🏔️ 🗺️ 📱 💻 📷 📚 💰 💡 ⏰ 🔔 🔒 ✅ ❌ ❓ ❗ ♾️ 🇮🇳",
    );

    val emoji: List<String> = emoji.split(' ')
}

/** The app's own stickers: a big emoji over a few words, drawn by the phone that shows them. */
internal enum class StickerPack(@param:StringRes val label: Int, val stickers: List<String>) {
    Love(R.string.stickers_love, listOf("🥰 Pyaar hai", "🤗 Jaldi milo", "🥺 Miss you", "😘 Muaah", "💍 Sirf tum", "🫶 Love you", "🌹 For you", "😍 Uff!")),
    Mood(R.string.stickers_mood, listOf("😂 Mar gaya", "😭 Bas karo", "😤 Gussa hoon", "🙄 Achha ji?", "🥱 Bore", "🤦 Hey Bhagwan", "😎 Swag", "🫠 Ho gaya")),
    Talk(R.string.stickers_talk, listOf("🙏 Sorry yaar", "👍 Theek hai", "🤝 Pakka", "🙌 Kya baat!", "👀 Bolo bolo", "🏃 Aa raha hoon", "☕ Chai?", "🌙 Good night")),
    Music(R.string.stickers_music, listOf("🎧 Saath suno", "🔥 Kya gaana hai", "💃 Nachooo", "🎶 Ye wala", "🔁 Ek baar aur", "🔊 Volume badhao", "🥹 Dil chhu gaya", "⏭️ Next!")),
}

/** "🤗 Jaldi milo" as its picture and its words. */
internal fun stickerParts(text: String): Pair<String, String> {
    val at = text.indexOf(' ')
    return if (at < 0) text to "" else text.take(at) to text.drop(at + 1).trim()
}

private const val JOINER = 0x200D

private fun isEmojiBase(c: Int) =
    c in 0x1F000..0x1FAFF || c in 0x2600..0x27BF || c in 0x2B00..0x2BFF || c in 0x2300..0x23FF || c in 0x2190..0x21FF || c == 0x203C || c == 0x2049 || c == 0x3030 || c == 0x303D

/** How many emoji [text] is, or 0 when there is anything else in it. */
internal fun countEmoji(text: String): Int {
    var count = 0
    var flagHalves = 0
    var joined = false
    var i = 0
    while (i < text.length) {
        val c = text.codePointAt(i)
        i += Character.charCount(c)
        when {
            c == JOINER -> { if (count == 0) return 0; joined = true; continue }
            c == 0xFE0F || c in 0x1F3FB..0x1F3FF -> if (count == 0) return 0
            Character.isWhitespace(c) -> Unit
            c in 0x1F1E6..0x1F1FF -> { if (flagHalves++ % 2 == 0) count++ }
            isEmojiBase(c) -> if (!joined) count++
            else -> return 0
        }
        joined = false
    }
    return count
}
