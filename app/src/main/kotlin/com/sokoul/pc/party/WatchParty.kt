package com.sokoul.pc.party

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import com.sokoul.pc.account.AccountResult
import com.sokoul.pc.account.SokoulAccount
import com.sokoul.pc.playback.session.PlayRequest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import kotlin.math.abs

/*
 * Watch party: several people watch the same title together, each with their own source, kept on the
 * same moment through the account's Sokoul server (rooms, invitation code, chat, play/pause/seek; WatchParties there).
 */

/** What everyone watches. Each viewer opens it with their own sources: only the title travels. */
data class PartyMedia(val kind: String, val tmdbId: Int, val season: Int?, val episode: Int?, val title: String, val image: String?) {
    /** The server only needs a non-empty `src`; Sokoul's own scheme says which title it is. */
    val src: String get() = "sokoul:$kind:$tmdbId:${season ?: 0}:${episode ?: 0}"

    fun request() = PlayRequest(kind, tmdbId, season, episode, title, season?.let { "S${it}E$episode" }, image)

    companion object {
        fun of(r: PlayRequest) = PartyMedia(r.kind, r.tmdbId, r.season, r.episode, r.title, r.image)

        fun fromServer(o: JsonObject): PartyMedia? {
            val parts = (o["src"] as? JsonPrimitive)?.contentOrNull?.split(':') ?: return null
            if (parts.size != 5 || parts[0] != "sokoul") return null
            val season = parts[3].toIntOrNull()?.takeIf { it > 0 }
            return PartyMedia(
                parts[1], parts[2].toIntOrNull() ?: return null, season, parts[4].toIntOrNull()?.takeIf { season != null },
                (o["title"] as? JsonPrimitive)?.contentOrNull ?: "Sokoul", (o["poster"] as? JsonPrimitive)?.contentOrNull,
            )
        }
    }
}

/** The room's playback as last told by the server, and when this device heard it. */
data class PartyPlayback(
    val playing: Boolean, val positionSec: Double, val heardAtMs: Long,
    val serverAtMs: Long? = null, val applyAtMs: Long? = null, val clockOffsetMs: Double? = null,
) {
    /** Where the room is now: a playing room has moved on since it was heard. */
    fun positionAt(nowMs: Long): Double {
        val elapsed = if (serverAtMs != null && clockOffsetMs != null) nowMs + clockOffsetMs - serverAtMs
            else (nowMs - (applyAtMs ?: heardAtMs)).toDouble()
        return if (playing) positionSec + elapsed.coerceAtLeast(0.0) / 1000 else positionSec
    }
}

data class PartyMessage(val id: String, val from: String, val text: String, val system: Boolean)

/** What the local player must do to rejoin the room. */
data class SyncAction(val setPlaying: Boolean?, val seekToSec: Double?, val playbackRate: Double? = null) {
    val none: Boolean get() = setPlaying == null && seekToSec == null && playbackRate == null
}

/** The decisions alone, so they can be checked without a server or a player. */
object PartySync {
    /** Beyond this gap the local player jumps to the room's moment; below, small network delays are left alone. */
    const val DRIFT_SEC = 2.0

    fun follow(room: PartyPlayback, localPlaying: Boolean, localSec: Double, nowMs: Long): SyncAction {
        val target = room.positionAt(nowMs)
        return SyncAction(
            setPlaying = room.playing.takeIf { it != localPlaying },
            seekToSec = target.takeIf { abs(it - localSec) > DRIFT_SEC },
        )
    }

    /** A change worth telling the room: play, pause, or a jump the normal flow of time does not explain. */
    fun localChange(wasPlaying: Boolean, wasSec: Double, wasAtMs: Long, playing: Boolean, sec: Double, nowMs: Long): String? {
        if (playing != wasPlaying) return if (playing) "play" else "pause"
        val expected = if (wasPlaying) wasSec + (nowMs - wasAtMs) / 1000.0 else wasSec
        return if (abs(sec - expected) > DRIFT_SEC * 2) "seek" else null
    }
}

sealed interface PartyState {
    data object Off : PartyState
    data object Connecting : PartyState
    data class In(val code: String, val host: Boolean) : PartyState
    data class Failed(val message: String) : PartyState
}

