package com.sanayu.music.sim

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.telecom.PhoneAccount
import android.telecom.TelecomManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.sanayu.music.R
import com.sanayu.music.ui.liquid.call.SimDialScreen
import com.sanayu.music.ui.theme.SanayuTheme
import timber.log.Timber

/**
 * The keys to dial with: Android only lets an app that has them be the Phone app, and sends every number that is
 * tapped somewhere here. Switched off in the manifest until [SimRole] is asked for.
 */
class SimDialActivity : ComponentActivity() {
    private var number by mutableStateOf("")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(SystemBarStyle.dark(0), SystemBarStyle.dark(0))
        number = savedInstanceState?.getString(NUMBER) ?: given(intent)
        setContent {
            SanayuTheme(darkTheme = true) { SimDialScreen(number, { number = it.take(40) }, ::dial, ::voicemail, ::finish) }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        given(intent).takeIf { it.isNotEmpty() }?.let { number = it }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(NUMBER, number)
    }

    /** Only put there: nothing is dialled until its owner says so. */
    private fun given(intent: Intent) = intent.data?.takeIf { it.scheme == PhoneAccount.SCHEME_TEL }?.schemeSpecificPart.orEmpty()

    private fun dial() { if (number.isNotBlank()) place(Uri.fromParts(PhoneAccount.SCHEME_TEL, number, null)) }
    private fun voicemail() = place(Uri.fromParts(PhoneAccount.SCHEME_VOICEMAIL, "", null))

    private fun place(to: Uri) {
        try {
            // Android itself takes over for an emergency number, and asks which SIM if it has to.
            getSystemService(TelecomManager::class.java).placeCall(to, Bundle())
            finish()
        } catch (e: SecurityException) {
            Timber.tag("Sim").w("not allowed to dial")
            Toast.makeText(this, R.string.sim_cannot_dial, Toast.LENGTH_LONG).show()
        }
    }

    private companion object {
        const val NUMBER = "number"
    }
}
