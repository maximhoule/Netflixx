package com.maxim.marquee

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.annotation.OptIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.material3.darkColorScheme
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.PlayerView
import androidx.media3.ui.SubtitleView
import com.maxim.marquee.data.LocalProgress
import com.maxim.marquee.data.Repo
import com.maxim.marquee.data.Store
import com.maxim.marquee.data.StreamItem
import com.maxim.marquee.data.SubTrack
import com.maxim.marquee.data.USER_AGENT
import com.maxim.marquee.data.Video
import com.maxim.marquee.data.looksLikeError
import com.maxim.marquee.ui.ChannelRef
import com.maxim.marquee.ui.EpisodeRef
import com.maxim.marquee.ui.Panel
import com.maxim.marquee.ui.SourceRef
import com.maxim.marquee.ui.PlayerHost
import com.maxim.marquee.ui.PlayerScreen
import com.maxim.marquee.ui.PlayerUiState
import com.maxim.marquee.ui.audioCodec
import com.maxim.marquee.ui.channels
import com.maxim.marquee.ui.formatTime
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs

@OptIn(UnstableApi::class)
class PlayerActivity : ComponentActivity(), PlayerHost {

    companion object {
        fun intent(
            ctx: Context,
            req: PlayReq,
            s: StreamItem,
            subs: List<SubTrack>,
            startMs: Long,
            next: Video?,
            episodes: List<Video>,
            autoChain: Int,
        ): Intent {
            val headers = JSONObject().apply { s.headers.forEach { (k, v) -> put(k, v) } }
            val subArr = JSONArray().apply {
                subs.forEach { put(JSONObject().put("url", it.url).put("lang", it.lang).put("label", it.label)) }
            }
            val eps = JSONArray().apply {
                episodes.forEach { put(JSONObject().put("id", it.id).put("label", it.label).put("title", it.title)) }
            }
            return Intent(ctx, PlayerActivity::class.java)
                .putExtra("url", s.url)
                .putExtra("streamName", s.name.replace('\n', ' '))
                .putExtra("headers", headers.toString())
                .putExtra("subs", subArr.toString())
                .putExtra("start", startMs)
                .putExtra("type", req.type)
                .putExtra("metaId", req.metaId)
                .putExtra("videoId", req.videoId)
                .putExtra("name", req.name)
                .putExtra("poster", req.poster)
                .putExtra("episode", req.episode)
                .putExtra("nextId", next?.id)
                .putExtra("nextLabel", next?.label)
                .putExtra("nextTitle", next?.title)
                .putExtra("episodes", eps.toString())
                .putExtra("autoChain", autoChain)
                .putExtra("embyId", s.embyId)
        }
    }

    private lateinit var player: ExoPlayer
    private lateinit var playerView: PlayerView
    private var secondPlayer: ExoPlayer? = null
    private var secondPlayerView: PlayerView? = null
    private var secondChannel: ChannelRef? = null
    private var multiviewJob: Job? = null
    private var channelJob: Job? = null
    private val ui = PlayerUiState()
    private var altStreams: List<StreamItem> = emptyList()
    private var altStreamIndex = 0
    private var currentChannel: ChannelRef? = null
    private var sleepDeadlineMs = 0L

    private lateinit var url: String
    private var streamName = ""
    private var subs: List<SubTrack> = emptyList()
    private lateinit var type: String
    private lateinit var metaId: String
    private lateinit var videoId: String
    private var name = ""
    private var poster: String? = null
    private var autoChain = 0
    private var embyId: String? = null

    override val title: String get() = name
    override var episode: String? = null
    override var next: EpisodeRef? by androidx.compose.runtime.mutableStateOf<EpisodeRef?>(null)
    /** Up next if this file turns out to hold every part of a split story (e.g. "Money (1)" + "(2)"). */
    private var groupNext: EpisodeRef? = null
    private var groupNextKnown = false
    private var partLenMs = 0L
    private var groupParts = 1
    /** This file was found to hold the whole story, not just the part asked for. */
    private var merged = false
    /** Which part of a multi-episode file this is (0-based), of how many. */
    private var part = 0
    private var parts = 1
    /** The show's usual episode length, to recognise a different cut of the episode. */
    private var runtimeMs = 0L
    /** Timings came from your server for this exact file (not community data for some release). */
    private var segmentsExact = false
    /** Timings as fetched; [segments] is them lined up with this file. */
    private var segmentsRaw: Repo.Segments? = null
    private var segmentsFitFor: Any? = null
    override var episodes: List<EpisodeRef> = emptyList()
    override val currentVideoId: String get() = videoId

    private var outcome = "exit"
    private var outcomeVideo: String? = null
    private var outcomeAuto = false
    private var netRetries = 0
    private var partSeek: Float? = null
    private var stableJob: Job? = null
    private var forceHls = false
    private var started = false
    private var consumedKey = -1
    private var finishing = false
    private var lastInput = System.currentTimeMillis()
    private var userInteracted = false

    private var segments: Repo.Segments? = null
    private var thumbs: com.maxim.marquee.data.SeekThumbnails? = null
    private var thumbJob: Job? = null
    /** HTTP status of the failure that ended playback (401/403 = the service refused). */
    private var httpCode = 0
    private var autoSkipped = HashSet<Long>()
    /** Intro / recap segments (by start) already skipped, by the button or by hand: no button again. */
    private val handled = HashSet<Long>()
    private var nextDismissed = false
    private var countdownAt = 0L
    private var frameRateApplied = false
    private var flashJob: Job? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        url = intent.getStringExtra("url") ?: return finish()
        streamName = intent.getStringExtra("streamName") ?: ""
        type = intent.getStringExtra("type") ?: "movie"
        metaId = intent.getStringExtra("metaId") ?: ""
        videoId = intent.getStringExtra("videoId") ?: metaId
        name = intent.getStringExtra("name") ?: ""
        poster = intent.getStringExtra("poster")
        episode = intent.getStringExtra("episode")
        autoChain = intent.getIntExtra("autoChain", 0)
        embyId = intent.getStringExtra("embyId")
        intent.getStringExtra("nextId")?.let { id ->
            next = EpisodeRef(id, intent.getStringExtra("nextLabel") ?: "", intent.getStringExtra("nextTitle") ?: "")
        }
        episodes = runCatching {
            val a = JSONArray(intent.getStringExtra("episodes") ?: "[]")
            (0 until a.length()).map { i ->
                val o = a.getJSONObject(i)
                EpisodeRef(o.getString("id"), o.optString("label", ""), o.optString("title", ""))
            }
        }.getOrDefault(emptyList())
        val start = intent.getLongExtra("start", 0)
        // Part 2 of a double-episode file, starting fresh: jump to its half once the length is known.
        part = intent.getIntExtra("part", 0)
        parts = intent.getIntExtra("parts", 1)
        runtimeMs = intent.getLongExtra("runtime", 0)
        if (start <= 0 && part > 0 && parts > 1) partSeek = part.toFloat() / parts
        partLenMs = intent.getLongExtra("partLen", 0)
        groupParts = intent.getIntExtra("groupParts", 1)
        groupNextKnown = intent.hasExtra("groupNextKnown")
        intent.getStringExtra("groupNextId")?.let { id ->
            groupNext = EpisodeRef(id, intent.getStringExtra("groupNextLabel") ?: "", intent.getStringExtra("groupNextTitle") ?: "")
        }

        val headers = mutableMapOf<String, String>()
        runCatching {
            val o = JSONObject(intent.getStringExtra("headers") ?: "{}")
            o.keys().forEach { k -> headers[k] = o.getString(k) }
        }
        subs = runCatching {
            val a = JSONArray(intent.getStringExtra("subs") ?: "[]")
            (0 until a.length()).map { i ->
                val o = a.getJSONObject(i)
                SubTrack(o.getString("url"), o.optString("lang", "und"), o.optString("label", "Subtitles"))
            }
        }.getOrDefault(emptyList())

        userAgent = headers.remove("User-Agent") ?: USER_AGENT
        httpHeaders = headers

        // This show's own audio / subtitle choices win over the general ones.
        val sp = if (type == "series" && metaId.isNotEmpty()) Store.showPrefs(metaId) else null
        prefAudio = sp?.audioLang ?: Store.audioLang
        prefSubLang = sp?.subLang ?: Store.subLang
        prefSubsOn = sp?.subsOn ?: Store.subsOn
        nightMode.enabled = Store.nightMode
        ui.nightMode = Store.nightMode
        dialogueGain.dialogueBoost = Store.dialogueBoost
        dialogueGain.gainDb = Store.volumeGainDb
        ui.dialogueBoost = Store.dialogueBoost
        ui.volumeGainDb = Store.volumeGainDb
        ui.spoilerFree = Store.spoilerFreeSports

        altStreamIndex = intent.getIntExtra("sourceIndex", 0)
        altStreams = runCatching {
            val a = JSONArray(intent.getStringExtra("sources") ?: "[]")
            (0 until a.length()).mapNotNull { i ->
                val o = a.getJSONObject(i)
                val u = o.optString("url", "")
                if (u.isBlank()) return@mapNotNull null
                val hdrs = mutableMapOf<String, String>()
                o.optJSONObject("headers")?.let { ho -> ho.keys().forEach { k -> hdrs[k] = ho.optString(k, "") } }
                StreamItem(
                    name = o.optString("name", "Source ${i + 1}"),
                    title = o.optString("title", ""),
                    url = u,
                    headers = hdrs,
                    subtitles = emptyList(),
                    embyId = o.optString("embyId").takeIf { it.isNotBlank() },
                    fileName = o.optString("fileName").takeIf { it.isNotBlank() },
                )
            }
        }.getOrDefault(emptyList())
        ui.sourceIndex = altStreamIndex
        ui.sources = altStreams.mapIndexed { idx, st ->
            val badges = st.quality.badges.take(4).joinToString(" · ")
            val top = st.name.replace('\n', ' ').trim().ifBlank { "Source ${idx + 1}" }
            val sub = listOf(badges, st.title.lineSequence().firstOrNull()?.trim().orEmpty()).filter { it.isNotBlank() }.joinToString(" — ")
            SourceRef(idx, top, sub)
        }

