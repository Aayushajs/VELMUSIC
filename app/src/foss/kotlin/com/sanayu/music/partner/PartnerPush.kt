package com.sanayu.music.partner

import android.content.Context

/** The FOSS build has no Firebase, so a closed app can't be reached: it can only tell the partner. */
object PartnerPush {
    const val CAN_RECEIVE = false

    fun register(context: Context, repository: PartnerRepository) = Unit
}
