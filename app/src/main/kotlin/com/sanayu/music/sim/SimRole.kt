package com.sanayu.music.sim

import android.app.role.RoleManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.annotation.RequiresApi
import dagger.hilt.android.qualifiers.ApplicationContext
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Being the phone's Phone app. Android shows a call's number, and lets a certain call be ended, to that app only.
 * It takes over every SIM call, so it is offered to Android only while its owner wants SIM Call Priority: the
 * parts that make this app a Phone app are switched off in the manifest. Without them it can't stay the Phone
 * app. Which one follows is up to Android: an app can neither ask who it was before, nor put it back.
 */
@Singleton
class SimRole @Inject constructor(@ApplicationContext private val context: Context, private val notifications: SimNotifications) {
    private val roles get() = if (Build.VERSION.SDK_INT >= 29) context.getSystemService(RoleManager::class.java) else null

    /** From Android 10 on, which is where the role came in. */
    val supported: Boolean
        get() = context.packageManager.hasSystemFeature(PackageManager.FEATURE_TELEPHONY) && roles?.isRoleAvailable(RoleManager.ROLE_DIALER) == true

    val held: Boolean get() = roles?.isRoleHeld(RoleManager.ROLE_DIALER) == true

    /** A SIM call is on: not the moment to hand it to another app. */
    @Volatile internal var busy = false

    /** Android's question to the owner. */
    @RequiresApi(29)
    fun request(): Intent? {
        offer()
        return roles?.createRequestRoleIntent(RoleManager.ROLE_DIALER)
    }

    /** Puts this app among those to choose from. */
    fun offer() { switch(on = true) }

    /** Android's own page for choosing the Phone app, among others. */
    fun chooser(): Intent = Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /** What can be seen of a ringing call, and where to change that. */
    fun sight() = notifications.sight()
    fun sightSettings() = notifications.settings(sight()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /**
     * Android takes back the permissions that came with being the Phone app, and closes this app to do so. What there
     * is to say about it is therefore said first.
     */
    fun release() {
        if (busy) return
        if (held) notifications.left(chooser())
        switch(on = false)
    }

    private fun switch(on: Boolean) {
        val wanted = if (on) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DEFAULT
        for (part in listOf(SimCallService::class.java, SimDialActivity::class.java)) {
            val name = ComponentName(context, part)
            runCatching {
                if (context.packageManager.getComponentEnabledSetting(name) != wanted) context.packageManager.setComponentEnabledSetting(name, wanted, PackageManager.DONT_KILL_APP)
            }.onFailure { Timber.tag("Sim").w(it, "phone app parts") }
        }
    }
}
