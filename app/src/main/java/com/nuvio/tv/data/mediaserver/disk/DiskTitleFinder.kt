package com.nuvio.tv.data.mediaserver.disk

import com.nuvio.tv.core.network.NetworkResult
import com.nuvio.tv.data.mediaserver.ServerMediaKind
import com.nuvio.tv.domain.model.Meta
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.domain.repository.CatalogRepository
import com.nuvio.tv.domain.repository.MetaRepository
import dagger.Lazy
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/** Finds the film or series behind a file name, with the search and the pages the rest of the app uses. */
@Singleton
class DiskTitleFinder @Inject constructor(
    // Both reach the disk through the media servers, hence Lazy.
    private val catalogs: Lazy<CatalogRepository>,
    private val metas: Lazy<MetaRepository>
) {
    /** Null when nothing matches. Throws when the search could not be made, so it is tried again later. */
    suspend fun find(group: DiskGroup): DiskTitle? {
        val file = group.files.first()
        if (!file.searchable) return null
        val ranked = rankCandidates(file.title, file.year, search(group.kind, file.title)).ifEmpty {
            // "Wonder Woman 1984": the year may belong to the title.
            val whole = "${file.title} ${file.year ?: return null}"
            search(group.kind, whole).filter { DiskNames.normalize(it.name) == DiskNames.normalize(whole) }
        }
        if (group.kind == ServerMediaKind.MOVIE) return ranked.firstOrNull()?.let { describe(group.kind, it) }
        // The episodes tell apart series with the same name, such as the anime and the live action One Piece.
        return ranked.take(SERIES_TRIED).firstNotNullOfOrNull { choice -> describe(group.kind, choice).takeIf { it.holds(group) } }
    }

    suspend fun search(kind: ServerMediaKind, text: String): List<DiskCandidate> {
        val result = withTimeoutOrNull(SEARCH_TIMEOUT_MS) {
            catalogs.get().getCatalog(
                addonBaseUrl = SEARCH_URL,
                addonId = "disk.search",
                addonName = "",
                catalogId = "top",
                catalogName = "",
                type = kind.contentType,
                extraArgs = mapOf("search" to text)
            ).first { it !is NetworkResult.Loading }
        }
        val row = (result as? NetworkResult.Success)?.data ?: throw IOException("Title search failed")
        return row.items.mapNotNull(::candidate)
    }

    /** The page of [choice] as the rest of the app shows it, in the language of the user's addons. */
    suspend fun describe(kind: ServerMediaKind, choice: DiskCandidate): DiskTitle {
        val result = withTimeoutOrNull(META_TIMEOUT_MS) {
            metas.get().getMetaFromAllAddons(kind.contentType, choice.imdb).first { it !is NetworkResult.Loading }
        }
        val meta = (result as? NetworkResult.Success)?.data
            ?: return DiskTitle(choice.imdb, kind, choice.name, choice.year, choice.poster)
        return meta.toDiskTitle(kind, choice)
    }

    /** Whether most of the files are episodes this series has. */
    private fun DiskTitle.holds(group: DiskGroup): Boolean {
        val regular = group.files.filter { it.season != 0 }
        if (episodes.isEmpty() || regular.isEmpty()) return true
        val known = episodes.mapTo(hashSetOf()) { it.season to it.episode }
        return regular.count { file -> DiskIndex.positions(file, this).any { it in known } } * 2 >= regular.size
    }

    private fun candidate(item: MetaPreview): DiskCandidate? =
        item.id.takeIf { it.startsWith("tt") }?.let { DiskCandidate(it, item.name, yearOf(item.releaseInfo), item.poster) }

    private fun Meta.toDiskTitle(kind: ServerMediaKind, choice: DiskCandidate) = DiskTitle(
        imdb = choice.imdb,
        kind = kind,
        name = name.ifBlank { choice.name },
        year = yearOf(releaseInfo) ?: choice.year,
        poster = poster ?: choice.poster,
        background = background,
        logo = logo,
        description = description,
        genres = genres,
        rating = imdbRating,
        runtime = runtime,
        episodes = videos.mapNotNull { video ->
            val season = video.season ?: return@mapNotNull null
            val episode = video.episode ?: return@mapNotNull null
            DiskEpisode(season, episode, video.title, video.released, video.thumbnail, video.overview)
        }
    )

    private companion object {
        const val SEARCH_URL = "https://v3-cinemeta.strem.io"
        const val SEARCH_TIMEOUT_MS = 15_000L
        const val META_TIMEOUT_MS = 15_000L
        const val SERIES_TRIED = 3
        val YEAR = Regex("""\d{4}""")

        fun yearOf(text: String?): Int? = text?.let { YEAR.find(it)?.value?.toIntOrNull() }
    }
}
