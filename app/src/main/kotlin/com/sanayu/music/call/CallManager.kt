package com.sanayu.music.call

import com.sanayu.music.together.TogetherJson
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import timber.log.Timber
import java.util.UUID

/**
 * The one call this phone may be in, from the first ring to the last word. It decides; the server's signals,
 * WebRTC and Android are reached through [CallWire], [CallMedia] and [CallHost]. Everything here runs on the
 * thread of [scope], the main one.
 *
 * The caller always makes the offers, also when a lost connection is looked for again; the other phone asks
 * for one with `call.reconnect`. So two offers can never cross, and nothing has to be taken back.
 */
class CallManager(
    private val scope: CoroutineScope,
    private val wire: CallWire,
    private val medias: CallMediaFactory,
    private val host: CallHost,
    private val partner: suspend (pair: String) -> CallPartner?,
    /** Milliseconds that only ever go forward. */
    private val clock: () -> Long,
    /** The time of day, to compare with the server's. */
    private val wall: () -> Long = System::currentTimeMillis,
    private val newId: () -> String = { UUID.randomUUID().toString() },
    /** Whether this phone takes calls over the internet at all. */
    private val wanted: suspend () -> Boolean = { true },
) {
    private val _state = MutableStateFlow<CallState?>(null)

    /** Null when there is no call. An ended one stays for a moment, so that it can be told why. */
    val state: StateFlow<CallState?> = _state.asStateFlow()

    private val _stats = MutableStateFlow<CallStats?>(null)
    val stats: StateFlow<CallStats?> = _stats.asStateFlow()

    private val _video = MutableStateFlow<CallVideo?>(null)
    val video: StateFlow<CallVideo?> = _video.asStateFlow()

    /** What belongs to the call at hand and dies with it. */
    private class Session(parent: CoroutineScope) {
        val scope = CoroutineScope(parent.coroutineContext + SupervisorJob(parent.coroutineContext[Job]))
        val talking = Mutex()
        var token: String? = null
        var media: CallMedia? = null
        var preparing = false
        var offers = false
        var rung = false
        /** The server has this call. */
        var known = false
        /** This phone has said yes; the server may not have heard it yet. */
        var saidYes = false
        var ice: IceInfo? = null
        var iceAt = 0L
        /** The latest offer made or answered, and whether both sides have it. */
        var round = 0
        var settled = false
        var offeredAt = 0L
        val early = ArrayList<Pair<Int, List<IceLine>>>()
        var link = CallLink.Interrupted
        var search: Job? = null
        var remoteWeak = false
        var saidWeak = false
        var cameraAway = false
        var began = 0L
    }

    private var session: Session? = null

    private class Refusal(val pair: String, val reason: String, var told: Boolean)

    /** Calls this phone turned down, some of them before it had a connection to say so on. */
    private val refusals = HashMap<String, Refusal>()

    /** Calls that are over, so that a late push or a repeated message can't make one ring again. */
    private val finished = LinkedHashSet<String>()

    /** Calls that were over before this phone got round to ringing. */
    private val tooSoon = HashSet<String>()
    private var over: Job? = null

    init {
        wire.listener = ::onLine
    }

    private val live get() = _state.value?.takeIf { it.live }

    private fun update(how: (CallState) -> CallState) {
        val before = _state.value ?: return
        val after = how(before)
        if (after == before) return
        _state.value = after
        if (after.live) host.changed(after)
    }

    // Starting and answering

    /** False when this phone is already in a call. The microphone must have been allowed. */
    fun place(pair: String, video: Boolean): Boolean {
        if (live != null) return false
        val id = newId()
        begin(CallState(id, pair, name = "", incoming = false, video = video, camera = video, phase = CallPhase.Calling))
        val session = session ?: return false
        session.offers = true
        session.scope.launch {
            val who = partner(pair) ?: return@launch finish(CallEnd.NoPartner)
            update { it.copy(name = who.name, avatar = who.avatar) }
            val now = _state.value ?: return@launch
            if (!host.begin(now)) return@launch finish(CallEnd.PhoneBusy)
            wire.hold(pair)
            if (wire.isUp(pair)) invite()
            delay(DEAD_LINE_MS)
            // It looked open, but nobody answers on it.
            if (!session.known) wire.hurry(pair)
            delay(LINE_MS - DEAD_LINE_MS)
            if (!session.known) return@launch finish(CallEnd.NoServer)
            // The server ends the ringing; this is for when it can't be heard any more.
            delay(RING_MS)
            if (_state.value?.phase?.ringing == true) finish(CallEnd.NoAnswer)
        }
        return true
    }

    private fun invite() = say("call.invite") { put("video", _state.value?.video == true) }

    /** The other phone is calling, as heard from the server or from a push. Heard twice, it rings once. */
    suspend fun incoming(pair: String, call: WireCall) {
        if (call.id in refusals || call.id in finished) return
        live?.let { now ->
            if (now.id == call.id) {
                session?.token = call.token ?: session?.token
                return
            }
            // Both are calling each other. The server makes one call of it and says which.
            if (now.pair == pair && !now.incoming && now.phase.ringing) return
            return refuse(pair, call, "busy")
        }
        // Only someone this phone is linked with can make it ring.
        val who = partner(pair) ?: return
        if (!wanted()) return if (call.id in refusals) Unit else turnDown(pair, call.id, call.token, "declined")
        if (live != null) return incoming(pair, call)
        // With a token it comes straight from the server and rings now, whatever this phone's clock says. A push may be late.
        val left = if (call.token != null) RING_MS else call.expires - wall()
        if (tooSoon.remove(call.id) || (call.expires > 0 && left <= 0)) return host.missed(pair, who.name, call.video, call.at)
        val state = CallState(call.id, pair, who.name, who.avatar, incoming = true, video = call.video, phase = CallPhase.Incoming)
        begin(state)
        val session = session ?: return
        session.token = call.token
        session.known = true
        session.began = call.at
        wire.hold(pair)
        if (!host.begin(state)) {
            refuse(pair, call, "busy")
            return finish(CallEnd.Busy)
        }
        ring()
        session.scope.launch {
            // A phone whose clock is wrong still rings for no longer than a call does.
            delay((if (call.expires > 0) left else RING_MS).coerceIn(1_000, RING_MS))
            if (_state.value?.phase == CallPhase.Incoming) finish(CallEnd.Missed)
        }
    }

    /** The push that says a call it announced is over. */
    fun gone(id: String) {
        if (live?.id == id) { if (live?.phase == CallPhase.Incoming) finish(CallEnd.Missed) }
        else if (id !in finished && id !in refusals) tooSoon += id
    }

    private fun ring() {
        val session = session ?: return
        if (!session.rung) session.rung = say("call.ringing")
    }

    private fun refuse(pair: String, call: WireCall, reason: String) {
        scope.launch { partner(pair)?.let { host.missed(pair, it.name, call.video, call.at) } }
        turnDown(pair, call.id, call.token, reason)
    }

    /** Said at once, or as soon as there is a connection to say it on. */
    private fun turnDown(pair: String, id: String, token: String?, reason: String) {
        val frame = frame("call.decline", id, token) { put("reason", reason) }
        val refusal = Refusal(pair, reason, told = token != null && wire.send(pair, frame))
        refusals[id] = refusal
        if (!refusal.told) wire.hold(pair)
        scope.launch {
            delay(REFUSAL_MS)
            refusals.remove(id)
            remember(id)
            letGo(pair)
        }
    }

    private fun remember(id: String) {
        finished += id
        if (finished.size > 50) finished.remove(finished.first())
    }

    private fun letGo(pair: String) {
        if (live?.pair != pair && refusals.values.none { it.pair == pair && !it.told }) wire.release(pair)
    }

    /** The microphone must have been allowed. */
    fun answer(camera: Boolean) {
        val call = live?.takeIf { it.phase == CallPhase.Incoming } ?: return
        val session = session ?: return
        session.saidYes = true
        update { it.copy(phase = CallPhase.Connecting, camera = camera && call.video) }
        say("call.accept")
        setUp()
        session.scope.launch {
            delay(DEAD_LINE_MS)
            if (session.media == null) wire.hurry(call.pair)
        }
    }

    /** Declines, cancels or hangs up: whichever fits. */
    fun hangUp() {
        val call = live ?: return
        val session = session ?: return
        when {
            call.phase == CallPhase.Incoming -> {
                turnDown(call.pair, call.id, session.token, "declined")
                finish(CallEnd.Declined)
            }
            call.phase.ringing -> {
                say("call.cancel")
                finish(CallEnd.Cancelled)
            }
            else -> {
                say("call.end")
                finish(CallEnd.Ended)
            }
        }
    }

    // During the call

    fun setMic(on: Boolean) {
        update { it.copy(mic = on) }
        session?.media?.setMic(on)
        tellMedia()
    }

    /** The camera must have been allowed. */
    fun setCamera(on: Boolean) {
        val call = live ?: return
        if (call.camera == on) return
        val media = session?.media
        if (on && media != null && !media.setCamera(true)) return
        if (!on) media?.setCamera(false)
        session?.cameraAway = false
        update { it.copy(camera = on, cameraHeld = false) }
        tellMedia()
    }

    fun switchCamera() {
        session?.media?.switchCamera { front -> update { it.copy(frontCamera = front) } }
    }

    /** The call's page is on screen or not. A camera nobody can see is running is switched off meanwhile. */
    fun onScreen(visible: Boolean) {
        val session = session ?: return
        if (_state.value?.camera != true || session.cameraAway == !visible) return
        session.cameraAway = !visible
        session.media?.setCamera(visible)
        tellMedia()
    }

    fun setRoute(route: AudioRoute) = host.route(route)

    /** From the phone: where the sound comes out now, and where it could. */
    fun onRoute(route: AudioRoute, routes: Set<AudioRoute>) = update { it.copy(route = route, routes = routes) }

    /** From the phone: a call over the mobile network began or ended. */
    fun onHeld(held: Boolean) {
        val call = live ?: return
        if (call.held == held) return
        update { it.copy(held = held) }
        session?.media?.setHeld(held)
        tellMedia()
    }

    /** From the phone: it moved from one network to another, or got one back. */
    fun onNetworkChanged() {
        val call = live ?: return
        wire.hurry(call.pair)
        val session = session ?: return
        if (session.media == null || !session.settled) return
        session.scope.launch {
            // Long enough for the new network to have an address.
            delay(NETWORK_SETTLE_MS)
            if (session.link == CallLink.Connected) lookAgain(session) else search(session, first = 0)
        }
    }

    private fun tellMedia() {
        val call = live?.takeIf { it.phase.answered } ?: return
        val session = session ?: return
        say("call.media") {
            put("mic", call.mic && !call.held)
            put("camera", call.camera && !session.cameraAway && !call.held)
            put("held", call.cameraHeld)
            put("weak", session.saidWeak)
        }
    }

    // The server

    private fun onLine(event: LineEvent) {
        when (event) {
            is LineEvent.Up -> onUp(event.pair, event.call)
            is LineEvent.Down -> if (event.unlinked && live?.pair == event.pair) finish(CallEnd.Unlinked)
            is LineEvent.Said -> onSaid(event.pair, event.type, event.body)
        }
    }

    private fun onUp(pair: String, known: WireCall?) {
        if (known != null) refusals[known.id]?.let { refusal ->
            if (!known.mine && known.ringing) refusal.told = wire.send(pair, frame("call.decline", known.id, known.token) { put("reason", refusal.reason) })
            return
        }
        val call = live?.takeIf { it.pair == pair }
        val session = session
        if (call == null || session == null) {
            if (known != null && !known.mine && known.ringing) scope.launch { incoming(pair, known) }
            // A call this phone was in before its app was stopped can't be taken up again.
            else if (known != null) wire.send(pair, frame("call.end", known.id, known.token) {})
            return
        }
        if (known?.id != call.id) {
            when {
                // Not asked for yet, or asked for without an answer. Asking twice is one call.
                !session.known && !call.incoming -> invite()
                call.phase == CallPhase.Incoming -> finish(CallEnd.Missed)
                call.phase.ringing -> finish(CallEnd.NoAnswer)
                else -> finish(if (call.connectedAt != null) CallEnd.Lost else CallEnd.NoConnection)
            }
            return
        }
        session.known = true
        session.token = known.token ?: session.token
        when {
            call.phase == CallPhase.Incoming -> ring()
            session.saidYes && known.ringing -> say("call.accept")
            known.ice != null && session.media == null -> connect(known.ice)
            session.media != null -> {
                known.ice?.let { useIce(session, it) }
                // What was being said when the connection went may never have arrived.
                if (!session.settled || session.link != CallLink.Connected) lookAgain(session)
                else say("call.connected")
                tellMedia()
            }
        }
    }

    private fun JsonObject.text(key: String) = (this[key] as? JsonPrimitive)?.contentOrNull
    private fun JsonObject.flag(key: String) = (this[key] as? JsonPrimitive)?.booleanOrNull == true
    private fun JsonObject.wireCall() = this["call"]?.let { runCatching { TogetherJson.decodeFromJsonElement(WireCall.serializer(), it) }.getOrNull() }
    private fun JsonObject.ice() = this["ice"]?.let { runCatching { TogetherJson.decodeFromJsonElement(IceInfo.serializer(), it) }.getOrNull() }

    private fun onSaid(pair: String, type: String, body: JsonObject) {
        if (type == "call.invite") {
            body.wireCall()?.let { call -> scope.launch { incoming(pair, call) } }
            return
        }
        val call = live?.takeIf { it.pair == pair }
        val session = session
        if (call == null || session == null) {
            if (type in OVER) body.text("call")?.let(::gone)
            return
        }
        if (type == "call.accepted" || type == "call.invited") {
            val theirs = body.wireCall() ?: return
            // Both had called; this phone's call became the answer to the other's.
            if (type == "call.accepted" && body.text("insteadOf") == call.id) {
                session.offers = false
                session.saidYes = true
                update { it.copy(id = theirs.id) }
            } else if (theirs.id != call.id) return
            session.known = true
            session.token = theirs.token ?: session.token
            if (type == "call.accepted") theirs.ice?.let(::connect)
            return
        }
        if (body.text("call") != call.id) return
        when (type) {
            "call.ringing" -> if (call.phase == CallPhase.Calling) update { it.copy(phase = CallPhase.Ringing) }
            "call.accept" -> connect(body.ice() ?: IceInfo())
            "call.decline" -> finish(if (body.text("reason") == "busy") CallEnd.Busy else CallEnd.Declined)
            "call.cancel" -> finish(CallEnd.Missed)
            "call.timeout" -> finish(if (call.incoming) CallEnd.Missed else CallEnd.NoAnswer)
            "call.end" -> finish(if (call.phase == CallPhase.Incoming || (call.incoming && session.media == null)) CallEnd.Missed else CallEnd.Ended)
            "call.failed" -> finish(
                when (body.text("reason")) {
                    "busy" -> CallEnd.Busy
                    "unreachable" -> CallEnd.Unreachable
                    "no_partner" -> CallEnd.NoPartner
                    "slow_down" -> CallEnd.TooOften
                    "no_connection" -> CallEnd.NoConnection
                    "lost" -> CallEnd.Lost
                    else -> CallEnd.Failed
                }
            )
            "call.offer" -> body.text("sdp")?.let { sdp -> session.scope.launch { onOffer(session, sdp, body.round()) } }
            "call.answer" -> body.text("sdp")?.let { sdp -> session.scope.launch { onAnswer(session, sdp, body.round()) } }
            "call.ice" -> {
                val lines = runCatching { TogetherJson.decodeFromJsonElement(ListSerializer(IceLine.serializer()), body.getValue("candidates")) }.getOrNull() ?: return
                onCandidates(session, body.round(), lines)
            }
            "call.reconnect" -> if (session.offers && session.media != null && clock() - session.offeredAt > OFFER_GAP_MS) {
                session.scope.launch { offer(session) }
            }
            "call.media" -> {
                session.remoteWeak = body.flag("weak")
                val camera = body.flag("camera")
                update { it.copy(remoteMic = body.flag("mic"), remoteCamera = camera, remoteCameraHeld = camera && body.flag("held")) }
            }
            "call.turn" -> body.ice()?.let { useIce(session, it) }
            "call.error" -> Timber.tag(TAG).w("the server refused: %s", body.text("code"))
        }
    }

    private fun JsonObject.round() = (this["round"] as? JsonPrimitive)?.intOrNull ?: 0

    private fun frame(type: String, id: String, token: String?, fields: JsonObjectBuilder.() -> Unit) = buildJsonObject {
        put("t", type)
        put("call", id)
        token?.let { put("token", it) }
        fields()
    }

    private fun say(type: String, fields: JsonObjectBuilder.() -> Unit = {}): Boolean {
        val call = _state.value ?: return false
        val token = session?.token
        // The server takes nothing without it; it comes when the connection does.
        if (token == null && type != "call.invite") return false
        return wire.send(call.pair, frame(type, call.id, token, fields))
    }

    // Finding each other

    private fun begin(state: CallState) {
        over?.cancel()
        session?.scope?.cancel()
        session = Session(scope)
        _stats.value = null
        _state.value = state
    }

    /** Answered by either side: both have a limited time to find each other. */
    private fun setUp() {
        val session = session ?: return
        session.scope.launch {
            delay(SETUP_MS)
            if (_state.value?.phase == CallPhase.Connecting) fail(CallEnd.NoConnection, "no_connection")
        }
    }

    private fun connect(ice: IceInfo) {
        val session = session ?: return
        val call = live ?: return
        if (session.media != null) return
        if (call.phase.ringing) {
            update { it.copy(phase = CallPhase.Connecting) }
            setUp()
        }
        session.ice = ice
        session.iceAt = clock()
        if (medias.ready()) return join(session, ice)
        if (session.preparing) return
        session.preparing = true
        // The other side says its offer again until it is answered.
        session.scope.launch {
            // Tried for as long as both sides have to find each other.
            while (!medias.ready()) {
                try {
                    medias.prepare()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Timber.tag(TAG).w(e, "the call library isn't here yet")
                    delay(PREPARE_AGAIN_MS)
                }
            }
            join(session, session.ice ?: ice)
            if (!session.offers) lookAgain(session)
        }
    }

    private fun join(session: Session, ice: IceInfo) {
        val call = live ?: return
        if (this.session !== session || session.media != null) return
        val media = try {
            medias.create(ice, listenerFor(session))
        } catch (e: Throwable) {
            // Also an Error: that is what a library that can't be loaded gives. The call says so then, and the app goes on.
            Timber.tag(TAG).e(e, "no sound engine")
            return fail(CallEnd.Failed, "media")
        }
        session.media = media
        _video.value = media.video
        media.setMic(call.mic)
        if (call.held) media.setHeld(true)
        if (call.camera && !session.cameraAway && !media.setCamera(true)) update { it.copy(camera = false) }
        tellMedia()
        if (session.offers) session.scope.launch { offer(session) }
        // Whatever gets lost on the way is said again.
        session.scope.launch {
            while (isActive) {
                delay(UNANSWERED_MS)
                if (!session.settled) lookAgain(session)
            }
        }
    }

    private fun listenerFor(session: Session) = object : CallMedia.Listener {
        private val here get() = this@CallManager.session === session && live != null

        override fun onCandidates(candidates: List<IceLine>) {
            if (!here) return
            candidates.chunked(MAX_CANDIDATES).forEach { some ->
                say("call.ice") {
                    put("round", session.round)
                    put("candidates", TogetherJson.encodeToJsonElement(ListSerializer(IceLine.serializer()), some))
                }
            }
        }

        override fun onLink(link: CallLink) {
            if (here) this@CallManager.onLink(session, link)
        }

        override fun onCameraLost() {
            if (here && _state.value?.camera == true) setCamera(false)
        }

        override fun onMicrophoneLost() {
            // Still worth staying in: the other one can be heard.
            if (here) setMic(false)
        }
    }

    private suspend fun offer(session: Session): Unit = guarded {
        session.talking.withLock {
            val media = session.media ?: return
            refreshIce(session)
            session.round++
            session.settled = false
            session.offeredAt = clock()
            val round = session.round
            val sdp = media.offer(restart = round > 1)
            say("call.offer") { put("round", round); put("sdp", sdp) }
        }
    }

    private suspend fun onOffer(session: Session, sdp: String, round: Int): Unit = guarded {
        session.talking.withLock {
            val media = session.media ?: return
            if (session.offers || round <= session.round) return
            refreshIce(session)
            session.round = round
            session.settled = false
            val answer = media.answer(sdp)
            session.settled = say("call.answer") { put("round", round); put("sdp", answer) }
            playEarly(session)
        }
    }

    private suspend fun onAnswer(session: Session, sdp: String, round: Int): Unit = guarded {
        session.talking.withLock {
            val media = session.media ?: return
            // An answer to an offer that has been made anew since.
            if (!session.offers || round != session.round || session.settled) return
            media.answered(sdp)
            session.settled = true
            playEarly(session)
        }
    }

    private inline fun guarded(block: () -> Unit): Unit = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        // Said again by the watch in connect(), until the time to set up or to find each other again is over.
        Timber.tag(TAG).w("negotiation failed: %s", e.javaClass.simpleName)
        Unit
    }

    /** Candidates can overtake the description they belong to; they wait for it. */
    private fun onCandidates(session: Session, round: Int, lines: List<IceLine>) {
        when {
            round < session.round -> return
            round == session.round && session.settled -> session.media?.addCandidates(lines)
            else -> if (session.early.size < 100) session.early += round to lines
        }
    }

    private fun playEarly(session: Session) {
        session.early.filter { it.first == session.round }.forEach { session.media?.addCandidates(it.second) }
        session.early.removeAll { it.first <= session.round }
    }

    private fun useIce(session: Session, ice: IceInfo) {
        session.ice = ice
        session.iceAt = clock()
        session.media?.setIce(ice)
    }

    /** A relay's password that is about to run out is changed before it is needed. The answer is used from then on. */
    private fun refreshIce(session: Session) {
        val ice = session.ice ?: return
        if (ice.relay && clock() - session.iceAt > ice.ttl * 750) say("call.turn")
    }

    private fun lookAgain(session: Session) {
        if (session.offers) session.scope.launch { offer(session) } else say("call.reconnect")
    }

    private fun onLink(session: Session, link: CallLink) {
        session.link = link
        val call = live ?: return
        when (link) {
            CallLink.Connected -> {
                session.search?.cancel()
                session.search = null
                val first = call.connectedAt == null
                update { it.copy(phase = CallPhase.Active, connectedAt = it.connectedAt ?: clock(), quality = if (it.quality == CallQuality.Reconnecting) CallQuality.Weak else it.quality) }
                say("call.connected")
                if (first) session.scope.launch { watch(session) }
            }
            // Often back by itself within a second or two.
            CallLink.Interrupted -> if (call.connectedAt != null) search(session, first = BLIP_MS)
            CallLink.Failed -> search(session, first = 0)
        }
    }

    /** Looks for the other phone again and again, less often each time, until it is found or time is up. */
    private fun search(session: Session, first: Long) {
        if (session.search?.isActive == true) return
        session.search = session.scope.launch {
            delay(first)
            val began = clock()
            if (_state.value?.connectedAt != null) update { it.copy(phase = CallPhase.Reconnecting, quality = CallQuality.Reconnecting) }
            var attempt = 0
            while (isActive) {
                if (_state.value?.connectedAt != null && clock() - began >= SEARCH_MS) return@launch fail(CallEnd.Lost, "lost")
                lookAgain(session)
                delay(reconnectDelay(attempt++))
            }
        }
    }

    /** Every two seconds: how it goes, and what to send because of it. */
    private suspend fun watch(session: Session) {
        val meter = QualityMeter()
        val governor = VideoGovernor()
        var voice = 0
        var rung: VideoRung? = null
        while (true) {
            delay(READING_MS)
            val media = session.media ?: return
            if (session.link != CallLink.Connected) continue
            val stats = guardedStats(media) ?: continue
            _stats.value = stats
            Timber.tag(TAG).d("%s", stats)
            val quality = meter.add(stats)
            val sending = _state.value?.camera == true && !session.cameraAway
            val picture = if (sending) governor.add(stats, quality, session.remoteWeak) else governor.rung
            val bits = voiceBitrate(quality, stats.roomKbps)
            if (picture != rung || bits != voice) {
                rung = picture
                voice = bits
                media.limit(picture, bits)
            }
            // Only this phone knows how badly it receives; the other one then sends less.
            val weak = quality >= CallQuality.VeryWeak && (stats.lossIn ?: 0.0) > 0.10
            val held = sending && picture == VideoRung.Off
            val news = weak != session.saidWeak || held != _state.value?.cameraHeld
            session.saidWeak = weak
            refreshIce(session)
            update { it.copy(quality = if (it.phase == CallPhase.Reconnecting) CallQuality.Reconnecting else quality, cameraHeld = held) }
            if (news) tellMedia()
        }
    }

    private suspend fun guardedStats(media: CallMedia): CallStats? = try {
        media.stats()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    // The end

    private fun fail(end: CallEnd, reason: String) {
        say("call.failed") { put("reason", reason) }
        finish(end)
    }

    /** The page has been told the end and closes. */
    fun dismiss() {
        if (_state.value?.phase != CallPhase.Ended) return
        over?.cancel()
        _state.value = null
    }

    private fun finish(end: CallEnd) {
        val call = live ?: return
        val ending = session
        session = null
        remember(call.id)
        _video.value = null
        ending?.media?.close()
        val last = call.copy(phase = CallPhase.Ended, end = end, durationMs = call.connectedAt?.let { clock() - it } ?: 0, camera = false, remoteCamera = false)
        _state.value = last
        host.ended(last)
        if (call.incoming && call.phase == CallPhase.Incoming && end == CallEnd.Missed) host.missed(call.pair, call.name, call.video, ending?.began?.takeIf { it > 0 } ?: wall())
        scope.launch {
            // The last word is still on its way.
            delay(LAST_WORD_MS)
            letGo(call.pair)
        }
        over = scope.launch {
            delay(SHOWN_MS)
            if (_state.value?.id == last.id && _state.value?.live == false) _state.value = null
        }
        // Last: it may be the very coroutine this runs in.
        ending?.scope?.cancel()
    }

    companion object {
        private const val TAG = "Call"
        const val RING_MS = 46_000L
        const val LINE_MS = 15_000L
        const val SETUP_MS = 40_000L
        const val SEARCH_MS = 60_000L
        const val READING_MS = 2_000L
        const val SHOWN_MS = 4_000L
        private val OVER = setOf("call.cancel", "call.timeout", "call.end", "call.failed")
        private const val DEAD_LINE_MS = 4_000L
        private const val LAST_WORD_MS = 1_500L
        private const val REFUSAL_MS = 30_000L
        private const val BLIP_MS = 2_000L
        private const val NETWORK_SETTLE_MS = 700L
        private const val UNANSWERED_MS = 7_000L
        private const val PREPARE_AGAIN_MS = 1_500L
        private const val OFFER_GAP_MS = 1_500L
        private const val MAX_CANDIDATES = 40
    }
}
