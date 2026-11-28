package com.sokoul.server

import io.ktor.http.HttpStatusCode
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.post
import io.ktor.server.websocket.DefaultWebSocketServerSession
import io.ktor.server.websocket.webSocket
import io.ktor.websocket.CloseReason
import io.ktor.websocket.Frame
import io.ktor.websocket.close
import io.ktor.websocket.readText
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ClosedSendChannelException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put

/**
 * Watch party (sokoul-server 8.4): rooms in memory, created and joined by signed-in devices, then one WebSocket per
 * viewer. The events and their payloads are those of the old Socket.IO server (API/watchpartyAPI) that the apps use:
 * `room:info`, `room:participants`, `room:playback`, `playback:state`, `playback:schedule`, `sync:modeChanged`,
 * `sync:probeResult`, `media:updated`, `room:chat`, `error`; and from a viewer `chat:message`, `playback:update`,
 * `sync:setMode`, `sync:probe`, `media:change`. Each frame is `{"event": name, "data": payload}`.
 *
 * Only the title travels (`sokoul:<kind>:<id>:<season>:<episode>`): each viewer opens it with their own sources.
 */
class WatchParties(private val nowMillis: () -> Long = System::currentTimeMillis) {
    private val rooms = LinkedHashMap<String, Room>()

    class Viewer(val id: String, val nickname: String, val joinedAt: Long, val outbox: Channel<String>) {
        var host = false
    }

    class Room(
        val id: String, val code: String, val ownerUser: String, val hostToken: String,
        val maxParticipants: Int, var syncMode: String, var media: JsonObject, val createdAt: Long,
    ) {
        val tokens = HashMap<String, String>()
        val viewers = ArrayList<Viewer>()
        val messages = ArrayDeque<JsonObject>()
        var hostId: String? = null
        var playback: JsonObject = buildJsonObject { }
        var emptySince: Long? = null
    }

    data class Entry(val roomId: String, val roomCode: String, val token: String, val nickname: String)

    val size: Int get() = synchronized(rooms) { prune(); rooms.size }

    fun create(userId: String, nickname: String, media: JsonObject?, maxParticipants: Int?, syncMode: String?): Entry {
        val name = nickname(nickname) ?: throw ApiError(400, "invalid_request")
        val clean = media(media) ?: throw ApiError(400, "invalid_request")
        synchronized(rooms) {
            prune()
            if (rooms.size >= MAX_ROOMS) throw ApiError(503, "party_capacity")
            if (rooms.values.count { it.ownerUser == userId } >= MAX_ROOMS_PER_USER) throw ApiError(429, "too_many_parties")
            val code = generateSequence { code() }.take(20).firstOrNull { c -> rooms.values.none { it.code == c } }
                ?: throw ApiError(503, "party_capacity")
            val now = nowMillis()
            val room = Room(
                Secrets.id(), code, userId, Secrets.b64url(Secrets.bytes(TOKEN_BYTES)),
                (maxParticipants ?: 10).coerceIn(2, MAX_PARTICIPANTS), if (syncMode == "pro") "pro" else "classic", clean, now,
            )
            room.playback = playback(false, number(media?.get("position")) ?: 0.0, now, "system")
            room.emptySince = now
            rooms[room.id] = room
            return Entry(room.id, code, room.hostToken, name)
        }
    }

    fun join(code: String, nickname: String): Entry {
        val name = nickname(nickname) ?: throw ApiError(400, "invalid_request")
        val wanted = code.trim().uppercase().take(6)
        synchronized(rooms) {
            prune()
            val room = rooms.values.firstOrNull { it.code == wanted } ?: throw ApiError(404, "party_not_found")
            if (room.viewers.size >= room.maxParticipants) throw ApiError(409, "party_full")
            if (room.tokens.size >= MAX_TOKENS) room.tokens.remove(room.tokens.keys.first())
            val token = Secrets.b64url(Secrets.bytes(TOKEN_BYTES))
            room.tokens[token] = name
            return Entry(room.id, room.code, token, name)
        }
    }

