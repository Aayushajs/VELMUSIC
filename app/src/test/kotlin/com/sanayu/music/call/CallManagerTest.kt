package com.sanayu.music.call

import com.sanayu.music.together.TogetherJson
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

/** One phone's side of a call, with the server, WebRTC and Android played by stand-ins. */
@OptIn(ExperimentalCoroutinesApi::class)
class CallManagerTest {
    private class Wire : CallWire {
        override var listener: ((LineEvent) -> Unit)? = null
        val held = HashSet<String>()
        var up = false
        var hurried = 0
        val sent = ArrayList<JsonObject>()
        override fun hold(pair: String) { held += pair }
        override fun release(pair: String) { held -= pair }
        override fun hurry(pair: String) { hurried++ }
        override fun isUp(pair: String) = up
        override fun send(pair: String, frame: JsonObject): Boolean { if (up) sent += frame; return up }
        fun types() = sent.map { it["t"]!!.jsonPrimitive.content }
        fun last(type: String) = sent.last { it["t"]!!.jsonPrimitive.content == type }
        fun count(type: String) = types().count { it == type }
    }

    private class Media(val ice: IceInfo, val listener: CallMedia.Listener) : CallMedia {
        override val video: CallVideo? = null
        val restarts = ArrayList<Boolean>()
        val answers = ArrayList<String>()
        val candidates = ArrayList<IceLine>()
        val limits = ArrayList<Pair<VideoRung, Int>>()
        var iceNow = ice
        var micOn = true
        var camera = false
        var heldNow = false
        var closed = 0
        var hasCamera = true
        var now = CallStats(rttMs = 50.0, lossIn = 0.0, lossOut = 0.0, jitterMs = 5.0, roomKbps = 900.0)
        override suspend fun offer(restart: Boolean): String { restarts += restart; return "offer${restarts.size}" }
        override suspend fun answer(offer: String): String { answers += offer; return "answer to $offer" }
        override suspend fun answered(answer: String) { answers += answer }
        override fun addCandidates(candidates: List<IceLine>) { this.candidates += candidates }
        override fun setIce(ice: IceInfo) { iceNow = ice }
        override fun setMic(on: Boolean) { micOn = on }
        override fun setCamera(on: Boolean): Boolean { if (on && !hasCamera) return false; camera = on; return true }
        override fun switchCamera(done: (Boolean) -> Unit) = done(false)
        override fun setHeld(held: Boolean) { heldNow = held }
        override fun limit(video: VideoRung, voiceBps: Int) { limits += video to voiceBps }
        override suspend fun stats() = now
        override fun close() { closed++ }
    }

    private class Host : CallHost {
        var allow = true
        val begun = ArrayList<String>()
        val ended = ArrayList<CallState>()
        val missed = ArrayList<String>()
        override fun begin(call: CallState): Boolean { begun += call.id; return allow }
        override fun changed(call: CallState) = Unit
        override fun ended(call: CallState) { ended += call }
        override fun missed(pair: String, name: String, video: Boolean, at: Long) { missed += name }
        override fun route(route: AudioRoute) = Unit
    }

    private class Phone(val test: TestScope, val calls: CallManager, val wire: Wire, val host: Host, val medias: List<Media>) {
        val state get() = calls.state.value
        val media get() = medias.last()
        fun hears(json: String) {
            val body = TogetherJson.parseToJsonElement(json).jsonObject
            wire.listener!!(LineEvent.Said("p", body["t"]!!.jsonPrimitive.content, body))
            test.runCurrent()
        }
        fun connects(call: String? = null) {
            wire.up = true
            wire.listener!!(LineEvent.Up("p", call?.let { TogetherJson.decodeFromString(WireCall.serializer(), it) }))
            test.runCurrent()
        }
        fun drops(unlinked: Boolean = false) {
            wire.up = false
            wire.listener!!(LineEvent.Down("p", unlinked))
            test.runCurrent()
        }
        fun pass(ms: Long) { test.advanceTimeBy(ms); test.runCurrent() }

