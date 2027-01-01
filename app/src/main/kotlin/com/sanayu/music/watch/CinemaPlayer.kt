package com.sanayu.music.watch

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.session.MediaSession
import com.music.innertube.SharedHttp
import com.sanayu.music.cinema.Episode
import com.sanayu.music.cinema.MediaCandidate
import com.sanayu.music.cinema.MediaValidator
import com.sanayu.music.cinema.Quality
import com.sanayu.music.cinema.Source
import com.sanayu.music.cinema.TitleDetails
import com.sanayu.music.cinema.ValidationResult
import com.sanayu.music.cinema.ValidationStatus
import com.sanayu.music.cinema.VideoFile
import com.sanayu.music.cinema.pick
import com.sanayu.music.network.connectionShared
import com.sanayu.music.network.pauseBeforeRetry
import com.sanayu.music.partner.PartnerChat
import com.sanayu.music.call.WebRtcEngine
import com.sanayu.music.partner.PartnerRepository
import com.sanayu.music.together.TogetherRooms
import com.sanayu.music.together.TogetherSession
import com.sanayu.music.together.WatchMedia
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import timber.log.Timber
import java.io.File
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import kotlin.math.abs

/** A sound or subtitle track to choose. */
data class TrackChoice(val label: String, val selected: Boolean, internal val group: Tracks.Group, internal val index: Int)

/**
 * Plays films, alone or in step with a [WatchParty]. It has a player of its own beside the music's: the two
 * take turns through audio focus, and the music's queue is never touched. Main thread only.
 */
