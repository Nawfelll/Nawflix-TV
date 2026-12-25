package com.nuvio.tv.ui.screens.player

import com.nuvio.tv.R
import com.nuvio.tv.core.player.StreamAutoPlaySelector
import com.nuvio.tv.data.local.StreamAutoPlayMode
import com.nuvio.tv.data.local.StreamAutoPlaySource
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

private const val MAX_OTHER_SOURCES = 3
private const val OTHER_SOURCES_WAIT_MS = 15_000L

/** The version the app picked by itself. One the viewer picked is never replaced behind their back. */
internal object AutomaticSource {
    @Volatile var url: String? = null
}

/**
 * The version picked by the app does not start: play the next one instead of showing an error.
 * Returns false when there is nothing to try, and the error is then shown.
 */
internal fun PlayerRuntimeController.tryNextSource(message: String): Boolean {
    if (!sourceIsAutomatic || hasRenderedFirstFrame || isPartyControlLocked) return false
    val video = currentVideoId ?: contentId ?: return false
    if (failedSourcesFor != video) {
        failedSourcesFor = video
        failedSourceUrls.clear()
        serverSourceFailed = false
    }
    if (failedSourceUrls.size >= MAX_OTHER_SOURCES || !failedSourceUrls.add(currentStreamUrl)) return false
    navigationArgs.streamUrl.takeIf { failedSourceUrls.size == 1 && it.isNotBlank() }?.let(triedSourceUrls::add)
    triedSourceUrls.add(currentStreamUrl)
    if (isServerStream) serverSourceFailed = true

    errorRetryJob?.cancel()
    errorRetryJob = scope.launch {
        showRecoveryOverlay()
        _uiState.update { it.copy(loadingMessage = context.getString(R.string.player_other_version)) }
        loadSourceStreams(forceRefresh = false)
        withTimeoutOrNull(OTHER_SOURCES_WAIT_MS) { sourceStreamsJob?.join() }
        val next = StreamAutoPlaySelector.selectAutoPlayStream(
            streams = _uiState.value.sourceAllStreams.filter {
                if (it.serverTarget != null) !serverSourceFailed else it.getStreamUrl() !in triedSourceUrls
            },
            mode = StreamAutoPlayMode.FIRST_STREAM,
            regexPattern = "",
            source = StreamAutoPlaySource.ALL_SOURCES,
            installedAddonNames = emptySet(),
            selectedAddons = emptySet(),
            selectedPlugins = emptySet()
        )
        // Switching clears the retry in progress, which is this one.
        errorRetryJob = null
        if (next == null) {
            cancelNextEpisodeAutoPlayOnFatalError()
            _uiState.update {
                it.copy(
                    error = message,
                    isBuffering = false,
                    showLoadingOverlay = false,
                    showPauseOverlay = false,
                    playbackEnded = false,
                    postPlayMode = null
                )
            }
        } else {
            next.getStreamUrl()?.let(triedSourceUrls::add)
            switchToSourceStream(next)
        }
    }
    return true
}