        fun placed(video: Boolean = false) = apply {
            wire.up = true
            assertTrue(calls.place("p", video))
            test.runCurrent()
            hears("""{"t":"call.invited","call":{"id":"c1","token":"tk","mine":true,"state":"inviting"}}""")
        }
        fun answered() = apply { hears("""{"t":"call.accept","call":"c1","ice":$ICE}""") }
        fun talking() = apply {
            hears("""{"t":"call.answer","call":"c1","round":1,"sdp":"theirs"}""")
            media.listener.onLink(CallLink.Connected)
            test.runCurrent()
        }
        suspend fun rung(video: Boolean = false, id: String = "c9") = apply {
            wire.up = true
            calls.incoming("p", WireCall(id, token = "tk", video = video, state = "inviting", at = NOW, expires = NOW + test.testScheduler.currentTime + 45_000))
            test.runCurrent()
        }
        /** Answered, connected and talking, as the one who was called. */
        fun taken(camera: Boolean = false) = apply {
            calls.answer(camera)
            hears("""{"t":"call.accepted","call":{"id":"c9","token":"tk","state":"accepted","ice":$ICE}}""")
            hears("""{"t":"call.offer","call":"c9","round":1,"sdp":"theirs"}""")
            media.listener.onLink(CallLink.Connected)
            test.runCurrent()
        }
    }

    private var wanted = true

    /** The part that is fetched before the first call, when it isn't there yet. */
    private var library: CompletableDeferred<Unit>? = null
    private var fetches = 0

    private fun phone(block: suspend Phone.() -> Unit) = runTest {
        val scope = CoroutineScope(StandardTestDispatcher(testScheduler) + SupervisorJob())
        val wire = Wire()
        val host = Host()
        val medias = ArrayList<Media>()
        var made = 0
        val calls = CallManager(
            scope, wire,
            object : CallMediaFactory {
                override fun create(ice: IceInfo, listener: CallMedia.Listener) = Media(ice, listener).also { medias += it }
                override fun ready() = library?.let { it.isCompleted && it.getCompletionExceptionOrNull() == null } ?: true
                override suspend fun prepare() { fetches++; library?.await() }
            },
            host,
            partner = { pair -> if (pair == "p") CallPartner("p", "Asha") else null },
            clock = { testScheduler.currentTime },
            wall = { NOW + testScheduler.currentTime },
            newId = { "c${++made}" },
            wanted = { wanted },
        )
        try {
            Phone(this, calls, wire, host, medias).block()
        } finally {
            scope.cancel()
        }
    }

    // Placing and answering

    @Test
    fun `a call is placed, rings, is answered and connects`() = phone {
        placed()
        assertEquals(CallPhase.Calling, state!!.phase)
        assertEquals("Asha", state!!.name)
        assertEquals(listOf("c1"), host.begun)
        hears("""{"t":"call.ringing","call":"c1"}""")
        assertEquals(CallPhase.Ringing, state!!.phase)
        answered()
        assertEquals(CallPhase.Connecting, state!!.phase)
        assertEquals("offer1", wire.last("call.offer")["sdp"]!!.jsonPrimitive.content)
        talking()
        assertEquals(CallPhase.Active, state!!.phase)
        assertEquals(1, wire.count("call.connected"))
        pass(5_000)
        calls.hangUp()
        assertEquals(CallEnd.Ended, state!!.end)
        assertEquals(5_000L, state!!.durationMs)
        assertEquals("call.end", wire.types().last())
        assertEquals(1, media.closed)
    }

    @Test
    fun `every message but the invitation carries the call's token`() = phone {
        placed().answered().talking()
        calls.setMic(false)
        calls.hangUp()
        for (frame in wire.sent) if (frame["t"]!!.jsonPrimitive.content != "call.invite") assertEquals("tk", frame["token"]!!.jsonPrimitive.content)
    }

