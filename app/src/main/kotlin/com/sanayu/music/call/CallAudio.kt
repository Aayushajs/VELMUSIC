package com.sanayu.music.call

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.annotation.RequiresApi
import timber.log.Timber

/**
 * The phone's sound during a call. The music gives way through audio focus, the same way it does for any
 * other app, and comes back when the call lets go. Where the call is heard is Telecom's to say; [startRouting]
 * is for phones on which Telecom won't have this app's calls.
 */
internal class CallAudio(context: Context, private val onRoutes: (AudioRoute, Set<AudioRoute>) -> Unit, private val onFocus: (has: Boolean) -> Unit) {
    private val audio = context.getSystemService(AudioManager::class.java)
    private val main = Handler(Looper.getMainLooper())
    private var focus: AudioFocusRequest? = null
    private var tone: ToneGenerator? = null
    private var routing = false

    /** A call over the mobile network has the phone. */
    val inPhoneCall get() = runCatching { audio.mode == AudioManager.MODE_IN_CALL }.getOrDefault(false)
    val idle get() = runCatching { audio.mode == AudioManager.MODE_NORMAL }.getOrDefault(true)

    fun takeFocus(): Boolean {
        val request = focus ?: AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            .setOnAudioFocusChangeListener({ change -> onFocus(change > 0) }, main)
            .build().also { focus = it }
        return audio.requestAudioFocus(request) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
    }

    fun dropFocus() {
        focus?.let(audio::abandonAudioFocusRequest)
        focus = null
    }

    /** What the caller hears while the other phone rings, or when it is busy. Null for silence. */
    fun tone(which: Int?) {
        tone?.release()
        tone = null
        if (which == null) return
        // There is a limited number of these in the whole phone.
        tone = runCatching { ToneGenerator(AudioManager.STREAM_VOICE_CALL, 70).apply { startTone(which) } }.getOrNull()
    }

    // Without Telecom

    private val devices = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>?) = tell()
        override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>?) = tell()
    }
    private val changed: Any? = if (Build.VERSION.SDK_INT >= 31) AudioManager.OnCommunicationDeviceChangedListener { tell() } else null
    private var asked = AudioRoute.Earpiece

    fun startRouting() {
        if (routing) return
        routing = true
        audio.mode = AudioManager.MODE_IN_COMMUNICATION
        audio.registerAudioDeviceCallback(devices, main)
        if (Build.VERSION.SDK_INT >= 31) audio.addOnCommunicationDeviceChangedListener({ main.post(it) }, changed as AudioManager.OnCommunicationDeviceChangedListener)
        tell()
    }

    fun stopRouting() {
        if (!routing) return
        routing = false
        audio.unregisterAudioDeviceCallback(devices)
        if (Build.VERSION.SDK_INT >= 31) {
            audio.removeOnCommunicationDeviceChangedListener(changed as AudioManager.OnCommunicationDeviceChangedListener)
            audio.clearCommunicationDevice()
        } else {
            oldRoute(AudioRoute.Earpiece)
        }
        audio.mode = AudioManager.MODE_NORMAL
    }

    fun route(to: AudioRoute) {
        if (!routing) return
        asked = to
        runCatching { if (Build.VERSION.SDK_INT >= 31) newRoute(to) else oldRoute(to) }.onFailure { Timber.tag("Call").w(it, "route") }
        tell()
    }

    private fun tell() {
        if (!routing) return
        val there = outputs().mapNotNullTo(LinkedHashSet()) { it.route() }
        if (there.isEmpty()) there += AudioRoute.Speaker
        // What is plugged in takes the ear's place.
        if (AudioRoute.Wired in there) there -= AudioRoute.Earpiece
        val now = if (Build.VERSION.SDK_INT >= 31) audio.communicationDevice?.route() else null
        onRoutes(now?.takeIf { it in there } ?: asked.takeIf { it in there } ?: there.first(), there)
    }

    private fun outputs(): List<AudioDeviceInfo> =
        if (Build.VERSION.SDK_INT >= 31) audio.availableCommunicationDevices else audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).toList()

    private fun AudioDeviceInfo.route(): AudioRoute? = when (type) {
        AudioDeviceInfo.TYPE_BUILTIN_EARPIECE -> AudioRoute.Earpiece
        AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> AudioRoute.Speaker
        AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_USB_HEADSET -> AudioRoute.Wired
        AudioDeviceInfo.TYPE_BLUETOOTH_SCO, AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_HEARING_AID -> AudioRoute.Bluetooth
        else -> null
    }

    @RequiresApi(31)
    private fun newRoute(to: AudioRoute) {
        audio.availableCommunicationDevices.firstOrNull { it.route() == to }?.let(audio::setCommunicationDevice)
    }

    @Suppress("DEPRECATION")
    private fun oldRoute(to: AudioRoute) {
        if (to == AudioRoute.Bluetooth) {
            audio.isSpeakerphoneOn = false
            audio.startBluetoothSco()
            audio.isBluetoothScoOn = true
        } else {
            if (audio.isBluetoothScoOn) {
                audio.isBluetoothScoOn = false
                audio.stopBluetoothSco()
            }
            audio.isSpeakerphoneOn = to == AudioRoute.Speaker
        }
    }
}
