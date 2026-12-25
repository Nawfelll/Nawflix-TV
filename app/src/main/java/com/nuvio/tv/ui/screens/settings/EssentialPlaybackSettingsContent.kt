package com.nuvio.tv.ui.screens.settings

import com.nuvio.tv.ui.theme.NuvioTheme

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.platform.LocalContext
import com.nuvio.tv.R
import com.nuvio.tv.ui.screens.player.CinemaTrailers
import com.nuvio.tv.data.local.AudioLanguageOption
import com.nuvio.tv.data.local.SubtitleLanguageOption
import kotlinx.coroutines.launch

@Composable
fun EssentialPlaybackSettingsContent(
    initialFocusRequester: FocusRequester? = null,
    viewModel: PlaybackSettingsViewModel = hiltViewModel()
) {
    val playerSettings by viewModel.playerSettings.collectAsStateWithLifecycle(initialValue = null)
    val coroutineScope = rememberCoroutineScope()
    var showSubtitleLanguageDialog by remember { mutableStateOf(false) }
    var showAudioLanguageDialog by remember { mutableStateOf(false) }
    var showFrameRateDialog by remember { mutableStateOf(false) }
    val settings = playerSettings

    val listState = rememberLazyListState()

    Box(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md)
        ) {
            item(key = "header") {
                SettingsDetailHeader(
                    title = stringResource(R.string.essential_playback_header_title),
                    subtitle = stringResource(R.string.essential_playback_header_subtitle)
                )
            }
            item(key = "playback_basics") {
                SettingsGroupCard(modifier = Modifier.fillMaxWidth(), title = stringResource(R.string.essential_playback_basics)) {
                    SettingsToggleRow(
                        title = stringResource(R.string.essential_autoplay_next_episode),
                        subtitle = stringResource(R.string.essential_autoplay_next_episode_subtitle),
                        checked = settings?.streamAutoPlayNextEpisodeEnabled == true,
                        onToggle = {
                            val current = settings ?: return@SettingsToggleRow
                            coroutineScope.launch {
                                viewModel.setStreamAutoPlayNextEpisodeEnabled(!current.streamAutoPlayNextEpisodeEnabled)
                            }
                        },
                        enabled = settings != null,
                        modifier = if (initialFocusRequester != null) {
                            Modifier.focusRequester(initialFocusRequester)
                        } else {
                            Modifier
                        }
                    )
                    SettingsToggleRow(
                        title = stringResource(R.string.autoplay_post_play_recommendations),
                        subtitle = stringResource(R.string.autoplay_post_play_recommendations_sub),
                        checked = settings?.postPlayRecommendationsEnabled == true,
                        onToggle = {
                            val current = settings ?: return@SettingsToggleRow
                            coroutineScope.launch {
                                viewModel.setPostPlayRecommendationsEnabled(!current.postPlayRecommendationsEnabled)
                            }
                        },
                        enabled = settings != null
                    )
                    val context = LocalContext.current
                    var trailersBefore by remember { mutableStateOf(CinemaTrailers.enabled(context)) }
                    SettingsToggleRow(
                        title = "Bande-annonce avant un film",
                        subtitle = "Comme au cinéma : la bande-annonce d'un film que tu n'as pas vu, avant celui que tu lances.",
                        checked = trailersBefore,
                        onToggle = {
                            trailersBefore = !trailersBefore
                            CinemaTrailers.enable(context, trailersBefore)
                        }
                    )
                }
            }
            item(key = "picture") {
                SettingsGroupCard(modifier = Modifier.fillMaxWidth(), title = stringResource(R.string.essential_picture)) {
                    SettingsActionRow(
                        title = stringResource(R.string.playback_afr_mode),
                        subtitle = stringResource(R.string.essential_frame_rate_subtitle),
                        value = settings?.let { frameRateMatchingLabel(it.frameRateMatchingMode) },
                        onClick = { showFrameRateDialog = true },
                        enabled = settings != null
                    )
                }
            }
            item(key = "subtitles_audio") {
                SettingsGroupCard(modifier = Modifier.fillMaxWidth(), title = stringResource(R.string.essential_subtitles_and_audio)) {
                    SettingsActionRow(
                        title = stringResource(R.string.essential_subtitle_language),
                        subtitle = stringResource(R.string.essential_subtitle_language_subtitle),
                        value = settings?.let { subtitleLanguageLabel(it.subtitleStyle) },
                        onClick = { showSubtitleLanguageDialog = true },
                        enabled = settings != null
                    )
                    SettingsToggleRow(
                        title = stringResource(R.string.sub_use_forced_subtitles),
                        subtitle = stringResource(R.string.sub_use_forced_subtitles_desc),
                        checked = settings?.subtitleStyle?.useForcedSubtitles == true,
                        onToggle = {
                            val current = settings ?: return@SettingsToggleRow
                            coroutineScope.launch { viewModel.setUseForcedSubtitles(!current.subtitleStyle.useForcedSubtitles) }
                        },
                        enabled = settings != null
                    )
                    SettingsActionRow(
                        title = stringResource(R.string.essential_audio_language),
                        subtitle = stringResource(R.string.essential_audio_language_subtitle),
                        value = settings?.let { audioLanguageLabel(it.preferredAudioLanguage) },
                        onClick = { showAudioLanguageDialog = true },
                        enabled = settings != null
                    )
                }
            }
        }
        SettingsVerticalScrollIndicators(state = listState)
    }

    if (showSubtitleLanguageDialog && settings != null) {
        LanguageSelectionDialog(
            title = stringResource(R.string.essential_subtitle_language),
            selectedLanguage = when {
                settings.subtitleStyle.preferredLanguage == "none" -> null
                settings.subtitleStyle.isPreferredLanguageSystemDefault -> SubtitleLanguageOption.DEVICE
                else -> settings.subtitleStyle.preferredLanguage
            },
            showNoneOption = true,
            extraOptions = listOf(SubtitleLanguageOption.DEVICE to stringResource(R.string.appearance_language_system)),
            onLanguageSelected = { language ->
                coroutineScope.launch { viewModel.setSubtitlePreferredLanguage(language ?: "none") }
                showSubtitleLanguageDialog = false
            },
            onDismiss = { showSubtitleLanguageDialog = false }
        )
    }
    if (showAudioLanguageDialog && settings != null) {
        LanguageSelectionDialog(
            title = stringResource(R.string.essential_audio_language),
            selectedLanguage = settings.preferredAudioLanguage,
            showNoneOption = false,
            extraOptions = listOf(
                AudioLanguageOption.DEFAULT to stringResource(R.string.audio_lang_media_default),
                AudioLanguageOption.DEVICE to stringResource(R.string.audio_lang_device),
                AudioLanguageOption.ORIGINAL to stringResource(R.string.audio_lang_original)
            ),
            onLanguageSelected = { language ->
                if (language != null) {
                    coroutineScope.launch { viewModel.setPreferredAudioLanguage(language) }
                }
                showAudioLanguageDialog = false
            },
            onDismiss = { showAudioLanguageDialog = false }
        )
    }
    if (showFrameRateDialog && settings != null) {
        FrameRateMatchingDialog(
            selectedMode = settings.frameRateMatchingMode,
            onModeSelected = { mode ->
                coroutineScope.launch { viewModel.setFrameRateMatchingMode(mode) }
                showFrameRateDialog = false
            },
            onDismiss = { showFrameRateDialog = false }
        )
    }
}