    @Test
    fun `an incoming call rings, is answered, and answers the offer`() = phone {
        rung()
        assertEquals(CallPhase.Incoming, state!!.phase)
        assertEquals(1, wire.count("call.ringing"))
        taken()
        assertEquals(1, wire.count("call.accept"))
        assertEquals("answer to theirs", wire.last("call.answer")["sdp"]!!.jsonPrimitive.content)
        assertEquals(CallPhase.Active, state!!.phase)
        // Only the caller makes offers.
        assertEquals(0, wire.count("call.offer"))
    }

    @Test
    fun `a push rings before there is a connection, and the answer goes out once there is one`() = phone {
        calls.incoming("p", WireCall("c9", video = false, state = "inviting", at = NOW, expires = NOW + 45_000))
        test.runCurrent()
        assertEquals(CallPhase.Incoming, state!!.phase)
        assertTrue("p" in wire.held)
        calls.answer(false)
        assertEquals(emptyList<String>(), wire.types())
        connects("""{"id":"c9","token":"tk","state":"ringing"}""")
        assertEquals(1, wire.count("call.accept"))
    }

    @Test
    fun `answering twice says yes once`() = phone {
        rung()
        calls.answer(false)
        calls.answer(false)
        assertEquals(1, wire.count("call.accept"))
    }

    @Test
    fun `declining says so and leaves no missed call`() = phone {
        rung()
        calls.hangUp()
        assertEquals("declined", wire.last("call.decline")["reason"]!!.jsonPrimitive.content)
        assertEquals(CallEnd.Declined, state!!.end)
        assertEquals(emptyList<String>(), host.missed)
    }

    @Test
    fun `with calls turned off the partner hears no, and this phone nothing`() = phone {
        wanted = false
        rung()
        rung()
        assertNull(state)
        assertEquals(0, host.begun.size)
        assertEquals(emptyList<String>(), host.missed)
        assertEquals(1, wire.count("call.decline"))
        assertEquals("declined", wire.last("call.decline")["reason"]!!.jsonPrimitive.content)
    }

    @Test
    fun `declining without a connection is said as soon as there is one`() = phone {
        calls.incoming("p", WireCall("c9", state = "inviting", at = NOW, expires = NOW + 45_000))
        test.runCurrent()
        calls.hangUp()
        pass(3_000)
        assertTrue("the line is kept for the answer", "p" in wire.held)
        connects("""{"id":"c9","token":"tk","state":"inviting"}""")
        assertEquals("declined", wire.last("call.decline")["reason"]!!.jsonPrimitive.content)
        pass(40_000)
        assertFalse("p" in wire.held)
    }

    @Test
    fun `the other phone declines or is busy`() = phone {
        placed()
        hears("""{"t":"call.decline","call":"c1","reason":"declined"}""")
        assertEquals(CallEnd.Declined, state!!.end)
        calls.dismiss()
        calls.place("p", false)
        test.runCurrent()
        hears("""{"t":"call.decline","call":"c2","reason":"busy"}""")
        assertEquals(CallEnd.Busy, state!!.end)
    }

    @Test
    fun `cancelling before an answer`() = phone {
        placed()
        calls.hangUp()
        assertEquals("call.cancel", wire.types().last())
        assertEquals(CallEnd.Cancelled, state!!.end)
    }

    @Test
    fun `the caller gives up and the called phone keeps a missed call`() = phone {
        rung()
        hears("""{"t":"call.cancel","call":"c9"}""")
        assertEquals(CallEnd.Missed, state!!.end)
        assertEquals(listOf("Asha"), host.missed)
    }

    // Time running out

    @Test
    fun `nobody answers`() = phone {
        placed()
        hears("""{"t":"call.timeout","call":"c1"}""")
        assertEquals(CallEnd.NoAnswer, state!!.end)
    }

