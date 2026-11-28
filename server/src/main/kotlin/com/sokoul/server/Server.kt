package com.sokoul.server

import com.sokoul.credentials.ServiceCheck
import com.sokoul.iptv.data.net.SportsClient
import com.sokoul.iptv.data.net.SportScores
import com.sokoul.iptv.data.net.SportsFailure
import com.sokoul.iptv.data.net.SportsResult
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.server.http.content.LocalFileContent
import io.ktor.http.HttpStatusCode
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.ApplicationCallPipeline
import io.ktor.server.application.call
import io.ktor.server.application.createRouteScopedPlugin
import io.ktor.server.application.install
import io.ktor.server.plugins.BadRequestException
import io.ktor.server.plugins.NotFoundException
import io.ktor.server.plugins.calllogging.CallLogging
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.plugins.statuspages.StatusPages
import io.ktor.server.request.httpMethod
import io.ktor.server.request.path
import io.ktor.server.request.receive
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.RouteSelector
import io.ktor.server.routing.RouteSelectorEvaluation
import io.ktor.server.routing.RoutingResolveContext
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.put
import io.ktor.server.routing.route
import io.ktor.server.routing.routing
import io.ktor.server.application.ApplicationStopped
import io.ktor.util.AttributeKey
import com.sokoul.sources.SourceQuery
import com.sokoul.sources.hosts.HostExtractor
import com.sokoul.sources.hosts.Hosts
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import org.slf4j.LoggerFactory
import org.slf4j.event.Level
import java.io.File
import java.util.concurrent.TimeUnit

@Serializable data class ErrorBody(val error: String)

/** Video refused through the tunnel, with the address that plays it at home when the server listens there. */
@Serializable data class RemoteVideoOffBody(val error: String, val homeUrl: String?)
@Serializable data class MeBody(val id: String, val name: String, val role: String)
@Serializable data class SessionBody(val token: String, val sessionId: String, val user: MeBody)
@Serializable data class SetupRequest(val name: String, val passphrase: String, val deviceName: String? = null)
@Serializable data class LoginRequest(val name: String, val passphrase: String, val deviceName: String? = null)
@Serializable data class JoinRequest(val code: String, val name: String, val passphrase: String, val deviceName: String? = null)
@Serializable data class InviteBody(val id: String, val code: String, val expiresAt: Long)
@Serializable data class InviteRequest(val email: String)
@Serializable data class PassphraseRequest(val current: String, val next: String)
@Serializable data class DeviceBody(val id: String, val deviceName: String, val createdAt: Long, val lastUsedAt: Long, val current: Boolean)
@Serializable data class SessionsBody(val sessions: List<DeviceBody>)
@Serializable data class LinkStartRequest(val deviceName: String? = null)
@Serializable data class LinkStartBody(
    val deviceCode: String,
    val userCode: String,
    val verifyPath: String,
    val expiresIn: Int,
    val interval: Int,
)
@Serializable data class LinkConfirmRequest(val userCode: String)
@Serializable data class LinkConfirmBody(val deviceName: String)
@Serializable data class LinkPollRequest(val deviceCode: String)
@Serializable data class LinkTokenBody(val token: String, val sessionId: String, val user: MeBody)
@Serializable data class SetupStatusBody(val needsOwner: Boolean)

/** No valid Sokoul session: 401 `unauthorized`. */
class UnauthorizedException : RuntimeException(null, null, false, false)

/** An expected refusal: answered as [status] with `{"error":"<code>"}`, plus `Retry-After` when set. */
class ApiError(val status: Int, val code: String, val retryAfterSeconds: Long? = null) :
    RuntimeException(code, null, false, false)

