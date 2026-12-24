package com.nuvio.tv.ui.screens.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nuvio.tv.data.mediaserver.ServerConnection
import com.nuvio.tv.data.mediaserver.ServerMediaKind
import com.nuvio.tv.data.mediaserver.ServerRepository
import com.nuvio.tv.data.mediaserver.disk.DiskCandidate
import com.nuvio.tv.data.mediaserver.disk.DiskFile
import com.nuvio.tv.data.mediaserver.disk.DiskGroup
import com.nuvio.tv.data.mediaserver.disk.DiskMatch
import com.nuvio.tv.data.mediaserver.disk.DiskNames
import com.nuvio.tv.data.mediaserver.disk.DiskReading
import com.nuvio.tv.data.mediaserver.disk.DiskVolume
import com.nuvio.tv.data.mediaserver.disk.Disks
import com.nuvio.tv.data.mediaserver.isDisk
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

internal data class DiskState(
    val connection: ServerConnection,
    val plugged: Boolean,
    val reading: DiskReading?,
    val films: Int,
    val series: Int,
    /** Files nobody recognised yet, then the others, by name. */
    val unknown: List<DiskGroup>,
    val known: List<DiskGroup>
)

internal data class DisksUiState(
    val disks: List<DiskState> = emptyList(),
    /** Plugged but not added. */
    val others: List<DiskVolume> = emptyList()
)

internal data class DiskSearchState(
    val searching: Boolean = false,
    val failed: Boolean = false,
    /** Null until something was searched. */
    val results: List<DiskCandidate>? = null
)

@HiltViewModel
internal class DisksViewModel @Inject constructor(
    val disks: Disks,
    repository: ServerRepository
) : ViewModel() {
    val uiState: StateFlow<DisksUiState> = combine(repository.uiState, disks.volumes, disks.reading) { servers, volumes, reading ->
        val connections = servers.connections.filter { it.isDisk }
        val plugged = volumes.mapTo(hashSetOf()) { it.id }
        DisksUiState(
            disks = connections.map { connection ->
                val diskId = connection.remoteServerId
                val index = disks.index(diskId)
                DiskState(
                    connection = connection,
                    plugged = diskId in plugged,
                    reading = reading[diskId],
                    films = index.recognised(ServerMediaKind.MOVIE).size,
                    series = index.recognised(ServerMediaKind.SERIES).size,
                    unknown = index.unknown,
                    known = index.groups.filter { it.title != null }.sortedBy { DiskNames.normalize(it.name) }
                )
            },
            others = volumes.filter { volume -> connections.none { it.remoteServerId == volume.id } }
        )
    }.flowOn(Dispatchers.IO).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), DisksUiState())

    private val _search = MutableStateFlow(DiskSearchState())
    val search: StateFlow<DiskSearchState> = _search.asStateFlow()
    private var searchJob: Job? = null

    fun clearSearch() {
        searchJob?.cancel()
        _search.value = DiskSearchState()
    }

    fun search(kind: ServerMediaKind, text: String) {
        if (text.isBlank()) return
        searchJob?.cancel()
        _search.value = DiskSearchState(searching = true)
        searchJob = viewModelScope.launch {
            _search.value = try {
                DiskSearchState(results = namesakesFirst(disks.search(kind, text.trim()), text).take(MAX_RESULTS))
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                DiskSearchState(failed = true)
            }
        }
    }

    fun identify(match: DiskMatch, choice: DiskCandidate, file: DiskFile?) {
        viewModelScope.launch { disks.identify(match.diskId, match.group, choice, file) }
    }

    private companion object {
        const val MAX_RESULTS = 20
    }
}

/** The search order, except that titles called exactly like the file come first. */
internal fun namesakesFirst(results: List<DiskCandidate>, name: String): List<DiskCandidate> {
    val wanted = DiskNames.normalize(name)
    return results.distinctBy { it.imdb }.sortedByDescending { DiskNames.normalize(it.name) == wanted }
}
