package com.nuvio.tv.core.playlist

import com.nuvio.tv.core.network.NetworkResult
import com.nuvio.tv.data.local.PlaylistStore
import com.nuvio.tv.domain.model.Meta
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.domain.model.PlaylistItem
import com.nuvio.tv.domain.model.enabledAddons
import com.nuvio.tv.domain.model.titlesOf
import com.nuvio.tv.domain.repository.AddonRepository
import com.nuvio.tv.domain.repository.CatalogRepository
import com.nuvio.tv.domain.repository.MetaRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject
import javax.inject.Singleton

/** Chooses the extras of a playlist. No network here, so it can be tested. Same rules as Nawflix Desktop. */
object ExtraRules {
    private const val ANIMATION = "animation"

    fun keyOf(preview: MetaPreview): String = "${preview.apiType.lowercase()}:${preview.id}".lowercase()

    /**
     * @param taste the genres of each title of the playlist, with how much that title is watched.
     * The extras stay in the theme: a genre shared by most of the playlist is required, and cartoons
     * only come to a playlist that already has some.
     */
    fun rank(
        candidates: List<MetaPreview>,
        taste: List<Pair<List<String>, Double>>,
        excluded: Set<String>,
        limit: Int
    ): List<MetaPreview> {
        val known = taste.map { (genres, weight) -> genres.map { it.lowercase() }.toSet() to weight }
            .filter { it.first.isNotEmpty() }
        val total = known.sumOf { it.second }
        val share = mutableMapOf<String, Double>()
        known.forEach { (genres, weight) ->
            genres.forEach { share[it] = (share[it] ?: 0.0) + weight / total }
        }
        val required = share.filterValues { it >= .7 }.keys
        val cartoons = share[ANIMATION] ?: 0.0
        return candidates
            .groupBy(::keyOf)
            .filterKeys { it !in excluded }
            .values
            .mapNotNull { same ->
                val preview = same.maxBy { it.genres.size }
                if (preview.name.lowercase() in excluded || preview.poster.isNullOrBlank()) return@mapNotNull null
                val genres = same.flatMap { it.genres }.map { it.lowercase() }.toSet()
                val fit = genres.sumOf { share[it] ?: 0.0 }
                if (known.isNotEmpty()) {
                    if (genres.isEmpty() || required.any { it !in genres }) return@mapNotNull null
                    if (ANIMATION in genres && cartoons < .2) return@mapNotNull null
                    if (fit == 0.0) return@mapNotNull null
                }
                preview to fit + (preview.imdbRating ?: 5f) / 10
            }
            .sortedByDescending { it.second }
            .map { it.first }
            .distinctBy { it.name.lowercase() }
            .take(limit)
    }
}

/** The "petits plus" shown under a playlist, and drawn now and then in discovery mode. */
@Singleton
class PlaylistExtras @Inject constructor(
    private val store: PlaylistStore,
    private val metaRepository: MetaRepository,
    private val addonRepository: AddonRepository,
    private val catalogRepository: CatalogRepository
) {
    suspend fun suggest(playlistId: String): List<MetaPreview> = withContext(Dispatchers.IO) {
        val titles = store.playlists.first().titlesOf(playlistId)
        if (titles.isEmpty()) return@withContext emptyList()
        val history = store.history()
        // The most watched titles speak first, the rest of the playlist after.
        val read = titles.shuffled().sortedByDescending { history[it.key].orEmpty().size }.take(TITLES_READ)
        val metas = coroutineScope {
            read.map { title -> async { meta(title)?.let { title to it } } }.awaitAll().filterNotNull()
        }
        val taste = metas.map { (title, meta) -> meta.genres to 1.0 + history[title.key].orEmpty().size.coerceAtMost(10) * .2 }
        val wanted = taste.flatMap { it.first }.groupingBy { it.lowercase() }.eachCount()
            .entries.sortedByDescending { it.value }.take(3).map { it.key }
        val types = titles.map { it.type.lowercase() }.toSet()
        val excluded = titles.flatMap { listOf(it.key.lowercase(), it.name.lowercase()) }.toSet() + store.refused()
        ExtraRules.rank(fromCatalogs(types, wanted), taste, excluded, LIMIT)
    }

    /** What the catalogs of the installed add-ons show, asked by genre when they can. */
    internal suspend fun fromCatalogs(
        types: Set<String>,
        wanted: List<String>,
        limit: Int = CATALOGS_READ
    ): List<MetaPreview> = coroutineScope {
        val requests = addonRepository.getInstalledAddons().first().enabledAddons().flatMap { addon ->
            addon.catalogs
                .filter { catalog ->
                    catalog.apiType.lowercase() in types &&
                        catalog.extra.none { it.isRequired && !it.name.equals("genre", ignoreCase = true) }
                }
                .flatMap { catalog ->
                    val genre = catalog.extra.firstOrNull { it.name.equals("genre", ignoreCase = true) }
                    val asked: List<String?> = genre?.options.orEmpty().filter { it.lowercase() in wanted }
                    asked.ifEmpty { if (genre?.isRequired == true) emptyList() else listOf(null) }
                        .map { Triple(addon, catalog, it) }
                }
        }.sortedByDescending { it.third != null }.take(limit)
        requests.map { (addon, catalog, genre) ->
            async {
                val row = withTimeoutOrNull(TIMEOUT_MS) {
                    catalogRepository.getCatalog(
                        addonBaseUrl = addon.baseUrl,
                        addonId = addon.id,
                        addonName = addon.displayName,
                        catalogId = catalog.id,
                        catalogName = catalog.name,
                        type = catalog.apiType,
                        extraArgs = genre?.let { mapOf("genre" to it) }.orEmpty()
                    ).first { it !is NetworkResult.Loading }
                }
                (row as? NetworkResult.Success)?.data?.items.orEmpty().take(60).map { item ->
                    if (genre == null || item.genres.any { it.equals(genre, ignoreCase = true) }) item
                    else item.copy(genres = item.genres + genre)
                }
            }
        }.awaitAll().flatten()
    }

    internal suspend fun meta(title: PlaylistItem): Meta? = withTimeoutOrNull(TIMEOUT_MS) {
        val result = metaRepository.getMetaFromAllAddons(title.type, title.id, title.addonBaseUrl)
            .first { it !is NetworkResult.Loading }
        (result as? NetworkResult.Success)?.data
    }

    private companion object {
        const val TIMEOUT_MS = 12_000L
        const val TITLES_READ = 12
        const val CATALOGS_READ = 8
        const val LIMIT = 12
    }
}

/** A suggestion, as it would enter a playlist. */
fun MetaPreview.toExtraItem() = PlaylistItem(
    id = id,
    type = apiType,
    name = name,
    poster = poster,
    background = background,
    logo = logo
)