/** Everything the routes need, built on one database and one clock (tests pass a fake clock and cheaper hashing). */
class Services(
    val db: Database,
    val nowMillis: () -> Long = System::currentTimeMillis,
    hasher: PassphraseHasher = PassphraseHasher(),
    syncLimits: SyncLimits = SyncLimits(),
    /** The vault's master key file (`ServerConfig.vaultKeyFile`); read, or created, the first time the vault is used. */
    private val vaultKeyFile: File,
    credentialChecker: CredentialChecker = CredentialChecker(ServiceCheck(defaultCheckHttp())::check),
    /** Outside services of the web client (Lot 7): TMDB, the sites, the hosts, ffmpeg. Tests pass fakes. */
    upstreamHttp: OkHttpClient = defaultUpstreamHttp(),
    tmdbBaseUrl: String = "https://api.themoviedb.org",
    /** The sites follow addresses found on third-party pages: public Internet only (tests pass fakes). */
    sourceFactory: SourceFactory = DefaultSources(upstreamHttp.newBuilder().onlyPublicInternet().build()),
    hostFor: (String) -> HostExtractor? = Hosts::forUrl,
    remuxer: Remuxer = Remuxer(null),
    /** Tests only: lets the relay reach a MockWebServer on loopback. */
    relayAllowPrivate: Boolean = false,
    sportsBase: String? = "http://127.0.0.1:25565",
    sportsKey: String? = null,
) {
    val accounts = Accounts(db, hasher, nowMillis)
    val sessions = SessionStore(db, nowMillis)
    val links = DeviceLinks(db, sessions, nowMillis)
    val limiter = FailureLimiter(nowMillis)
    val passphraseChanges = ConcurrencyLimiter(1)
    val sync = SyncStore(db, nowMillis, syncLimits)
    /** Tests only: replaces the database check of [health]. */
    internal var databaseProbe: (() -> Boolean)? = null
    val adminLog = AdminLog(db, nowMillis)
    /** Published app versions (updates-and-recovery): `<dataDir>/updates/<app>`. */
    val updates = Updates(java.io.File(db.file.absoluteFile.parentFile, "updates"))
    val emergency by lazy { Emergency(db) }
    val admin by lazy { Admin(db, accounts, limiter, adminLog, emergency, nowMillis, providers = providers, usage = providerUsage) }
    val health by lazy {
        databaseProbe?.let { Health(db, vaultKeyFile, { playback.openCircuits() }, nowMillis, probe = it) }
            ?: Health(db, vaultKeyFile, { playback.openCircuits() }, nowMillis)
    }
    val vault: Vault by lazy { Vault.open(db, vaultKeyFile, credentialChecker, nowMillis) }
    /** Copies this PC's Sokoul app keys into an account (only reachable from this PC itself). */
    val pcKeyImport: PcKeyImport by lazy { PcKeyImport(vault) }

    /** Each PUT of a credential asks the real service: 20 per 15 minutes per account. */
    val credentialsLimiter = RateLimiter(nowMillis, max = 20, windowMillis = 15 * 60_000L)
    /** Listing versions asks every site: 30 per 10 minutes per account. */
    val versionsLimiter = RateLimiter(nowMillis, max = 30, windowMillis = 10 * 60_000L)
    /** Starting a stream asks a host and may start ffmpeg: 20 per 10 minutes per account. */
    val startLimiter = RateLimiter(nowMillis, max = 20, windowMillis = 10 * 60_000L)

    /** Keys lent between accounts; [keyFor] is the only way server code reads a key. */
    val loans by lazy { KeyLoans(db, vault, nowMillis) }

    val providers = ProviderPolicy(db, nowMillis)
    val providerUsage = ProviderUsage(nowMillis)
    /** The licensed services' calls: counted, and refused while the owner has switched one off (control centre). */
    private val serviceHttp: OkHttpClient = run {
        val tmdbHost = runCatching { java.net.URI(tmdbBaseUrl).host }.getOrNull() ?: "api.themoviedb.org"
        upstreamHttp.newBuilder().addInterceptor(ProviderGate({ Providers.idOfHost(it, tmdbHost) }, providers::isOn, providerUsage)).build()
    }

    /** The caller's own key, else one lent to them (openspec/changes/onboarding-and-key-loans); none while the owner has
     *  switched that service off, so every page degrades as if no key were set. */
    fun keyFor(userId: String, service: String): String? =
        if (!providers.isOn(service)) null else loans.resolve(userId, service)

    val tmdb = TmdbGateway(serviceHttp, tmdbBaseUrl, nowMillis)
    val catalog = Catalog(tmdb, { userId -> keyFor(userId, "tmdb") }, db)
    val sagas = WebSagas(catalog, tmdb)
    val animation = WebAnimation(serviceHttp, catalog, tmdb)
    val editorial = Editorial(catalog, tmdb, sagas, animation, db)
    val relay = StreamRelay(
        upstreamHttp, remuxer,
        sessionLive = sessions::isLive,
        sessionOfToken = { token -> sessions.lookup(token)?.sessionId },
        nowMillis = nowMillis,
        allowPrivate = relayAllowPrivate,
    )
    private val debrid = WebDebrid(serviceHttp, { userId -> keyFor(userId, "realdebrid") })
    val playback = Playback(catalog, tmdb, sourceFactory, hostFor, relay, nowMillis, debrid = debrid, policy = providers, usage = providerUsage)
    val subtitles = WebSubtitles(serviceHttp, { userId, service -> keyFor(userId, service) }, nowMillis)
    val live = LiveTv(upstreamHttp, { userId -> keyFor(userId, "iptv") }, relay, nowMillis, relayAllowPrivate)
    val sports = SportsClient(upstreamHttp, { sportsBase }, { sportsKey })
    val sportScores = SportScores(serviceHttp.newBuilder().callTimeout(8, TimeUnit.SECONDS).build())
}

private val log = LoggerFactory.getLogger("com.sokoul.server.Server")
private val SessionKey = AttributeKey<SessionPrincipal>("SokoulSession")
private val PreconditionRequired = HttpStatusCode(428, "Precondition Required")

/** The session established by the session gate; only valid inside [withSession] routes. */
val ApplicationCall.session: SessionPrincipal get() = attributes[SessionKey]

/**
 * The HTTP application. [access] is the network lock, [sessions] the session lock; tests may pass their own.
 */