/**
 * One watch party at a time: create or join with this device's account session, then the room's socket. The room
 * token is the socket's only credential; a dropped socket is reopened a few times while the room is joined.
 */
class WatchParty(private val http: OkHttpClient, private val account: () -> SokoulAccount?) {
    private val sync = PartySyncEngine()
    private val pendingProbes = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private val probeSequence = java.util.concurrent.atomic.AtomicLong()
    var syncMode by mutableStateOf("classic")
        private set
    var syncSupported by mutableStateOf(false)
        private set
    private val json = Json { ignoreUnknownKeys = true }
    var state by mutableStateOf<PartyState>(PartyState.Off)
        private set
    var media by mutableStateOf<PartyMedia?>(null)
        private set
    var remote by mutableStateOf<PartyPlayback?>(null)
        private set
    val participants = mutableStateListOf<String>()
    val messages = mutableStateListOf<PartyMessage>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile private var socket: WebSocket? = null
    @Volatile private var connected = false
    /** Bumped on every new room or leave: callbacks of an older socket are ignored. */
    private val generation = java.util.concurrent.atomic.AtomicInteger()
    private var retry: Job? = null

    /** Called when the room's title changes, so the app can open it. */
    var onMedia: (PartyMedia) -> Unit = {}

    val active: Boolean get() = state is PartyState.In

    suspend fun create(nickname: String, what: PartyMedia, positionSec: Double, mode: String = "classic"): Boolean {
        val body = buildJsonObject {
            put("nickname", nickname)
            put("maxParticipants", 10)
            put("syncMode", mode.takeIf { it in setOf("classic", "pro") } ?: "classic")
            put("media", buildJsonObject {
                put("src", what.src)
                put("title", what.title)
                what.image?.takeIf { it.startsWith("https://") }?.let { put("poster", it) }
                put("mediaType", what.kind)
                put("mediaId", what.tmdbId.toString())
                what.season?.let { put("seasonNumber", it) }
                what.episode?.let { put("episodeNumber", it) }
                put("position", positionSec)
            })
        }
        val answer = post("/api/party/create", body) ?: return false
        media = what
        return connect(answer, nickname, host = true)
    }

    suspend fun join(code: String, nickname: String): Boolean {
        val body = buildJsonObject {
            put("roomCode", code.trim().uppercase())
            put("nickname", nickname)
        }
        val answer = post("/api/party/join", body) ?: return false
        return connect(answer, nickname, host = false)
    }

    private suspend fun post(path: String, body: JsonObject): JsonObject? {
        set { state = PartyState.Connecting }
        val sokoul = account()
        if (sokoul?.server == null) {
            set { state = PartyState.Failed(NO_ACCOUNT.text()) }
            return null
        }
        return when (val r = sokoul.postWithSession(path, body.toString())) {
            is AccountResult.Ok -> runCatching { json.parseToJsonElement(r.value).jsonObject }.getOrNull()
                ?: null.also { set { state = PartyState.Failed(com.sokoul.pc.data.L("Unexpected answer", "Réponse inattendue").text()) } }
            is AccountResult.Failed -> null.also { set { state = PartyState.Failed(r.problem.message.text()) } }
        }
    }

    private fun connect(answer: JsonObject, nickname: String, host: Boolean): Boolean {
        val roomId = (answer["roomId"] as? JsonPrimitive)?.contentOrNull ?: return false
        val token = (answer["token"] as? JsonPrimitive)?.contentOrNull ?: return false
        val code = (answer["roomCode"] as? JsonPrimitive)?.contentOrNull.orEmpty()
        val server = account()?.server ?: return false
        close()
        pendingProbes.clear()
        sync.reset()
        set { remote = null; syncMode = "classic"; syncSupported = false; participants.clear(); messages.clear() }
        val room = Room(server, roomId, token, nickname, code, host, generation.incrementAndGet())
        open(room, attempt = 0)
        return true
    }

    private data class Room(val server: String, val id: String, val token: String, val nickname: String, val code: String, val host: Boolean, val generation: Int)

