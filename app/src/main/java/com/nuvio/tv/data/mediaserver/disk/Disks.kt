package com.nuvio.tv.data.mediaserver.disk

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.util.Log
import androidx.core.content.ContextCompat
import com.nuvio.tv.R
import com.nuvio.tv.data.mediaserver.DISK_PROVIDER_ID
import com.nuvio.tv.data.mediaserver.ServerConnection
import com.nuvio.tv.data.mediaserver.ServerItemRef
import com.nuvio.tv.data.mediaserver.ServerMediaKind
import com.nuvio.tv.data.mediaserver.ServerRepository
import com.nuvio.tv.data.mediaserver.diskConnectionId
import com.nuvio.tv.data.mediaserver.isDisk
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Titles looked up so far while a disk is being read. */
data class DiskReading(val done: Int = 0, val total: Int = 0)

/** Files of the disk [diskId] shown as one title. */
data class DiskMatch(val diskId: String, val group: DiskGroup)

/** Follows the disks that are plugged and unplugged, and keeps their films in the app while they are there. */
@Singleton
class Disks @Inject constructor(
    @ApplicationContext private val context: Context,
    private val repository: ServerRepository,
    private val library: DiskLibrary
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val preferences by lazy { context.getSharedPreferences("nawflix_disks", Context.MODE_PRIVATE) }
    private val readings = mutableMapOf<String, Job>()
    private var listening = false

    /** The disk accepted while the system page for file access is open. */
    private var awaitingAccess: String? = null

    private val _volumes = MutableStateFlow<List<DiskVolume>>(emptyList())
    val volumes: StateFlow<List<DiskVolume>> = _volumes.asStateFlow()

    private val _reading = MutableStateFlow<Map<String, DiskReading>>(emptyMap())
    val reading: StateFlow<Map<String, DiskReading>> = _reading.asStateFlow()

    private val refused = MutableStateFlow<Set<String>?>(null)

    /** Disks already answered about, until they are unplugged. */
    private val answered = MutableStateFlow<Set<String>>(emptySet())

    /** Short news to show on screen. */
    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    /** A new disk the user has not answered about yet. */
    val offer: StateFlow<DiskVolume?> = combine(_volumes, refused, answered, repository.uiState) { volumes, refused, answered, servers ->
        // Revision 0: the disks accepted by this profile are not read yet.
        if (refused == null || servers.revision == 0) return@combine null
        volumes.firstOrNull { volume ->
            volume.id !in refused && volume.id !in answered &&
                servers.connections.none { it.remoteServerId == volume.id && it.isDisk }
        }
    }.stateIn(scope, SharingStarted.Eagerly, null)

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == Intent.ACTION_MEDIA_UNMOUNTABLE) _messages.tryEmit(context.getString(R.string.disk_unreadable))
            refresh()
        }
    }

    init {
        // Another profile may have accepted other disks.
        scope.launch {
            repository.uiState
                .map { state -> state.connections.filter { it.isDisk && it.enabled }.map { it.id } }
                .distinctUntilChanged()
                .collect { readNewDisks() }
        }
    }

    val allowed: Boolean get() = DiskVolumes.allowed(context)

    fun start() {
        if (!listening) {
            listening = true
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_MEDIA_MOUNTED)
                addAction(Intent.ACTION_MEDIA_UNMOUNTED)
                addAction(Intent.ACTION_MEDIA_EJECT)
                addAction(Intent.ACTION_MEDIA_REMOVED)
                addAction(Intent.ACTION_MEDIA_BAD_REMOVAL)
                addAction(Intent.ACTION_MEDIA_UNMOUNTABLE)
                addDataScheme("file")
            }
            ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        }
        scope.launch {
            if (refused.value == null) refused.value = preferences.getStringSet(REFUSED, null).orEmpty().toSet()
            refresh()
        }
    }

    fun stop() {
        if (!listening) return
        listening = false
        runCatching { context.unregisterReceiver(receiver) }
    }

    /** Back on screen, maybe from the system page that gives access to the files. */
    fun onResume() {
        val diskId = awaitingAccess ?: return readNewDisks()
        awaitingAccess = null
        val volume = _volumes.value.firstOrNull { it.id == diskId } ?: return
        if (allowed) add(volume) else _messages.tryEmit(context.getString(R.string.disk_access_missing))
    }

    /** Adds the disk. False when the app must first be given access to the files; [onResume] then finishes the job. */
    fun accept(volume: DiskVolume): Boolean {
        if (allowed) {
            add(volume)
            return true
        }
        awaitingAccess = volume.id
        postpone(volume)
        return false
    }

    fun refuse(volume: DiskVolume) = setRefused(volume.id, true)

    /** Not now: the question comes back the next time the disk is plugged. */
    fun postpone(volume: DiskVolume) = answered.update { it + volume.id }

    fun remove(connection: ServerConnection) {
        val diskId = connection.remoteServerId
        // Otherwise the app would offer it again at once.
        setRefused(diskId, true)
        synchronized(readings) { readings.remove(diskId) }?.cancel()
        repository.remove(connection.id)
        scope.launch { library.forget(diskId) }
    }

    fun index(diskId: String): DiskIndex = library.index(diskId)

    /** Reads the disk again, and looks up once more the titles that were not found. */
    fun readAgain(diskId: String) = read(diskId, retryMissed = true)

    suspend fun search(kind: ServerMediaKind, text: String): List<DiskCandidate> = library.search(kind, text)

    /** Returns as soon as the file belongs to [choice]; its summary and pictures follow. */
    suspend fun identify(diskId: String, group: DiskGroup, choice: DiskCandidate, file: DiskFile? = null) {
        library.identify(diskId, group, choice, file)
        val name = choice.name + choice.year?.let { " ($it)" }.orEmpty()
        _messages.tryEmit(context.getString(R.string.disk_corrected, name))
        scope.launch {
            publish(diskId)
            runCatching { library.complete(diskId, group.kind, choice) }.onFailure { if (it is CancellationException) throw it }
            publish(diskId)
        }
    }

    /** The files behind the page [id], on the disks that are plugged and added. */
    fun filesBehind(type: String, id: String): List<DiskMatch> {
        val kind = ServerMediaKind.fromContentType(type) ?: return emptyList()
        val ref = ServerItemRef.parse(id)
        val item = ref?.itemId.orEmpty()
        val wanted = listOf(item.removePrefix(DiskProvider.MOVIE_PREFIX).removePrefix(DiskProvider.SERIES_PREFIX), id)
            .firstOrNull { it.startsWith("tt") }
        return repository.uiState.value.enabledConnections.filter { it.isDisk }.flatMap { connection ->
            library.index(connection.remoteServerId).groups
                .filter { group ->
                    group.kind == kind && if (wanted != null) {
                        group.title?.imdb == wanted
                    } else {
                        ref?.connectionId == connection.id && group.title == null && DiskProvider.unknownId(group) == item
                    }
                }
                .map { DiskMatch(connection.remoteServerId, it) }
        }
    }

    private fun add(volume: DiskVolume) {
        if (volume.root.listFiles() == null) {
            _messages.tryEmit(context.getString(R.string.disk_unreadable))
            return
        }
        setRefused(volume.id, false)
        repository.store(
            ServerConnection(
                id = diskConnectionId(volume.id),
                providerId = DISK_PROVIDER_ID,
                name = volume.name,
                address = "",
                remoteServerId = volume.id,
                remoteUserId = "",
                userName = "",
                credentialRef = diskConnectionId(volume.id),
                useCatalogMetadata = true
            ),
            token = "disk"
        )
        _messages.tryEmit(context.getString(R.string.disk_reading))
        read(volume.id, retryMissed = false)
    }

    /** Looks at what is plugged right now. */
    fun refresh() {
        scope.launch {
            val mounted = DiskVolumes.mounted(context)
            val gone = _volumes.value.map { it.id } - mounted.mapTo(hashSetOf()) { it.id }
            library.attach(mounted)
            synchronized(readings) { gone.mapNotNull(readings::remove) }.forEach { it.cancel() }
            answered.update { it - gone.toSet() }
            _volumes.value = mounted
            repository.setAttachedDisks(mounted.mapTo(hashSetOf()) { it.id })
            readNewDisks()
        }
    }

    private fun readNewDisks() {
        if (!allowed) return
        val accepted = repository.uiState.value.enabledConnections.filter { it.isDisk }.map { it.remoteServerId }
        accepted.filter { synchronized(readings) { it !in readings } }.forEach { read(it, retryMissed = false) }
    }

    private fun read(diskId: String, retryMissed: Boolean) {
        synchronized(readings) {
            if (readings[diskId]?.isActive == true) return
            readings[diskId] = scope.launch {
                val before = library.index(diskId)
                _reading.update { it + (diskId to DiskReading()) }
                try {
                    val done = library.scan(
                        diskId = diskId,
                        retryMissed = retryMissed,
                        onProgress = { done, total -> _reading.update { it + (diskId to DiskReading(done, total)) } },
                        onSaved = { publish(diskId) }
                    )
                    if (!done) return@launch
                    val after = library.index(diskId)
                    // Home loads its rows again only when there is something new.
                    if (after != before || repository.connection(diskConnectionId(diskId))?.libraries.isNullOrEmpty()) publish(diskId)
                    if (after != before || retryMissed) announce(after)
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    Log.w(TAG, "Reading a disk failed", error)
                } finally {
                    _reading.update { it - diskId }
                }
            }
        }
    }

    private suspend fun publish(diskId: String) {
        runCatching { repository.refreshLibraries(diskConnectionId(diskId)) }
            .onFailure { if (it is CancellationException) throw it }
    }

    private fun announce(index: DiskIndex) {
        val films = index.recognised(ServerMediaKind.MOVIE).size
        val series = index.recognised(ServerMediaKind.SERIES).size
        val unknown = index.unknown.size
        val resources = context.resources
        _messages.tryEmit(
            when {
                index.files.isEmpty() -> context.getString(R.string.disk_empty)
                unknown == 0 -> context.getString(
                    R.string.disk_ready,
                    resources.getQuantityString(R.plurals.disk_film_count, films, films),
                    resources.getQuantityString(R.plurals.disk_series_count, series, series)
                )
                else -> context.getString(
                    R.string.disk_ready_unknown,
                    resources.getQuantityString(R.plurals.disk_film_count, films, films),
                    resources.getQuantityString(R.plurals.disk_series_count, series, series),
                    unknown
                )
            }
        )
    }

    private fun setRefused(diskId: String, value: Boolean) {
        val updated = refused.value.orEmpty().let { if (value) it + diskId else it - diskId }
        refused.value = updated
        preferences.edit().putStringSet(REFUSED, updated).apply()
    }

    private companion object {
        const val TAG = "Disks"
        const val REFUSED = "refused"
    }
}