fun Application.module(
    config: ServerConfig,
    services: Services,
    access: AccessGate = AccessGate(config),
    sessions: SessionAuthenticator = services.sessions,
    /** The web client's folder; Main fills it from `web.dir` or [WebFiles.locate]. Null: no web client. */
    webDir: File? = config.webDir,
) {
    install(ContentNegotiation) {
        json(Json { encodeDefaults = true; explicitNulls = false; ignoreUnknownKeys = true })
    }

    install(CallLogging) {
        level = Level.INFO
        logger = LoggerFactory.getLogger("com.sokoul.server.Calls")
        // Method, path and status only: no query string (may hold codes), no headers (hold tokens), no bodies.
        format { call -> "${call.response.status()?.value ?: "-"} ${call.request.httpMethod.value} ${loggedPath(call.request.path())}" }
    }

    install(StatusPages) {
        exception<NeedsKeyException> { call, e ->
            call.respond(HttpStatusCode.Conflict, NeedsKeyBody("needs_key", e.service, e.reason))
        }
        exception<UnauthorizedException> { call, _ ->
            call.respond(HttpStatusCode.Unauthorized, ErrorBody("unauthorized"))
        }
        exception<ApiError> { call, e ->
            e.retryAfterSeconds?.let { call.response.header(HttpHeaders.RetryAfter, it.toString()) }
            call.respond(HttpStatusCode.fromValue(e.status), ErrorBody(e.code))
        }
        exception<BadRequestException> { call, _ ->
            call.respond(HttpStatusCode.BadRequest, ErrorBody("bad_request"))
        }
        exception<NotFoundException> { call, _ ->
            call.respond(HttpStatusCode.NotFound, ErrorBody("not_found"))
        }
        exception<Throwable> { call, cause ->
            // The class only: messages may quote input.
            log.error("Unhandled {} on {} {}", cause::class.qualifiedName, call.request.httpMethod.value, loggedPath(call.request.path()))
            call.respond(HttpStatusCode.InternalServerError, ErrorBody("internal_error"))
        }
        status(HttpStatusCode.NotFound) { call, status -> call.respond(status, ErrorBody("not_found")) }
        status(HttpStatusCode.MethodNotAllowed) { call, status -> call.respond(status, ErrorBody("method_not_allowed")) }
    }

    // Every answer says which API it speaks (openspec resilience); the version check itself runs after the lock.
    intercept(ApplicationCallPipeline.Plugins) {
        call.response.header(API_HEADER, API_VERSION.toString())
    }

    // The network lock runs before routing for every path (unknown ones included) and ends the call when it refuses.
    intercept(ApplicationCallPipeline.Plugins) {
        val decision = access.check(call.request.path(), call.request.local.remoteAddress) { name ->
            call.request.headers[name]
        }
        if (decision is AccessGate.Decision.Deny) {
            AccessGate.logDenied(decision.reason, call.request.httpMethod.value, loggedPath(call.request.path()))
            call.respond(HttpStatusCode.Forbidden, ErrorBody("access_denied"))
            finish()
        } else if (decision is AccessGate.Decision.Allow) {
            decision.email?.let { call.attributes.put(AccessEmail, it) }
        }
    }

    // Emergency cut (control centre): through Cloudflare nothing answers but 503, and the switch cannot be lifted
    // from there; at home and on the PC everything works.
    intercept(ApplicationCallPipeline.Plugins) {
        if (services.emergency.remoteOff && AccessGate.fromCloudflare { call.request.headers[it] }) {
            call.respond(HttpStatusCode.ServiceUnavailable, ErrorBody("remote_off"))
            finish()
        }
    }

    // A client older than the minimum API is told so, once the lock has let it in (refusals stay logged above).
    intercept(ApplicationCallPipeline.Plugins) {
        val asked = call.request.headers[API_HEADER]
        if (asked != null && (asked.trim().toIntOrNull() ?: 0) < MIN_CLIENT_API) {
            call.respond(HttpStatusCode.UpgradeRequired, ErrorBody("client_too_old"))
            finish()
        }
    }

    // Video stays at home unless the owner turned remote.video on: a stream start or a stream's bytes asked through
    // the tunnel get a clear refusal instead of being relayed over Cloudflare (THREAT_MODEL S10).
    if (!config.remoteVideo) intercept(ApplicationCallPipeline.Plugins) {
        if (isVideoPath(call.request.path()) && AccessGate.fromCloudflare { call.request.headers[it] }) {
            call.respond(HttpStatusCode.Forbidden, RemoteVideoOffBody("remote_video_off", config.lanUrl))
            finish()
        }
    }

    // Expired streams and idle remuxes go every minute; every ffmpeg stops with the server.
    val sweeper = launch {
        while (isActive) {
            delay(60_000)
            runCatching { services.relay.sweep() }
        }
    }
    monitor.subscribe(ApplicationStopped) {
        sweeper.cancel()
        services.relay.stopAll()
    }

    val web = webDir?.let(::WebFiles)

    routing {
        get(AccessGate.HEALTH_PATH) {
            val (ok, body) = services.health.summary()
            call.respond(if (ok) HttpStatusCode.OK else HttpStatusCode.ServiceUnavailable, body)
        }
        get(LinkPage.PATH) { LinkPage.respond(call) }
        route("/api") {
            publicRoutes(services)
            withSession(sessions) {
                sessionRoutes(services)
                catalogRoutes(services)
                playRoutes(services)
                liveRoutes(services)
            }
            // The player cannot send a token: the stream id is the capability, bound to its session (StreamRelay).
            get("/stream/{id}/{rest...}") {
                services.relay.serve(call, call.parameters["id"].orEmpty(), call.parameters.getAll("rest").orEmpty())
            }
        }
        if (web != null) {
            get("/") { web.respond(call, emptyList()) }
            get("/{path...}") {
                val segments = call.parameters.getAll("path").orEmpty()
                // An unknown API route stays a JSON 404, never the app shell.
                if (segments.firstOrNull() == "api") throw NotFoundException()
                web.respond(call, segments)
            }
        }
    }
}