    @Test
    fun `ringing stops by itself on both phones when the server falls silent`() = phone {
        placed()
        hears("""{"t":"call.ringing","call":"c1"}""")
        pass(65_000)
        assertEquals(CallEnd.NoAnswer, host.ended.last().end)
        rung()
        pass(46_000)
        assertEquals(CallEnd.Missed, host.ended.last().end)
        assertEquals(listOf("Asha"), host.missed)
    }

    @Test
    fun `an invitation that comes too late is a missed call and doesn't ring`() = phone {
        calls.incoming("p", WireCall("c9", state = "inviting", at = NOW - 60_000, expires = NOW - 15_000))
        test.runCurrent()
        assertNull(state)
        assertEquals(emptyList<String>(), host.begun)
        assertEquals(listOf("Asha"), host.missed)
    }

    @Test
    fun `the push that a call is over overtakes the one that announced it`() = phone {
        calls.gone("c9")
        rung()
        assertNull(state)
        assertEquals(listOf("Asha"), host.missed)
    }

    @Test
    fun `without a server the call ends with a reason`() = phone {
        calls.place("p", false)
        test.runCurrent()
        pass(16_000)
        assertEquals(CallEnd.NoServer, host.ended.single().end)
        assertTrue("a line that looked open was tried anew", wire.hurried > 0)
    }

    @Test
    fun `answered, but the phones never find each other`() = phone {
        placed().answered()
        pass(41_000)
        assertEquals(CallEnd.NoConnection, host.ended.single().end)
        assertEquals("no_connection", wire.last("call.failed")["reason"]!!.jsonPrimitive.content)
        assertEquals(1, media.closed)
    }

    // Two calls at once, and the same thing twice

    @Test
    fun `both call each other and the server makes one call of it`() = phone {
        placed()
        hears("""{"t":"call.invite","call":{"id":"other","token":"t2","state":"inviting","expires":${NOW + 45_000}}}""")
        assertEquals("c1", state!!.id)
        hears("""{"t":"call.accepted","insteadOf":"c1","call":{"id":"other","token":"t2","state":"accepted","ice":$ICE}}""")
        assertEquals("other", state!!.id)
        assertEquals(CallPhase.Connecting, state!!.phase)
        assertEquals(listOf("c1"), host.begun)
        hears("""{"t":"call.offer","call":"other","round":1,"sdp":"theirs"}""")
        assertEquals("t2", wire.last("call.answer")["token"]!!.jsonPrimitive.content)
        assertEquals(0, wire.count("call.offer"))
    }

    @Test
    fun `a second call while in one is told busy and kept as missed`() = phone {
        placed().answered().talking()
        calls.incoming("p", WireCall("c9", token = "t9", state = "inviting", at = NOW, expires = NOW + 45_000))
        test.runCurrent()
        assertEquals("c1", state!!.id)
        assertEquals("busy", wire.last("call.decline")["reason"]!!.jsonPrimitive.content)
        assertEquals(listOf("Asha"), host.missed)
        assertFalse(calls.place("p", false))
    }

    @Test
    fun `heard from the server and by push, a call rings once, also after it is over`() = phone {
        rung()
        rung()
        assertEquals(1, host.begun.size)
        assertEquals(1, wire.count("call.ringing"))
        calls.hangUp()
        pass(40_000)
        rung()
        assertEquals(1, host.begun.size)
    }

    @Test
    fun `messages said twice or about another call change nothing`() = phone {
        placed().answered().answered().talking()
        assertEquals(1, medias.size)
        hears("""{"t":"call.answer","call":"c1","round":1,"sdp":"again"}""")
        assertEquals(listOf("theirs"), media.answers)
        hears("""{"t":"call.end","call":"zzz","reason":"ended"}""")
        assertEquals(CallPhase.Active, state!!.phase)
        hears("""{"t":"call.end","call":"c1","reason":"ended"}""")
        hears("""{"t":"call.end","call":"c1","reason":"ended"}""")
        assertEquals(1, host.ended.size)
    }