        ui.channels = runCatching {
            val a = JSONArray(intent.getStringExtra("channels") ?: "[]")
            (0 until a.length()).map { i ->
                val o = a.getJSONObject(i)
                ChannelRef(o.optString("type", "tv"), o.getString("id"), o.optString("name", ""), o.optString("row", ""))
            }
        }.getOrDefault(emptyList())
        if (Repo.isLiveType(type)) {
            currentChannel = ChannelRef(type, metaId, name)
            runCatching {
                val prev = Store.lastLiveGameJson?.let { JSONObject(it) }
                val prevId = prev?.optString("metaId", "") ?: ""
                if (prevId.isNotBlank() && prevId != metaId) {
                    ui.lastChannel = ChannelRef(prev!!.optString("type", "tv"), prevId, prev.optString("name", "Last game"))
                }
            }
            saveLastLiveGame(type, metaId, videoId, name, poster)
        }

        playerView = PlayerView(this).apply {
            useController = false
            setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)
            setBackgroundColor(Color.BLACK)
            keepScreenOn = true
        }
        secondPlayerView = PlayerView(this).apply {
            useController = false
            setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)
            setBackgroundColor(Color.BLACK)
            keepScreenOn = true
        }
        applySubtitleStyle()

        player = buildPlayer()
        playerView.player = player
        if (start > 0) player.setMediaItem(mediaItem(), start) else player.setMediaItem(mediaItem())
        player.prepare()
        player.playWhenReady = true

        setContent {
            MaterialTheme(colorScheme = darkColorScheme(), typography = com.maxim.marquee.ui.AppTypography) {
                androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.fillMaxSize()) {
                    PlayerScreen(this@PlayerActivity, ui, playerView, secondPlayerView)
                    PerfOverlay(androidx.compose.ui.Modifier.align(androidx.compose.ui.Alignment.TopEnd))
                }
            }
        }

        // Skip intro: your server's own markers for this file first (exact), else community timings.
        if (type == "series") lifecycleScope.launch {
            val exact = embyId?.let { runCatching { com.maxim.marquee.data.Emby.markers(it) }.getOrNull() }
            segmentsExact = exact != null
            segmentsRaw = exact ?: Repo.segments(videoId)
        }
        // Preview pictures while skipping: only your server's ready-made ones (Emby / Jellyfin).
        embyId?.let { id -> lifecycleScope.launch { thumbs = com.maxim.marquee.data.Emby.seekThumbnails(id) } }
        // Chapter names (your server's copies), shown on the seek bar.
        embyId?.let { id -> lifecycleScope.launch { ui.chapters = runCatching { com.maxim.marquee.data.Emby.chapters(id) }.getOrDefault(emptyList()) } }

        lifecycleScope.launch { ticker() }
        lifecycleScope.launch {
            var n = 0
            while (isActive) {
                delay(15_000)
                n++
                saveProgress(sync = n % 4 == 0)
            }
        }
    }

    private fun mediaItem(): MediaItem {
        val lowerUrl = url.lowercase()
        val mime = when {
            forceHls || lowerUrl.contains(".m3u8") || lowerUrl.contains("m3u8") -> MimeTypes.APPLICATION_M3U8
            lowerUrl.contains(".mpd") -> MimeTypes.APPLICATION_MPD
            else -> null
        }
        return MediaItem.Builder()
            .setUri(url)
            .apply { if (mime != null) setMimeType(mime) }
            .setMediaMetadata(MediaMetadata.Builder().setTitle(name).build())
            .build()
    }

    // ---------------------------------------------------------------- building the player

    private var userAgent = USER_AGENT
    private var httpHeaders: Map<String, String> = emptyMap()
    private var prefAudio: String? = null
    private var prefSubLang = ""
    private var prefSubsOn = false
    private val nightMode = NightModeProcessor()
    private val dialogueGain = DialogueGainProcessor()
    private val audioDelay = AudioDelayProcessor()
    private val downmix = StereoDownmixProcessor().apply { enabled = Store.stereoDownmix }
    /** Set after the TV/soundbar refused Dolby/DTS passthrough: decode audio in the app instead. */
    private var forcePcm = false
    private var forceSoftwareVideo = false
    private var passthroughActive = false
    private var audioOutEncoding = C.ENCODING_INVALID
    private var audioOutChannels = 0

    /**
     * The player, set up for the best picture and sound this box can give: hardware video
     * decoding with software fallback, FFmpeg for DTS / TrueHD / anything the chip can't decode,
     * Dolby/DTS passthrough when the TV or soundbar supports it, and a deep, memory-aware buffer.
     */
    private fun buildPlayer(keep: androidx.media3.common.TrackSelectionParameters? = null): ExoPlayer {
        val client = com.maxim.marquee.data.Http.client.newBuilder()
            .cache(null)
            .connectTimeout(15, java.util.concurrent.TimeUnit.SECONDS)
            .readTimeout(30, java.util.concurrent.TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
        val http = androidx.media3.datasource.okhttp.OkHttpDataSource.Factory(client)
            .setUserAgent(userAgent)
            .setDefaultRequestProperties(httpHeaders)

        // Night mode, dialogue boost, volume gain and audio lip-sync need decoded PCM sound.
        val needsAudioDsp = Store.nightMode || Store.dialogueBoost > 0 || Store.volumeGainDb > 0 || ui.audioDelayMs > 0
        val passthrough = Store.passthrough && !forcePcm && !needsAudioDsp
        val renderers = object : DefaultRenderersFactory(this) {
            override fun buildAudioSink(
                context: Context,
                enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean,
            ): androidx.media3.exoplayer.audio.AudioSink {
                @Suppress("DEPRECATION")
                val b = if (passthrough && Store.convertDts) {
                    // Pass through only Dolby Digital / Dolby Digital Plus (which every TV plays);
                    // DTS and TrueHD are decoded here so they can't come out silent.
                    val caps = androidx.media3.exoplayer.audio.AudioCapabilities.getCapabilities(context)
                    val keep = intArrayOf(C.ENCODING_AC3, C.ENCODING_E_AC3, C.ENCODING_E_AC3_JOC, C.ENCODING_AC4)
                        .filter { caps.supportsEncoding(it) }
                    androidx.media3.exoplayer.audio.DefaultAudioSink.Builder().setAudioCapabilities(
                        androidx.media3.exoplayer.audio.AudioCapabilities(
                            (listOf(C.ENCODING_PCM_16BIT) + keep).toIntArray(),
                            caps.maxChannelCount,
                        ),
                    )
                } else if (passthrough) {
                    androidx.media3.exoplayer.audio.DefaultAudioSink.Builder(context)
                } else {
                    // Without a context the sink assumes no passthrough support: everything is decoded here.
                    androidx.media3.exoplayer.audio.DefaultAudioSink.Builder()
                }
                return b.setEnableFloatOutput(false)
                    .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                    .setAudioProcessors(arrayOf(downmix, dialogueGain, nightMode, audioDelay))
                    .build()
            }
        }
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
            // TV boxes often ship a DTS / TrueHD decoder that "works" but only outputs silence
            // (no licence): those are always skipped, so the app's own FFmpeg decoder handles them
            // whenever they aren't passed through to a receiver.
            .setMediaCodecSelector { mime, secure, tunneling ->
                val m = mime.lowercase()
                if (m.startsWith("audio/vnd.dts") || m == "audio/true-hd" || m == "audio/mlp") {
                    emptyList()
                } else {
                    val infos = androidx.media3.exoplayer.mediacodec.MediaCodecSelector.DEFAULT.getDecoderInfos(mime, secure, tunneling)
                    if (forceSoftwareVideo && m.startsWith("video/")) {
                        val sw = infos.filter { it.softwareOnly }
                        if (sw.isNotEmpty()) sw else infos
                    } else infos
                }
            }
            .setEnableDecoderFallback(true)

        val trackSelector = DefaultTrackSelector(this)
        if (keep == null) {
            val b = trackSelector.buildUponParameters()
                .setPreferredAudioLanguage(prefAudio)
                .setExceedRendererCapabilitiesIfNecessary(true)
                .setTunnelingEnabled(Store.tunneledPlayback && !needsAudioDsp && !forceSoftwareVideo)
            if (prefSubsOn) {
                b.setPreferredTextLanguage(prefSubLang.ifBlank { null })
            } else {
                forcedOnly(b)
            }
            trackSelector.setParameters(b)
        }

        // Buffer by memory, not just time: a 4K remux at 80 Mbps fills 100 MB in 10 s.
        val heap = Runtime.getRuntime().maxMemory()
        val bytes = (heap * 0.35).toLong().coerceIn(32L shl 20, 300L shl 20).toInt()
        val isLiveType = Repo.isLiveType(type)
        val loadControl = if (isLiveType) {
            // Live TV / sports: tighter buffer so channels start fast and stay close to the live edge.
            DefaultLoadControl.Builder()
                .setBufferDurationsMs(12_000, 30_000, 1_000, 2_500)
                .setTargetBufferBytes(bytes.coerceAtMost(64 shl 20))
                .setPrioritizeTimeOverSizeThresholds(true)
                .setBackBuffer(15_000, true)
                .build()
        } else {
            DefaultLoadControl.Builder()
                // After a stall, wait for 8 s of video (not 4): fewer stop-starts on a slow patch.
                .setBufferDurationsMs(50_000, 180_000, 1_500, 8_000)
                .setTargetBufferBytes(bytes)
                .setPrioritizeTimeOverSizeThresholds(false)
                // Keep the last 30 s so "back 10 s" is instant instead of re-downloading.
                .setBackBuffer(30_000, true)
                .build()
        }

        val extractors = androidx.media3.extractor.DefaultExtractorsFactory()
            // Seeking in MP3 / AAC / AMR files that have no index.
            .setConstantBitrateSeekingEnabled(true)
            .setConstantBitrateSeekingAlwaysEnabled(true)
            // DTS tracks in Blu-ray rips (.m2ts / .ts).
            .setTsExtractorFlags(androidx.media3.extractor.ts.DefaultTsPayloadReaderFactory.FLAG_ENABLE_HDMV_DTS_AUDIO_STREAMS)
        val sources = DefaultMediaSourceFactory(DefaultDataSource.Factory(this, http), extractors)
            .setLoadErrorHandlingPolicy(androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy(6))

        val p = ExoPlayer.Builder(this, renderers)
            // Shared meter: its reading of your connection speed is kept for picking sources.
            .setBandwidthMeter(androidx.media3.exoplayer.upstream.DefaultBandwidthMeter.getSingletonInstance(this))
            .setTrackSelector(trackSelector)
            .setLoadControl(loadControl)
            .setMediaSourceFactory(sources)
            .setSeekBackIncrementMs(10_000)
            .setSeekForwardIncrementMs(10_000)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
        p.setAudioAttributes(
            androidx.media3.common.AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(),
            true,
        )
        if (keep != null) p.trackSelectionParameters = keep
        p.addListener(listener)
        p.addAnalyticsListener(analytics)
        return p
    }

    /** Subtitles "off", Netflix-style: still shows forced subtitles (foreign-language bits) for your audio language. */
    private fun forcedOnly(b: androidx.media3.common.TrackSelectionParameters.Builder) {
        b.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
            .clearOverridesOfType(C.TRACK_TYPE_TEXT)
            .setPreferredTextLanguage(null)
            .setIgnoredTextSelectionFlags(C.SELECTION_FLAG_DEFAULT)
    }

    /** Recreates the player with new audio settings and carries on from the same spot. */
    private fun rebuildPlayer() {
        if (!::player.isInitialized || finishing) return
        val pos = player.currentPosition
        val wasLive = player.isCurrentMediaItemLive || Repo.isLiveType(type)
        val play = player.playWhenReady
        val params = player.trackSelectionParameters
        player.removeListener(listener)
        player.release()
        player = buildPlayer(params)
        playerView.player = player
        if (wasLive || pos <= 0) player.setMediaItem(mediaItem()) else player.setMediaItem(mediaItem(), pos)
        player.prepare()
        player.playWhenReady = play
    }

    private val analytics = object : androidx.media3.exoplayer.analytics.AnalyticsListener {
        override fun onAudioTrackInitialized(
            eventTime: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime,
            audioTrackConfig: androidx.media3.exoplayer.audio.AudioSink.AudioTrackConfig,
        ) {
            audioOutEncoding = audioTrackConfig.encoding
            audioOutChannels = Integer.bitCount(audioTrackConfig.channelConfig)
            passthroughActive = !androidx.media3.common.util.Util.isEncodingLinearPcm(audioTrackConfig.encoding)
        }
    }

    private val listener = object : Player.Listener {
        override fun onPlaybackStateChanged(state: Int) {
            ui.buffering = state == Player.STATE_BUFFERING || (state == Player.STATE_IDLE && !started)
            // Stalls mid-playback (not the ones right after a skip you made).
            if (state == Player.STATE_BUFFERING && started && System.currentTimeMillis() - lastSeekAt > 3_000) {
                stalls++
                onStall()
            }
            if (state == Player.STATE_READY) {
                // Part 1 of a split story, but the file is long enough to hold every part:
                // up next is whatever comes after the whole story.
                if (!merged && groupNextKnown && groupParts > 1 && partLenMs > 0) {
                    val d = player.duration
                    if (d > 0 && d != C.TIME_UNSET && d >= partLenMs * 1.6) {
                        merged = true
                        next = groupNext
                    }
                }
                partSeek?.let { f ->
                    val d = player.duration
                    if (d > 0 && d != C.TIME_UNSET) {
                        partSeek = null
                        lastSeekAt = System.currentTimeMillis()
                        player.seekTo((d * f).toLong())
                    }
                }
                started = true
                // Playing smoothly again: the next network drop gets the full set of reconnects.
                stableJob?.cancel()
                stableJob = lifecycleScope.launch { delay(60_000); netRetries = 0 }
            }
            if (state == Player.STATE_ENDED) onEnded()
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            ui.playing = isPlaying
            if (!finishing) scrobble(if (isPlaying) "start" else "pause")
        }

        override fun onTracksChanged(tracks: Tracks) {
            ui.tracks = tracks
            matchFrameRate()
            if (tracks.groups.isEmpty()) return
            // A video or audio format this box can't decode would give a black picture or silence:
            // treat it as a failed source so the next one is tried.
            if (!started) {
                fun unplayable(kind: Int): Boolean {
                    val groups = tracks.groups.filter { it.type == kind }
                    return groups.isNotEmpty() && groups.none { g -> (0 until g.length).any { g.isTrackSupported(it, true) } }
                }
                when {
                    unplayable(C.TRACK_TYPE_VIDEO) -> { failReason = "video"; outcome = "error"; finish(); return }
                    unplayable(C.TRACK_TYPE_AUDIO) -> { failReason = "audio"; outcome = "error"; finish(); return }
                }
            }
            autoPickSubtitles(tracks)
        }

        override fun onPlayerError(error: PlaybackException) {
            val pos = player.currentPosition
            val live = player.isCurrentMediaItemLive || Repo.isLiveType(type)
            val code = error.errorCode
            var cause: Throwable? = error
            while (cause != null && cause !is androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException) cause = cause.cause
            val status = (cause as? androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException)?.responseCode ?: 0
            val permanentHttp = status == 401 || status == 402 || status == 403 || status == 404 || status == 410
            when {
                // Live stream fell behind the window: jump back to the live edge.
                code == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW -> {
                    player.seekToDefaultPosition(); player.prepare(); player.play()
                    return
                }
                // The TV/soundbar refused the Dolby/DTS stream: decode it here instead and carry on.
                code in 5001..5004 && !forcePcm -> {
                    forcePcm = true
                    flash("Switched to decoded audio")
                    lifecycleScope.launch { rebuildPlayer() }
                    return
                }
                // Unrecognised container: many IPTV/live links are HLS without ".m3u8" in the URL.
                !started && code == PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED && !forceHls -> {
                    forceHls = true
                    player.setMediaItem(mediaItem())
                    player.prepare(); player.play()
                    return
                }
                // Network hiccup mid-show: reconnect from the same spot (or live edge for live channels).
                // Skip retries on permanent HTTP errors (expired link / access denied) so failover is instant.
                started && code in 2000..2999 && !permanentHttp && netRetries < 6 -> {
                    netRetries++
                    flash("Reconnecting…")
                    lifecycleScope.launch {
                        if (!com.maxim.marquee.data.Net.online(this@PlayerActivity)) {
                            flash("Connection lost · waiting for the network…")
                            waitForNetwork(120_000)
                        } else {
                            delay(700L * netRetries)
                        }
                        if (finishing) return@launch
                        if (live) player.seekToDefaultPosition() else player.seekTo(pos)
                        player.prepare()
                        player.play()
                    }
                    return
                }
            }
            // Unrecoverable: let the app switch to the next source (it resumes at the same spot).
            httpCode = status
            if (code in 4000..4999) failReason = "decoder"
            outcome = "error"
            finish()
        }
    }

    /** Suspends until the TV has internet again (or [timeoutMs] passes). */
    private suspend fun waitForNetwork(timeoutMs: Long) {
        if (com.maxim.marquee.data.Net.online(this)) return
        val back = kotlinx.coroutines.CompletableDeferred<Unit>()
        val stop = com.maxim.marquee.data.Net.watch(this) { up -> if (up) back.complete(Unit) }
        try {
            kotlinx.coroutines.withTimeoutOrNull(timeoutMs) { back.await() }
            delay(1_500) // let the connection settle (DHCP, DNS) before asking again
        } finally {
            stop()
        }
    }

    /** Why playback gave up: "video" / "audio" (format not supported) or "decoder". */
    private var failReason: String? = null

    // ---------------------------------------------------------------- addon subtitles (drawn by the app)

    override val externalSubs: List<SubTrack> get() = subs
    private var extCues: List<com.maxim.marquee.data.Subtitles.Cue>? = null
    private var extJob: Job? = null
    private var autoSubsDone = false

    /**
     * Subtitles on: if the video has its own track in your language the player picks it; otherwise
     * the best matching addon subtitle is loaded automatically.
     */
    private fun autoPickSubtitles(tracks: Tracks) {
        if (autoSubsDone) return
        autoSubsDone = true
        if (!prefSubsOn || subs.isEmpty()) return
        val want = Store.normLang(prefSubLang.ifBlank { "eng" })
        val embedded = tracks.groups.any { g ->
            g.type == C.TRACK_TYPE_TEXT && (0 until g.length).any { i ->
                g.getTrackFormat(i).language?.let { Store.normLang(it) == want } == true &&
                    g.getTrackFormat(i).selectionFlags and C.SELECTION_FLAG_FORCED == 0
            }
        }
        if (embedded) return
        val i = subs.indexOfFirst { Store.normLang(it.lang) == want }.takeIf { it >= 0 } ?: return
        loadExternal(i, remember = false)
    }

    override fun selectExternal(index: Int) = loadExternal(index, remember = true)

    private fun loadExternal(index: Int, remember: Boolean) {
        val st = subs.getOrNull(index) ?: return
        extJob?.cancel()
        extCues = null
        ui.extText = null
        ui.extIndex = index
        // The player's own subtitles off while an addon subtitle is showing.
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .clearOverridesOfType(C.TRACK_TYPE_TEXT).setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).build()
        if (remember) rememberSubs(true, st.lang)
        extJob = lifecycleScope.launch {
            val cues = com.maxim.marquee.data.Subtitles.load(st.url)
            if (cues == null) {
                flash("Couldn't load those subtitles")
                if (ui.extIndex == index) ui.extIndex = -1
                return@launch
            }
            extCues = cues
            // Draw them in step with the video (finer than the 250 ms control ticker).
            while (isActive && ui.extIndex == index) {
                val c = com.maxim.marquee.data.Subtitles.at(cues, player.currentPosition - ui.subDelay)
                val t = c?.text
                if (t != ui.extText) ui.extText = t
                delay(50)
            }
        }
    }

    private fun clearExternal() {
        extJob?.cancel()
        extCues = null
        ui.extIndex = -1
        ui.extText = null
    }

    override fun shiftSubtitles(deltaMs: Long) {
        ui.subDelay = if (deltaMs == 0L) 0 else ui.subDelay + deltaMs
        val s = ui.subDelay / 1000.0
        flash(if (ui.subDelay == 0L) "Subtitle timing reset" else "Subtitles " + (if (s > 0) "+" else "") + String.format(java.util.Locale.US, "%.1f s", s))
    }

    private fun rememberSubs(on: Boolean, lang: String?) {
        Store.subsOn = on
        lang?.takeIf { it != "und" }?.let { Store.subLang = it }
        if (type == "series" && metaId.isNotEmpty()) Store.saveShowPrefs(metaId, subLang = lang?.takeIf { it != "und" }, subsOn = on)
    }

    // ---------------------------------------------------------------- night mode

    override fun setNightMode(on: Boolean) {
        Store.nightMode = on
        nightMode.enabled = on
        ui.nightMode = on
        flash(if (on) "Night mode on" else "Night mode off")
        // Passthrough sends the sound out untouched, so night mode needs the player to decode it.
        if (on && passthroughActive) rebuildPlayer()
    }

    // ---------------------------------------------------------------- ticker: progress, skip, next

    private suspend fun ticker() {
        var lastSecond = 0L
        while (true) {
            delay(250)
            if (!::player.isInitialized) continue
            val pos = player.currentPosition
            val dur = player.duration.takeIf { it > 0 && it != C.TIME_UNSET } ?: 0L
            ui.position = seekTarget ?: pos
            ui.duration = dur
            ui.live = player.isCurrentMediaItemLive || Repo.isLiveType(type)
            ui.behindLive = player.isCurrentMediaItemLive && player.currentLiveOffset.let { it != C.TIME_UNSET && it > 15_000L }
            ui.buffered = player.bufferedPosition
            val now = System.currentTimeMillis()
            if (sleepDeadlineMs > 0L) {
                val rem = ((sleepDeadlineMs - now) / 1000L).toInt().coerceAtLeast(0)
                ui.sleepTimerSec = rem
                if (rem == 0) {
                    sleepDeadlineMs = 0L
                    player.pause()
                    outcome = "exit"
                    finish()
                    return
                }
            }

            deepBufferTick()

            // Skip intro / recap: community timings are lined up with this file once its length is known.
            val raw = segmentsRaw
            val fitFor = if (raw == null || dur <= 0) null else listOf(System.identityHashCode(raw), merged)
            if (raw != null && fitFor != null && fitFor != segmentsFitFor) {
                segments = fitSegments(raw, dur)
                segmentsFitFor = fitFor
            }
            val seg = segments
            // Intro, recap and credits as shaded stretches on the seek bar, chapters as ticks.
            if (dur > 0) {
                val m = listOfNotNull(seg?.recap, seg?.intro, seg?.outro?.takeIf { it.startMs < dur && it.startMs >= dur / 2 })
                    .map { s -> (s.startMs.toFloat() / dur).coerceIn(0f, 1f) to (minOf(s.endMs, dur).toFloat() / dur).coerceIn(0f, 1f) }
                if (m != ui.marks) ui.marks = m
            }
            val segs = listOfNotNull(
                seg?.intro?.let { "Skip Intro" to it },
                seg?.recap?.let { "Skip Recap" to it },
            ).filter { (_, s) -> dur <= 0 || s.endMs < dur } // timings past the end belong to another cut
            // A segment you've already moved through yourself (skipped by hand) stays quiet.
            val hit = segs.firstOrNull { (_, s) -> s.startMs !in handled && pos >= s.startMs && pos < s.endMs - 1_500 }
            val active = hit?.let { (label, s) -> Triple(label, s.startMs, s.endMs) }
            // Only trusted timings skip by themselves; unsure ones just offer the button.
            if (active != null && Store.autoSkipIntro && hit.second.sure && autoSkipped.add(active.second)) {
                lastSeekAt = System.currentTimeMillis()
                player.seekTo(active.third)
                flash(active.first.replace("Skip", "Skipped"))
                ui.skip = null
            } else {
                ui.skip = active?.let { it.first to it.third }
            }

            // Next episode card at the credits
            val nx = next
            if (nx != null && dur > 10 * 60_000L) {
                // Credits timings come from another cut sometimes (a single episode's, for a file
                // that holds two): only believed when they're really near the end.
                val creditsAt = seg?.outro?.startMs?.takeIf { it < dur && it >= dur / 2 && dur - it <= maxOf(6 * 60_000L, dur / 5) }
                    ?: (dur - 40_000)
                if (ui.sleepEndOfEp) {
                    if (ui.nextCard) {
                        ui.nextCard = false
                        ui.countdown = -1
                    }
                } else if (pos >= creditsAt && !nextDismissed) {
                    if (!ui.nextCard) {
                        ui.nextCard = true
                        ui.stillWatching = Store.autoNext && autoChain >= 3 && !userInteracted
                        ui.countdown = if (!Store.autoNext || ui.stillWatching) -1 else 10
                        countdownAt = now
                    }
                } else if (pos < creditsAt - 5_000 && ui.nextCard) {
                    ui.nextCard = false
                }
                if (Store.autoNext && !ui.sleepEndOfEp && ui.nextCard && ui.countdown > 0 && ui.playing && now - countdownAt >= 1_000) {
                    countdownAt = now
                    ui.countdown -= 1
                    if (ui.countdown == 0) playNext(auto = true)
                }
            }

            // Auto-hide the controls after a few idle seconds
            // (quicker than before: out of the way 3.5 s after the last press)
            if (ui.controls && ui.panel == Panel.NONE && ui.playing && now - lastInput > 3_500) ui.controls = false

            if (now - lastSecond >= 1_000) {
                lastSecond = now
                if (ui.panel == Panel.INFO) ui.info = infoText()
                ui.badges = qualityBadges()
            }
        }
    }

    /**
     * Community timings are measured on one release of the episode. If this file is a different
     * cut (extended, "superfan", another region's edit: clearly another length) they would point
     * at the wrong scene, so they're dropped. In a file holding several episodes, a later part's
     * timings are moved to where that part starts, and the credits belong to the last part only.
     */
    private fun fitSegments(s: Repo.Segments, dur: Long): Repo.Segments? {
        if (segmentsExact) return s
        val inFile = when {
            parts > 1 -> parts
            merged -> groupParts
            else -> 1
        }
        if (runtimeMs > 0) {
            val per = dur / inFile
            val tolerance = maxOf(3 * 60_000L, runtimeMs * 15 / 100)
            if (kotlin.math.abs(per - runtimeMs) > tolerance) {
                android.util.Log.i("Marquee", "skip timings ignored: file is ${per / 60_000} min per episode, timings are for ~${runtimeMs / 60_000} min")
                return null
            }
        }
        val off = if (parts > 1 && part > 0) dur * part / parts else 0L
        fun shift(g: Repo.Segment?) = g?.let { it.copy(startMs = it.startMs + off, endMs = it.endMs + off) }
        return Repo.Segments(shift(s.intro), shift(s.recap), if (inFile > 1) null else s.outro)
    }

    private fun flash(text: String) {
        ui.seekFlash = text
        flashJob?.cancel()
        flashJob = lifecycleScope.launch {
            delay(1_200)
            ui.seekFlash = null
        }
    }

    private fun onEnded() {
        if (ui.sleepEndOfEp) {
            ui.sleepEndOfEp = false
            outcome = "ended"
            finish()
            return
        }
        if (next != null && Store.autoNext && !(autoChain >= 3 && !userInteracted)) {
            playNext(auto = true)
        } else {
            outcome = "ended"
            finish()
        }
    }

    // ---------------------------------------------------------------- remote control

    private fun showControls() {
        ui.controls = true
        lastInput = System.currentTimeMillis()
        ui.focusTick++
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (!::player.isInitialized) return super.dispatchKeyEvent(event)
        val code = event.keyCode
        val down = event.action == KeyEvent.ACTION_DOWN
        if (down) {
            lastInput = System.currentTimeMillis()
            userInteracted = true
        }
        if (!down && code == consumedKey) {
            consumedKey = -1
            return true
        }
        fun consume(): Boolean {
            consumedKey = code
            return true
        }
        if (down) {
            when (code) {
                KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> { togglePlay(); return consume() }
                KeyEvent.KEYCODE_MEDIA_PLAY -> { player.play(); return consume() }
                KeyEvent.KEYCODE_MEDIA_PAUSE -> { player.pause(); showControls(); return consume() }
                KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> { seekBy(30_000); return consume() }
                KeyEvent.KEYCODE_MEDIA_REWIND -> { seekBy(-30_000); return consume() }
                KeyEvent.KEYCODE_MEDIA_NEXT -> { if (next != null) playNext(false); return consume() }
                KeyEvent.KEYCODE_CHANNEL_UP -> { if (ui.channels.size > 1) { zapChannel(1); return consume() } }
                KeyEvent.KEYCODE_CHANNEL_DOWN -> { if (ui.channels.size > 1) { zapChannel(-1); return consume() } }
            }
        }

        // The "keeps stopping" card: the remote moves between its buttons; Back = keep this one.
        if (ui.tooHeavy != null) {
            if (down && code == KeyEvent.KEYCODE_BACK) {
                keepHeavy()
                return consume()
            }
            return super.dispatchKeyEvent(event)
        }

        // An open panel: Back closes it, everything else navigates the panel.
        if (ui.panel != Panel.NONE) {
            if (down && code == KeyEvent.KEYCODE_BACK) {
                ui.panel = Panel.NONE
                showControls()
                return consume()
            }
            return super.dispatchKeyEvent(event)
        }

        if (ui.controls) {
            if (down && code == KeyEvent.KEYCODE_BACK) {
                ui.controls = false
                return consume()
            }
            return super.dispatchKeyEvent(event)
        }

        // Controls hidden.
        if (ui.nextCard) {
            if (down && code == KeyEvent.KEYCODE_BACK) {
                dismissNext()
                return consume()
            }
            if (code == KeyEvent.KEYCODE_DPAD_UP) {
                if (down) showControls()
                return consume()
            }
            return super.dispatchKeyEvent(event)
        }
        if (down) {
            when (code) {
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                    if (ui.skip != null) skip() else {
                        togglePlay()
                        showControls()
                    }
                    return consume()
                }
                KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> {
                    if (ui.multiviewTitle != null) {
                        setMultiviewFocus(if (code == KeyEvent.KEYCODE_DPAD_LEFT) 0 else 1)
                        return consume()
                    }
                    val r = event.repeatCount
                    val step = if (r < 3) 10_000L else if (r < 15) 30_000L else 60_000L
                    seekBy(if (code == KeyEvent.KEYCODE_DPAD_LEFT) -step else step)
                    return consume()
                }
                KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_MENU -> {
                    showControls()
                    return consume()
                }
            }
        }
        return super.dispatchKeyEvent(event)
    }

    // ---------------------------------------------------------------- PlayerHost

    override fun togglePlay() {
        if (player.isPlaying) player.pause() else {
            if (player.playbackState == Player.STATE_ENDED) player.seekTo(0)
            player.play()
        }
    }

    /** Where a burst of skip presses is heading; the player jumps there once you pause pressing. */
    private var seekTarget: Long? = null
    private var stalls = 0
    private var lastSeekAt = 0L
    /** When each recent stall happened (to spot a file heavier than the connection). */
    private val stallTimes = ArrayDeque<Long>()
    /** Waiting for this much buffered ahead (ms) before resuming, after repeated stalls; 0 = off. */
    private var deepBufferMs = 0L
    private var heavyAsked = false
    private var seekJob: kotlinx.coroutines.Job? = null

    override fun seekBy(ms: Long) {
        if (player.isCurrentMediaItemLive && !player.isCurrentMediaItemSeekable) return
        val dur = player.duration.takeIf { it > 0 && it != C.TIME_UNSET } ?: Long.MAX_VALUE
        val from = seekTarget ?: player.currentPosition
        val target = (from + ms).coerceIn(0, dur)
        // Fast-forwarding by hand into or through an intro/recap: you're skipping it yourself,
        // so no "Skip Intro" button (or automatic skip) for it afterwards.
        if (ms > 0) {
            listOfNotNull(segments?.intro, segments?.recap).forEach { sg ->
                if (target > sg.startMs && from < sg.endMs) handled += sg.startMs
            }
            if (ui.skip != null) ui.skip = null
        }
        // Several presses in a row add up and the player makes one jump at the end, to the
        // nearest keyframe: no decoding (and no picture/sound catching up) between presses.
        seekTarget = target
        ui.position = target
        if (!ui.controls) flash((if (ms < 0) "◀◀  " else "▶▶  ") + formatTime(target))
        showThumb(target)
        seekJob?.cancel()
        seekJob = lifecycleScope.launch {
            delay(300)
            val t = seekTarget ?: return@launch
            seekTarget = null
            lastSeekAt = System.currentTimeMillis()
            player.setSeekParameters(androidx.media3.exoplayer.SeekParameters.CLOSEST_SYNC)
            player.seekTo(t)
            player.setSeekParameters(androidx.media3.exoplayer.SeekParameters.DEFAULT)
        }
    }

    /** Preview picture of where you're seeking to, while you're seeking. */
    private fun showThumb(pos: Long) {
        val t = thumbs ?: return
        thumbJob?.cancel()
        thumbJob = lifecycleScope.launch {
            t.frame(pos)?.let { ui.thumb = it.asImageBitmap() }
            delay(1_400)
            ui.thumb = null
        }
    }

    override fun skip() {
        val s = ui.skip ?: return
        listOfNotNull(segments?.intro, segments?.recap).firstOrNull { it.endMs == s.second }?.let { handled += it.startMs }
        lastSeekAt = System.currentTimeMillis()
        player.seekTo(s.second)
        ui.skip = null
    }

    override fun playNext(auto: Boolean) {
        val n = next ?: return
        outcome = "next"
        outcomeVideo = n.id
        outcomeAuto = auto
        finish()
    }

    override fun dismissNext() {
        nextDismissed = true
        ui.nextCard = false
        ui.countdown = -1
    }

    override fun openEpisode(id: String) {
        outcome = "episode"
        outcomeVideo = id
        finish()
    }

    override fun openPanel(p: Panel) {
        ui.panel = p
        if (p == Panel.INFO) ui.info = infoText()
    }

    override fun selectAudio(group: Tracks.Group, index: Int) {
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, index))
            .build()
        group.getTrackFormat(index).language?.takeIf { it != "und" }?.let { lang ->
            Store.audioLang = lang
            if (type == "series" && metaId.isNotEmpty()) Store.saveShowPrefs(metaId, audioLang = lang)
        }
    }

    override fun selectSubtitle(group: Tracks.Group?, index: Int) {
        clearExternal()
        val b = player.trackSelectionParameters.buildUpon()
        if (group == null) {
            // "Off" still shows forced subtitles (signs, foreign-language lines).
            forcedOnly(b)
            rememberSubs(false, null)
        } else {
            b.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                .setIgnoredTextSelectionFlags(0)
                .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, index))
            rememberSubs(true, group.getTrackFormat(index).language)
        }
        player.trackSelectionParameters = b.build()
    }

    override fun setSpeed(v: Float) {
        player.setPlaybackSpeed(v)
        ui.speed = v
    }

    override fun setResize(mode: Int) {
        ui.resize = mode
    }

    override fun subSize(): Int = Store.subSize
    override fun subStyle(): Int = Store.subStyle

    override fun setSubSize(v: Int) {
        Store.subSize = v
        applySubtitleStyle()
        ui.settingsTick++
    }

    override fun setSubStyle(v: Int) {
        Store.subStyle = v
        applySubtitleStyle()
        ui.settingsTick++
    }

    private fun applySubtitleStyle() {
        val sv = playerView.subtitleView ?: return
        val scale = when (Store.subSize) {
            0 -> 0.8f
            2 -> 1.3f
            3 -> 1.6f
            else -> 1.05f
        }
        val fg = when (Store.subColor) {
            1 -> Color.argb(184, 255, 255, 255)
            2 -> Color.argb(143, 255, 255, 255)
            3 -> Color.rgb(232, 197, 71)
            else -> Color.WHITE
        }
        val bottomPad = when (Store.subOffset) {
            1 -> 0.13f
            2 -> 0.19f
            3 -> 0.03f
            else -> 0.07f
        }
        sv.setApplyEmbeddedFontSizes(false)
        sv.setFractionalTextSize(SubtitleView.DEFAULT_TEXT_SIZE_FRACTION * scale)
        sv.setBottomPaddingFraction(bottomPad)
        sv.setStyle(
            if (Store.subStyle == 1) {
                CaptionStyleCompat(fg, Color.argb(190, 0, 0, 0), Color.TRANSPARENT, CaptionStyleCompat.EDGE_TYPE_NONE, Color.BLACK, Typeface.DEFAULT_BOLD)
            } else {
                CaptionStyleCompat(fg, Color.TRANSPARENT, Color.TRANSPARENT, CaptionStyleCompat.EDGE_TYPE_DROP_SHADOW, Color.BLACK, Typeface.DEFAULT_BOLD)
            },
        )
    }

    // ---------------------------------------------------------------- display / info

    private var contentFps = 0f
    private var measuringFps = false

    /** Works the frame rate out from the spacing of the first frames shown, then matches the TV to it. */
    private fun measureFrameRate() {
        if (measuringFps) return
        measuringFps = true
        val times = ArrayList<Long>()
        val listener = object : androidx.media3.exoplayer.video.VideoFrameMetadataListener {
            override fun onVideoFrameAboutToBeRendered(
                presentationTimeUs: Long, releaseTimeNs: Long, format: androidx.media3.common.Format, mediaFormat: android.media.MediaFormat?,
            ) {
                if (times.size >= 49) return
                times += presentationTimeUs
                if (times.size == 49) {
                    val gaps = times.zipWithNext { a, b -> b - a }.filter { it > 0 }.sorted()
                    val fps = snapFps(gaps.getOrNull(gaps.size / 2)?.let { 1_000_000f / it })
                    runOnUiThread {
                        runCatching { player.clearVideoFrameMetadataListener(this) }
                        if (fps != null && !finishing) matchFrameRate(fps)
                    }
                }
            }
        }
        player.setVideoFrameMetadataListener(listener)
    }

    private fun snapFps(v: Float?): Float? {
        v ?: return null
        return listOf(23.976f, 24f, 25f, 29.97f, 30f, 50f, 59.94f, 60f).firstOrNull { abs(it - v) / it < 0.004f }
            // 23.976 and 24 are closer than that: pick the nearer one.
            ?.let { hit -> listOf(23.976f, 24f, 25f, 29.97f, 30f, 50f, 59.94f, 60f).minByOrNull { abs(it - v) } ?: hit }
    }

    /** Switches the TV to the video's frame rate (24p etc.) when the setting is on. */
    private fun matchFrameRate(measured: Float? = null) {
        if (frameRateApplied || !Store.matchFrameRate) return
        val fps = measured ?: player.videoFormat?.frameRate?.takeIf { it > 0f }
        if (fps == null) {
            // The file doesn't state its frame rate (common with MKV): time its first frames.
            if (player.videoFormat != null) measureFrameRate()
            return
        }
        frameRateApplied = true
        contentFps = fps
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            runCatching {
                val sv = playerView.videoSurfaceView as? android.view.SurfaceView
                val surface = sv?.holder?.surface
                if (surface != null && surface.isValid) {
                    if (android.os.Build.VERSION.SDK_INT >= 31) {
                        surface.setFrameRate(fps, android.view.Surface.FRAME_RATE_COMPATIBILITY_FIXED_SOURCE, android.view.Surface.CHANGE_FRAME_RATE_ALWAYS)
                    } else {
                        surface.setFrameRate(fps, android.view.Surface.FRAME_RATE_COMPATIBILITY_FIXED_SOURCE)
                    }
                }
            }
        }
        try {
            @Suppress("DEPRECATION")
            val display = windowManager.defaultDisplay
            val cur = display.mode
            val best = display.supportedModes
                .filter { it.physicalWidth == cur.physicalWidth && it.physicalHeight == cur.physicalHeight }
                .mapNotNull { m ->
                    val err = (1..3).minOf { k -> abs(m.refreshRate - fps * k) / (fps * k) }
                    if (err < 0.002f) m to err else null
                }
                // (the mode the TV is already in wins a tie: no pointless switch)
                .minWithOrNull(compareBy({ it.second }, { if (it.first.modeId == cur.modeId) 0 else 1 }))?.first ?: return
            if (best.modeId != cur.modeId) {
                // The TV goes blank for a moment while it changes refresh rate: hold playback
                // until it's done, so nothing is missed (and no judder after).
                val wasPlaying = player.playWhenReady
                player.playWhenReady = false
                val dm = getSystemService(android.hardware.display.DisplayManager::class.java)
                var resumed = false
                val resume = {
                    if (!resumed && !finishing) {
                        resumed = true
                        player.playWhenReady = wasPlaying
                    }
                }
                val listener = object : android.hardware.display.DisplayManager.DisplayListener {
                    override fun onDisplayAdded(displayId: Int) = Unit
                    override fun onDisplayRemoved(displayId: Int) = Unit
                    override fun onDisplayChanged(displayId: Int) {
                        if (displayId == display.displayId && display.mode.modeId == best.modeId) {
                            runCatching { dm?.unregisterDisplayListener(this) }
                            lifecycleScope.launch { delay(1_200); resume() }
                        }
                    }
                }
                runCatching { dm?.registerDisplayListener(listener, android.os.Handler(mainLooper)) }
                val lp = window.attributes
                lp.preferredDisplayModeId = best.modeId
                window.attributes = lp
                // Some TVs never report the change: carry on anyway.
                lifecycleScope.launch {
                    delay(4_000)
                    runCatching { dm?.unregisterDisplayListener(listener) }
                    resume()
                }
            }
        } catch (e: Exception) {
            // Some boxes don't allow mode switching; ignore.
        }
    }

    private fun encodingName(e: Int): String = when (e) {
        C.ENCODING_AC3 -> "Dolby Digital"
        C.ENCODING_E_AC3 -> "Dolby Digital+"
        C.ENCODING_E_AC3_JOC -> "Dolby Atmos"
        C.ENCODING_AC4 -> "Dolby AC-4"
        C.ENCODING_DTS -> "DTS"
        C.ENCODING_DTS_HD -> "DTS-HD"
        C.ENCODING_DOLBY_TRUEHD -> "Dolby TrueHD"
        else -> "encoded"
    }

    /** "4K · Dolby Vision · Dolby Atmos" for the player's title area. */
    private fun qualityBadges(): List<String> {
        val out = mutableListOf<String>()
        player.videoFormat?.let { v ->
            val h = minOf(v.height, v.width).takeIf { it > 0 } ?: v.height
            val w = maxOf(v.height, v.width)
            when {
                w >= 3200 || h >= 2000 -> out += "4K"
                w >= 2400 || h >= 1400 -> out += "1440p"
                w >= 1800 || h >= 1000 -> out += "1080p"
                w >= 1200 || h >= 700 -> out += "720p"
                h > 0 -> out += "SD"
            }
            when {
                v.sampleMimeType == MimeTypes.VIDEO_DOLBY_VISION || v.codecs?.startsWith("dv") == true -> out += "Dolby Vision"
                v.colorInfo?.colorTransfer == C.COLOR_TRANSFER_ST2084 -> out += "HDR10"
                v.colorInfo?.colorTransfer == C.COLOR_TRANSFER_HLG -> out += "HLG"
            }
        }
        player.audioFormat?.let { a ->
            when (a.sampleMimeType) {
                MimeTypes.AUDIO_E_AC3_JOC -> out += "Dolby Atmos"
                MimeTypes.AUDIO_TRUEHD -> out += "Dolby TrueHD"
                MimeTypes.AUDIO_DTS_HD, MimeTypes.AUDIO_DTS_X -> out += "DTS-HD"
                MimeTypes.AUDIO_DTS -> out += "DTS"
                MimeTypes.AUDIO_E_AC3, MimeTypes.AUDIO_AC3 -> out += "Dolby Digital"
            }
            channels(a.channelCount)?.takeIf { a.channelCount > 2 }?.let { out += it }
        }
        return out
    }

    private fun infoText(): String {
        val v = player.videoFormat
        val a = player.audioFormat
        val lines = mutableListOf<String>()
        if (ui.badges.isNotEmpty()) lines += "Quality: " + ui.badges.joinToString(" · ")
        if (streamName.isNotBlank()) lines += "Source: $streamName"
        if (v != null) {
            val codec = when (v.sampleMimeType) {
                "video/hevc" -> "HEVC"
                "video/avc" -> "H.264"
                "video/av01" -> "AV1"
                "video/x-vnd.on2.vp9" -> "VP9"
                "video/dolby-vision" -> "Dolby Vision"
                else -> v.sampleMimeType ?: "?"
            }
            val dynamic = when {
                v.sampleMimeType == "video/dolby-vision" || v.codecs?.startsWith("dv") == true -> "Dolby Vision"
                v.colorInfo?.colorTransfer == C.COLOR_TRANSFER_ST2084 -> "HDR10"
                v.colorInfo?.colorTransfer == C.COLOR_TRANSFER_HLG -> "HLG"
                else -> "SDR"
            }
            val fps = if (v.frameRate > 0) String.format(java.util.Locale.US, " · %.3f fps", v.frameRate) else ""
            val fps2 = if (fps.isEmpty() && contentFps > 0) String.format(java.util.Locale.US, " · %.3f fps (measured)", contentFps) else fps
            lines += "Video: ${v.width}×${v.height}$fps2 · $codec · $dynamic"
            runCatching {
                @Suppress("DEPRECATION")
                val m = windowManager.defaultDisplay.mode
                val shown = if (contentFps > 0) contentFps else v.frameRate
                val k = if (shown > 0) (1..3).firstOrNull { abs(m.refreshRate - shown * it) / (shown * it) < 0.002f } else null
                lines += String.format(java.util.Locale.US, "Screen: %.3f Hz", m.refreshRate) + when {
                    shown <= 0 -> ""
                    k != null -> " · matches the video"
                    Store.matchFrameRate -> " · the TV has no matching rate"
                    else -> " · doesn't match (Match frame rate is off)"
                }
            }
            if (v.bitrate > 0) lines += "Video bitrate: ${"%.1f".format(v.bitrate / 1_000_000f)} Mbps"
        }
        if (a != null) {
            lines += "Audio: " + listOfNotNull(
                com.maxim.marquee.ui.languageName(a.language), channels(a.channelCount), audioCodec(a) ?: a.sampleMimeType,
            ).joinToString(" · ")
        }
        lines += "Audio output: " + when {
            audioOutEncoding == C.ENCODING_INVALID -> "starting…"
            passthroughActive -> "passthrough to TV / soundbar (" + encodingName(audioOutEncoding) + ")"
            else -> "decoded here, $audioOutChannels channels" + if (ui.nightMode) " · night mode" else ""
        }
        lines += "Buffered ahead: ${player.totalBufferedDuration / 1000} s"
        lines += "Dropped frames: ${player.videoDecoderCounters?.droppedBufferCount ?: 0}"
        try {
            @Suppress("DEPRECATION")
            val m = windowManager.defaultDisplay.mode
            lines += "Display: ${m.physicalWidth}×${m.physicalHeight} @ ${"%.3f".format(m.refreshRate)} Hz"
        } catch (e: Exception) {
            // ignore
        }
        return lines.joinToString("\n")
    }

    // ---------------------------------------------------------------- progress + exit

    private fun saveProgress(sync: Boolean, stopped: Boolean = false) {
        if (!::player.isInitialized) return
        if (Repo.isLiveType(type) || player.isCurrentMediaItemLive) return
        val dur = player.duration
        val pos = player.currentPosition
        if (dur <= 0 || dur == C.TIME_UNSET) return
        val finished = outcome == "ended" || outcome == "next" || pos >= dur * 0.92
        val p = if (finished) dur else pos
        Store.saveProgress(LocalProgress(metaId, type, name, poster, videoId, p, dur, System.currentTimeMillis()))
        if (sync && Store.syncProgress) {
            val t = type; val m = metaId; val v = videoId; val nx = next?.id; val n = name; val ps = poster
            AppScope.launch { Repo.syncProgress(t, m, v, p, dur, finished, nx, n, ps, stopped) }
            // Played from your Emby server: keep Emby's resume point and watched state in step too.
            val e = embyId
            if (e != null && e != v) AppScope.launch { runCatching { com.maxim.marquee.data.Emby.report(e, p, finished, stopped) } }
        }
    }

    /** Tells Trakt what's playing (start / pause / stop with % watched). */
    private fun scrobble(action: String) {
        if (!started || !com.maxim.marquee.data.Trakt.connected) return
        if (Repo.isLiveType(type) || player.isCurrentMediaItemLive) return
        val dur = player.duration
        if (dur <= 0 || dur == C.TIME_UNSET) return
        val pct = if (outcome == "ended" || outcome == "next") 100f else player.currentPosition * 100f / dur
        val t = type; val v = videoId
        AppScope.launch { runCatching { com.maxim.marquee.data.Trakt.scrobble(action, t, v, pct) } }
    }

    private fun mbps(bps: Long) = (bps / 1_000_000).toInt()

    /** Measured connection speed (bit/s), 0 if unknown. */
    private fun connectionBps(): Long =
        runCatching { androidx.media3.exoplayer.upstream.DefaultBandwidthMeter.getSingletonInstance(this).bitrateEstimate }.getOrDefault(0L)

    /** What this file needs (bit/s), from its size and length, else the stream's own bitrate; 0 if unknown. */
    private fun fileBps(): Long {
        val mb = intent.getDoubleExtra("sizeMb", 0.0)
        val dur = player.duration.takeIf { it > 0 && it != C.TIME_UNSET }
        if (mb > 0 && dur != null) return (mb * 8 * 1_048_576 / (dur / 1000.0)).toLong()
        val v = player.videoFormat?.bitrate ?: -1
        val a = player.audioFormat?.bitrate ?: -1
        return if (v > 0) (v + maxOf(a, 0)).toLong() else 0L
    }

    /**
     * Stalls in a row: the connection can't keep up with this file. From the second one, wait for a
     * longer buffer (fewer, longer pauses instead of constant ones); at the third within a few
     * minutes, offer a lighter copy.
     */
    private fun onStall() {
        val now = System.currentTimeMillis()
        stallTimes.addLast(now)
        while (stallTimes.isNotEmpty() && now - stallTimes.first() > 4 * 60_000) stallTimes.removeFirst()
        // Live: there's nothing ahead to load, so waiting for a long buffer only makes it worse,
        // and it can't be swapped for a "lighter copy". It just carries on.
        if (Repo.isLiveType(type) || player.isCurrentMediaItemLive || player.duration == C.TIME_UNSET) return
        if (stallTimes.size >= 2 && deepBufferMs == 0L) deepBufferMs = 25_000
        // From your own Emby server there's nothing lighter to switch to: it just buffers deeper.
        if (stallTimes.size >= 3 && !heavyAsked && embyId == null) {
            heavyAsked = true
            ui.controls = false
            ui.tooHeavy = mbps(fileBps()) to mbps(connectionBps())
        }
    }

    override fun switchLighter() {
        ui.tooHeavy = null
        intent.getStringExtra("sourceKey")?.let { Store.markSourceBad(it) }
        outcome = "lighter"
        finish()
    }

    override fun keepHeavy() {
        ui.tooHeavy = null
        deepBufferMs = 60_000
    }

    /** While waiting for a deep buffer: paused, with progress shown; carries on once it's there. */
    private fun deepBufferTick() {
        if (deepBufferMs <= 0 || !::player.isInitialized || player.isCurrentMediaItemLive) return
        val ahead = player.bufferedPosition - player.currentPosition
        val waiting = player.playbackState == Player.STATE_BUFFERING || deepWaiting
        if (!waiting) { ui.bufferNote = null; return }
        if (!deepWaiting) {
            deepWaiting = true
            resumeAfterDeep = player.playWhenReady
            player.playWhenReady = false
        }
        val have = mbps(connectionBps())
        val need = mbps(fileBps())
        val speed = if (have > 0 && need > 0) "\nConnection about $have Mbps · this file needs about $need Mbps" else ""
        ui.buffering = true
        ui.bufferNote = "Loading ahead so it can play without stopping… ${(ahead / 1000).coerceAtLeast(0)} / ${deepBufferMs / 1000} s$speed"
        // Enough buffered, or the buffer can't grow any more (memory full): carry on.
        val stuck = ahead > 5_000 && ahead == lastAhead
        lastAhead = ahead
        if (ahead >= deepBufferMs || (stuck && ++stuckTicks >= 8)) {
            deepWaiting = false
            stuckTicks = 0
            ui.bufferNote = null
            ui.buffering = false
            if (resumeAfterDeep) player.playWhenReady = true
        }
    }
    private var deepWaiting = false
    private var resumeAfterDeep = true
    private var lastAhead = -1L
    private var stuckTicks = 0

    /** Remembers how this source played: your connection speed, and whether it kept stalling. */
    private fun rememberHowItPlayed() {
        runCatching {
            val bps = androidx.media3.exoplayer.upstream.DefaultBandwidthMeter.getSingletonInstance(this).bitrateEstimate
            if (bps > 0) {
                val kbps = bps / 1000
                val old = Store.bandwidthKbps
                Store.bandwidthKbps = if (old <= 0) kbps else (old * 2 + kbps) / 3
            }
            val watchedMs = if (::player.isInitialized) player.currentPosition else 0L
            if (stalls >= 3 && watchedMs > 60_000 && embyId == null) intent.getStringExtra("sourceKey")?.let { Store.markSourceBad(it) }
        }
    }

    override fun finish() {
        if (!finishing) {
            rememberHowItPlayed()
            if (started && ::player.isInitialized) scrobble("stop")
            finishing = true
            if (started) saveProgress(sync = true, stopped = true)
            setResult(
                RESULT_OK,
                Intent().putExtra("outcome", outcome).putExtra("videoId", outcomeVideo).putExtra("auto", outcomeAuto)
                    .putExtra("merged", merged)
                    .putExtra("httpCode", httpCode).putExtra("reason", failReason),
            )
        }
        super.finish()
    }

    override fun onResume() {
        super.onResume()
        PerfMonitor.attach(this)
    }

    override fun onPause() {
        PerfMonitor.detach()
        super.onPause()
    }

    override fun onStop() {
        super.onStop()
        if (::player.isInitialized && !finishing) {
            saveProgress(sync = true)
            player.pause()
            secondPlayer?.pause()
        }
    }

    // ---------------------------------------------------------------- v2 PlayerHost upgrades

    private fun saveLastLiveGame(t: String, mId: String, vId: String, title: String, art: String?) {
        Store.lastLiveGameJson = JSONObject()
            .put("type", t)
            .put("metaId", mId)
            .put("videoId", vId)
            .put("name", title)
            .put("poster", art ?: "")
            .toString()
    }

    override fun switchSource(index: Int) {
        val st = altStreams.getOrNull(index) ?: return
        altStreamIndex = index
        ui.sourceIndex = index
        ui.panel = Panel.NONE
        val pos = if (ui.live) 0L else player.currentPosition.coerceAtLeast(0L)
        url = st.url
        streamName = st.name.replace('\n', ' ')
        embyId = st.embyId
        val hdrs = st.headers.toMutableMap()
        userAgent = hdrs.remove("User-Agent") ?: USER_AGENT
        httpHeaders = hdrs
        forceHls = false
        netRetries = 0
        frameRateApplied = false
        flash("Switching source…")
        val play = player.playWhenReady
        val params = player.trackSelectionParameters
        player.removeListener(listener)
        player.release()
        player = buildPlayer(params)
        playerView.player = player
        if (ui.live || pos <= 0L) player.setMediaItem(mediaItem()) else player.setMediaItem(mediaItem(), pos)
        player.prepare()
        player.playWhenReady = play
    }

    private fun zapChannel(dir: Int) {
        val list = ui.channels
        if (list.size < 2) return
        val cur = list.indexOfFirst { it.id == metaId || it.name.equals(name, ignoreCase = true) }
        val nextIdx = if (cur < 0) 0 else (cur + dir + list.size) % list.size
        switchChannel(list[nextIdx])
    }

    override fun switchLastChannel() {
        val prev = ui.lastChannel ?: return
        switchChannel(prev)
    }

    override fun switchChannel(ch: ChannelRef) {
        channelJob?.cancel()
        ui.panel = Panel.NONE
        flash("Tuning to ${ch.name}…")
        channelJob = lifecycleScope.launch {
            val list = runCatching { Repo.bestStreams(ch.type, ch.id) }.getOrDefault(emptyList())
                .filterNot { it.looksLikeError() }
            val pick = list.firstOrNull()
            if (pick == null) {
                flash("No live streams found for ${ch.name}")
                return@launch
            }
            val old = currentChannel
            if (old != null && old.id != ch.id) ui.lastChannel = old
            currentChannel = ch
            type = ch.type
            metaId = ch.id
            videoId = ch.id
            name = ch.name
            episode = null
            altStreams = list
            altStreamIndex = 0
            ui.sourceIndex = 0
            ui.sources = list.mapIndexed { idx, st ->
                val badges = st.quality.badges.take(4).joinToString(" · ")
                val top = st.name.replace('\n', ' ').trim().ifBlank { "Source ${idx + 1}" }
                SourceRef(idx, top, badges)
            }
            saveLastLiveGame(ch.type, ch.id, ch.id, ch.name, poster)
            switchSource(0)
        }
    }

    private fun buildSecondaryPlayer(stream: StreamItem): ExoPlayer {
        val hdrs = stream.headers.toMutableMap()
        val ua = hdrs.remove("User-Agent") ?: USER_AGENT
        val client = com.maxim.marquee.data.Http.client.newBuilder()
            .cache(null)
            .connectTimeout(15, java.util.concurrent.TimeUnit.SECONDS)
            .readTimeout(30, java.util.concurrent.TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
        val http = androidx.media3.datasource.okhttp.OkHttpDataSource.Factory(client)
            .setUserAgent(ua)
            .setDefaultRequestProperties(hdrs)
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(10_000, 25_000, 1_000, 2_500)
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()
        val renderers = DefaultRenderersFactory(this)
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
            .setEnableDecoderFallback(true)
        val sources = DefaultMediaSourceFactory(DefaultDataSource.Factory(this, http))
        val p = ExoPlayer.Builder(this, renderers)
            .setLoadControl(loadControl)
            .setMediaSourceFactory(sources)
            .build()
        val lowerUrl = stream.url.lowercase()
        val mime = when {
            lowerUrl.contains(".m3u8") || lowerUrl.contains("m3u8") -> MimeTypes.APPLICATION_M3U8
            lowerUrl.contains(".mpd") -> MimeTypes.APPLICATION_MPD
            else -> null
        }
        p.setMediaItem(MediaItem.Builder().setUri(stream.url).apply { if (mime != null) setMimeType(mime) }.build())
        p.volume = 0f
        p.prepare()
        p.playWhenReady = true
        return p
    }

    override fun startMultiview(ch: ChannelRef) {
        multiviewJob?.cancel()
        ui.panel = Panel.NONE
        flash("Opening ${ch.name} in 2-Up…")
        multiviewJob = lifecycleScope.launch {
            val list = runCatching { Repo.bestStreams(ch.type, ch.id) }.getOrDefault(emptyList())
                .filterNot { it.looksLikeError() }
            val pick = list.firstOrNull()
            if (pick == null) {
                flash("No live streams found for ${ch.name}")
                return@launch
            }
            secondPlayer?.release()
            val sp = buildSecondaryPlayer(pick)
            secondPlayer = sp
            secondPlayerView?.player = sp
            secondChannel = ch
            ui.multiviewTitle = ch.name
            setMultiviewFocus(0)
            flash("2-Up active · Left/Right switches audio")
        }
    }

    private fun setMultiviewFocus(idx: Int) {
        ui.multiviewFocus = idx
        if (::player.isInitialized) player.volume = if (idx == 0) 1f else 0f
        secondPlayer?.volume = if (idx == 1) 1f else 0f
        flash(if (idx == 0) "Audio: $name" else "Audio: ${ui.multiviewTitle ?: "Game 2"}")
    }

    override fun swapMultiviewAudio() {
        if (ui.multiviewTitle == null) return
        setMultiviewFocus(if (ui.multiviewFocus == 0) 1 else 0)
    }

    override fun expandMultiview() {
        val ch = secondChannel
        val focusSecond = ui.multiviewFocus == 1
        stopMultiview()
        if (focusSecond && ch != null) switchChannel(ch)
    }

    override fun stopMultiview() {
        multiviewJob?.cancel()
        secondPlayerView?.player = null
        secondPlayer?.release()
        secondPlayer = null
        secondChannel = null
        ui.multiviewTitle = null
        ui.multiviewFocus = 0
        if (::player.isInitialized) player.volume = 1f
        ui.panel = Panel.NONE
    }

    override fun jumpToLive() {
        if (!::player.isInitialized) return
        player.seekToDefaultPosition()
        player.play()
        ui.behindLive = false
        flash("Live")
    }

    override fun seekToChapter(ms: Long) {
        if (!::player.isInitialized) return
        lastSeekAt = System.currentTimeMillis()
        player.seekTo(ms)
        ui.panel = Panel.NONE
        val label = ui.chapters.lastOrNull { it.first <= ms }?.second?.takeIf { it.isNotBlank() } ?: formatTime(ms)
        flash(label)
    }

    override fun stepChapter(dir: Int) {
        if (ui.chapters.isEmpty() || !::player.isInitialized) return
        val pos = player.currentPosition
        val target = if (dir > 0) {
            ui.chapters.firstOrNull { it.first > pos + 2_000 }
        } else {
            ui.chapters.lastOrNull { it.first < pos - 4_000 } ?: ui.chapters.firstOrNull()
        } ?: return
        seekToChapter(target.first)
    }

    override fun setSubColor(v: Int) {
        Store.subColor = v
        applySubtitleStyle()
        ui.settingsTick++
    }

    override fun subColor(): Int = Store.subColor

    override fun setSubOffset(v: Int) {
        Store.subOffset = v
        applySubtitleStyle()
        ui.settingsTick++
    }

    override fun subOffset(): Int = Store.subOffset

    override fun setDialogueBoost(v: Int) {
        Store.dialogueBoost = v
        dialogueGain.dialogueBoost = v
        ui.dialogueBoost = v
        flash(when (v) { 1 -> "Dialogue boost +3 dB"; 2 -> "Dialogue boost +6 dB"; else -> "Dialogue boost off" })
        if (v > 0 && passthroughActive) rebuildPlayer()
    }

    override fun setVolumeGain(db: Int) {
        Store.volumeGainDb = db
        dialogueGain.gainDb = db
        ui.volumeGainDb = db
        flash(if (db > 0) "Volume boost +$db dB" else "Volume boost off")
        if (db > 0 && passthroughActive) rebuildPlayer()
    }

    override fun shiftAudioDelay(deltaMs: Int) {
        val next = (ui.audioDelayMs + deltaMs).coerceIn(0, 600)
        ui.audioDelayMs = next
        audioDelay.delayMs = next
        flash(if (next == 0) "Audio delay reset" else "Audio delay +$next ms")
        if (next > 0 && passthroughActive) rebuildPlayer()
    }

    override fun setSleepTimer(minutes: Int, endOfEpisode: Boolean) {
        ui.sleepEndOfEp = endOfEpisode
        if (endOfEpisode) {
            sleepDeadlineMs = 0L
            ui.sleepTimerSec = 0
            flash("Sleep timer: end of current video")
        } else if (minutes <= 0) {
            sleepDeadlineMs = 0L
            ui.sleepTimerSec = 0
            flash("Sleep timer off")
        } else {
            sleepDeadlineMs = System.currentTimeMillis() + minutes * 60_000L
            ui.sleepTimerSec = minutes * 60
            flash("Sleep timer: $minutes min")
        }
        ui.panel = Panel.NONE
    }

    override fun searchMoreSubtitles() {
        if (ui.searchingSubs) return
        ui.searchingSubs = true
        lifecycleScope.launch {
            val found = runCatching { Repo.subtitles(type, videoId, fresh = true) }.getOrDefault(emptyList())
            val mergedSubs = (subs + found).distinctBy { it.url }
            val added = mergedSubs.size - subs.size
            subs = mergedSubs
            ui.searchingSubs = false
            ui.settingsTick++
            flash(if (added > 0) "Found $added more subtitle tracks" else "No additional subtitles found")
        }
    }

    override fun setSpoilerFree(on: Boolean) {
        Store.spoilerFreeSports = on
        ui.spoilerFree = on
        flash(if (on) "Spoiler-free mode on" else "Spoiler-free mode off")
    }

    override fun toggleSoftwareVideo() {
        forceSoftwareVideo = !forceSoftwareVideo
        ui.forceSwVideo = forceSoftwareVideo
        ui.panel = Panel.NONE
        flash(if (forceSoftwareVideo) "Switched to software video decoder" else "Switched to hardware video decoder")
        rebuildPlayer()
    }

    override fun onDestroy() {
        multiviewJob?.cancel()
        channelJob?.cancel()
        secondPlayer?.release()
        secondPlayer = null
        thumbs?.release()
        if (::player.isInitialized) player.release()
        super.onDestroy()
    }
}