/** The web client's catalogue (openspec web-client 1.2), with the caller's own TMDB key. */
private fun Route.catalogRoutes(services: Services) {
    val catalog = services.catalog
    fun ApplicationCall.language() = TmdbGateway.languageOf(request.headers[HttpHeaders.AcceptLanguage])

    get("/catalog/home") {
        call.respond(catalog.home(call.session.userId, call.language(), call.profileId()))
    }

    get("/catalog/title/{kind}/{id}") {
        val kind = kindParam(call.parameters["kind"])
        call.respond(catalog.title(call.session.userId, call.language(), kind, idParam(call.parameters["id"])))
    }

    get("/catalog/artwork/{kind}/{id}") {
        val kind = kindParam(call.parameters["kind"])
        call.respond(catalog.artwork(call.session.userId, call.language(), kind, idParam(call.parameters["id"])))
    }

    get("/catalog/season/{id}/{season}") {
        val season = call.parameters["season"]?.toIntOrNull()?.takeIf { it in 0..999 } ?: throw ApiError(400, "invalid_season")
        call.respond(catalog.season(call.session.userId, call.language(), idParam(call.parameters["id"]), season))
    }

    get("/catalog/search") {
        val q = call.request.queryParameters["q"].orEmpty()
        if (q.length > 100) throw ApiError(400, "query_too_long")
        val filter = call.request.queryParameters["type"]?.also {
            if (it !in setOf("movie", "tv", "person")) throw ApiError(400, "invalid_kind")
        }
        call.respond(catalog.search(call.session.userId, call.language(), q, call.page(), filter))
    }
    get("/catalog/person/{id}") {
        call.respond(catalog.person(call.session.userId, call.language(), idParam(call.parameters["id"])))
    }
    get("/catalog/followed/news") {
        val profile = call.profileId() ?: throw ApiError(400, "invalid_profile")
        call.respond(catalog.followedNews(call.session.userId, call.language(), profile))
    }

    get("/catalog/browse/{section}") {
        call.respond(catalog.browse(call.session.userId, call.language(), call.parameters["section"].orEmpty(), call.page()))
    }
    get("/catalog/collections") {
        // Each tile gets its saga's backdrop under the logo, as on the home row and in the apps.
        val page = services.sagas.list(call.language(), call.page())
        val backdrops = services.sagas.backdrops(call.session.userId, call.language(), page.items.map { it.id })
        call.respond(page.copy(items = page.items.map { it.copy(backdrop = backdrops[it.id]) }))
    }
    get("/catalog/collections/{id}") {
        call.respond(services.sagas.detail(call.session.userId, call.language(), call.parameters["id"].orEmpty()))
    }
    get("/catalog/brand-tiles/{kind}") {
        val kind = kindParam(call.parameters["kind"])
        call.respond(services.editorial.brandTiles(call.session.userId, call.language(), kind))
    }
    get("/catalog/sections/{section}") {
        call.respond(services.editorial.plan(call.session.userId, call.parameters["section"].orEmpty(), call.language()))
    }
    get("/catalog/sections/{section}/rows/{row}") {
        call.respond(services.editorial.row(call.session.userId, call.language(), call.parameters["section"].orEmpty(),
            call.parameters["row"].orEmpty(), call.page(), call.profileId()))
    }
    get("/catalog/shelf/{family}/{id}") {
        call.respond(services.editorial.filter(call.session.userId, call.language(), call.parameters["family"].orEmpty(),
            call.parameters["id"].orEmpty(), call.page()))
    }
    get("/catalog/upcoming") {
        call.respond(services.editorial.upcoming(call.session.userId, call.language(), call.page()))
    }
    get("/catalog/animation/calendar") {
        call.respond(services.animation.schedule(java.time.LocalDate.now()))
    }
    get("/catalog/animation/search") {
        val query = call.request.queryParameters["q"]?.trim()
        if ((query?.length ?: 0) > 100) throw ApiError(400, "query_too_long")
        val kind = if (call.request.queryParameters["kind"] == "manga") com.sokoul.pc.data.anime.MediaKind.MANGA
            else com.sokoul.pc.data.anime.MediaKind.ANIME
        call.respond(services.animation.shelf(com.sokoul.pc.data.anime.AniQuery(kind, search = query,
            page = call.page(), sort = if (query.isNullOrBlank()) "POPULARITY_DESC" else "SEARCH_MATCH")))
    }
    get("/catalog/animation/{id}") {
        call.respond(services.animation.work(call.session.userId, call.language(), idParam(call.parameters["id"])))
    }
    get("/catalog/animation/{id}/chapters") {
        call.respond(services.animation.chapters(idParam(call.parameters["id"]), call.language()))
    }
    get("/catalog/animation/{id}/chapters/{chapter}/pages") {
        val chapter = call.parameters["chapter"].orEmpty()
        val allowed = services.animation.chapters(idParam(call.parameters["id"]), call.language()).any { it.id == chapter }
        if (!allowed) throw ApiError(404, "not_found")
        call.respond(services.animation.pages(chapter))
    }
    get("/service-guides") { call.respond(webServiceGuides(call.language())) }
}

private fun ApplicationCall.profileId(): String? = request.queryParameters["profile"]?.takeIf(String::isNotEmpty)?.also {
    if (!PROFILE_ID.matches(it)) throw ApiError(400, "invalid_profile")
}

private fun ApplicationCall.page(): Int = request.queryParameters["page"]?.let {
    it.toIntOrNull()?.takeIf { number -> number in 1..500 } ?: throw ApiError(400, "invalid_page")
} ?: 1

@Serializable private data class SportsStartRequest(val serverKey: String)
@Serializable private data class GuideRequest(val ids: List<String>)
private val CHANNEL_ID = Regex("[A-Za-z0-9_-]{1,64}")

private fun <T : Any> SportsResult<T>.available(): T = value ?: throw when (failure) {
    SportsFailure.VipRequired -> ApiError(403, "sports_access_required")
    SportsFailure.InvalidResponse -> ApiError(404, "not_found")
    else -> ApiError(502, "sports_unavailable")
}