    @Test
    fun `nobody but a linked partner can ring this phone or be called`() = phone {
        calls.incoming("stranger", WireCall("c9", token = "x", state = "inviting", expires = NOW + 45_000))
        test.runCurrent()
        assertNull(state)
        calls.place("stranger", false)
        test.runCurrent()
        assertEquals(CallEnd.NoPartner, state!!.end)
    }

    @Test
    fun `the phone is in a mobile call`() = phone {
        host.allow = false
        rung()
        assertEquals("busy", wire.last("call.decline")["reason"]!!.jsonPrimitive.content)
        assertFalse(state?.live == true)
        calls.dismiss()
        calls.place("p", false)
        test.runCurrent()
        assertEquals(CallEnd.PhoneBusy, state!!.end)
    }

    // Bad networks

    @Test
    fun `a short interruption mends itself without a word`() = phone {
        placed().answered().talking()
        media.listener.onLink(CallLink.Interrupted)
        pass(1_000)
        media.listener.onLink(CallLink.Connected)
        pass(5_000)
        assertEquals(CallPhase.Active, state!!.phase)
        assertEquals(1, wire.count("call.offer"))
    }

    @Test
    fun `a lost connection is looked for again, less and less often, and found`() = phone {
        placed().answered().talking()
        val began = state!!.connectedAt
        media.listener.onLink(CallLink.Interrupted)
        pass(2_100)
        assertEquals(CallPhase.Reconnecting, state!!.phase)
        assertEquals(CallQuality.Reconnecting, state!!.quality)
        assertEquals(listOf(false, true), media.restarts)
        hears("""{"t":"call.answer","call":"c1","round":2,"sdp":"anew"}""")
        media.listener.onLink(CallLink.Connected)
        test.runCurrent()
        assertEquals(CallPhase.Active, state!!.phase)
        assertEquals("the time counts on", began, state!!.connectedAt)
        val offers = wire.count("call.offer")
        pass(20_000)
        assertEquals(offers, wire.count("call.offer"))
    }

    @Test
    fun `a connection that stays lost ends the call within a minute or so`() = phone {
        placed().answered().talking()
        media.listener.onLink(CallLink.Failed)
        pass(50_000)
        assertEquals(CallPhase.Reconnecting, state!!.phase)
        assertTrue("not a flood of offers: ${wire.count("call.offer")}", wire.count("call.offer") < 20)
        pass(30_000)
        assertEquals(CallEnd.Lost, host.ended.single().end)
        assertEquals(1, media.closed)
        pass(5_000)
        assertNull(state)
        assertFalse("p" in wire.held)
    }

    @Test
    fun `the called phone asks for an offer instead of making one`() = phone {
        rung()
        taken()
        media.listener.onLink(CallLink.Failed)
        test.runCurrent()
        assertEquals(1, wire.count("call.reconnect"))
        assertEquals(0, wire.count("call.offer"))
        hears("""{"t":"call.offer","call":"c9","round":2,"sdp":"anew"}""")
        assertEquals(2, wire.last("call.answer")["round"]!!.jsonPrimitive.intOrNull)
    }

    @Test
    fun `asked by the other phone, the caller offers anew`() = phone {
        placed().answered().talking()
        pass(3_000)
        hears("""{"t":"call.reconnect","call":"c1"}""")
        assertEquals(listOf(false, true), media.restarts)
    }

    @Test
    fun `moving to another network restarts the search at once`() = phone {
        placed().answered().talking()
        calls.onNetworkChanged()
        pass(800)
        assertEquals(1, wire.hurried)
        assertEquals(listOf(false, true), media.restarts)
        assertEquals("nothing is heard to break", CallPhase.Active, state!!.phase)
    }