@OptIn(UnstableApi::class)
@HiltViewModel
class CinemaPlayer @Inject constructor(
    @ApplicationContext private val context: Context,
    private val cinema: CinemaRepository,
    private val downloads: CinemaDownloads,
    private val session: TogetherSession,
    private val rooms: TogetherRooms,
    private val partners: PartnerRepository,
    private val chat: PartnerChat,
    private val videos: LocalVideos,
    private val engine: WebRtcEngine,
) : ViewModel() {
    enum class Problem {
        NoTitle, Network, Format,
        InvalidMedia, DurationMismatch, WrongContent,

        /** Its owner lets it play only on YouTube itself. */
        Elsewhere,
    }

    /** By the rules of the source the title is from. */
    private var validator = MediaValidator.forSource(null)
    private var activeCandidate: MediaCandidate? = null

    var validationResult by mutableStateOf<ValidationResult?>(null)
        private set

    private val http by lazy { SharedHttp.client.newBuilder().readTimeout(25, TimeUnit.SECONDS).build() }
    private val film: ExoPlayer = ExoPlayer.Builder(context)
        .setMediaSourceFactory(DefaultMediaSourceFactory(DefaultDataSource.Factory(context, OkHttpDataSource.Factory(http))))
        .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true)
        .setHandleAudioBecomingNoisy(true)
        .setSeekBackIncrementMs(SKIP_MS)
        .setSeekForwardIncrementMs(SKIP_MS)
        // Two minutes ahead rather than the usual fifty seconds: a slow moment of the connection then isn't noticed.
        .setLoadControl(
            DefaultLoadControl.Builder()
                .setBufferDurationsMs(AHEAD_MS, AHEAD_MS, DefaultLoadControl.DEFAULT_BUFFER_FOR_PLAYBACK_MS, DefaultLoadControl.DEFAULT_BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS)
                .setTargetBufferBytes(AHEAD_BYTES)
                .build()
        )
        .build()
    private var youTube: YouTubePlayer? = null

    /** The one in use: [film] for files, YouTube's own for what is only shown there. */
    var player: Player by mutableStateOf(film)
        private set
    val web: YouTubePlayer? get() = player as? YouTubePlayer
    private val listener = Listener()
    private val mediaSession = MediaSession.Builder(context, film).setId("cinema").build()

    var details by mutableStateOf<TitleDetails?>(null)
        private set
    var episode by mutableStateOf<Episode?>(null)
        private set
    var file by mutableStateOf<VideoFile?>(null)
        private set
    var offline by mutableStateOf(false)
        private set
    /** Null lets the connection decide. */
    var quality by mutableStateOf<Quality?>(null)
        private set
    var problem by mutableStateOf<Problem?>(null)
        private set
    var loading by mutableStateOf(true)
        private set
    var playing by mutableStateOf(false)
        private set
    /** Meant to play, loaded or not: what the big button shows. */
    var wantsToPlay by mutableStateOf(false)
        private set
    var speed by mutableStateOf(1f)
        private set
    var positionMs by mutableLongStateOf(0)
        private set
    var durationMs by mutableLongStateOf(0)
        private set
    var bufferedMs by mutableLongStateOf(0)
        private set
    var tracks by mutableStateOf(Tracks.EMPTY)
        private set
    var ratio by mutableStateOf(16f / 9f)
        private set
    /** Seconds until the next episode begins by itself; null when none is coming. */
    var nextIn by mutableStateOf<Int?>(null)
        private set
    var party by mutableStateOf<WatchParty?>(null)
        private set
    var titleId by mutableStateOf<String?>(null)
        private set

    /** A film from somebody's phone, not from the Archive. */
    val own: Boolean get() = titleId?.startsWith(OWN) == true
    /** Gives one's own film to the others, or gets theirs; while watching together. */
    var share by mutableStateOf<DirectShare?>(null)
        private set
    private var ownVideo: LocalVideo? = null
    /** Where a film that isn't on this phone comes from. */
    private var direct: DirectOffer? = null
    /** Paused on this phone alone while the others go on. */
    var apart by mutableStateOf(false)
        private set

    private var loadJob: Job? = null
    private var retryJob: Job? = null
    private var nextJob: Job? = null
    private var stallJob: Job? = null
    private var partyJobs: List<Job> = emptyList()
    private var retries = 0
    private var withoutSubtitles = false
    private val unplayable = HashSet<String>()
    private val stalls = ArrayDeque<Long>()
    /** The largest size the line has shown it can carry. */
    private var ceiling: Quality? = null
    private var seekedAt = 0L

    /** Both wait while this phone gets some more of the partner's film. */
    var holding by mutableStateOf(false)
        private set
    private var holdJob: Job? = null
    private var holds = 0

    /** What was seen is written down even when the page is closing. */
    private val saving = CoroutineScope(Dispatchers.IO)

    init {
        film.addListener(listener)
        viewModelScope.launch {
            var saved = 0L
            while (isActive) {
                positionMs = player.currentPosition.coerceAtLeast(0)
                bufferedMs = player.bufferedPosition.coerceAtLeast(0)
                // YouTube says how long it is only once it runs.
                player.duration.takeIf { it > 0 }?.let { durationMs = it }
                keepUp()
                if (player.isPlaying && System.currentTimeMillis() - saved > SAVE_EVERY_MS) {
                    saved = System.currentTimeMillis()
                    remember()
                }
                delay(TICK_MS)
            }
        }
    }

    /** [with] is whom to watch it with; the room's own film then has the last word on what plays. */
    fun open(id: String, episodeKey: String?, with: Place?) {
        if (with != null && with != party?.place) join(with, id, episodeKey)
        else if (with == null && party != null && (id != titleId || (episodeKey != null && episodeKey != episode?.key))) leaveParty()
        if (id == titleId && (episodeKey == null || episodeKey == episode?.key)) return
        load(id, episodeKey, startAt = null, play = with == null)
    }

    private fun load(id: String, episodeKey: String?, startAt: Long?, play: Boolean) {
        remember()
        nextJob?.cancel()
        retryJob?.cancel()
        loadJob?.cancel()
        nextIn = null
        problem = null
        loading = true
        activeCandidate = null
        validationResult = null
        titleId = id
        if (details?.title?.id != id) {
            details = null
            episode = null
        }
        player.stop()
        player.clearMediaItems()
        loadJob = viewModelScope.launch {
            val found = details ?: detailsOf(id)
            if (found == null) {
                loading = false
                problem = Problem.NoTitle
                return@launch
            }
            details = found
            if (!own) cinema.keep(found)
            val chosen = found.episodes.firstOrNull { it.key == episodeKey } ?: found.episodes.firstOrNull { it.files.isNotEmpty() }
            episode = chosen
            unplayable.clear()
            withoutSubtitles = false
            retries = 0
            if (chosen == null || chosen.files.isEmpty()) {
                loading = false
                problem = Problem.Format
                return@launch
            }
            start(startAt ?: cinema.resumeAt(id, chosen.key), play)
        }
    }

    private suspend fun detailsOf(id: String): TitleDetails? {
        if (!id.startsWith(OWN)) {
            ownVideo = null
            share?.giving = null
            return cinema.details(id).getOrNull()
        }
        val print = id.removePrefix(OWN)
        val video = videos.find(print)
        ownVideo = video
        share?.giving = video
        if (video != null) direct = null
        return (video ?: direct?.takeIf { it.print == print }?.video())?.details()
    }

    private fun use(which: Player) {
        if (player === which) return
        player.removeListener(listener)
        player.stop()
        player.clearMediaItems()
        player = which
        which.addListener(listener)
        mediaSession.player = which
        tracks = which.currentTracks
        ratio = 16f / 9f
        wantsToPlay = which.playWhenReady
        playing = false
        durationMs = 0
        if (which.playbackParameters.speed != speed) which.playbackParameters = PlaybackParameters(speed)
    }

    /** Pressed on YouTube's own controls, which know nothing of the others. */
    private fun touched(what: YouTubePlayer.Touch) {
        val group = party?.takeIf { it.state.value.watch != null } ?: return
        val drives = group.state.value.canDrive && !apart
        when (what) {
            is YouTubePlayer.Touch.Play -> if (drives) group.control(if (what.on) "play" else "pause", player.currentPosition) else apart = !what.on
            // Whoever doesn't lead is brought back in step by itself.
            is YouTubePlayer.Touch.Seek -> if (drives) group.control("seek", what.toMs)
        }
    }

    /** Puts [episode] into the player: the copy on the phone if there is one, else what the line can carry. */
    private suspend fun start(atMs: Long, play: Boolean) {
        val title = details ?: return
        val now = episode ?: return
        if (title.title.source.let { it == Source.YouTube || it == Source.YouTubeSeries }) {
            offline = false
            file = now.files.firstOrNull()
            use(youTube ?: YouTubePlayer(context, ::touched).also { youTube = it })
            player.setMediaItem(MediaItem.Builder().setMediaId(now.key).setMediaMetadata(about(title, now)).build(), atMs)
            player.prepare()
            player.playWhenReady = play
            party?.here(loading = true)
            return
        }
        use(film)
        val kept = downloads.fileOf(title.title.id, now.key)?.takeIf { it.path !in unplayable }
        offline = kept != null || (own && direct == null)
        validator = MediaValidator.forSource(title.title.source)
        val line = context.connectionShared().value
        val able = now.copy(files = now.files.filter { it.url !in unplayable })
        val most = listOfNotNull(ceiling, Quality.Small.takeIf { line.isWeak }, Quality.High.takeIf { line.metered }).minOrNull()
        val chosen = if (own) able.files.firstOrNull() else selectValidatedFile(title, now, able, quality ?: most, if (quality == null) line.downKbps else 0, kept != null)
        file = if (kept != null) null else chosen
        val uri = kept?.let(Uri::fromFile) ?: chosen?.let { Uri.parse(it.url) }
        if (uri == null) {
            loading = false
            problem = when (validationResult?.status) {
                ValidationStatus.DURATION_MISMATCH -> Problem.DurationMismatch
                ValidationStatus.WRONG_CONTENT -> Problem.WrongContent
                ValidationStatus.INVALID_MEDIA -> Problem.InvalidMedia
                else -> Problem.Format
            }
            return
        }
        val resolvedMime = if (kept != null) null else chosen?.resolvedMimeType()
        activeCandidate = MediaCandidate(
            url = uri.toString(),
            mediaId = chosen?.expectedMediaId ?: title.title.id,
            episodeKey = chosen?.expectedEpisodeKey ?: now.key,
            mimeType = resolvedMime,
            streamType = chosen?.resolvedStreamType() ?: com.sanayu.music.cinema.MediaStreamType.UNKNOWN,
            expectedDurationMs = now.durationMs,
            expectedDurationTrusted = MediaValidator.trustsDurationOf(title.title.source),
            mediaKind = title.title.mediaKind,
            expiresAtEpochMs = chosen?.expiresAtEpochMs,
        )
        val item = MediaItem.Builder()
            .setMediaId(activeCandidate!!.episodeKey)
            .setUri(uri)
            .apply { if (!resolvedMime.isNullOrBlank()) setMimeType(resolvedMime) }
            .setMediaMetadata(about(title, now))
            .setSubtitleConfigurations(if (withoutSubtitles) emptyList() else subtitles(title, now, kept))
            .build()
        val scopedHeaders = if (kept != null || own) emptyMap() else chosen?.requestHeaders.orEmpty()
        if (own && direct != null) {
            film.setMediaSource(ProgressiveMediaSource.Factory(DirectSource.Factory { direct }).createMediaSource(item), atMs)
        } else if (scopedHeaders.isNotEmpty()) {
            val expectedHost = uri.host?.lowercase()
            val headerClient = http.newBuilder()
                .followRedirects(false)
                .followSslRedirects(false)
                .addInterceptor { chain ->
                    val req = chain.request()
                    val builder = req.newBuilder()
                    if (req.url.host.equals(expectedHost, ignoreCase = true)) {
                        scopedHeaders.forEach { (k, v) -> builder.header(k, v) }
                    }
                    chain.proceed(builder.build())
                }
                .build()
            val sourceFactory = DefaultMediaSourceFactory(DefaultDataSource.Factory(context, OkHttpDataSource.Factory(headerClient)))
            film.setMediaSource(sourceFactory.createMediaSource(item), atMs)
        } else {
            player.setMediaItem(item, atMs)
        }
        player.prepare()
        player.playWhenReady = play
        party?.here(loading = true)
    }

    private fun about(title: TitleDetails, now: Episode) =
        MediaMetadata.Builder().setTitle(now.name).setArtist(title.title.name).setArtworkUri(if (own) null else Uri.parse(title.title.poster)).build()

    private fun subtitles(title: TitleDetails, now: Episode, kept: File?): List<MediaItem.SubtitleConfiguration> = now.subtitles.mapNotNull { one ->
        val local = kept?.let { CinemaDownloads.subtitleFile(it, one) }?.takeIf { it.exists() }
        // Without internet one that isn't here would keep the whole film from starting.
        if (kept != null && local == null) return@mapNotNull null
        MediaItem.SubtitleConfiguration.Builder(local?.let(Uri::fromFile) ?: Uri.parse(one.url)).setMimeType(one.mime).setLanguage(one.language).setLabel(one.label).build()
    }

    // What the screen presses

    val canDrive: Boolean get() = party?.state?.value?.let { it.watch == null || it.canDrive } ?: true

    /** False when somebody else leads the film: the press then only counts on this phone. */
    fun playPause(): Boolean {
        val group = party
        val over = player.playbackState == Player.STATE_ENDED
        // One that is over still means to play: pressing it then is asking for it again.
        val on = over || !player.playWhenReady
        if (group == null || group.state.value.watch == null) {
            if (over) {
                cancelNext()
                jump(0)
            }
            if (problem != null) retry() else player.playWhenReady = on
            return true
        }
        if (group.state.value.canDrive && !apart) {
            if (over) {
                cancelNext()
                group.control("seek", 0)
                jump(0)
            }
            group.control(if (on) "play" else "pause", player.currentPosition)
            player.playWhenReady = on
            return true
        }
        apart = !on
        player.playWhenReady = on
        return false
    }

    fun seekTo(ms: Long): Boolean {
        val to = ms.coerceIn(0, durationMs.takeIf { it > 0 } ?: Long.MAX_VALUE)
        val group = party
        if (group?.state?.value?.watch != null) {
            if (!group.state.value.canDrive) return false
            group.control("seek", to)
        }
        cancelNext()
        jump(to)
        return true
    }

    fun skip(byMs: Long) = seekTo(player.currentPosition + byMs)

    private fun jump(ms: Long) {
        seekedAt = System.currentTimeMillis()
        positionMs = ms
        player.seekTo(ms)
    }

    fun changeSpeed(to: Float): Boolean {
        val group = party
        if (group?.state?.value?.watch != null) {
            if (!group.state.value.canDrive) return false
            group.control("rate", rate = to)
        }
        speed = to
        player.playbackParameters = PlaybackParameters(to)
        return true
    }

    fun changeQuality(to: Quality?) {
        quality = to
        ceiling = null
        if (offline) return
        reload()
    }

    /** The same place in another file. */
    private fun reload() {
        val at = player.currentPosition
        val play = player.playWhenReady
        loading = true
        loadJob?.cancel()
        loadJob = viewModelScope.launch { start(at, play) }
    }

    fun choices(type: Int): List<TrackChoice> = tracks.groups.filter { it.type == type }.flatMap { group ->
        (0 until group.length).filter { group.isTrackSupported(it) }.map { index ->
            val format = group.getTrackFormat(index)
            val name = format.label ?: format.language?.takeIf { it != C.LANGUAGE_UNDETERMINED }?.let { java.util.Locale.forLanguageTag(it).displayLanguage }
            TrackChoice(name.orEmpty(), group.isTrackSelected(index), group, index)
        }
    }

    /** Null turns the kind off. */
    fun choose(type: Int, choice: TrackChoice?) {
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(type, choice == null)
            .clearOverridesOfType(type)
            .apply { if (choice != null) setOverrideForType(TrackSelectionOverride(choice.group.mediaTrackGroup, choice.index)) }
            .build()
    }

    fun retry() {
        problem = null
        retries = 0
        retryJob?.cancel()
        val id = titleId ?: return
        // The other phone gives it under a new key each time it opens the film: it has to be asked again.
        if (direct != null) forgetDirect()
        if (details == null || episode == null) load(id, null, null, true) else {
            loading = true
            unplayable.clear()
            if (player.playbackState == Player.STATE_IDLE) {
                val ep = episode!!
                loadJob?.cancel()
                loadJob = viewModelScope.launch { start(cinema.resumeAt(id, ep.key), true) }
            } else {
                reload()
                player.playWhenReady = true
            }
        }
    }

    fun play(next: Episode): Boolean {
        val title = details ?: return false
        val group = party
        if (group != null) {
            if (!canDrive) return false
            group.show(title.media(next), 0)
        }
        load(title.title.id, next.key, startAt = if (group != null) 0 else null, play = group == null)
        return true
    }

    /** Puts another film on for everyone. False when somebody else leads. */
    fun show(media: WatchMedia): Boolean {
        val group = party ?: return false
        if (!canDrive) return false
        group.show(media, 0)
        return true
    }

    val next: Episode? get() = episode?.let { details?.after(it) }?.takeIf { it.files.isNotEmpty() }
    val previous: Episode? get() = episode?.let { details?.previous(it) }?.takeIf { it.files.isNotEmpty() }

    /**
     * Validates candidate files independently in preference order so an invalid candidate is never
     * promoted as an unverified fallback.
     */
    private fun selectValidatedFile(
        title: TitleDetails,
        now: Episode,
        able: Episode,
        wanted: Quality?,
        downKbps: Int,
        hasLocalCopy: Boolean,
    ): VideoFile? {
        if (hasLocalCopy) {
            validationResult = null
            return null
        }
        val remaining = able.files.toMutableList()
        var lastRejected: ValidationResult? = null
        while (remaining.isNotEmpty()) {
            val preferred = Episode(
                key = able.key,
                name = able.name,
                season = able.season,
                number = able.number,
                durationMs = able.durationMs,
                files = remaining,
            ).pick(wanted, downKbps) ?: break
            val candidate = MediaCandidate(
                url = preferred.url,
                mediaId = preferred.expectedMediaId ?: title.title.id,
                episodeKey = preferred.expectedEpisodeKey ?: now.key,
                mimeType = preferred.mimeType,
                streamType = preferred.resolvedStreamType(),
                expectedDurationMs = now.durationMs,
                mediaKind = title.title.mediaKind,
                expiresAtEpochMs = preferred.expiresAtEpochMs,
            )
            val result = validator.validatePrePlayback(candidate)
            if (!result.isRejected) {
                validationResult = result
                return preferred
            }
            Timber.tag("Cinema").w("Rejected media candidate from %s: %s (%s)", Uri.parse(preferred.url).host, result.status, result.reason)
            lastRejected = result
            unplayable.add(preferred.url)
            remaining.remove(preferred)
        }
        validationResult = lastRejected
        return null
    }

    fun previousNow() {
        val one = previous ?: return
        cancelNext()
        play(one)
    }

    fun cancelNext() {
        nextJob?.cancel()
        nextIn = null
    }

    fun nextNow() {
        val one = next ?: return
        cancelNext()
        play(one)
    }

    /** The page went out of sight without becoming a small window. */
    fun hidden() {
        remember()
        if (party?.state?.value?.watch != null) apart = true
        player.pause()
    }

    // Together

    private fun join(place: Place, id: String, episodeKey: String?) {
        leaveParty()
        val group = WatchParty(context, viewModelScope, place, session, rooms, partners, chat)
        party = group
        apart = false
        val direct = DirectShare(context, viewModelScope, videos, DirectNet(engine) { partners.ice((place as? Place.Pair)?.id) }, couple = place is Place.Pair, group::signal)
        direct.giving = ownVideo?.takeIf { OWN + it.print == id }
        direct.onWatch = { offer ->
            this.direct = offer
            load(OWN + offer.print, null, startAt = null, play = false)
        }
        direct.onCopied = { video ->
            forgetDirect()
            load(OWN + video.print, null, startAt = null, play = false)
        }
        group.onSignal = direct::heard
        share = direct
        val opening = viewModelScope.launch {
            // Put on for everyone unless it already is.
            val title = details?.takeIf { it.title.id == id } ?: detailsOf(id)
            val now = title?.episodes?.firstOrNull { it.key == episodeKey } ?: title?.episodes?.firstOrNull { it.files.isNotEmpty() }
            group.open(if (title != null && now != null) title.media(now) to cinema.resumeAt(id, now.key) else null)
        }
        val following = viewModelScope.launch {
            group.state.map { it.watch?.media }.distinctUntilChanged().collect { media ->
                if (media == null) return@collect
                if (media.titleId != titleId || (episode != null && media.episode != episode?.key)) load(media.titleId, media.episode, startAt = null, play = false)
            }
        }
        // A couple needn't ask: the film that is on one phone begins on the other by itself.
        val getting = viewModelScope.launch {
            if (place !is Place.Pair) return@launch
            val missing = snapshotFlow { titleId.takeIf { !loading && details == null } }
            combine(group.state, missing) { now, wanted ->
                val media = now.watch?.media?.takeIf { now.connected && it.kind == WatchMedia.FILE && it.titleId == wanted }
                if (media == null) null else now.giver?.let { it.id to media.id }
            }.distinctUntilChanged().collect { film -> film?.let { (giver, print) -> direct.ask(giver, print, copy = false) } }
        }
        partyJobs = listOf(opening, following, getting)
    }

    fun leaveParty() {
        partyJobs.forEach(Job::cancel)
        partyJobs = emptyList()
        holdJob?.cancel()
        holds = 0
        share?.close()
        share = null
        party?.close()
        party = null
        if (direct != null) {
            // It came from one of them.
            forgetDirect()
            player.stop()
            player.clearMediaItems()
            loading = false
            problem = Problem.NoTitle
        }
        apart = false
        if (player.playbackParameters.speed != speed) player.playbackParameters = PlaybackParameters(speed)
    }

    private fun forgetDirect() {
        direct = null
        details = null
        episode = null
    }

    /** The person's own copy of the film the others watch. False when it is another file. */
    fun bring(uri: Uri, done: (Boolean) -> Unit) {
        viewModelScope.launch {
            val video = videos.add(uri)
            val same = video != null && OWN + video.print == titleId
            if (same) {
                // Choosing it took this page off the screen for a moment.
                apart = false
                load(OWN + video.print, null, startAt = null, play = false)
            }
            done(same)
        }
    }

    /** Back in step after pausing on this phone alone. */
    fun rejoin() {
        apart = false
        keepUp()
    }

    /**
     * A film that comes from the partner's phone ran out here. Going on alone over there and jumping after it here
     * would lose scenes again and again, so both stand still until a good part has arrived, more each time.
     */
    private fun holdTogether() {
        val group = party ?: return
        val watch = group.state.value.watch ?: return
        if (direct == null || holding || apart || !watch.playing || !group.state.value.canDrive) return
        holding = true
        var at = player.currentPosition
        group.control("pause", at)
        player.playWhenReady = false
        val enough = (HOLD_MS * ++holds).coerceAtMost(HOLD_MOST_MS)
        holdJob?.cancel()
        holdJob = viewModelScope.launch {
            try {
                var paused = false
                while (true) {
                    delay(300)
                    val now = group.state.value.watch ?: return@launch
                    if (party !== group || direct == null || player.playbackState == Player.STATE_IDLE) return@launch
                    if (!now.playing) {
                        paused = true
                        // Someone went to another scene in the meantime.
                        if (abs(now.positionMs - at) > 1_000) {
                            at = now.positionMs
                            jump(at)
                        }
                    } else if (paused) return@launch
                    val ahead = player.bufferedPosition - player.currentPosition
                    val whole = player.duration > 0 && player.bufferedPosition >= player.duration - 1_000
                    if (player.playbackState == Player.STATE_READY && (ahead >= enough || whole)) break
                }
                group.control("play", player.currentPosition)
                player.playWhenReady = true
            } finally {
                holding = false
                if (party === group && player.playbackState != Player.STATE_BUFFERING) group.here(loading = false)
            }
        }
    }

    private fun keepUp() {
        val group = party ?: return
        if (holding) return
        val watch = group.state.value.watch ?: return
        if (apart || !group.state.value.connected || watch.media.episode != episode?.key || watch.media.titleId != titleId) return
        if (player.playbackState == Player.STATE_IDLE || player.playbackState == Player.STATE_ENDED) return
        val expected = WatchSync.position(watch, group.clock.serverNow())
        if (player.playWhenReady != watch.playing) player.playWhenReady = watch.playing
        if (speed != watch.rate) speed = watch.rate
        // Still loading: where it stands says nothing yet, unless it is loading the wrong part.
        val since = System.currentTimeMillis() - seekedAt
        if (player.playbackState == Player.STATE_BUFFERING && since < WatchSync.SETTLE_AFTER_SEEK_MS) return
        when (val fix = WatchSync.fix(player.currentPosition, expected, watch.rate, player.playbackParameters.speed, watch.playing, since)) {
            is WatchSync.Fix.Seek -> jump(fix.toMs)
            is WatchSync.Fix.Speed -> player.playbackParameters = PlaybackParameters(fix.speed)
            WatchSync.Fix.None -> Unit
        }
    }

    // How it goes

    private inner class Listener : Player.Listener {
        override fun onPlaybackStateChanged(state: Int) {
            loading = state == Player.STATE_BUFFERING
            if (state == Player.STATE_READY) {
                if (refused()) return
                problem = null
                retries = 0
                durationMs = player.duration.takeIf { it > 0 } ?: episode?.durationMs ?: 0
            }
            stallJob?.cancel()
            if (state == Player.STATE_BUFFERING) {
                stallJob = viewModelScope.launch {
                    delay(1_200)
                    party?.here(loading = true)
                    holdTogether()
                }
                if (player.playWhenReady && System.currentTimeMillis() - seekedAt > 5_000 && player.currentPosition > 2_000) stalled()
            } else if (!holding) party?.here(loading = false)
            if (state == Player.STATE_ENDED) ended()
        }

        override fun onTimelineChanged(timeline: Timeline, reason: Int) {
            // Some files only say how long they are once they run.
            if (reason == Player.TIMELINE_CHANGE_REASON_SOURCE_UPDATE && player.playbackState == Player.STATE_READY) refused()
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            playing = isPlaying
            if (!isPlaying) remember()
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            wantsToPlay = playWhenReady
            // A call, or the headphones pulled out: the others needn't stop for it.
            if (!playWhenReady && reason != Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST && party?.state?.value?.watch?.playing == true) apart = true
        }

        override fun onTracksChanged(now: Tracks) {
            tracks = now
        }

        override fun onVideoSizeChanged(size: androidx.media3.common.VideoSize) {
            if (size.width > 0 && size.height > 0) ratio = size.width * size.pixelWidthHeightRatio / size.height
        }

        override fun onPlayerError(error: PlaybackException) = failed(error)
    }

    /** Whether the file turned out not to be what was asked for; another is then tried, or the page says why there is none. */
    private fun refused(): Boolean {
        val candidate = activeCandidate ?: return false
        // Said of the one before this.
        if (web != null || own || player.currentMediaItem?.localConfiguration?.uri?.toString() != candidate.url) return false
        val growing = player.isCurrentMediaItemDynamic || player.isCurrentMediaItemLive
        val check = validator.validatePlaybackTimeline(candidate, if (growing) 0 else player.duration.coerceAtLeast(0))
        validationResult = check
        if (!check.isRejected) return false
        Timber.tag("Cinema").w("Not the file that was meant: %s (%s)", check.status, check.reason)
        val bad = file?.url ?: player.currentMediaItem?.localConfiguration?.uri?.path
        player.stop()
        if (bad != null && unplayable.add(bad)) reload() else {
            loading = false
            problem = when (check.status) {
                ValidationStatus.DURATION_MISMATCH -> Problem.DurationMismatch
                ValidationStatus.WRONG_CONTENT -> Problem.WrongContent
                else -> Problem.InvalidMedia
            }
        }
        return true
    }

    /** It keeps stopping to load: a smaller picture is better than that. */
    private fun stalled() {
        val now = System.currentTimeMillis()
        stalls.addLast(now)
        while (stalls.isNotEmpty() && now - stalls.first() > 90_000) stalls.removeFirst()
        val current = file ?: return
        if (stalls.size < 3 || quality != null || offline) return
        val smaller = episode?.files?.map { it.quality }?.filter { it < current.quality }?.maxOrNull() ?: return
        stalls.clear()
        ceiling = smaller
        reload()
    }

    private fun failed(error: PlaybackException) {
        Timber.tag("Cinema").w(error, "player failed: %s", error.errorCodeName)
        loading = false
        val network = error.errorCode in PlaybackException.ERROR_CODE_IO_UNSPECIFIED..PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT
        if (network && !offline) {
            if (++retries > MAX_RETRIES) {
                problem = Problem.Network
                return
            }
            loading = true
            retryJob?.cancel()
            retryJob = viewModelScope.launch {
                if (retries > 2) problem = Problem.Network
                context.pauseBeforeRetry(1_000L shl retries.coerceAtMost(4))
                // prepare() after an error goes on from where it stopped.
                player.prepare()
            }
            return
        }
        if (web != null) {
            problem = if (error.errorCode == PlaybackException.ERROR_CODE_NOT_AVAILABLE_IN_REGION) Problem.Elsewhere else Problem.Format
            return
        }
        // Subtitles that can't be read shouldn't cost the film.
        if (!withoutSubtitles && episode?.subtitles?.isNotEmpty() == true) {
            withoutSubtitles = true
            return reload()
        }
        val bad = file?.url ?: player.currentMediaItem?.localConfiguration?.uri?.path
        if (bad != null && unplayable.add(bad)) reload() else problem = Problem.Format
    }

    private fun ended() {
        remember()
        if (next == null) return
        // In a room whoever leads moves everyone on.
        if (party?.state?.value?.let { it.watch != null && !it.leads } == true) return
        nextJob?.cancel()
        nextJob = viewModelScope.launch {
            for (left in NEXT_IN downTo 1) {
                nextIn = left
                delay(1_000)
            }
            nextNow()
        }
    }

    private fun remember() {
        val id = details?.title?.id ?: return
        val now = episode ?: return
        val length = player.duration.takeIf { it > 0 } ?: return
        val at = if (player.playbackState == Player.STATE_ENDED) length else player.currentPosition
        if (at < 5_000) return
        saving.launch { cinema.setProgress(id, now.key, at, length) }
    }

    override fun onCleared() {
        remember()
        leaveParty()
        mediaSession.release()
        film.release()
        youTube?.release()
    }

    companion object {
        const val SKIP_MS = 10_000L
        private const val TICK_MS = 400L
        private const val AHEAD_MS = 120_000
        private const val AHEAD_BYTES = 80 * 1024 * 1024
        private const val HOLD_MS = 10_000L
        private const val HOLD_MOST_MS = 60_000L
        private const val SAVE_EVERY_MS = 5_000L
        private const val MAX_RETRIES = 6
        private const val NEXT_IN = 8
    }
}