private fun Route.liveRoutes(services: Services) {
    get("/live/channels") {
        val params = call.request.queryParameters
        val text = params["q"]?.trim()
        val group = params["group"]
        if ((text?.length ?: 0) > 100 || (group?.length ?: 0) > 160) throw ApiError(400, "query_too_long")
        val ids = params["ids"]?.split(',')?.filter(String::isNotEmpty)
        if (ids != null && (ids.size > 100 || ids.any { !CHANNEL_ID.matches(it) })) throw ApiError(400, "invalid_channel")
        call.respond(services.live.channels(call.session.userId, call.page(), params["sports"] == "true", group, text, ids?.toSet()))
    }
    post("/live/guide") {
        val body = call.receive<GuideRequest>()
        if (body.ids.size !in 1..8 || body.ids.any { !CHANNEL_ID.matches(it) }) throw ApiError(400, "invalid_channel")
        call.respond(services.live.guides(call.session.userId, body.ids))
    }
    get("/live/guide/{id}") {
        call.respond(services.live.guide(call.session.userId, call.parameters["id"].orEmpty()))
    }
    get("/live/replay/{id}") {
        call.respond(services.live.archives(call.session.userId, call.parameters["id"].orEmpty()))
    }
    post("/live/replay/start") {
        services.startLimiter.check("user:" + call.session.userId)
        call.respond(services.live.startReplay(call.session, call.receive<ReplayRequest>()))
    }
    get("/live/vod/{kind}") {
        val params = call.request.queryParameters
        val text = params["q"]?.trim()
        val group = params["group"]
        if ((text?.length ?: 0) > 100 || (group?.length ?: 0) > 160) throw ApiError(400, "query_too_long")
        call.respond(services.live.vod.browse(call.session.userId, call.parameters["kind"].orEmpty(), call.page(), group, text))
    }
    get("/live/vod/{kind}/{id}") {
        val id = call.parameters["id"]?.toLongOrNull()?.takeIf { it > 0 } ?: throw ApiError(400, "invalid_id")
        call.respond(services.live.vod.details(call.session.userId, call.parameters["kind"].orEmpty(), id))
    }
    post("/live/vod/{kind}/start") {
        services.startLimiter.check("user:" + call.session.userId)
        call.respond(services.live.vod.start(call.session, call.parameters["kind"].orEmpty(), call.receive<ProviderPlayRequest>()))
    }
    post("/live/start") {
        services.startLimiter.check("user:" + call.session.userId)
        val body = call.receive<ChannelRequest>()
        call.respond(services.live.start(call.session, body.channelId))
    }
    delete("/live/stream/{id}") {
        val session = call.session
        val id = call.parameters["id"].orEmpty()
        if (!io { services.relay.stopLive(session.sessionId, id) }) throw ApiError(404, "not_found")
        call.respond(HttpStatusCode.NoContent)
    }
    get("/sports/events") {
        call.respond(services.sports.events().available())
    }
    get("/sports/scores") {
        call.respond(services.sportScores.matches().sortedBy { it.start }.map { it.webScore() })
    }
    get("/sports/events/{id}/servers") {
        call.requireProvider(services, Providers.SPORTS)
        call.respond(services.sports.servers(call.parameters["id"].orEmpty()).available())
    }
    post("/sports/events/{id}/start") {
        call.requireProvider(services, Providers.SPORTS)
        services.startLimiter.check("user:" + call.session.userId)
        val body = call.receive<SportsStartRequest>()
        val url = services.sports.resolve(call.parameters["id"].orEmpty(), body.serverKey).available()
        call.respond(services.relay.register(call.session.sessionId, ResolvedMedia(
            url, hls = true, headers = emptyMap(), live = true, sportsProxy = true,
        )))
    }
}

/** Versions, start (sokoul-server 8.1). */
private fun Route.playRoutes(services: Services) {
    get("/play/versions") {
        val query = call.workQuery()
        services.versionsLimiter.check("user:" + call.session.userId)
        call.respond(services.playback.versions(call.session, query))
    }
    get("/play/subtitles") {
        services.versionsLimiter.check("subtitles:" + call.session.userId)
        val languages = call.request.queryParameters["languages"]?.split(',')?.distinct()
            ?: listOf("fr", "en")
        if (languages.size !in 1..4 || languages.any { it.length != 2 || it.any { c -> c !in 'a'..'z' } }) {
            throw ApiError(400, "invalid_language")
        }
        call.respond(services.subtitles.search(call.session, call.workQuery(), languages))
    }
    get("/play/subtitles/{id}") {
        services.startLimiter.check("subtitles:" + call.session.userId)
        call.respond(services.subtitles.cues(call.session, call.parameters["id"].orEmpty()))
    }

    post("/play/start") {
        val body = call.receive<StartRequest>()
        if (body.versionId.length > 64) throw ApiError(404, "unknown_version")
        services.startLimiter.check("user:" + call.session.userId)
        call.respond(services.playback.start(call.session, body.versionId))
    }
}

private fun ApplicationCall.workQuery(): SourceQuery {
    val params = request.queryParameters
    val kind = kindParam(params["kind"])
    val id = idParam(params["id"])
    val season = params["season"]?.let { it.toIntOrNull()?.takeIf { n -> n in 0..999 } ?: throw ApiError(400, "invalid_season") }
    val episode = params["episode"]?.let { it.toIntOrNull()?.takeIf { n -> n in 1..9999 } ?: throw ApiError(400, "invalid_episode") }
    if (kind == "tv" && (season == null || episode == null)) throw ApiError(400, "episode_required")
    return SourceQuery(kind, id, season.takeIf { kind == "tv" }, episode.takeIf { kind == "tv" })
}

private val PROFILE_ID = Regex("^[A-Za-z0-9_-]{1,64}$")

private fun kindParam(raw: String?): String = raw?.takeIf { it in Catalog.KINDS } ?: throw ApiError(400, "invalid_kind")

private fun idParam(raw: String?): Int = raw?.toIntOrNull()?.takeIf { it > 0 } ?: throw ApiError(400, "invalid_id")

