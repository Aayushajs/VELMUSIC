package com.sanayu.music.ui.liquid.settings

data class Release(
    val version: String,
    val date: String?,
    val summary: String?,
    val featured: List<Highlight> = emptyList(),
    val new: List<String> = emptyList(),
    val improved: List<String> = emptyList(),
    val fixed: List<String> = emptyList(),
)

data class Highlight(val title: String, val text: String, val route: String? = null)

/**
 * Release history shipped with the app. The list is sorted here so adding a future release
 * cannot accidentally put an older release above it in What's New.
 */
val SanayuReleases: List<Release> = sortReleaseHistory(listOf(
    Release(
        version = "1.1.8",
        date = null,
        summary = "One film, one phone, both of you watching.",
        new = listOf(
            "Watch a film together when only one of you has it. It plays from that phone to the other at the same moment, with its own picture and sound, even when you are in different places. Both phones need this version.",
            "See when your partner was last here, at the top of your chat.",
        ),
        fixed = listOf(
            "A photo in a chat could show a different picture, often an old one. Each photo now shows the right one.",
            "Opening a film together a second time no longer says you aren't together any more.",
        ),
    ),
    Release(
        version = "1.1.6",
        date = null,
        summary = "The same Sanayu in less than half the size.",
        improved = listOf(
            "The download is about 13 MB, down from 31 MB, with every feature still there.",
            "If you are linked with a partner, Sanayu fetches the part it needs for internet calls (4 MB) by itself, once, the first time you open it with internet.",
        ),
    ),
    Release(
        version = "1.1.5",
        date = null,
        summary = "Videos with your song, made from your own photos.",
        new = listOf(
            "Make a video of 10 to 30 seconds from your photos and videos, with your song playing. The best part of the song is already chosen, and you can pick another.",
            "Six new templates: music player, record, Polaroid, heart, ticket and film scene.",
            "Hearts, petals, sparkle, snow, soft lights or rain over the picture, and pictures and words that move.",
            "Save it to your gallery, or send it to WhatsApp, Instagram and other apps, as a video or a picture.",
        ),
        improved = listOf(
            "Changing the song in a room is easier: your own songs come first as covers, a tap plays a bit of one, and one button puts it on.",
        ),
    ),
    Release(
        version = "1.1.4",
        date = null,
        summary = "Calls that go through, and your own Phone app back.",
        new = listOf(
            "The call button asks how: a normal call from your SIM, or a voice or video call over the internet, which needs no number.",
            "A normal call made in Sanayu has its own page here. Calls you make in your Phone app stay there.",
            "Make way for other calls, right where you call from: a normal call with your partner ends by itself when someone else rings. It depends on your phone and operator, so try it once before you count on it. Your operator may still tell the other caller that you're on another call; an internet call keeps your SIM free.",
            "Each room keeps its own number for your partner. It stays on your phone.",
            "SIM Call Priority shows when it last ended a call, or why it didn't.",
        ),
        improved = listOf(
            "SIM Call Priority no longer makes Sanayu your Phone app. If you turned it on before, open its page and tap Use my own Phone app again.",
            "SIM Call Priority says what your phone will ask before you turn it on, and what to do when Android refuses.",
            "The double tick comes faster when your partner's phone is online.",
            "A new version is found sooner and shown on the home page, with a notification.",
        ),
        fixed = listOf(
            "Voice and video calls no longer end the moment they are answered. Both phones need this update.",
        ),
    ),
    Release(
        version = "1.1.3",
        date = null,
        summary = "Calls for the two of you, and films to watch together.",
        new = listOf(
            "Call your partner over the internet, with or without video, right from your room.",
            "SIM Call Priority: when you're on a normal SIM call with your partner and somebody else rings, your partner's call ends by itself so the new one can get through. It needs Android 10 or later and Call Waiting on your SIM, and makes Sanayu your Phone app while it is on. It is new and depends on your operator, so try it once before you count on it.",
            "Both kinds of calls have their own switch in Settings, Calls. SIM Call Priority is off until you turn it on, and a daily timer can limit it to certain hours.",
            "Watch films and series alone or together in a room, also videos from your own phone.",
            "Draw your own avatar, and your partner and rooms see it.",
        ),
        improved = listOf(
            "A second tick shows when a message has reached the other phone.",
            "Choosing a song to send is easier, and you can hear it first.",
            "Covers are smaller on a weak connection.",
        ),
        fixed = listOf(
            "An update that was already installed is no longer offered again.",
        ),
    ),
    Release(
        version = "1.1.2",
        date = null,
        summary = "Rooms and chats made new, in a smaller app that runs on more phones.",
        new = listOf(
            "Be in several rooms and linked with several people at once. Each has its own chat and songs, and your own queue waits for you.",
            "Chats have replies, reactions, stickers and an emoji panel, and you can delete a message for everyone.",
            "Change a room's theme and it changes for everyone in it.",
            "Put a song on a status, and send it to WhatsApp, Instagram or a chat in Sanayu.",
        ),
        improved = listOf(
            "Joining a room is simpler: copy the code, or share a link that opens in the app.",
            "You can see when a song is loading, the internet is slow or you are offline.",
            "The download is about a quarter smaller.",
            "Older 32-bit phones have their own version, and get its updates.",
            "Japanese lyrics are romanised only where they are written in kana.",
        ),
    ),
    Release(
        version = "1.1.1",
        date = null,
        summary = "A small tidy-up.",
        fixed = listOf(
            "The title of Make a status is no longer cut off on narrow phones.",
            "Songs you uploaded are no longer written to the phone's log.",
            "If you keep a Sanayu widget on your home screen, add it once more after this update.",
        ),
    ),
    Release(
        version = "1.1.0",
        date = null,
        summary = "Make a status, for everyone, with or without a partner. It is on Home.",
        new = listOf(
            "Ten topics: good morning, good night, suvichar, shayari, travel, love, festivals, birthday, attitude and friends.",
            "Twelve designs drawn for the app, from sunrise and chai to a postcard and a film roll.",
            "Lines in Hindi, Hinglish and English, with new ones every day, or write your own and sign it.",
            "Your photo: pinch and drag to place it, with six looks. Drag the words anywhere, and change their font, colour and size.",
            "Status or post size, shared straight to WhatsApp and Instagram or saved to your gallery.",
        ),
    ),
    Release(
        version = "1.0.0",
        date = null,
        summary = "The first Sanayu: a music app for two people who are far apart.",
        new = listOf(
            "Link two phones once with a code. After that your room is always open, and what one plays, both hear.",
            "Your own page, with a name you choose: two birds on a wire, weather that follows the song, and a chat with replies, voice messages, photos and songs.",
            "A notification when your partner plays something or writes, and three sweet notes a day.",
            "Miss you, hugs, good night, and a gentle way to make up after a fight.",
            "Days together, a countdown to your next meeting, a shared photo album, and your song.",
            "Viral on Reels: songs people use in Reels, in 22 categories.",
            "Status cards: five designs with your song and photo, ready for WhatsApp and Instagram.",
            "A new Discover that opens with music for the time of day, and Surprise us for one song by chance.",
            "Listen with friends: up to 32 phones on the same song, each with their own headphones.",
            "Music keeps playing when you leave the app, and stops when you swipe it away.",
            "Updates inside the app: when a new version is out, tap Update now.",
        ),
    ),
))

internal fun sortReleaseHistory(releases: List<Release>): List<Release> =
    releases.sortedWith(Comparator { left, right ->
        compareVersionKeys(right.version.releaseVersionKey(), left.version.releaseVersionKey())
    })

private fun String.releaseVersionKey(): List<Int> =
    removePrefix("v").split('.').map { it.toIntOrNull() ?: 0 }

private fun compareVersionKeys(left: List<Int>, right: List<Int>): Int {
    val length = maxOf(left.size, right.size)
    for (index in 0 until length) {
        val comparison = left.getOrElse(index) { 0 }.compareTo(right.getOrElse(index) { 0 })
        if (comparison != 0) return comparison
    }
    return 0
}