    /** One viewer's socket: checks the room token, then relays the viewer's events until it closes. */
    suspend fun serve(session: DefaultWebSocketServerSession, roomId: String, token: String?, nickname: String?) {
        val outbox = Channel<String>(OUTBOX)
        val (viewer, problem) = synchronized(rooms) {
            prune()
            val room = rooms[roomId]
            val isHost = room != null && token != null && java.security.MessageDigest.isEqual(token.toByteArray(), room.hostToken.toByteArray())
            val guest = room != null && token != null && room.tokens.containsKey(token)
            when {
                room == null -> null to "Invalid room ID"
                !isHost && !guest -> null to "Unauthorized: missing or invalid room token"
                !isHost && room.viewers.size >= room.maxParticipants -> null to "This watch party is full."
                else -> {
                    val name = nickname(nickname ?: "") ?: room.tokens[token] ?: "Invité"
                    val v = Viewer(Secrets.id(), name, nowMillis(), outbox).also { it.host = isHost }
                    if (isHost) { room.viewers.forEach { it.host = false }; room.hostId = v.id }
                    room.viewers += v
                    room.emptySince = null
                    joined(room, v)
                    v to null
                }
            }
        }
        if (viewer == null) {
            session.send(Frame.Text(frame("error", buildJsonObject { put("message", problem) })))
            session.close(CloseReason(CloseReason.Codes.VIOLATED_POLICY, "refused"))
            return
        }
        try {
            coroutineScope {
                val writer = launch { for (text in outbox) session.send(Frame.Text(text)) }
                try {
                    for (frame in session.incoming) {
                        if (frame !is Frame.Text) continue
                        val text = frame.readText()
                        if (text.length > MAX_FRAME) continue
                        val o = runCatching { Json.parseToJsonElement(text).jsonObject }.getOrNull() ?: continue
                        val event = (o["event"] as? JsonPrimitive)?.contentOrNull ?: continue
                        handle(roomId, viewer, event, o["data"] as? JsonObject ?: JsonObject(emptyMap()))
                    }
                } finally {
                    writer.cancel()
                }
            }
        } finally {
            outbox.close()
            left(roomId, viewer)
        }
    }

    private fun joined(room: Room, v: Viewer) {
        broadcast(room, "room:info", info(room))
        broadcast(room, "room:participants", participants(room))
        broadcast(room, "room:chat", message(room, system("${v.nickname} a rejoint la Watch Party.")))
        send(v, "room:playback", room.playback)
        room.messages.forEach { send(v, "room:chat", it) }
    }

    private fun left(roomId: String, v: Viewer) = synchronized(rooms) {
        val room = rooms[roomId] ?: return@synchronized
        if (!room.viewers.remove(v)) return@synchronized
        broadcast(room, "room:chat", message(room, system("${v.nickname} a quitté la Watch Party.")))
        if (room.hostId == v.id) {
            val next = room.viewers.minByOrNull { it.joinedAt }
            room.hostId = next?.id
            if (next != null) {
                next.host = true
                broadcast(room, "room:chat", message(room, system("${next.nickname} est maintenant l'hôte de la Watch Party.")))
            }
        }
        if (room.viewers.isEmpty()) room.emptySince = nowMillis()
        else broadcast(room, "room:participants", participants(room))
    }