/** Routes reachable without a session (still behind the network lock): setup, sign-in, joining, the TV side of linking. */
private fun Route.publicRoutes(services: Services) {
    val accounts = services.accounts
    val limiter = services.limiter

    // Whether the server still waits for its owner: behind the network lock like every /api route, so it never leaks
    // through /health.
    get("/setup") {
        call.respond(SetupStatusBody(needsOwner = !io { services.accounts.hasUsers() }))
    }

    post("/setup") {
        val local = AccessGate.isDirectLoopback(call.request.local.remoteAddress) { call.request.headers[it] }
        if (!local) throw ApiError(403, "setup_local_only")
        val body = call.receive<SetupRequest>()
        val (user, issued) = io {
            val owner = accounts.createOwner(body.name, body.passphrase)
            owner to services.sessions.create(owner.id, SessionStore.cleanDeviceName(body.deviceName))
        }
        call.respond(HttpStatusCode.Created, sessionBody(user, issued))
    }

    post("/auth/login") {
        val body = call.receive<LoginRequest>()
        val addressKey = "address:" + call.clientAddress()
        val accountKey = "account:" + body.name.trim().lowercase()
        limiter.retryAfterSeconds(addressKey, accountKey)?.let { throw ApiError(429, "too_many_attempts", it) }
        val signedIn = io {
            accounts.verify(body.name, body.passphrase)?.let { proof ->
                accounts.openSession(proof, SessionStore.cleanDeviceName(body.deviceName), services.sessions)?.let {
                    sessionBody(proof.user, it)
                }
            }
        }
        if (signedIn == null) {
            limiter.recordFailure(addressKey, accountKey)
            throw ApiError(401, "invalid_credentials")
        }
        limiter.reset(addressKey, accountKey)
        call.respond(signedIn)
    }

    post("/auth/join") {
        val body = call.receive<JoinRequest>()
        val addressKey = "address:" + call.clientAddress()
        limiter.retryAfterSeconds(addressKey)?.let { throw ApiError(429, "too_many_attempts", it) }
        val email = call.attributes.getOrNull(AccessEmail)
        val local = AccessGate.isDirectLoopback(call.request.local.remoteAddress) { call.request.headers[it] }
        val (user, issued) = io {
            try {
                accounts.join(body.code, body.name, body.passphrase, email, local,
                    SessionStore.cleanDeviceName(body.deviceName), services.sessions)
            } catch (e: ApiError) {
                if (e.code == "invalid_invite") limiter.recordFailure(addressKey)
                throw e
            }
        }
        call.respond(HttpStatusCode.Created, sessionBody(user, issued))
    }

    post("/link/start") {
        val body = call.receive<LinkStartRequest>()
        val started = io { services.links.start(SessionStore.cleanDeviceName(body.deviceName)) }
        call.respond(
            LinkStartBody(
                deviceCode = started.deviceCode,
                userCode = started.userCode,
                verifyPath = "${LinkPage.PATH}?code=${started.userCode}",
                expiresIn = DeviceLinks.TTL_SECONDS,
                interval = DeviceLinks.INTERVAL_SECONDS,
            ),
        )
    }

    post("/link/poll") {
        val body = call.receive<LinkPollRequest>()
        when (val result = io { services.links.poll(body.deviceCode) }) {
            DeviceLinks.Poll.Pending -> call.respond(PreconditionRequired, ErrorBody("pending"))
            DeviceLinks.Poll.Expired -> call.respond(HttpStatusCode.Gone, ErrorBody("expired"))
            DeviceLinks.Poll.SlowDown -> throw ApiError(429, "slow_down", DeviceLinks.INTERVAL_SECONDS.toLong())
            is DeviceLinks.Poll.Linked -> {
                // The linked device learns who it now belongs to in the same answer, as a login does.
                val who = io { services.sessions.lookup(result.session.token) } ?: throw ApiError(410, "expired")
                call.respond(LinkTokenBody(result.session.token, result.session.sessionId, MeBody(who.userId, who.name, who.role.wire)))
            }
        }
    }
}