    @Test
    fun `the server's line may drop and come back during a call`() = phone {
        placed().answered().talking()
        drops()
        pass(3_000)
        assertEquals(CallPhase.Active, state!!.phase)
        connects("""{"id":"c1","token":"tk2","mine":true,"state":"connected","ice":$ICE}""")
        assertEquals("tk2", wire.last("call.connected")["token"]!!.jsonPrimitive.content)
        assertEquals(1, medias.size)
    }

    @Test
    fun `back on the line, the server no longer knows the call`() = phone {
        placed().answered().talking()
        drops()
        connects(null)
        assertEquals(CallEnd.Lost, state!!.end)
    }

    @Test
    fun `an invitation asked for while the line was down goes out when it is up`() = phone {
        calls.place("p", true)
        test.runCurrent()
        assertEquals(0, wire.count("call.invite"))
        connects(null)
        assertEquals(1, wire.count("call.invite"))
        assertEquals(true, wire.last("call.invite")["video"]!!.jsonPrimitive.booleanOrNull)
    }

    @Test
    fun `a call from before the app was stopped is ended, not haunted`() = phone {
        connects("""{"id":"old","token":"tk","mine":true,"state":"connected"}""")
        assertEquals("old", wire.last("call.end")["call"]!!.jsonPrimitive.content)
        assertNull(state)
    }

    @Test
    fun `this phone's candidates go out whole, also those of line 0`() = phone {
        placed().answered()
        media.listener.onCandidates(listOf(IceLine("0", 0, "candidate:1 1 udp 1 192.0.2.1 5000 typ host")))
        val said = wire.last("call.ice")
        assertEquals("""[{"mid":"0","line":0,"sdp":"candidate:1 1 udp 1 192.0.2.1 5000 typ host"}]""", said["candidates"].toString())
        assertEquals(1, said["round"]!!.jsonPrimitive.intOrNull)
    }

    @Test
    fun `candidates that overtake their description wait for it`() = phone {
        placed().answered()
        hears("""{"t":"call.ice","call":"c1","round":1,"candidates":[{"mid":"0","line":0,"sdp":"a"}]}""")
        assertEquals(0, media.candidates.size)
        hears("""{"t":"call.answer","call":"c1","round":1,"sdp":"theirs"}""")
        assertEquals(1, media.candidates.size)
        hears("""{"t":"call.ice","call":"c1","round":0,"candidates":[{"mid":"0","line":0,"sdp":"stale"}]}""")
        assertEquals(1, media.candidates.size)
    }

    @Test
    fun `the relay's servers reach WebRTC, and new passwords replace old ones in time`() = phone {
        placed().answered().talking()
        assertTrue(media.ice.relay)
        assertEquals("u", media.ice.servers.single().username)
        pass(80_000)
        assertTrue(wire.count("call.turn") >= 1)
        hears("""{"t":"call.turn","call":"c1","ice":{"servers":[{"urls":["turn:x"],"username":"new","credential":"p2"}],"relay":true,"ttl":7200}}""")
        assertEquals("new", media.iceNow.servers.single().username)
    }

    // Voice, picture, and the rest of the phone

    @Test
    fun `mute is told to the other phone and shown there`() = phone {
        placed().answered().talking()
        calls.setMic(false)
        assertFalse(media.micOn)
        assertEquals(false, wire.last("call.media")["mic"]!!.jsonPrimitive.booleanOrNull)
        hears("""{"t":"call.media","call":"c1","mic":false,"camera":false}""")
        assertFalse(state!!.remoteMic)
    }

    @Test
    fun `a voice call becomes a video call and back without a new offer`() = phone {
        placed().answered().talking()
        calls.setCamera(true)
        assertTrue(media.camera)
        assertEquals(true, wire.last("call.media")["camera"]!!.jsonPrimitive.booleanOrNull)
        hears("""{"t":"call.media","call":"c1","mic":true,"camera":true}""")
        assertTrue(state!!.remoteCamera)
        calls.setCamera(false)
        assertFalse(media.camera)
        assertEquals(1, wire.count("call.offer"))
        assertEquals(CallPhase.Active, state!!.phase)
    }