    internal fun handle(roomId: String, v: Viewer, event: String, data: JsonObject) = synchronized(rooms) {
        val room = rooms[roomId] ?: return@synchronized
        if (v !in room.viewers) return@synchronized
        val host = room.hostId == v.id
        when (event) {
            "chat:message" -> {
                val text = text(data["text"], MAX_CHAT) ?: return@synchronized
                broadcast(room, "room:chat", message(room, buildJsonObject {
                    put("id", Secrets.id()); put("senderId", v.id); put("senderNickname", v.nickname)
                    put("text", text); put("timestamp", nowMillis()); put("type", "chat")
                }))
            }
            "playback:update" -> {
                if (!host) return@synchronized
                val update = playback((data["isPlaying"] as? JsonPrimitive)?.booleanOrNull == true, number(data["position"]) ?: 0.0, nowMillis(), v.id)
                val reason = (data["reason"] as? JsonPrimitive)?.contentOrNull?.takeIf { it in REASONS } ?: "heartbeat"
                room.playback = update
                broadcast(room, "playback:state", update, except = v)
                if (room.syncMode == "pro" && reason != "heartbeat") {
                    val now = nowMillis()
                    broadcast(room, "playback:schedule", buildJsonObject {
                        put("action", if (reason == "ended") "pause" else reason)
                        put("position", update["position"]!!)
                        put("scheduledAt", now + SCHEDULE_DELAY_MS); put("serverNow", now); put("updatedBy", v.id)
                    }, except = v)
                }
            }
            "sync:setMode" -> {
                val mode = (data["mode"] as? JsonPrimitive)?.contentOrNull
                if (!host || mode !in setOf("classic", "pro") || mode == room.syncMode) return@synchronized
                room.syncMode = mode!!
                broadcast(room, "room:chat", message(room, system(
                    if (mode == "pro") "Sync Pro activé par l’hôte. La synchronisation avancée est maintenant active."
                    else "Le mode de synchronisation classique a été réactivé par l’hôte.",
                )))
                broadcast(room, "sync:modeChanged", buildJsonObject { put("mode", mode); put("changedBy", v.id) })
                broadcast(room, "room:info", info(room))
            }
            "sync:probe" -> {
                val received = nowMillis()
                send(v, "sync:probeResult", buildJsonObject {
                    put("probeId", text(data["probeId"], 32)); data["clientSentAt"]?.let { put("clientSentAt", it) }
                    put("serverReceivedAt", received); put("serverSentAt", nowMillis())
                })
            }
            "media:change" -> {
                if (!host) return@synchronized
                room.media = media(data) ?: return@synchronized
                room.playback = playback(false, 0.0, nowMillis(), v.id)
                broadcast(room, "media:updated", room.media)
                broadcast(room, "playback:state", room.playback)
                broadcast(room, "room:info", info(room))
            }
        }
    }

    private fun info(room: Room) = buildJsonObject {
        put("id", room.id); put("code", room.code); room.hostId?.let { put("hostId", it) }
        put("maxParticipants", room.maxParticipants); put("syncMode", room.syncMode); put("media", room.media)
        put("createdAt", room.createdAt); put("participants", participants(room))
    }

    private fun participants(room: Room) = buildJsonArray {
        room.viewers.forEach { v ->
            add(buildJsonObject { put("id", v.id); put("nickname", v.nickname); put("isHost", v.id == room.hostId); put("joinedAt", v.joinedAt) })
        }
    }

    private fun system(text: String) = buildJsonObject {
        put("id", Secrets.id()); put("senderId", "system"); put("senderNickname", "Watch Party")
        put("text", text); put("timestamp", nowMillis()); put("type", "system")
    }

    private fun message(room: Room, m: JsonObject): JsonObject {
        room.messages.addLast(m)
        while (room.messages.size > MAX_MESSAGES) room.messages.removeFirst()
        return m
    }

    private fun broadcast(room: Room, event: String, data: JsonElement, except: Viewer? = null) {
        val text = frame(event, data)
        room.viewers.forEach { if (it !== except) deliver(it, text) }
    }

    private fun send(v: Viewer, event: String, data: JsonElement) = deliver(v, frame(event, data))

    /** A viewer too slow to read its frames loses the oldest ones' successors rather than holding the room. */
    private fun deliver(v: Viewer, text: String) {
        try { v.outbox.trySend(text) } catch (_: ClosedSendChannelException) { }
    }

    /** Empty rooms go after five minutes, every room after twelve hours. */
    private fun prune() {
        val now = nowMillis()
        rooms.values.removeAll { r ->
            (r.emptySince?.let { now - it > EMPTY_MS } ?: false) || now - r.createdAt > MAX_AGE_MS
        }
    }