/** Routes for a signed-in device. */
private fun Route.sessionRoutes(services: Services) {
    get("/me") {
        val s = call.session
        call.respond(MeBody(id = s.userId, name = s.name, role = s.role.wire))
    }

    get("/health") {
        call.requireOwner()
        call.respond(services.health.detail())
    }

    // The owner's control centre (openspec/changes/control-centre).
    get("/admin/overview") {
        call.requireOwner()
        val health = services.health.detail()
        val viaTunnel = AccessGate.fromCloudflare { call.request.headers[it] }
        call.respond(io { services.admin.overview(health, viaTunnel) })
    }
    put("/admin/domain") {
        val owner = call.requireOwner()
        val body = call.receive<DomainRequest>()
        io { services.admin.setDomainRenewBy(owner.userId, body.renewBy) }
        call.respond(HttpStatusCode.NoContent)
    }
    put("/admin/remote") {
        val owner = call.requireOwner()
        // Through Cloudflare the emergency intercept already refused this while the cut is on.
        val off = call.receive<RemoteRequest>().off
        io { services.admin.setRemoteOff(owner.userId, off) }
        call.respond(HttpStatusCode.NoContent)
    }
    post("/admin/revoke-all") {
        val owner = call.requireOwner()
        val ids = io { services.admin.revokeAll(owner.userId, owner.sessionId) }
        services.relay.stopSessions(ids)
        call.respond(RevokeAllBody(ids.size))
    }

    // Signed updates for the devices (updates-and-recovery D4): any signed-in device may read them.
    get("/updates/{app}") {
        val signed = services.updates.current(call.parameters["app"].orEmpty()) ?: throw ApiError(404, "no_update")
        call.respond(signed)
    }
    get("/updates/{app}/file") {
        val file = services.updates.file(call.parameters["app"].orEmpty()) ?: throw ApiError(404, "no_update")
        call.response.header(HttpHeaders.ContentDisposition, "attachment; filename=\"${file.name}\"")
        call.respond(LocalFileContent(file, ContentType.parse("application/vnd.android.package-archive")))
    }

    get("/sessions") {
        val s = call.session
        val list = io { services.sessions.list(s.userId) }
        call.respond(SessionsBody(list.map { DeviceBody(it.id, it.deviceName, it.createdAt, it.lastUsedAt, it.id == s.sessionId) }))
    }

    post("/sessions/revoke-others") {
        val s = call.session
        io { services.relay.stopSessions(services.sessions.revokeOthers(s.userId, s.sessionId)) }
        call.respond(HttpStatusCode.NoContent)
    }

    post("/me/passphrase") {
        val s = call.session
        val body = call.receive<PassphraseRequest>()
        val key = "passphrase:" + s.userId
        services.passphraseChanges.run(s.userId) {
            services.limiter.retryAfterSeconds(key)?.let { throw ApiError(429, "too_many_attempts", it) }
            io {
                val proof = services.accounts.verify(s.name, body.current)
                if (proof?.user?.id != s.userId) {
                    services.limiter.recordFailure(key)
                    throw ApiError(403, "incorrect_passphrase")
                }
                services.relay.stopSessions(services.accounts.changePassphrase(s, proof, body.current, body.next, services.sessions))
                services.limiter.reset(key)
            }
        }
        call.respond(HttpStatusCode.NoContent)
    }

    delete("/sessions/{id}") {
        val id = call.parameters["id"].orEmpty()
        if (!io { services.sessions.revoke(call.session.userId, id) }) throw ApiError(404, "not_found")
        call.respond(HttpStatusCode.NoContent)
    }

    post("/auth/logout") {
        val s = call.session
        io { services.sessions.revoke(s.userId, s.sessionId) }
        call.respond(HttpStatusCode.NoContent)
    }

    post("/invites") {
        val owner = call.requireOwner()
        val body = call.receive<InviteRequest>()
        val invite = io { services.accounts.createInvite(owner.userId, body.email) }
        io { services.adminLog.record(owner.userId, "invite_created", invite.id) }
        call.respond(HttpStatusCode.Created, InviteBody(invite.id, invite.code, invite.expiresAt))
    }

    get("/invites") {
        val owner = call.requireOwner()
        call.respond(io { services.accounts.pendingInvites(owner.userId) })
    }

    delete("/invites/{id}") {
        val owner = call.requireOwner()
        if (!io { services.accounts.revokeInvite(owner.userId, call.parameters["id"].orEmpty()) }) {
            throw ApiError(404, "not_found")
        }
        io { services.adminLog.record(owner.userId, "invite_revoked", call.parameters["id"]) }
        call.respond(HttpStatusCode.NoContent)
    }

    get("/providers/allowed") {
        val role = call.session.role
        call.respond(io { services.providers.allowedFor(role) })
    }

    get("/providers") {
        call.requireOwner()
        call.respond(io { services.providers.list() })
    }

    put("/providers/{id}") {
        val owner = call.requireOwner()
        val asked = call.receive<ProviderAccessRequest>().access
        val access = ProviderAccess.of(asked) ?: throw ApiError(400, "invalid_access")
        val id = call.parameters["id"].orEmpty()
        io { services.providers.set(id, access) }
        val action = if (Providers.byId(id)?.gated == true) "site_access" else "provider_switch"
        io { services.adminLog.record(owner.userId, action, "$id=$asked".take(80)) }
        call.respond(HttpStatusCode.NoContent)
    }

    get("/members") {
        call.requireOwner()
        call.respond(io { services.accounts.members() })
    }

    delete("/members/{id}") {
        val owner = call.requireOwner()
        val id = call.parameters["id"].orEmpty()
        if (id == owner.userId) throw ApiError(403, "owner_cannot_be_removed")
        io { services.relay.stopSessions(services.accounts.removeMember(id)) }
        io { services.adminLog.record(owner.userId, "member_removed", id) }
        call.respond(HttpStatusCode.NoContent)
    }

    // Profiles and progress of the caller's account (Lot 6): what changed after a cursor, and this device's changes.
    get("/sync") {
        val raw = call.request.queryParameters["since"]
        val since = if (raw == null) 0L else raw.toLongOrNull() ?: throw ApiError(400, "invalid_cursor")
        call.respond(io { services.sync.pull(call.session.userId, since) })
    }

    post("/sync") {
        call.request.headers[HttpHeaders.ContentLength]?.toLongOrNull()?.let { if (it > MAX_SYNC_BODY_BYTES) throw ApiError(413, "too_large") }
        val body = call.receive<SyncPushRequest>()
        call.respond(io { services.sync.push(call.session.userId, body.changes) })
    }

    // The caller's own credentials vault (Lot 5): masks and verdicts only; no route ever returns a stored value.
    get("/credentials") {
        call.respond(io { services.vault.list(call.session.userId) })
    }

    put("/credentials/{service}") {
        val service = call.parameters["service"].orEmpty()
        if (service !in Vault.SERVICES) throw ApiError(404, "unknown_service")
        services.credentialsLimiter.check("user:" + call.session.userId)
        val length = call.request.headers[HttpHeaders.ContentLength]?.toLongOrNull() ?: throw ApiError(411, "length_required")
        if (length > Vault.MAX_BODY_BYTES) throw ApiError(413, "too_large")
        val body = call.receive<CredentialPutRequest>()
        when (val r = withContext(Dispatchers.IO) { services.vault.put(call.session.userId, service, body.value, body.onlyIfAbsent) }) {
            is Vault.PutResult.Stored -> call.respond(r.info)
            is Vault.PutResult.Rejected -> {
                val status = when (r.code) {
                    "bad_format" -> 400
                    "already_configured" -> 409
                    "refused" -> 422
                    else -> 502
                }
                call.respond(HttpStatusCode.fromValue(status), CredentialRefusedBody(r.code, r.reason))
            }
        }
    }

    // The keys the PC app saved on this computer, copied into the caller's vault. Only from this PC itself (no
    // Cloudflare header), as for the owner's setup: the app's database is on this disk.
    post("/credentials/import-pc") {
        call.requireOwner()
        val local = AccessGate.isDirectLoopback(call.request.local.remoteAddress) { call.request.headers[it] }
        if (!local) throw ApiError(403, "import_local_only")
        services.credentialsLimiter.check("user:" + call.session.userId)
        call.respond(services.pcKeyImport.run(call.session.userId))
    }

    delete("/credentials/{service}") {
        val service = call.parameters["service"].orEmpty()
        if (!io { services.vault.delete(call.session.userId, service) }) throw ApiError(404, "not_found")
        io { services.loans.endLoansOf(call.session.userId, service) }
        call.respond(HttpStatusCode.NoContent)
    }

    get("/loans") {
        call.respond(io { services.loans.overview(call.session) })
    }

    post("/loans") {
        val body = call.receive<LoanRequest>()
        io { services.loans.lend(call.session, body.borrowerId, body.service) }
        call.respond(HttpStatusCode.NoContent)
    }

    delete("/loans/{borrowerId}/{service}") {
        val taken = io { services.loans.takeBack(call.session, call.parameters["borrowerId"].orEmpty(), call.parameters["service"].orEmpty()) }
        if (!taken) throw ApiError(404, "not_found")
        call.respond(HttpStatusCode.NoContent)
    }

    get("/people") {
        call.respond(io { services.loans.people(call.session) })
    }

    put("/settings/lending") {
        val owner = call.requireOwner()
        val body = call.receive<LendingSetting>()
        io { services.loans.setMembersMayLend(body.enabled) }
        io { services.adminLog.record(owner.userId, "lending", if (body.enabled) "on" else "off") }
        call.respond(HttpStatusCode.NoContent)
    }

    post("/link/confirm") {
        val body = call.receive<LinkConfirmRequest>()
        val name = io { services.links.confirm(body.userCode, call.session.userId) } ?: throw ApiError(404, "invalid_code")
        call.respond(LinkConfirmBody(name))
    }
}

