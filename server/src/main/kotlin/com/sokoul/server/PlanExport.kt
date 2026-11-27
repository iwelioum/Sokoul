package com.sokoul.server

import com.sokoul.pc.data.L
import com.sokoul.pc.data.Mood
import com.sokoul.pc.data.PageKind
import com.sokoul.pc.data.PagePlans
import com.sokoul.pc.data.PageRow
import com.sokoul.pc.data.Platform
import com.sokoul.pc.data.RowQueries
import com.sokoul.pc.data.RowSource
import com.sokoul.pc.data.RowSpec
import com.sokoul.pc.data.Studio
import com.sokoul.pc.data.anime.AniQuery
import com.sokoul.pc.data.anime.AnimeCategories
import com.sokoul.pc.data.anime.AnimeSeasons
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.File
import java.time.LocalDate

/**
 * The apps' page plans as data for the account cloud (openspec/changes/web-online): `cloud/src/plans.json`.
 * Written by `gradlew :server:exportPlans`; PlanExportTest fails when the file is stale, so the web never drifts
 * from the apps. Anime seasons are written as "current" / "next" and resolved by the Worker on the day.
 */
object PlanExport {
    private val pretty = Json { prettyPrint = true; prettyPrintIndent = "  " }

    fun json(today: LocalDate = LocalDate.now()): String = pretty.encodeToString(JsonElement.serializer(), export(today)) + "\n"

    fun export(today: LocalDate): JsonObject = buildJsonObject {
        put("sections", buildJsonObject {
            listOf("home" to PageKind.Home, "movies" to PageKind.Movies, "series" to PageKind.Series, "anime" to PageKind.Anime)
                .forEach { (name, kind) -> put(name, JsonArray(PagePlans.of(kind).map { row(it, today) })) }
        })
        put("moods", JsonArray(Mood.entries.map { mood ->
            buildJsonObject {
                put("slug", mood.name.lowercase())
                put("title", l(mood.title))
                put("movie", discover(mood.spec("movie")))
                put("tv", discover(mood.spec("tv")))
            }
        }))
        put("platforms", JsonArray(Platform.entries.map { p ->
            buildJsonObject {
                put("slug", p.name.lowercase()); put("label", p.label); put("providerId", p.providerId)
                put("networks", p.networks); put("companies", p.companies?.let(::JsonPrimitive) ?: JsonNull)
                put("color", hex(p.color)); put("accent", hex(p.accent))
            }
        }))
        put("studios", JsonArray(Studio.entries.map { s ->
            buildJsonObject { put("slug", s.name.lowercase()); put("label", s.label); put("companyId", s.companyId) }
        }))
        put("animeGenres", JsonArray(AnimeCategories.GENRES.map { genre ->
            buildJsonObject {
                put("slug", slug(genre))
                put("title", buildJsonObject { put("en", genre); put("fr", AnimeCategories.label(genre, true)) })
            }
        }))
        put("genres", buildJsonObject {
            Catalog.KINDS.forEach { kind ->
                put(kind, JsonArray(genreLinks(kind, "en").zip(genreLinks(kind, "fr")).map { (en, fr) ->
                    buildJsonObject {
                        put("id", en.route.substringAfterLast('-'))
                        put("title", buildJsonObject { put("en", en.title); put("fr", fr.title) })
                    }
                }))
            }
        })
    }

    private fun row(row: PageRow, today: LocalDate): JsonObject = buildJsonObject {
        put("id", row.id)
        when (row) {
            is PageRow.Titles -> {
                put("type", "titles"); put("title", l(row.title)); put("style", row.style.name); put("minItems", row.minItems)
                put("source", source(row.source, today))
            }
            is PageRow.Because -> { put("type", "because"); put("kind", row.kind?.let(::JsonPrimitive) ?: JsonNull) }
            is PageRow.Moods -> { put("type", "moods"); put("kind", row.kind) }
            is PageRow.Categories -> { put("type", "categories"); put("kind", row.kind) }
            is PageRow.Platforms -> { put("type", "platforms"); put("kind", row.kind?.let(::JsonPrimitive) ?: JsonNull) }
            is PageRow.Books -> { put("type", "books"); put("title", l(row.title)); put("query", ani(row.query, today)) }
            PageRow.Studios -> put("type", "studios")
            PageRow.Sagas -> put("type", "sagas")
            PageRow.Discover -> put("type", "discover")
            PageRow.AnimeTools -> put("type", "anime-tools")
            PageRow.AnimeGenres -> put("type", "anime-genres")
            PageRow.Reading -> put("type", "reading")
        }
    }