    @Test
    fun `a video call answered with voice alone`() = phone {
        rung(video = true)
        taken(camera = false)
        assertFalse(state!!.camera)
        assertFalse(media.camera)
        assertEquals(CallPhase.Active, state!!.phase)
    }

    @Test
    fun `a camera that can't be had leaves a voice call`() = phone {
        placed().answered().talking()
        media.hasCamera = false
        calls.setCamera(true)
        assertFalse(state!!.camera)
        media.hasCamera = true
        calls.setCamera(true)
        media.listener.onCameraLost()
        assertFalse(state!!.camera)
        assertEquals(CallPhase.Active, state!!.phase)
    }

    @Test
    fun `on a bad network the picture goes first, the voice stays, and the picture returns`() = phone {
        placed(video = true).answered().talking()
        assertTrue(state!!.camera)
        media.now = CallStats(rttMs = 1_500.0, lossIn = 0.3, lossOut = 0.3, jitterMs = 200.0, roomKbps = 35.0)
        pass(20_000)
        assertTrue("the owner is told", state!!.cameraHeld)
        assertEquals(VideoRung.Off, media.limits.last().first)
        assertEquals(12_000, media.limits.last().second)
        assertEquals(CallQuality.VeryWeak, state!!.quality)
        assertEquals(true, wire.last("call.media")["held"]!!.jsonPrimitive.booleanOrNull)
        assertEquals(true, wire.last("call.media")["weak"]!!.jsonPrimitive.booleanOrNull)
        assertEquals(CallPhase.Active, state!!.phase)
        media.now = CallStats(rttMs = 60.0, lossIn = 0.0, lossOut = 0.0, jitterMs = 5.0, roomKbps = 900.0)
        pass(60_000)
        assertFalse(state!!.cameraHeld)
        assertTrue(media.limits.last().first > VideoRung.Tiny)
        assertEquals(32_000, media.limits.last().second)
    }

    @Test
    fun `when the other phone can hardly receive, this one stops its picture`() = phone {
        placed(video = true).answered().talking()
        hears("""{"t":"call.media","call":"c1","mic":true,"camera":true,"weak":true}""")
        pass(10_000)
        assertTrue(state!!.cameraHeld)
    }

    @Test
    fun `the camera rests while nobody looks at the page`() = phone {
        placed(video = true).answered().talking()
        calls.onScreen(false)
        assertFalse(media.camera)
        assertTrue("it is still meant to be on", state!!.camera)
        assertEquals(false, wire.last("call.media")["camera"]!!.jsonPrimitive.booleanOrNull)
        pass(10_000)
        assertEquals(CallPhase.Active, state!!.phase)
        calls.onScreen(true)
        assertTrue(media.camera)
    }

    @Test
    fun `a mobile call holds this one and gives it back`() = phone {
        placed().answered().talking()
        calls.onHeld(true)
        assertTrue(media.heldNow)
        assertEquals(false, wire.last("call.media")["mic"]!!.jsonPrimitive.booleanOrNull)
        calls.onHeld(false)
        assertFalse(media.heldNow)
        assertEquals(true, wire.last("call.media")["mic"]!!.jsonPrimitive.booleanOrNull)
    }

    @Test
    fun `a microphone that is taken away mutes, and the call goes on`() = phone {
        placed().answered().talking()
        media.listener.onMicrophoneLost()
        assertFalse(state!!.mic)
        assertEquals(CallPhase.Active, state!!.phase)
    }

    @Test
    fun `where it is heard comes from the phone`() = phone {
        placed()
        calls.onRoute(AudioRoute.Bluetooth, setOf(AudioRoute.Earpiece, AudioRoute.Speaker, AudioRoute.Bluetooth))
        assertEquals(AudioRoute.Bluetooth, state!!.route)
    }

    // The end

    @Test
    fun `unlinking ends the call`() = phone {
        placed().answered().talking()
        drops(unlinked = true)
        assertEquals(CallEnd.Unlinked, state!!.end)
        assertEquals(1, media.closed)
    }

