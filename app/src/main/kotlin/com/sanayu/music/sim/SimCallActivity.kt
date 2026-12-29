package com.sanayu.music.sim

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.annotation.RequiresApi
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.sanayu.music.ui.liquid.call.SimCallScreen
import com.sanayu.music.ui.theme.SanayuTheme
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.delay
import javax.inject.Inject

/** A SIM call's page, over the lock screen if need be. */
@RequiresApi(29)
@AndroidEntryPoint
class SimCallActivity : ComponentActivity() {
    @Inject lateinit var phone: SimPhone

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setShowWhenLocked(true)
        setTurnScreenOn(true)
        enableEdgeToEdge(SystemBarStyle.dark(0), SystemBarStyle.dark(0))
        if (savedInstanceState == null) answered(intent)
        setContent {
            val calls by phone.calls.collectAsState()
            val sound by phone.sound.collectAsState()
            val madeWay by phone.madeWay.collectAsState()
            // How it ended stays readable for a moment.
            var last by remember { mutableStateOf<SimCall?>(null) }
            LaunchedEffect(calls) {
                if (calls.isNotEmpty()) last = calls.last()
                else { delay(1_400); finishAndRemoveTask() }
            }
            SanayuTheme(darkTheme = true) {
                SimCallScreen(
                    calls = calls.ifEmpty { listOfNotNull(last?.copy(phase = SimPhase.Ended)) },
                    sound = sound,
                    madeWay = madeWay,
                    phone = phone,
                    onAdd = { startActivity(Intent(this, SimDialActivity::class.java)) },
                )
            }
        }
    }

    override fun onStart() {
        super.onStart()
        phone.onPage(true)
    }

    override fun onStop() {
        phone.onPage(false)
        super.onStop()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        answered(intent)
    }

    private fun answered(intent: Intent) {
        val id = intent.getStringExtra(ANSWER) ?: return
        if (phone.calls.value.any { it.id == id && it.phase == SimPhase.Ringing }) phone.answer(id)
    }

    // The volume keys quiet the ringing, as on any phone.
    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if ((keyCode == KeyEvent.KEYCODE_VOLUME_DOWN || keyCode == KeyEvent.KEYCODE_VOLUME_UP) && phone.calls.value.any { it.phase == SimPhase.Ringing }) {
            phone.silence()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    companion object {
        private const val ANSWER = "answer"

        fun show(context: Context) = Intent(context, SimCallActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        fun answer(context: Context, call: String) = show(context).setAction("answer").putExtra(ANSWER, call)
    }
}