    private fun open(room: Room, attempt: Int) {
        val url = room.server.trimEnd('/') + "/api/party/" + enc(room.id) + "/socket?nickname=" + enc(room.nickname)
        val request = runCatching {
            Request.Builder().url(url).header("Sokoul-Party-Token", room.token)
                .header("Sokoul-Api", com.sokoul.pc.account.SOKOUL_API.toString()).header("Sokoul-Client", com.sokoul.pc.Platform.clientName()).build()
        }.getOrElse { set { state = PartyState.Failed("connect") }; return }
        socket = http.newBuilder().pingInterval(20, java.util.concurrent.TimeUnit.SECONDS).build().newWebSocket(request, object : WebSocketListener() {
            private fun current() = generation.get() == room.generation
            override fun onOpen(webSocket: WebSocket, response: Response) {
                if (!current()) return webSocket.cancel()
                connected = true
                set { state = PartyState.In(room.code, room.host) }
            }
            override fun onMessage(webSocket: WebSocket, text: String) {
                if (!current()) return
                val o = runCatching { json.parseToJsonElement(text).jsonObject }.getOrNull() ?: return
                val event = (o["event"] as? JsonPrimitive)?.contentOrNull ?: return
                set { receive(event, o["data"]) }
            }
            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) = dropped(room, attempt, refused = code == 1008)
            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) = dropped(room, attempt, refused = false)
        })
    }

    /** A refused socket ends the party; a dropped one is reopened, up to [RECONNECTS] times in a row. */
    private fun dropped(room: Room, attempt: Int, refused: Boolean) {
        if (generation.get() != room.generation) return
        val wasIn = connected
        connected = false
        if (refused || attempt >= RECONNECTS) {
            set { if (state !is PartyState.Failed) state = PartyState.Failed(if (wasIn) "disconnected" else "connect") }
            return
        }
        retry = scope.launch {
            delay(1_000L * (attempt + 1))
            if (generation.get() == room.generation) open(room, if (wasIn) 0 else attempt + 1)
        }
    }

    private fun receive(event: String, data: JsonElement?) {
        val o = data as? JsonObject
        when (event) {
            "error" -> state = PartyState.Failed(o?.let { text(it, "message") } ?: "error")
            "room:info" -> o?.let(::roomInfo)
            "room:participants" -> {
                val list = (data as? JsonArray).orEmpty().mapNotNull { (it as? JsonObject)?.let { p -> text(p, "nickname") } }
                participants.clear()
                participants.addAll(list)
            }
            "room:playback", "playback:state" -> o?.let(::playback)
            "sync:modeChanged" -> o?.let { updateMode(text(it, "mode")) }
            "sync:probeResult" -> o?.let {
                val id = text(it, "probeId") ?: return
                val sent = pendingProbes.remove(id) ?: return
                val received = number(it, "serverReceivedAt") ?: return
                val serverSent = number(it, "serverSentAt") ?: return
                sync.probe(sent, received, serverSent, System.currentTimeMillis())
            }
            "playback:schedule" -> o?.let {
                val action = text(it, "action") ?: return
                val position = (it["position"] as? JsonPrimitive)?.doubleOrNull ?: return
                val scheduled = number(it, "scheduledAt") ?: return
                val serverNow = number(it, "serverNow") ?: return
                sync.schedule(action, position, scheduled, serverNow, System.currentTimeMillis())
            }
            "media:updated" -> o?.let(PartyMedia::fromServer)?.let(::mediaChanged)
            "room:chat" -> o?.let {
                val text = text(it, "text") ?: return
                val msg = PartyMessage(text(it, "id") ?: text.hashCode().toString(), text(it, "senderNickname").orEmpty(), text, text(it, "type") == "system")
                if (messages.none { m -> m.id == msg.id }) messages += msg
                while (messages.size > MAX_MESSAGES) messages.removeAt(0)
            }
        }
    }

    private fun emit(event: String, data: JsonObject) {
        if (connected) socket?.send(buildJsonObject { put("event", event); put("data", data) }.toString())
    }

    private fun roomInfo(o: JsonObject) {
        updateMode(text(o, "syncMode"))
        (o["media"] as? JsonObject)?.let(PartyMedia::fromServer)?.let(::mediaChanged)
    }

    private fun mediaChanged(m: PartyMedia) {
        if (m == media) return
        sync.resetMedia()
        set { media = m; remote = null }
        onMedia(m)
    }

    private fun playback(o: JsonObject) {
        val playing = (o["isPlaying"] as? JsonPrimitive)?.booleanOrNull ?: return
        val position = (o["position"] as? JsonPrimitive)?.doubleOrNull ?: (o["position"] as? JsonPrimitive)?.intOrNull?.toDouble() ?: return
        val room = PartyPlayback(playing, position, System.currentTimeMillis(), number(o, "updatedAt"))
        if (sync.ingest(room)) set { remote = room }
    }

    private fun updateMode(mode: String?) {
        if (mode !in setOf("classic", "pro")) return
        sync.setMode(mode!!)
        set { syncMode = mode; syncSupported = true }
    }

    /** Mode changes are acknowledged by room info/events; guests and older servers cannot expose this control. */
    fun setSyncMode(mode: String): Boolean {
        if ((state as? PartyState.In)?.host != true || !syncSupported || !connected || mode !in setOf("classic", "pro")) return false
        emit("sync:setMode", buildJsonObject { put("mode", mode) })
        return true
    }

    /** Called by the player effect; old servers may ignore probes without affecting classic playback. */
    fun probeClock() {
        if (!connected) return
        val now = System.currentTimeMillis()
        pendingProbes.entries.removeAll { now - it.value > 10_000 }
        if (pendingProbes.size >= 8) return
        val id = probeSequence.incrementAndGet().toString()
        pendingProbes[id] = now
        emit("sync:probe", buildJsonObject { put("probeId", id); put("clientSentAt", now) })
    }

    fun follow(localPlaying: Boolean, localSec: Double, nowMs: Long): SyncAction = sync.tick(localPlaying, localSec, nowMs)

    private fun text(o: JsonObject, key: String) = (o[key] as? JsonPrimitive)?.contentOrNull
    private fun number(o: JsonObject, key: String): Long? = (o[key] as? JsonPrimitive)?.doubleOrNull
        ?.takeIf { it.isFinite() && it >= 0 && it <= 100_000_000_000_000.0 }?.toLong()

    /** Tells the room what this viewer did. The server ignores it from a guest without control. */
    fun tell(playing: Boolean, positionSec: Double, reason: String) {
        emit("playback:update", buildJsonObject { put("isPlaying", playing); put("position", positionSec); put("reason", reason) })
    }

    /** The host moved to another title (next episode, another film): everyone follows. */
    fun changeMedia(what: PartyMedia) {
        if ((state as? PartyState.In)?.host != true || what == media) return
        sync.resetMedia()
        remote = null
        media = what
        emit("media:change", buildJsonObject {
            put("src", what.src); put("title", what.title); what.image?.takeIf { it.startsWith("https://") }?.let { put("poster", it) }
            put("mediaType", what.kind); put("mediaId", what.tmdbId.toString())
            what.season?.let { put("seasonNumber", it) }; what.episode?.let { put("episodeNumber", it) }
        })
    }

    fun say(text: String) {
        if (text.isNotBlank()) emit("chat:message", buildJsonObject { put("text", text.take(MAX_CHAT)) })
    }

    private fun close() {
        generation.incrementAndGet()
        retry?.cancel()
        connected = false
        socket?.close(1000, null)
        socket = null
    }

    fun leave() {
        close()
        pendingProbes.clear()
        sync.reset()
        syncMode = "classic"
        syncSupported = false
        state = PartyState.Off
        media = null
        remote = null
        participants.clear()
        messages.clear()
    }

    // The name of the charset, not the Charset: the second form only exists from Android 13, and the TV app aims at Android 8.
    private fun enc(s: String) = java.net.URLEncoder.encode(s, "UTF-8")

    /** Socket callbacks come on OkHttp's thread: state changes go through a snapshot. */
    private inline fun set(crossinline block: () -> Unit) = Snapshot.withMutableSnapshot { block() }

    private companion object {
        const val MAX_MESSAGES = 60
        const val MAX_CHAT = 500
        const val RECONNECTS = 5
        val NO_ACCOUNT = com.sokoul.pc.data.L("Sign in to your Sokoul account to watch together.", "Connectez-vous à votre compte Sokoul pour regarder ensemble.")
    }
}
