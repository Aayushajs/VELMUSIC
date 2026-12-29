package com.sanayu.music.call

import android.Manifest
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.sanayu.music.ui.liquid.call.CallScreen
import com.sanayu.music.ui.theme.SanayuTheme
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

/** What the owner said no to, and what that stops. */
enum class Refused { Microphone, Camera }

/**
 * The call's own page, over the lock screen if need be. Every call is started and answered through it, because
 * this is where the microphone and the camera are asked for, and only when they are needed.
 */
@AndroidEntryPoint
class CallActivity : ComponentActivity() {
    @Inject lateinit var calls: CallManager
    @Inject lateinit var engine: WebRtcEngine
    @Inject lateinit var phone: CallPhone

    private sealed interface Wish {
        val camera: Boolean

        data class Place(val pair: String, override val camera: Boolean) : Wish
        data class Answer(val call: String, override val camera: Boolean) : Wish
        data object Camera : Wish { override val camera = true }
    }

    private var wish by mutableStateOf<Wish?>(null)
    private var refused by mutableStateOf<Refused?>(null)

    private val ask = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { settle() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
        }
        enableEdgeToEdge(SystemBarStyle.dark(0), SystemBarStyle.dark(0))
        volumeControlStream = AudioManager.STREAM_VOICE_CALL
        engine.warm()
        // Made again after a turn or by the system, the page only shows; what it was opened for has been done.
        if (savedInstanceState == null) open(intent)
        setContent {
            val call by calls.state.collectAsState()
            LaunchedEffect(call == null, wish, refused) {
                if (call == null && wish == null && refused == null) finish()
            }
            val awake = call?.let { it.live && (it.phase.ringing || it.showsVideo || it.camera) } == true
            LaunchedEffect(awake) {
                if (awake) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
            SanayuTheme(darkTheme = true) {
                CallScreen(
                    call = call,
                    calls = calls,
                    refused = refused,
                    onAnswer = { withCamera -> call?.let { want(Wish.Answer(it.id, withCamera)) } },
                    onCamera = { if (it) want(Wish.Camera) else calls.setCamera(false) },
                    onAgain = { call?.let { want(Wish.Place(it.pair, it.video)) } },
                    onSettings = { refused = null; startActivity(CallPermissions.appSettings(this)) },
                    onForgetRefusal = { refused = null },
                    onClose = { if (call?.live == false) calls.dismiss(); finish() },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        open(intent)
    }

    private fun open(intent: Intent) {
        val pair = intent.getStringExtra(PLACE)
        val answer = intent.getStringExtra(ANSWER)
        when {
            // A call that is on already is shown instead.
            pair != null && calls.state.value?.live != true -> want(Wish.Place(pair, intent.getBooleanExtra(VIDEO, false)))
            answer != null && calls.state.value?.id == answer -> want(Wish.Answer(answer, calls.state.value?.video == true))
        }
    }

    private fun want(new: Wish) {
        refused = null
        wish = new
        val missing = buildList {
            if (new != Wish.Camera && !CallPermissions.microphone(this@CallActivity)) add(Manifest.permission.RECORD_AUDIO)
            if (new.camera && !CallPermissions.camera(this@CallActivity)) add(Manifest.permission.CAMERA)
        }
        if (missing.isEmpty()) return settle()
        // Android's question can't be shown over the lock screen.
        val lock = getSystemService(KeyguardManager::class.java)
        if (lock.isKeyguardLocked) lock.requestDismissKeyguard(this, null)
        ask.launch(missing.toTypedArray())
    }

    /** Does what was wished for with what was allowed. */
    private fun settle() {
        val now = wish ?: return
        val camera = now.camera && CallPermissions.camera(this)
        if (now != Wish.Camera && !CallPermissions.microphone(this)) {
            refused = Refused.Microphone
            wish = null
            return
        }
        // Without the camera it is still a call.
        if (now.camera && !camera) refused = Refused.Camera
        when (now) {
            is Wish.Place -> calls.place(now.pair, camera)
            is Wish.Answer -> if (calls.state.value?.id == now.call) calls.answer(camera)
            Wish.Camera -> if (camera) calls.setCamera(true)
        }
        wish = null
    }

    override fun onStart() {
        super.onStart()
        calls.onScreen(true)
    }

    override fun onStop() {
        calls.onScreen(false)
        super.onStop()
    }

    // The volume keys quiet the ringing, as on any phone.
    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if ((keyCode == KeyEvent.KEYCODE_VOLUME_DOWN || keyCode == KeyEvent.KEYCODE_VOLUME_UP) && calls.state.value?.phase == CallPhase.Incoming) {
            phone.hush()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    companion object {
        private const val PLACE = "place"
        private const val VIDEO = "video"
        private const val ANSWER = "answer"

        fun show(context: Context) = Intent(context, CallActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        fun place(context: Context, pair: String, video: Boolean) = show(context).putExtra(PLACE, pair).putExtra(VIDEO, video)

        // The action keeps this one's PendingIntent apart from the one that only shows.
        fun answer(context: Context, call: String) = show(context).setAction("answer").putExtra(ANSWER, call)
    }
}
