package com.sanayu.music.watch

import android.app.PictureInPictureParams
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.util.Rational
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.sanayu.music.constants.PureBlackKey
import com.sanayu.music.ui.liquid.watch.PlayerScreen
import com.sanayu.music.ui.theme.SanayuTheme
import com.sanayu.music.utils.dataStore
import com.sanayu.music.utils.get
import dagger.hilt.android.AndroidEntryPoint

/** A page of its own, so that a film can turn sideways and shrink into a small window while the app stays as it was. */
@AndroidEntryPoint
class CinemaPlayerActivity : ComponentActivity() {
    private val cinema: CinemaPlayer by viewModels()
    private var small by mutableStateOf(false)
    private var wide by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes = window.attributes.apply { layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES }
        }
        turned(resources.configuration)
        // After the system ended the app the page comes back with the intent it had; what was on by then may be another episode.
        if (savedInstanceState?.getString(TITLE) != null) open(savedInstanceState) else open(intent)
        setContent {
            SanayuTheme(darkTheme = true, pureBlack = dataStore.get(PureBlackKey, false)) {
                LaunchedEffect(cinema.wantsToPlay, cinema.ratio, cinema.web) {
                    if (cinema.wantsToPlay) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    if (canShrink && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) runCatching { setPictureInPictureParams(shrinking()) }
                }
                PlayerScreen(
                    cinema = cinema,
                    wide = wide,
                    small = small,
                    onTurn = {
                        requestedOrientation = if (wide) ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT else ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                    },
                    onShrink = if (canShrink && cinema.web == null) ({ shrink() }) else null,
                    onClose = ::finish,
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        open(intent)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(TITLE, cinema.titleId ?: return)
        outState.putString(EPISODE, cinema.episode?.key)
        outState.putString(WITH, cinema.party?.place?.key)
    }

    private fun open(intent: Intent) = open(intent.extras ?: Bundle.EMPTY)

    private fun open(what: Bundle) {
        val id = what.getString(TITLE) ?: return finish()
        cinema.open(id, what.getString(EPISODE), Place.of(what.getString(WITH)))
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        turned(newConfig)
    }

    private fun turned(to: Configuration) {
        wide = to.orientation == Configuration.ORIENTATION_LANDSCAPE
        val bars = WindowCompat.getInsetsController(window, window.decorView)
        bars.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (wide) bars.hide(WindowInsetsCompat.Type.systemBars()) else bars.show(WindowInsetsCompat.Type.systemBars())
        bars.isAppearanceLightStatusBars = false
        bars.isAppearanceLightNavigationBars = false
    }

    // The small window

    private val canShrink by lazy { packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE) }

    private fun shrinking(): PictureInPictureParams = PictureInPictureParams.Builder()
        // Android refuses anything narrower or wider than these.
        .setAspectRatio(Rational((cinema.ratio.coerceIn(0.45f, 2.35f) * 1000).toInt(), 1000))
        .apply { if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) setAutoEnterEnabled(cinema.wantsToPlay && cinema.web == null) }
        .build()

    private fun shrink() {
        if (canShrink) runCatching { enterPictureInPictureMode(shrinking()) }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S && cinema.playing && cinema.web == null) shrink()
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        small = isInPictureInPictureMode
    }

    override fun onStop() {
        super.onStop()
        // Also when the small window is closed.
        if (!isChangingConfigurations) cinema.hidden()
    }

    companion object {
        private const val TITLE = "title"
        private const val EPISODE = "episode"
        private const val WITH = "with"

        fun intent(context: Context, titleId: String, episode: String? = null, with: Place? = null): Intent =
            Intent(context, CinemaPlayerActivity::class.java)
                .putExtra(TITLE, titleId)
                .putExtra(EPISODE, episode?.takeIf { it.isNotEmpty() })
                .putExtra(WITH, with?.key)
    }
}