/** 403 `source_disabled` when the owner has not opened [providerId] to the caller. */
private suspend fun ApplicationCall.requireProvider(services: Services, providerId: String) {
    val role = session.role
    if (!io { services.providers.allows(providerId, role) }) throw ApiError(403, "source_disabled")
}

private fun ApplicationCall.requireOwner(): SessionPrincipal =
    session.also { if (it.role != Role.OWNER) throw ApiError(403, "owner_only") }

/** The vault's checks: short timeouts, as a person waits for the answer. */
fun defaultCheckHttp(): OkHttpClient = OkHttpClient.Builder()
    .onlyPublicInternet()
    .connectTimeout(10, TimeUnit.SECONDS)
    .readTimeout(15, TimeUnit.SECONDS)
    .callTimeout(30, TimeUnit.SECONDS)
    .build()

/** TMDB, the streaming sites, the hosts and the relay: bounded, as a person waits for each. */
fun defaultUpstreamHttp(): OkHttpClient = OkHttpClient.Builder()
    .connectTimeout(10, TimeUnit.SECONDS)
    .readTimeout(30, TimeUnit.SECONDS)
    .build()

/** Routes that start a stream or carry its bytes. */
private val VIDEO_PATH = Regex(
    "^/api/(stream/.*|play/start|live/start|live/replay/start|live/vod/[^/]+/start|sports/events/[^/]+/start)$",
)

internal fun isVideoPath(path: String): Boolean = VIDEO_PATH.matches(path)

/**
 * The path as the call log writes it. A stream path carries its capability (whoever holds the id plays the stream)
 * and, for playlist children, a sealed upstream address: both are masked.
 */
internal fun loggedPath(path: String): String =
    if (path.startsWith("/api/stream/")) "/api/stream/***" else path

/** 1 000 changes with long overviews stay far below this. */
private const val MAX_SYNC_BODY_BYTES = 8L * 1024 * 1024

private fun sessionBody(user: User, issued: IssuedSession) =
    SessionBody(issued.token, issued.sessionId, MeBody(user.id, user.name, user.role.wire))

/** Database and hashing work leaves the request threads. */
private suspend fun <T> io(block: () -> T): T = withContext(Dispatchers.IO) { block() }

/**
 * The caller's address for rate limiting. Behind the tunnel every socket comes from `cloudflared` on loopback, so
 * Cloudflare's `Cf-Connecting-IP` is used; it can be trusted because the network lock refuses Cloudflare headers
 * without a valid Access assertion (and refuses them outright in local mode).
 */
private fun ApplicationCall.clientAddress(): String =
    request.headers["Cf-Connecting-IP"]?.trim()?.takeIf { it.isNotEmpty() } ?: request.local.remoteAddress

private object SessionSelector : RouteSelector() {
    override suspend fun evaluate(context: RoutingResolveContext, segmentIndex: Int): RouteSelectorEvaluation =
        RouteSelectorEvaluation.Transparent

    override fun toString(): String = "(sokoul session)"
}

/** Children of this route need a session: 401 `unauthorized` otherwise. */
private fun Route.withSession(sessions: SessionAuthenticator, build: Route.() -> Unit) {
    val child = createChild(SessionSelector)
    child.install(createRouteScopedPlugin("SokoulSessionGate") {
        onCall { call ->
            val principal = sessions.authenticate(call) ?: throw UnauthorizedException()
            call.attributes.put(SessionKey, principal)
        }
    })
    child.build()
}
