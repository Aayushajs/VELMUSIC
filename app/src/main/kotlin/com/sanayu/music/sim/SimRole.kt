package com.sanayu.music.sim

import android.app.role.RoleManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Singleton

/**
 * What SIM Call Priority needs Android to let this app be. That is the app for caller ID, beside the phone's own Phone
 * app, which goes on handling every call ([SimBeside]). Up to 1.1.3 it was the Phone app itself, and it still can be
 * for whoever chose that, until they go over to the other ([SimPhone]).
 *
 * The parts behind either are switched off in the manifest until their owner wants them, so nobody else is offered this
 * app for any of it. Without them it can't stay what it was.
 */
@Singleton
class SimRole @Inject constructor(@ApplicationContext private val context: Context, private val notifications: SimNotifications) {
    private val roles get() = if (Build.VERSION.SDK_INT >= 29) context.getSystemService(RoleManager::class.java) else null

    /** From Android 10 on, which is where the role came in. */
    val supported: Boolean
        get() = context.packageManager.hasSystemFeature(PackageManager.FEATURE_TELEPHONY) && roles?.isRoleAvailable(RoleManager.ROLE_CALL_SCREENING) == true

    /** This is the phone's Phone app, and handles all SIM calls. */
    val isPhoneApp: Boolean get() = roles?.isRoleHeld(RoleManager.ROLE_DIALER) == true

    private val isCallerId: Boolean get() = roles?.isRoleHeld(RoleManager.ROLE_CALL_SCREENING) == true

    /** What is still to be allowed for doing it beside the Phone app. */
    val missing: List<String> get() = SimBeside.PERMISSIONS.filter { ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED }

    /** It is done beside the Phone app. Never both ways at once. */
    val beside: Boolean get() = isCallerId && !isPhoneApp && missing.isEmpty()

    /** Everything is there for a call to make way, one way or the other. */
    val held: Boolean get() = isPhoneApp || beside

    /** Android's question about caller ID is behind us. */
    val answered: Boolean get() = isCallerId

    /** A SIM call is on: not the moment to hand it to another app. */
    @Volatile internal var busy = false

    /** Android's question to the owner. */
    @RequiresApi(29)
    fun request(): Intent? {
        offer()
        return roles?.createRequestRoleIntent(RoleManager.ROLE_CALL_SCREENING)
    }

    /** Puts this app among those to choose from. */
    fun offer() = switch(BESIDE, on = true)

    /** Android's own page for choosing the Phone app and the one for caller ID, among others. */
    fun chooser(): Intent = Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /** Android's page about this app: its permissions, and "Allow restricted settings" in the menu. */
    fun aboutApp(): Intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /** What can be seen of a ringing call, and where to change that. */
    fun sight() = notifications.sight()
    fun sightSettings() = notifications.settings(sight()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /**
     * Android takes back the permissions that came with being the Phone app, and closes this app to do so. What there
     * is to say about it is therefore said first: with [staying], that this pair's calls go on making way once their
     * owner has allowed again what went with it.
     */
    fun leavePhoneApp(staying: String? = null) {
        if (busy) return
        if (isPhoneApp) { if (staying != null) notifications.finish(staying) else notifications.left(chooser()) }
        switch(PHONE_APP, on = false)
    }

    /** Nobody's calls make way any more. */
    fun release() {
        if (busy) return
        switch(BESIDE, on = false)
        leavePhoneApp()
    }

    private fun switch(parts: List<Class<*>>, on: Boolean) {
        val wanted = if (on) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DEFAULT
        for (part in parts) {
            val name = ComponentName(context, part)
            runCatching {
                if (context.packageManager.getComponentEnabledSetting(name) != wanted) context.packageManager.setComponentEnabledSetting(name, wanted, PackageManager.DONT_KILL_APP)
            }.onFailure { Timber.tag("Sim").w(it, "parts for calls") }
        }
    }

    private companion object {
        val PHONE_APP = listOf(SimCallService::class.java, SimDialActivity::class.java)
        val BESIDE = listOf(SimScreeningService::class.java, SimStateReceiver::class.java)
    }
}