    @Test
    fun `nothing of a call is left behind`() = phone {
        placed(video = true).answered().talking()
        assertNotNull(calls.state.value)
        calls.hangUp()
        val said = wire.sent.size
        val old = media
        old.listener.onLink(CallLink.Connected)
        old.listener.onCandidates(listOf(IceLine("0", 0, "late")))
        pass(60_000)
        assertEquals(said, wire.sent.size)
        assertNull(state)
        assertNull(calls.stats.value.takeIf { calls.video.value != null })
        assertEquals(emptySet<String>(), wire.held)
        assertEquals(1, old.closed)
        // And the next one starts afresh.
        assertTrue(calls.place("p", false))
        test.runCurrent()
        assertFalse(state!!.camera)
        assertTrue(state!!.mic)
    }

    @Test
    fun `an answered call waits for the call library and then connects`() = phone {
        library = CompletableDeferred()
        rung()
        calls.answer(false)
        hears("""{"t":"call.accepted","call":{"id":"c9","token":"tk","state":"accepted","ice":$ICE}}""")
        hears("""{"t":"call.offer","call":"c9","round":1,"sdp":"theirs"}""")
        assertEquals(CallPhase.Connecting, state!!.phase)
        assertEquals(0, medias.size)
        pass(5_000)
        library!!.complete(Unit)
        test.runCurrent()
        assertEquals(1, medias.size)
        // The offer that came too early is asked for again.
        assertEquals(1, wire.count("call.reconnect"))
        hears("""{"t":"call.offer","call":"c9","round":2,"sdp":"theirs again"}""")
        assertEquals(listOf("theirs again"), media.answers)
        media.listener.onLink(CallLink.Connected)
        test.runCurrent()
        assertNotNull(state!!.connectedAt)
    }

    @Test
    fun `a placed call waits for the call library and makes one offer`() = phone {
        library = CompletableDeferred()
        placed().answered().answered()
        assertEquals(0, wire.count("call.offer"))
        library!!.complete(Unit)
        test.runCurrent()
        assertEquals(1, medias.size)
        assertEquals(1, wire.count("call.offer"))
        talking()
        assertNotNull(state!!.connectedAt)
    }

    @Test
    fun `the call library is tried again while there is time, and no longer`() = phone {
        library = CompletableDeferred<Unit>().apply { completeExceptionally(IOException("offline")) }
        fetches = 0
        placed().answered()
        pass(6_000)
        assertTrue(fetches in 3..6)
        assertEquals(CallPhase.Connecting, state!!.phase)
        library = CompletableDeferred(Unit)
        pass(2_000)
        assertEquals(1, medias.size)
        calls.hangUp()
        pass(10_000)

        library = CompletableDeferred<Unit>().apply { completeExceptionally(IOException("offline")) }
        assertTrue(calls.place("p", false))
        test.runCurrent()
        hears("""{"t":"call.invited","call":{"id":"c2","token":"tk","mine":true,"state":"inviting"}}""")
        hears("""{"t":"call.accept","call":"c2","ice":$ICE}""")
        pass(CallManager.SETUP_MS)
        assertEquals(CallEnd.NoConnection, state!!.end)
        val asked = fetches
        pass(30_000)
        assertEquals(asked, fetches)
        assertEquals(1, medias.size)
    }

    @Test
    fun `hanging up while the call library is on its way leaves nothing`() = phone {
        library = CompletableDeferred()
        placed().answered()
        calls.hangUp()
        library!!.complete(Unit)
        pass(5_000)
        assertEquals(0, medias.size)
    }

    private companion object {
        const val NOW = 1_800_000_000_000L
        const val ICE = """{"servers":[{"urls":["turn:relay.example:3478?transport=udp"],"username":"u","credential":"p"}],"relay":true,"policy":"all","ttl":100}"""
    }
}
