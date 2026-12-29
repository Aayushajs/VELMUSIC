package com.sanayu.music.sim

enum class SimPhase { Ringing, Dialing, Active, Holding, Other, Ended }

/** What deciding needs to know of one call. [number] is null when it isn't known for certain. */
data class SimCallFacts(
    val id: String,
    val phase: SimPhase,
    /** In E.164, such as +919876543210. */
    val number: String?,
    /** Over the mobile network, by one of the phone's SIMs. */
    val carrier: Boolean = true,
    val emergency: Boolean = false,
    val conference: Boolean = false,
)

/**
 * SIM Call Priority: the partner's call makes way when somebody else rings. Answers the id of the one call to
 * end, or null. It ends a real conversation, so anything out of the ordinary, or not known for sure, means null.
 */
fun partnerCallToEnd(calls: List<SimCallFacts>, partners: Set<String>): String? {
    val live = calls.filter { it.phase != SimPhase.Ended }
    if (live.size != 2 || live.any { !it.carrier || it.emergency || it.conference }) return null
    val talking = live.singleOrNull { it.phase == SimPhase.Active } ?: return null
    val ringing = live.singleOrNull { it.phase == SimPhase.Ringing } ?: return null
    val number = talking.number ?: return null
    // The partner ringing a second time isn't somebody else.
    return talking.id.takeIf { number in partners && ringing.number != number }
}

/**
 * [partnerCallToEnd] over the news of the calls as it comes in, in whatever order. A call is ended once, however
 * much more is heard of it until it is over. And a call that rang before the talking began ends nothing: its
 * owner saw it ringing, and answered the partner all the same.
 */
class MakeWay {
    private val rang = HashSet<String>()
    private val early = HashSet<String>()
    private val ended = HashSet<String>()

    fun next(calls: List<SimCallFacts>, partners: Set<String>): String? {
        val here = calls.mapTo(HashSet()) { it.id }
        for (known in listOf(rang, early, ended)) known.retainAll(here)
        val talking = calls.any { it.phase == SimPhase.Active }
        calls.filter { it.phase == SimPhase.Ringing }.forEach { if (rang.add(it.id) && !talking) early += it.id }
        val id = partnerCallToEnd(calls, partners) ?: return null
        return id.takeIf { calls.none { it.phase == SimPhase.Ringing && it.id in early } && ended.add(id) }
    }
}

private val E164 = Regex("""\+[1-9]\d{7,14}""")

fun isE164(number: String?): Boolean = number != null && E164.matches(number)

/** Enough to recognise a number by, and no more: +91 ••••• 210. */
fun masked(number: String): String = number.take(3) + " ••••• " + number.takeLast(3)