    private fun source(source: RowSource, today: LocalDate): JsonObject = buildJsonObject {
        when (source) {
            is RowSource.Trending -> { put("type", "trending"); put("kind", source.kind) }
            is RowSource.TmdbList -> { put("type", "list"); put("kind", source.kind); put("name", source.name) }
            is RowSource.Spec -> { put("type", "discover"); discover(source.spec).forEach { (k, v) -> put(k, v) } }
            is RowSource.OnPlatform -> {
                put("type", "platform"); put("kind", source.kind)
                val (field, value) = if (source.kind == "movie") "with_companies" to source.platform.companies else "with_networks" to source.platform.networks
                put("field", field); put("value", value?.let(::JsonPrimitive) ?: JsonNull)
            }
            is RowSource.Anime -> { put("type", "anime"); put("query", ani(source.query, today)) }
            RowSource.ForYou -> put("type", "forYou")
            RowSource.AnimeToday -> put("type", "animeToday")
            RowSource.Ghibli -> put("type", "ghibli")
            is RowSource.Fixed -> put("type", "fixed")
        }
    }

    /** A spec as a TMDB discover request: parameters, plus keyword names the Worker resolves to ids. */
    private fun discover(spec: RowSpec): JsonObject = buildJsonObject {
        put("kind", spec.kind)
        put("params", JsonObject(RowQueries.params(spec.query, spec.kind, emptyList()).toSortedMap().mapValues { JsonPrimitive(it.value) }))
        put("keywords", buildJsonArray { spec.query.keywords.sorted().forEach { add(JsonPrimitive(it)) } })
    }

    private fun ani(q: AniQuery, today: LocalDate): JsonObject = buildJsonObject {
        put("kind", q.kind.name)
        put("sort", q.sort)
        q.search?.let { put("search", it) }
        q.genre?.let { put("genre", it) }
        q.tag?.let { put("tag", it) }
        if (q.genres.isNotEmpty()) put("genres", JsonArray(q.genres.map(::JsonPrimitive)))
        if (q.tags.isNotEmpty()) put("tags", JsonArray(q.tags.map(::JsonPrimitive)))
        if (q.season != null) {
            val marker = when (q.season to q.year) {
                AnimeSeasons.of(today) -> "current"
                AnimeSeasons.next(today) -> "next"
                else -> null
            }
            if (marker != null) put("season", marker) else { put("season", q.season); q.year?.let { put("year", it) } }
        } else q.year?.let { put("year", it) }
        q.status?.let { put("status", it) }
        q.format?.let { put("format", it) }
        q.country?.let { put("country", it) }
        put("perPage", q.perPage)
    }

    private fun l(text: L) = buildJsonObject { put("en", text.en); put("fr", text.fr) }
    private fun slug(text: String) = text.lowercase().replace(Regex("\\s+"), "-")
    private fun hex(argb: Long) = "#%06X".format(argb and 0xFFFFFF)
}

/** `gradlew :server:exportPlans`: writes plans and the cloud copies of the curated saga data. */
fun main(args: Array<String>) {
    val out = File(args.firstOrNull() ?: error("usage: PlanExport <out.json>"))
    out.writeText(PlanExport.json())
    val root = out.parentFile.parentFile.parentFile
    listOf("curated_sagas.json", "all_sagas.json").forEach { name ->
        val source = File(root, "app/src/main/resources/$name")
        check(source.isFile) { "Missing app saga data: ${source.path}" }
        File(out.parentFile, name).writeBytes(source.readBytes())
    }
    println("Wrote ${out.path}")
}
