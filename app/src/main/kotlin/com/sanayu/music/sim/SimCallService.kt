@file:Suppress("DEPRECATION")

package com.sanayu.music.sim

import android.telecom.Call
import android.telecom.CallAudioState
import android.telecom.InCallService
import androidx.annotation.RequiresApi
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

/**
 * Where Android tells its Phone app about SIM calls. Switched off in the manifest until [SimRole] is asked for.
 * Android rings by itself, and shows emergency calls and anything this service fails at with its own Phone app.
 */
@RequiresApi(29)
@AndroidEntryPoint
class SimCallService : InCallService() {
    @Inject lateinit var phone: SimPhone

    override fun onCreate() {
        super.onCreate()
        phone.attach(this)
    }

    override fun onCallAdded(call: Call) = phone.added(call)
    override fun onCallRemoved(call: Call) = phone.removed(call)

    @Deprecated("Deprecated in Java")
    override fun onCallAudioStateChanged(state: CallAudioState) = phone.heardOn(state)

    // The notification of a ringing call covers the screen by itself.
    override fun onBringToForeground(showDialpad: Boolean) {
        runCatching { startActivity(SimCallActivity.show(this)) }
    }

    override fun onDestroy() {
        phone.detach(this)
        super.onDestroy()
    }
}
