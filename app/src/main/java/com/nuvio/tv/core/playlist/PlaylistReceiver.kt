package com.nuvio.tv.core.playlist

import android.content.Context
import android.os.Build
import android.provider.Settings
import com.nuvio.tv.data.local.PlaylistStore
import dagger.hilt.android.qualifiers.ApplicationContext
import fi.iki.elonen.NanoHTTPD
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import java.net.InetAddress
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Lets Nawflix on a computer of the same network send its playlists here, while the app is on screen.
 * A computer must be accepted once with the remote; it then gets a token. Same protocol as ProjectorSender on PC.
 */
@Singleton
class PlaylistReceiver @Inject constructor(
    @ApplicationContext private val context: Context,
    private val store: PlaylistStore
) {
    /** A computer waiting for an answer on screen. */
    class Request internal constructor(val computer: String, private val answer: CompletableFuture<Boolean>) {
        fun answer(accepted: Boolean) {
            answer.complete(accepted)
        }
    }

    private val preferences by lazy { context.getSharedPreferences("nawflix_computers", Context.MODE_PRIVATE) }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Mutex()
    private var server: Server? = null

    private val _request = MutableStateFlow<Request?>(null)
    val request: StateFlow<Request?> = _request.asStateFlow()

    /** Name of the computer whose playlists just arrived. */
    private val _received = MutableSharedFlow<String>(extraBufferCapacity = 1)
    val received: SharedFlow<String> = _received.asSharedFlow()

    fun start() {
        scope.launch {
            lock.withLock {
                if (server != null) return@withLock
                // A busy port only costs this feature: the app goes on without it.
                server = runCatching { Server().also { it.start(READ_TIMEOUT_MS, true) } }.getOrNull()
            }
        }
    }

    fun stop() {
        _request.value?.answer(false)
        scope.launch {
            lock.withLock {
                server?.stop()
                server = null
            }
        }
    }

    private inner class Server : NanoHTTPD(PORT) {
        override fun serve(session: IHTTPSession): Response {
            // Only computers of the local network. The header keeps web pages out: a browser cannot add it silently.
            val computerId = session.headers["x-nawflix-computer"]?.takeIf { it.length in 8..64 }
            if (computerId == null || !isLocal(session.remoteIpAddress)) return reply(Response.Status.FORBIDDEN)
            return when {
                session.method == Method.GET && session.uri == "/nawflix" ->
                    reply(Response.Status.OK, JSONObject().put("id", deviceId()).put("name", deviceName()))
                session.method == Method.POST && session.uri == "/pair" -> pair(session, computerId)
                session.method == Method.POST && session.uri == "/playlists" -> receive(session, computerId)
                else -> reply(Response.Status.NOT_FOUND)
            }
        }
    }

    private fun pair(session: NanoHTTPD.IHTTPSession, computerId: String): NanoHTTPD.Response {
        val name = session.parameters["name"]?.firstOrNull().orEmpty().filterNot(Char::isISOControl).take(40).ifBlank { "PC" }
        val answer = CompletableFuture<Boolean>()
        val request = Request(name, answer)
        if (!_request.compareAndSet(null, request)) return reply(NanoHTTPD.Response.Status.CONFLICT)
        val accepted = try {
            runCatching { answer.get(ANSWER_TIMEOUT_S, TimeUnit.SECONDS) }.getOrDefault(false)
        } finally {
            _request.compareAndSet(request, null)
        }
        if (!accepted) return reply(NanoHTTPD.Response.Status.FORBIDDEN)
        val token = UUID.randomUUID().toString()
        preferences.edit().putString("token_$computerId", token).putString("name_$computerId", name).apply()
        return reply(NanoHTTPD.Response.Status.OK, JSONObject().put("token", token))
    }

    private fun receive(session: NanoHTTPD.IHTTPSession, computerId: String): NanoHTTPD.Response {
        val expected = preferences.getString("token_$computerId", null)
        val given = session.headers["x-nawflix-token"]
        if (expected == null || given == null || !MessageDigest.isEqual(expected.toByteArray(), given.toByteArray())) {
            return reply(NanoHTTPD.Response.Status.UNAUTHORIZED)
        }
        val length = session.headers["content-length"]?.toIntOrNull() ?: 0
        if (length !in 1..MAX_BODY_BYTES) return reply(NanoHTTPD.Response.Status.PAYLOAD_TOO_LARGE)
        val body = readBody(session, length) ?: return reply(NanoHTTPD.Response.Status.BAD_REQUEST)
        if (!runBlocking { store.receive(body) }) return reply(NanoHTTPD.Response.Status.BAD_REQUEST)
        _received.tryEmit(preferences.getString("name_$computerId", null) ?: "PC")
        return reply(NanoHTTPD.Response.Status.OK)
    }

    private fun readBody(session: NanoHTTPD.IHTTPSession, length: Int): String? {
        val bytes = ByteArray(length)
        var filled = 0
        while (filled < length) {
            val read = session.inputStream.read(bytes, filled, length - filled)
            if (read < 0) return null
            filled += read
        }
        return bytes.toString(Charsets.UTF_8)
    }

    private fun reply(status: NanoHTTPD.Response.Status, body: JSONObject = JSONObject()): NanoHTTPD.Response =
        NanoHTTPD.newFixedLengthResponse(status, "application/json", body.toString())
            // An unread body must not be taken for the next request.
            .apply { closeConnection(true) }

    private fun isLocal(address: String?): Boolean = runCatching {
        InetAddress.getByName(address).let { it.isSiteLocalAddress || it.isLoopbackAddress || it.isLinkLocalAddress }
    }.getOrDefault(false)

    private fun deviceId(): String = preferences.getString(KEY_DEVICE, null)
        ?: UUID.randomUUID().toString().also { preferences.edit().putString(KEY_DEVICE, it).apply() }

    private fun deviceName(): String =
        Settings.Global.getString(context.contentResolver, Settings.Global.DEVICE_NAME)?.takeIf { it.isNotBlank() } ?: Build.MODEL

    private companion object {
        const val PORT = 47113
        const val READ_TIMEOUT_MS = 10_000
        const val ANSWER_TIMEOUT_S = 60L
        const val MAX_BODY_BYTES = 2 * 1024 * 1024
        const val KEY_DEVICE = "device_id"
    }
}