    companion object {
        const val MAX_ROOMS = 100
        const val MAX_ROOMS_PER_USER = 3
        const val MAX_PARTICIPANTS = 20
        const val MAX_MESSAGES = 100
        const val MAX_CHAT = 500
        const val MAX_NICKNAME = 32
        const val MAX_TOKENS = 200
        const val MAX_FRAME = 16 * 1024
        const val OUTBOX = 256
        const val TOKEN_BYTES = 24
        const val SCHEDULE_DELAY_MS = 250L
        const val EMPTY_MS = 5 * 60_000L
        const val MAX_AGE_MS = 12 * 60 * 60_000L
        private val REASONS = setOf("play", "pause", "seek", "heartbeat", "ended")
        private val CODE_LETTERS = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
        private val SRC = Regex("""sokoul:(movie|tv):\d{1,10}:\d{1,4}:\d{1,5}""")

        fun frame(event: String, data: JsonElement): String = buildJsonObject { put("event", event); put("data", data) }.toString()

        private fun code(): String {
            val random = java.security.SecureRandom()
            return String(CharArray(6) { CODE_LETTERS[random.nextInt(CODE_LETTERS.length)] })
        }

        internal fun nickname(raw: String): String? =
            raw.filterNot { it.isISOControl() }.trim().take(MAX_NICKNAME).takeIf { it.isNotEmpty() }

        private fun text(e: JsonElement?, max: Int): String? =
            (e as? JsonPrimitive)?.takeIf { it.isString }?.content?.filterNot { it.isISOControl() && it != '\n' }?.trim()?.take(max)?.takeIf { it.isNotEmpty() }

        private fun number(e: JsonElement?): Double? =
            (e as? JsonPrimitive)?.doubleOrNull?.takeIf { it.isFinite() && it >= 0 && it < 1e7 }

        private fun playback(playing: Boolean, position: Double, at: Long, by: String) = buildJsonObject {
            put("isPlaying", playing); put("position", position); put("updatedAt", at); put("updatedBy", by)
        }

        /** Only a Sokoul title: its scheme, a title, a poster address, the kind and its numbers. */
        internal fun media(o: JsonObject?): JsonObject? {
            val src = text(o?.get("src"), 64)?.takeIf(SRC::matches) ?: return null
            val poster = text(o?.get("poster"), 512)?.takeIf { it.startsWith("https://") }
            return buildJsonObject {
                put("src", src)
                put("title", text(o?.get("title"), 200) ?: "Media")
                poster?.let { put("poster", it) }
                put("mediaType", if ((o?.get("mediaType") as? JsonPrimitive)?.contentOrNull == "tv") "tv" else "movie")
                text(o?.get("mediaId"), 16)?.let { put("mediaId", it) }
                number(o?.get("seasonNumber"))?.let { put("seasonNumber", it.toInt()) }
                number(o?.get("episodeNumber"))?.let { put("episodeNumber", it.toInt()) }
            }
        }
    }
}

@Serializable internal data class PartyCreateRequest(
    val nickname: String = "", val media: JsonObject? = null, val maxParticipants: Int? = null, val syncMode: String? = null,
)
@Serializable internal data class PartyJoinRequest(val roomCode: String = "", val nickname: String = "")
@Serializable internal data class PartyEntryBody(val success: Boolean, val roomId: String, val roomCode: String, val token: String, val nickname: String)

private fun WatchParties.Entry.body() = PartyEntryBody(true, roomId, roomCode, token, nickname)

/** `POST /api/party/create` and `/api/party/join`: for signed-in devices only. */
internal fun Route.partyRoutes(services: Services) {
    post("/party/create") {
        services.startLimiter.check("party:" + call.session.userId)
        val body = call.receive<PartyCreateRequest>()
        call.respond(HttpStatusCode.OK, services.parties.create(call.session.userId, body.nickname, body.media, body.maxParticipants, body.syncMode).body())
    }
    post("/party/join") {
        services.startLimiter.check("party:" + call.session.userId)
        val body = call.receive<PartyJoinRequest>()
        call.respond(HttpStatusCode.OK, services.parties.join(body.roomCode, body.nickname).body())
    }
}

/** The room's socket: the room token (`Sokoul-Party-Token`) is the capability, handed only to signed-in devices. */
internal fun Route.partySocket(services: Services) {
    webSocket("/party/{roomId}/socket") {
        val roomId = call.parameters["roomId"].orEmpty().take(64)
        services.parties.serve(this, roomId, call.request.headers[PARTY_TOKEN_HEADER], call.request.queryParameters["nickname"])
    }
}

const val PARTY_TOKEN_HEADER = "Sokoul-Party-Token"

