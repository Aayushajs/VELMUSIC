package com.sanayu.music.sim

/** What the phone is doing, as Android tells every app that may ask. */
enum class PhoneBusy { Idle, Ringing, Talking }

/**
 * What is known of the SIM calls without being the Phone app: one number per call, before it rings or is dialled,
 * and whether the phone rings or is in use. Not every call's number is told: a withheld one isn't. So this follows
 * just one thing, whether the only call there is is the partner's, and gives up at the first sign of another.
 */
data class BesideCalls(
    /** The pair whose partner the only call is with; null without a call, or when it isn't theirs for certain. */
    val pair: String? = null,
    /** There is a call that isn't the partner's, or there have been others besides. Until the phone is idle again. */
    val unclear: Boolean = false,
    /** The partner's call has been picked up, or was dialled from here. */
    val talking: Boolean = false,
) {
    /** The phone's state has changed. */
    fun now(state: PhoneBusy): BesideCalls = when (state) {
        PhoneBusy.Idle -> BesideCalls()
        PhoneBusy.Talking -> if (pair != null) copy(talking = true) else this
        // The partner's own call ringing. Once they are talking, or when nobody was announced, it is one that was never told of.
        PhoneBusy.Ringing -> if (pair != null && !talking) this else UNCLEAR
    }

    /** A call was dialled here, to the partner of [pair] or to somebody else. */
    fun dialled(pair: String?): BesideCalls = if (pair != null && (this == BesideCalls() || this == BesideCalls(pair, talking = true))) BesideCalls(pair, talking = true) else UNCLEAR

    /** This app dialled the partner of [pair] itself, on an idle phone, and now the phone is in use. Some phones never announce that call. */
    fun owned(pair: String): BesideCalls = if (this == BesideCalls()) BesideCalls(pair, talking = true) else this

    /** A call comes in, from the partner of [pair] or from somebody else, while the phone is in [state]. */
    fun comes(pair: String?, state: PhoneBusy): BesideCalls = when {
        state == PhoneBusy.Idle && pair != null -> BesideCalls(pair)
        else -> UNCLEAR
    }

    /** The pair whose partner's call makes way for one that comes in from somebody else, or null. */
    fun makesWay(from: String?, state: PhoneBusy): String? = pair?.takeIf { !unclear && state == PhoneBusy.Talking && from != it }

    /**
     * The same for one that rings although nobody announced it: withheld, or a phone that keeps that to itself. The
     * partner is being talked to, so it can't be them.
     */
    fun makesWayUnannounced(): String? = pair?.takeIf { !unclear && talking }

    companion object {
        val UNCLEAR = BesideCalls(unclear = true)
    }
}
