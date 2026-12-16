package com.maxim.marquee.ui

import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.Image
import androidx.compose.animation.core.tween
import androidx.compose.foundation.border
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.C as MC
import androidx.media3.common.Format
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import java.util.Locale

enum class Panel { NONE, AUDIO_SUBS, SOURCES, CHANNELS, CHAPTERS, SLEEP, SPEED, PICTURE, EPISODES, INFO }

data class EpisodeRef(val id: String, val label: String, val title: String)
data class SourceRef(val index: Int, val label: String, val detail: String)
data class ChannelRef(val type: String, val id: String, val name: String, val row: String = "")

/** Everything the on-screen controls show; written by the player activity, read by Compose. */
@Stable
class PlayerUiState {
    var position by mutableLongStateOf(0L)
    var duration by mutableLongStateOf(0L)
    var buffered by mutableLongStateOf(0L)
    var playing by mutableStateOf(false)
    var buffering by mutableStateOf(true)
    /** Under the spinner: buffer progress and connection vs. file speed, when it keeps stalling. */
    var bufferNote by mutableStateOf<String?>(null)
    /** "This file is heavier than your connection": (needed Mbps, measured Mbps). */
    var tooHeavy by mutableStateOf<Pair<Int, Int>?>(null)
    var controls by mutableStateOf(false)
    var panel by mutableStateOf(Panel.NONE)
    var tracks by mutableStateOf(Tracks.EMPTY)
    var speed by mutableFloatStateOf(1f)
    var resize by mutableIntStateOf(AspectRatioFrameLayout.RESIZE_MODE_FIT)
    /** Label + where to jump, while inside an intro or recap. */
    var skip by mutableStateOf<Pair<String, Long>?>(null)
    var nextCard by mutableStateOf(false)
    var countdown by mutableIntStateOf(-1)
    var stillWatching by mutableStateOf(false)
    var info by mutableStateOf("")
    var focusTick by mutableIntStateOf(0)
    var settingsTick by mutableIntStateOf(0)
    var seekFlash by mutableStateOf<String?>(null)
    var live by mutableStateOf(false)
    /** Preview picture for where you're seeking to (Emby / Jellyfin only). */
    var thumb by mutableStateOf<ImageBitmap?>(null)
    var nightMode by mutableStateOf(false)
    /** Addon subtitle being shown by the app (-1 = none), its current line, and the timing shift. */
    var extIndex by mutableIntStateOf(-1)
    var extText by mutableStateOf<String?>(null)
    var subDelay by mutableLongStateOf(0L)
    /** "4K", "Dolby Vision", "Dolby Atmos", "5.1"… */
    var badges by mutableStateOf<List<String>>(emptyList())
    /** Intro / recap / credits as (from, to) fractions of the length. */
    var marks by mutableStateOf<List<Pair<Float, Float>>>(emptyList())
    /** Named chapters: start (ms) and name. */
    var chapters by mutableStateOf<List<Pair<Long, String>>>(emptyList())
    var behindLive by mutableStateOf(false)
    var spoilerFree by mutableStateOf(false)
    var sources by mutableStateOf<List<SourceRef>>(emptyList())
    var sourceIndex by mutableIntStateOf(0)
    var channels by mutableStateOf<List<ChannelRef>>(emptyList())
    var lastChannel by mutableStateOf<ChannelRef?>(null)
    var multiviewTitle by mutableStateOf<String?>(null)
    var multiviewFocus by mutableIntStateOf(0)
    var audioDelayMs by mutableIntStateOf(0)
    var dialogueBoost by mutableIntStateOf(0)
    var volumeGainDb by mutableIntStateOf(0)
    var sleepTimerSec by mutableIntStateOf(0)
    var sleepEndOfEp by mutableStateOf(false)
    var forceSwVideo by mutableStateOf(false)
    var searchingSubs by mutableStateOf(false)
}

private val THUMB_H = 126.dp
private val TIME_W = 76.dp

@Composable
private fun SeekThumb(img: ImageBitmap, height: Dp, modifier: Modifier = Modifier) {
    val w = height * img.width.toFloat() / img.height.coerceAtLeast(1).toFloat()
    Image(
        img, null, contentScale = ContentScale.Crop,
        modifier = modifier.size(w, height).clip(RoundedCornerShape(6.dp)).border(2.dp, Color.White, RoundedCornerShape(6.dp)),
    )
}

interface PlayerHost {
    val title: String
    val episode: String?
    val next: EpisodeRef?
    val episodes: List<EpisodeRef>
    val currentVideoId: String
    fun togglePlay()
    fun seekBy(ms: Long)
    fun skip()
    fun playNext(auto: Boolean)
    fun dismissNext()
    fun openEpisode(id: String)
    fun openPanel(p: Panel)
    fun selectAudio(group: Tracks.Group, index: Int)
    fun selectSubtitle(group: Tracks.Group?, index: Int)
    fun setSpeed(v: Float)
    fun setResize(mode: Int)
    fun setSubSize(v: Int)
    fun setSubStyle(v: Int)
    fun subSize(): Int
    fun subStyle(): Int
    /** Subtitle files from addons (shown by the app, with adjustable timing). */
    val externalSubs: List<com.maxim.marquee.data.SubTrack>
    fun selectExternal(index: Int)
    /** Positive = later. 0 resets. */
    fun shiftSubtitles(deltaMs: Long)
    fun setNightMode(on: Boolean)
    /** Too heavy for the connection: play a lighter copy from the same spot. */
    fun switchLighter()
    /** Too heavy, but stay: build a long buffer before carrying on. */
    fun keepHeavy()
    fun switchSource(index: Int)
    fun switchChannel(ch: ChannelRef)
    fun switchLastChannel()
    fun startMultiview(ch: ChannelRef)
    fun stopMultiview()
    fun swapMultiviewAudio()
    fun expandMultiview()
    fun jumpToLive()
    fun seekToChapter(ms: Long)
    fun stepChapter(dir: Int)
    fun setSubColor(v: Int)
    fun subColor(): Int
    fun setSubOffset(v: Int)
    fun subOffset(): Int
    fun setDialogueBoost(v: Int)
    fun setVolumeGain(db: Int)
    fun shiftAudioDelay(deltaMs: Int)
    fun setSleepTimer(minutes: Int, endOfEpisode: Boolean = false)
    fun searchMoreSubtitles()
    fun setSpoilerFree(on: Boolean)
    fun toggleSoftwareVideo()
}

/** <i>…</i> → italics. */
private fun subtitleText(raw: String): androidx.compose.ui.text.AnnotatedString =
    androidx.compose.ui.text.buildAnnotatedString {
        var rest = raw
        while (rest.isNotEmpty()) {
            val open = rest.indexOf("<i>")
            if (open < 0) { append(rest.replace("</i>", "")); break }
            append(rest.substring(0, open).replace("</i>", ""))
            val close = rest.indexOf("</i>", open + 3).let { if (it < 0) rest.length else it }
            pushStyle(androidx.compose.ui.text.SpanStyle(fontStyle = androidx.compose.ui.text.font.FontStyle.Italic))
            append(rest.substring(open + 3, close))
            pop()
            rest = if (close + 4 <= rest.length) rest.substring(close + 4) else ""
        }
    }

/** Addon subtitles, styled like the player's own (size and style from Settings). */
@Composable
private fun ExternalSubtitle(host: PlayerHost, ui: PlayerUiState, modifier: Modifier) {
    val text = ui.extText ?: return
    @Suppress("UNUSED_VARIABLE") val tick = ui.settingsTick
    val scale = when (host.subSize()) { 0 -> 0.8f; 2 -> 1.3f; 3 -> 1.6f; else -> 1.05f }
    val boxed = host.subStyle() == 1
    val fg = when (host.subColor()) {
        1 -> Color(0xB8FFFFFF)
        2 -> Color(0x8FFFFFFF)
        3 -> Color(0xFFE8C547)
        else -> Color.White
    }
    Text(
        subtitleText(text),
        color = fg,
        fontSize = (27 * scale).sp,
        lineHeight = (35 * scale).sp,
        fontWeight = FontWeight.SemiBold,
        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        style = androidx.compose.ui.text.TextStyle(
            shadow = if (boxed) null else androidx.compose.ui.graphics.Shadow(Color.Black, androidx.compose.ui.geometry.Offset(2f, 2f), 6f),
        ),
        modifier = modifier
            .then(if (boxed) Modifier.background(Color(0xBE000000), RoundedCornerShape(4.dp)) else Modifier)
            .padding(horizontal = 12.dp, vertical = 4.dp),
    )
}

private fun tryFocus(fr: FocusRequester) {
    try {
        fr.requestFocus()
    } catch (e: Exception) {
        // not attached
    }
}

fun formatTime(ms: Long): String {
    val t = (ms.coerceAtLeast(0) / 1000)
    val h = t / 3600
    val m = (t % 3600) / 60
    val s = t % 60
    return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s) else String.format(Locale.US, "%d:%02d", m, s)
}

fun languageName(code: String?): String? {
    if (code.isNullOrBlank() || code == "und") return null
    val name = try {
        Locale.forLanguageTag(code).getDisplayLanguage(Locale.getDefault())
    } catch (e: Exception) {
        null
    }
    return name?.takeIf { it.isNotBlank() && !it.equals(code, ignoreCase = true) }?.replaceFirstChar { it.uppercase() } ?: code
}

fun audioCodec(f: Format): String? = when (f.sampleMimeType) {
    "audio/eac3-joc" -> "Dolby Atmos"
    "audio/eac3" -> "Dolby Digital+"
    "audio/ac3" -> "Dolby Digital"
    "audio/true-hd" -> "TrueHD"
    "audio/vnd.dts.hd" -> "DTS-HD"
    "audio/vnd.dts.uhd" -> "DTS:X"
    "audio/vnd.dts" -> "DTS"
    "audio/mp4a-latm" -> "AAC"
    "audio/opus" -> "Opus"
    "audio/flac" -> "FLAC"
    "audio/mpeg" -> "MP3"
    else -> null
}

fun channels(n: Int): String? = when (n) {
    1 -> "Mono"
    2 -> "Stereo"
    6 -> "5.1"
    8 -> "7.1"
    else -> if (n > 0) "$n ch" else null
}

private fun audioLabel(f: Format): String {
    val parts = mutableListOf<String>()
    parts += languageName(f.language) ?: f.label ?: "Audio"
    f.label?.let { l -> if (parts.none { it.equals(l, true) }) parts += l }
    channels(f.channelCount)?.let { parts += it }
    audioCodec(f)?.let { parts += it }
    return parts.joinToString(" · ")
}

private fun subtitleLabel(f: Format): String {
    val parts = mutableListOf<String>()
    parts += languageName(f.language) ?: f.label ?: "Subtitles"
    f.label?.let { l -> if (parts.none { it.equals(l, true) }) parts += l }
    if (f.selectionFlags and MC.SELECTION_FLAG_FORCED != 0) parts += "Forced"
    return parts.joinToString(" · ")
}

private data class TrackOpt(val group: Tracks.Group?, val index: Int, val label: String, val selected: Boolean)

@OptIn(UnstableApi::class)
@Composable
fun PlayerScreen(host: PlayerHost, ui: PlayerUiState, playerView: PlayerView, secondView: PlayerView? = null) {
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        if (ui.multiviewTitle != null && secondView != null) {
            Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.weight(1f).fillMaxHeight()
                        .border(if (ui.multiviewFocus == 0) 3.dp else 0.dp, if (ui.multiviewFocus == 0) C.Red else Color.Transparent),
                ) {
                    AndroidView(factory = { playerView }, modifier = Modifier.fillMaxSize(), update = { it.resizeMode = ui.resize })
                    Text(
                        (if (ui.multiviewFocus == 0) "🔊 " else "🔇 ") + host.title,
                        color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.align(Alignment.TopStart).padding(12.dp)
                            .background(Color(0x99000000), RoundedCornerShape(6.dp)).padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }
                Box(
                    Modifier.weight(1f).fillMaxHeight()
                        .border(if (ui.multiviewFocus == 1) 3.dp else 0.dp, if (ui.multiviewFocus == 1) C.Red else Color.Transparent),
                ) {
                    AndroidView(factory = { secondView }, modifier = Modifier.fillMaxSize(), update = { it.resizeMode = ui.resize })
                    Text(
                        (if (ui.multiviewFocus == 1) "🔊 " else "🔇 ") + (ui.multiviewTitle ?: ""),
                        color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.align(Alignment.TopStart).padding(12.dp)
                            .background(Color(0x99000000), RoundedCornerShape(6.dp)).padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }
            }
        } else {
            AndroidView(factory = { playerView }, modifier = Modifier.fillMaxSize(), update = { it.resizeMode = ui.resize })
        }

        if (ui.buffering) {
            Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                CircularProgressIndicator(color = C.Red, strokeWidth = 4.dp, modifier = Modifier.size(56.dp))
                ui.bufferNote?.let {
                    Spacer(Modifier.height(14.dp))
                    Text(
                        it, color = Color.White, fontSize = 15.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        modifier = Modifier.background(Color(0x99000000), RoundedCornerShape(8.dp)).padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }
            }
        }
        ui.tooHeavy?.let { (need, have) -> TooHeavyCard(host, need, have, Modifier.align(Alignment.Center)) }

        if (!ui.controls && (ui.seekFlash != null || ui.thumb != null)) {
            Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                ui.thumb?.let {
                    SeekThumb(it, 170.dp)
                    Spacer(Modifier.height(12.dp))
                }
                ui.seekFlash?.let {
                    Text(
                        it, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.background(Color(0x99000000), RoundedCornerShape(10.dp))
                            .padding(horizontal = 22.dp, vertical = 12.dp),
                    )
                }
            }
        }

        val subBottom = when (host.subOffset()) {
            1 -> if (ui.controls) 240.dp else 108.dp
            2 -> if (ui.controls) 270.dp else 156.dp
            3 -> if (ui.controls) 195.dp else 28.dp
            else -> if (ui.controls) 210.dp else 60.dp
        }
        ExternalSubtitle(
            host, ui,
            Modifier.align(Alignment.BottomCenter).padding(bottom = subBottom, start = 120.dp, end = 120.dp),
        )

        if (ui.controls) Controls(host, ui)

        val bottomPad = if (ui.controls) 200.dp else 64.dp
        ui.skip?.let { (label, _) ->
            if (!ui.nextCard) {
                Box(Modifier.align(Alignment.BottomEnd).padding(end = 48.dp, bottom = bottomPad)) {
                    Tile(shape = RoundedCornerShape(6.dp), focusedScale = 1.05f, border = false, onClick = { host.skip() }) { f ->
                        Row(
                            Modifier.background(if (f) Color.White else Color(0xD91A1A1A)).padding(horizontal = 22.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(PlayerIcons.Next, null, tint = if (f) Color.Black else Color.White, modifier = Modifier.size(22.dp))
                            Spacer(Modifier.width(10.dp))
                            Text(label, color = if (f) Color.Black else Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }

        val next = host.next
        if (ui.nextCard && next != null) {
            val nextFr = remember { FocusRequester() }
            LaunchedEffect(Unit) {
                withFrameNanos { }
                tryFocus(nextFr)
            }
            Column(
                Modifier.align(Alignment.BottomEnd).padding(end = 48.dp, bottom = bottomPad).width(440.dp)
                    .background(Color(0xEB141414), RoundedCornerShape(10.dp)).padding(20.dp),
            ) {
                Text(if (ui.stillWatching) "Are you still watching?" else "Next Episode", color = C.Dim, fontSize = 14.sp)
                Spacer(Modifier.height(4.dp))
                Text(
                    "${next.label}  ${next.title}", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold,
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ActionButton(
                        text = when {
                            ui.stillWatching -> "Keep watching"
                            ui.countdown >= 0 -> "Next Episode  ${ui.countdown}"
                            else -> "Next Episode"
                        },
                        icon = PlayerIcons.Play,
                        focusRequester = nextFr,
                        onClick = { host.playNext(false) },
                    )
                    ActionButton(text = "Watch Credits", onClick = { host.dismissNext() })
                }
            }
        }

        if (ui.panel != Panel.NONE) PanelOverlay(host, ui)
    }
}

@Composable
private fun Controls(host: PlayerHost, ui: PlayerUiState) {
    val playFr = remember { FocusRequester() }
    LaunchedEffect(ui.focusTick) {
        if (ui.panel == Panel.NONE) {
            withFrameNanos { }
            tryFocus(playFr)
        }
    }
    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier.fillMaxWidth().height(170.dp)
                .background(Brush.verticalGradient(listOf(Color(0xCC000000), Color.Transparent))),
        )
        // What you're watching, and nothing else (picture and sound details are under ⓘ).
        Column(Modifier.align(Alignment.TopStart).padding(start = 48.dp, top = 30.dp, end = 48.dp)) {
            val ep = host.episode
            if (ep == null) {
                Text(host.title, color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            } else {
                Text(host.title, color = Color(0xFFCFCFCF), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                // "S4:E12  The Deposition" → "S4:E12 · The Deposition", the episode the bigger line.
                val parts = ep.split(Regex("\\s{2,}"), limit = 2)
                Row(verticalAlignment = Alignment.Bottom) {
                    if (parts.size == 2) {
                        Text(parts[0], color = C.Dim, fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.width(10.dp))
                        Text(parts[1], color = Color.White, fontSize = 23.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    } else {
                        Text(ep, color = Color.White, fontSize = 23.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
        Box(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(280.dp)
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xEB000000)))),
        )
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(start = 48.dp, end = 48.dp, bottom = 30.dp)) {
            // The chapter you're in (your server's copies), above the bar.
            ui.chapters.lastOrNull { it.first <= ui.position }?.second?.takeIf { it.isNotBlank() }?.let { name ->
                Text(
                    name, color = Color(0xFFE6E6E6), fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
                    overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = TIME_W + 16.dp, bottom = 6.dp),
                )
            }
            ui.thumb?.let { img ->
                // Above the seek bar, lined up with where you're seeking to.
                BoxWithConstraints(Modifier.fillMaxWidth().height(THUMB_H + 14.dp)) {
                    val barStart = TIME_W + 16.dp
                    val barW = maxWidth - barStart * 2
                    val frac = (ui.position.toFloat() / ui.duration.coerceAtLeast(1)).coerceIn(0f, 1f)
                    val tw = THUMB_H * img.width.toFloat() / img.height.coerceAtLeast(1).toFloat()
                    val x = (barStart + barW * frac - tw / 2).coerceIn(0.dp, (maxWidth - tw).coerceAtLeast(0.dp))
                    SeekThumb(img, THUMB_H, Modifier.offset(x = x))
                }
            }
            val hideTime = ui.spoilerFree && !ui.live
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (hideTime) "••:••" else formatTime(ui.position), color = Color.White, fontSize = 15.sp, modifier = Modifier.width(TIME_W))
                Spacer(Modifier.width(16.dp))
                SeekBar(host, ui, Modifier.weight(1f), hideProgress = hideTime)
                Spacer(Modifier.width(16.dp))
                if (ui.live) {
                    Box(Modifier.width(96.dp), contentAlignment = Alignment.CenterEnd) {
                        Tile(shape = RoundedCornerShape(4.dp), focusedScale = 1.06f, border = false, onClick = { host.jumpToLive() }) { f ->
                            val bg = when {
                                f -> Color.White
                                ui.behindLive -> Color(0xFF4A4A4A)
                                else -> C.Red
                            }
                            Text(
                                if (ui.behindLive) "● GO LIVE" else "● LIVE",
                                color = if (f) Color.Black else Color.White,
                                fontSize = 12.sp, fontWeight = FontWeight.Bold,
                                modifier = Modifier.background(bg, RoundedCornerShape(4.dp)).padding(horizontal = 8.dp, vertical = 4.dp),
                            )
                        }
                    }
                } else {
                    Text(
                        if (hideTime) "SPOILER-FREE" else "-" + formatTime(ui.duration - ui.position),
                        color = if (hideTime) C.Dim else Color.White,
                        fontSize = if (hideTime) 11.sp else 15.sp,
                        textAlign = androidx.compose.ui.text.style.TextAlign.End,
                        modifier = Modifier.width(if (hideTime) 96.dp else TIME_W),
                    )
                }
            }
            Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                if (ui.sleepEndOfEp || ui.sleepTimerSec > 0) {
                    val sleepLbl = if (ui.sleepEndOfEp) "Sleep: end of episode" else "Sleep: ${(ui.sleepTimerSec + 59) / 60}m"
                    Text(sleepLbl, color = Color(0xFFFFD54F), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.width(16.dp))
                }
                if (!ui.live && !hideTime && ui.duration > 0) {
                    val ctx = androidx.compose.ui.platform.LocalContext.current
                    val left = ((ui.duration - ui.position) / ui.speed.coerceAtLeast(0.25f)).toLong()
                    val endsAt = android.text.format.DateFormat.getTimeFormat(ctx).format(java.util.Date(System.currentTimeMillis() + left))
                    Text("Ends at $endsAt", color = C.Dim, fontSize = 13.sp)
                }
            }
            Spacer(Modifier.height(16.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PlayerButton(
                    if (ui.playing) PlayerIcons.Pause else PlayerIcons.Play,
                    if (ui.playing) "Pause" else "Play",
                    fr = playFr,
                ) { host.togglePlay() }
                if (!ui.live) {
                    PlayerButton(PlayerIcons.Replay, "Back 10s") { host.seekBy(-10_000) }
                    PlayerButton(PlayerIcons.Forward, "Forward 10s") { host.seekBy(10_000) }
                }
                if (ui.channels.isNotEmpty()) {
                    PlayerButton(PlayerIcons.Episodes, "Live Games", alwaysLabel = ui.live) { host.openPanel(Panel.CHANNELS) }
                }
                if (ui.lastChannel != null && ui.live) {
                    PlayerButton(PlayerIcons.Restart, "Last Game") { host.switchLastChannel() }
                }
                if (ui.multiviewTitle != null) {
                    PlayerButton(PlayerIcons.Picture, "Swap Audio") { host.swapMultiviewAudio() }
                    PlayerButton(PlayerIcons.Next, "Expand") { host.expandMultiview() }
                }
                if (ui.sources.size > 1) {
                    PlayerButton(Icons.AutoMirrored.Filled.List, "Sources") { host.openPanel(Panel.SOURCES) }
                }
                if (host.episodes.size > 1) PlayerButton(PlayerIcons.Episodes, "Episodes") { host.openPanel(Panel.EPISODES) }
                if (ui.chapters.isNotEmpty()) PlayerButton(Icons.AutoMirrored.Filled.List, "Chapters") { host.openPanel(Panel.CHAPTERS) }
                PlayerButton(PlayerIcons.Subtitles, "Audio & Subtitles") { host.openPanel(Panel.AUDIO_SUBS) }
                if (!ui.live) PlayerButton(PlayerIcons.Speed, "Speed" + if (ui.speed != 1f) " ${ui.speed}x" else "") { host.openPanel(Panel.SPEED) }
                PlayerButton(PlayerIcons.Picture, "Picture") { host.openPanel(Panel.PICTURE) }
                PlayerButton(PlayerIcons.Speed, if (ui.sleepEndOfEp || ui.sleepTimerSec > 0) "Sleep On" else "Sleep") { host.openPanel(Panel.SLEEP) }
                PlayerButton(Icons.Filled.Info, "Info") { host.openPanel(Panel.INFO) }
                Spacer(Modifier.weight(1f))
                if (host.next != null) PlayerButton(PlayerIcons.Next, "Next Episode", alwaysLabel = true) { host.playNext(false) }
            }
        }
    }
}

@Composable
private fun PlayerButton(
    icon: ImageVector,
    label: String,
    fr: FocusRequester? = null,
    alwaysLabel: Boolean = false,
    onClick: () -> Unit,
) {
    Tile(shape = RoundedCornerShape(24.dp), focusedScale = 1.08f, border = false, focusRequester = fr, onClick = onClick) { f ->
        Row(
            Modifier.height(48.dp).background(if (f) Color.White else Color(0x33FFFFFF))
                .padding(horizontal = if (f || alwaysLabel) 18.dp else 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(icon, label, tint = if (f) Color.Black else Color.White, modifier = Modifier.size(26.dp))
            if (f || alwaysLabel) {
                Spacer(Modifier.width(8.dp))
                Text(label, color = if (f) Color.Black else Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun SeekBar(host: PlayerHost, ui: PlayerUiState, modifier: Modifier, hideProgress: Boolean = false) {
    var focused by remember { mutableStateOf(false) }
    val dur = ui.duration.coerceAtLeast(1)
    val frac = if (hideProgress) 0f else (ui.position.toFloat() / dur).coerceIn(0f, 1f)
    val buf = if (hideProgress) 0f else (ui.buffered.toFloat() / dur).coerceIn(0f, 1f)
    Box(
        modifier
            .height(30.dp)
            .onFocusChanged { focused = it.isFocused }
            .onKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown) return@onKeyEvent false
                val r = e.nativeKeyEvent.repeatCount
                val step = when {
                    r < 3 -> 10_000L
                    r < 15 -> 30_000L
                    else -> 60_000L
                }
                when (e.key) {
                    Key.DirectionLeft -> { host.seekBy(-step); true }
                    Key.DirectionRight -> { host.seekBy(step); true }
                    Key.DirectionUp -> if (ui.chapters.isNotEmpty()) { host.stepChapter(1); true } else false
                    Key.DirectionDown -> if (ui.chapters.isNotEmpty()) { host.stepChapter(-1); true } else false
                    Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> { host.togglePlay(); true }
                    else -> false
                }
            }
            .focusable(),
        contentAlignment = Alignment.CenterStart,
    ) {
        // Thickens when selected (drawn bigger, not laid out again, so it costs nothing).
        val barScale by androidx.compose.animation.core.animateFloatAsState(if (focused) 1f else 0.5f, tween(140), label = "bar")
        BoxWithConstraints(
            Modifier.fillMaxWidth().height(6.dp).graphicsLayer { scaleY = barScale }
                .clip(RoundedCornerShape(3.dp)).background(Color(0x40FFFFFF)),
        ) {
            val w = maxWidth
            Box(Modifier.fillMaxHeight().fillMaxWidth(buf).background(Color(0x59FFFFFF)))
            // Intro / recap / credits: lighter stretches, so you can see what you'd skip.
            ui.marks.forEach { (a, b) ->
                Box(Modifier.offset(x = w * a).width(w * (b - a).coerceAtLeast(0.004f)).fillMaxHeight().background(Color(0x8CFFE08A)))
            }
            Box(Modifier.fillMaxHeight().fillMaxWidth(frac).background(C.Red))
            // Chapters: small gaps in the bar.
            ui.chapters.forEach { (at, _) ->
                val f = at.toFloat() / dur
                if (f > 0.005f && f < 0.995f) Box(Modifier.offset(x = w * f - 1.dp).width(2.dp).fillMaxHeight().background(Color.Black))
            }
        }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val d by androidx.compose.animation.core.animateDpAsState(if (focused) 16.dp else 0.dp, tween(140), label = "knob")
            if (d > 0.dp) Box(Modifier.offset(x = maxWidth * frac - d / 2).size(d).background(Color.White, CircleShape).border(3.dp, C.Red, CircleShape))
        }
    }
}

// ---------------------------------------------------------------- panels

@Composable
private fun PanelOverlay(host: PlayerHost, ui: PlayerUiState) {
    val wide = ui.panel == Panel.AUDIO_SUBS
    Box(Modifier.fillMaxSize().background(Color(0x80000000))) {
        Column(
            Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(if (wide) 780.dp else 440.dp)
                .background(Color(0xF5141414)).padding(start = 32.dp, end = 32.dp, top = 36.dp),
        ) {
            when (ui.panel) {
                Panel.AUDIO_SUBS -> AudioSubsPanel(host, ui)
                Panel.SOURCES -> SourcesPanel(host, ui)
                Panel.CHANNELS -> ChannelsPanel(host, ui)
                Panel.CHAPTERS -> ChaptersPanel(host, ui)
                Panel.SLEEP -> SleepPanel(host, ui)
                Panel.SPEED -> SpeedPanel(host, ui)
                Panel.PICTURE -> PicturePanel(host, ui)
                Panel.EPISODES -> EpisodesPanel(host)
                Panel.INFO -> InfoPanel(ui)
                Panel.NONE -> Unit
            }
        }
    }
}

@Composable
private fun PanelTitle(t: String) {
    Text(t, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = 14.dp))
}

@Composable
private fun OptionRow(label: String, selected: Boolean, fr: FocusRequester? = null, sub: String? = null, onClick: () -> Unit) {
    Tile(modifier = Modifier.fillMaxWidth(), focusedScale = 1.02f, border = false, focusRequester = fr, onClick = onClick) { f ->
        Row(
            Modifier.fillMaxWidth().background(if (f) Color.White else Color.Transparent).padding(horizontal = 14.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.width(30.dp)) {
                if (selected) Icon(PlayerIcons.Check, null, tint = if (f) Color.Black else Color.White, modifier = Modifier.size(20.dp))
            }
            Column {
                Text(
                    label, color = if (f) Color.Black else if (selected) Color.White else Color(0xFFCCCCCC),
                    fontSize = 16.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
                sub?.let { Text(it, color = if (f) Color(0xFF444444) else C.Dim, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            }
        }
    }
}

@Composable
private fun FocusFirstSelected(fr: FocusRequester) {
    LaunchedEffect(Unit) {
        withFrameNanos { }
        tryFocus(fr)
    }
}

@Composable
private fun AudioSubsPanel(host: PlayerHost, ui: PlayerUiState) {
    val audio = mutableListOf<TrackOpt>()
    val subs = mutableListOf<TrackOpt>()
    var anySubSelected = false
    ui.tracks.groups.forEach { g ->
        for (i in 0 until g.length) {
            if (!g.isTrackSupported(i)) continue
            val f = g.getTrackFormat(i)
            when (g.type) {
                MC.TRACK_TYPE_AUDIO -> audio += TrackOpt(g, i, audioLabel(f), g.isTrackSelected(i))
                MC.TRACK_TYPE_TEXT -> {
                    // Forced-only tracks play by themselves when subtitles are off; don't count them as "on".
                    val forced = f.selectionFlags and MC.SELECTION_FLAG_FORCED != 0
                    val sel = g.isTrackSelected(i) && ui.extIndex < 0
                    if (sel && !forced) anySubSelected = true
                    subs += TrackOpt(g, i, subtitleLabel(f), sel && !forced)
                }
            }
        }
    }
    val external = host.externalSubs
    val audioFr = remember { FocusRequester() }
    val subFr = remember { FocusRequester() }
    FocusFirstSelected(if (audio.isNotEmpty()) audioFr else subFr)
    val offSelected = !anySubSelected && ui.extIndex < 0
    val selectedSub = when {
        ui.extIndex >= 0 -> 1 + subs.size + ui.extIndex
        offSelected -> 0
        else -> 1 + subs.indexOfFirst { it.selected }.coerceAtLeast(0)
    }

    Row(Modifier.fillMaxSize()) {
        Column(Modifier.weight(1f).padding(end = 16.dp)) {
            PanelTitle("Audio")
            LazyColumn(contentPadding = PaddingValues(bottom = 40.dp)) {
                itemsIndexed(audio) { i, o ->
                    val sel = audio.indexOfFirst { it.selected }.let { if (it < 0) 0 else it }
                    OptionRow(o.label, o.selected, if (i == sel) audioFr else null) { o.group?.let { host.selectAudio(it, o.index) } }
                }
                item {
                    Spacer(Modifier.height(14.dp))
                    OptionRow(
                        "Night mode", ui.nightMode,
                        sub = "Quieter loud scenes, clearer voices",
                    ) { host.setNightMode(!ui.nightMode) }
                }
                item {
                    val boostLabel = when (ui.dialogueBoost) { 1 -> "+3 dB"; 2 -> "+6 dB"; else -> "Off" }
                    OptionRow(
                        "Dialogue boost: $boostLabel", ui.dialogueBoost > 0,
                        sub = "Lifts speech without compressing movie dynamics",
                    ) { host.setDialogueBoost((ui.dialogueBoost + 1) % 3) }
                }
                item {
                    val gainLabel = if (ui.volumeGainDb == 0) "Off" else "+${ui.volumeGainDb} dB"
                    OptionRow(
                        "Volume boost: $gainLabel", ui.volumeGainDb > 0,
                        sub = "Boosts quiet live broadcasts and web rips",
                    ) { host.setVolumeGain(when (ui.volumeGainDb) { 0 -> 3; 3 -> 6; 6 -> 9; else -> 0 }) }
                }
                item {
                    Text(
                        "Audio lip-sync: " + if (ui.audioDelayMs == 0) "0 ms" else "+${ui.audioDelayMs} ms",
                        color = C.Dim, fontSize = 14.sp, modifier = Modifier.padding(start = 14.dp, top = 14.dp, bottom = 4.dp),
                    )
                }
                item { OptionRow("Delay audio +50 ms", false, sub = "For Bluetooth / soundbar sync") { host.shiftAudioDelay(50) } }
                if (ui.audioDelayMs > 0) {
                    item { OptionRow("Reduce audio delay −50 ms", false) { host.shiftAudioDelay(-50) } }
                    item { OptionRow("Reset audio delay", false) { host.shiftAudioDelay(-ui.audioDelayMs) } }
                }
            }
        }
        Column(Modifier.weight(1f)) {
            PanelTitle("Subtitles")
            LazyColumn(contentPadding = PaddingValues(bottom = 40.dp)) {
                item { OptionRow("Off", offSelected, if (selectedSub == 0) subFr else null) { host.selectSubtitle(null, -1) } }
                itemsIndexed(subs) { i, o ->
                    OptionRow(o.label, o.selected, if (selectedSub == 1 + i) subFr else null) { host.selectSubtitle(o.group, o.index) }
                }
                itemsIndexed(external) { i, st ->
                    val source = st.label.substringAfter(" · ", "").ifBlank { "Addon" }
                    OptionRow(
                        languageName(st.lang) ?: st.lang, ui.extIndex == i,
                        if (selectedSub == 1 + subs.size + i) subFr else null, sub = source,
                    ) { host.selectExternal(i) }
                }
                if (ui.extIndex >= 0) {
                    item {
                        val s = ui.subDelay / 1000.0
                        Text(
                            "Timing: " + if (ui.subDelay == 0L) "in sync" else (if (s > 0) "+" else "") + String.format(Locale.US, "%.1f s", s),
                            color = C.Dim, fontSize = 14.sp, modifier = Modifier.padding(start = 14.dp, top = 16.dp, bottom = 4.dp),
                        )
                    }
                    item { OptionRow("Show subtitles earlier", false, sub = "−0.5 s") { host.shiftSubtitles(-500) } }
                    item { OptionRow("Show subtitles later", false, sub = "+0.5 s") { host.shiftSubtitles(500) } }
                    if (ui.subDelay != 0L) item { OptionRow("Reset timing", false) { host.shiftSubtitles(0) } }
                }
                item {
                    Spacer(Modifier.height(12.dp))
                    OptionRow(
                        if (ui.searchingSubs) "Searching subtitle addons…" else "Search more subtitles",
                        false,
                        sub = "Query your subtitle addons fresh without restarting",
                    ) { if (!ui.searchingSubs) host.searchMoreSubtitles() }
                }
            }
        }
    }
}

@Composable
private fun SpeedPanel(host: PlayerHost, ui: PlayerUiState) {
    val speeds = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)
    val fr = remember { FocusRequester() }
    FocusFirstSelected(fr)
    PanelTitle("Playback speed")
    LazyColumn {
        itemsIndexed(speeds) { _, v ->
            OptionRow(if (v == 1f) "1x (Normal)" else "${v}x", ui.speed == v, if (ui.speed == v) fr else null) { host.setSpeed(v) }
        }
    }
}

@Composable
private fun PicturePanel(host: PlayerHost, ui: PlayerUiState) {
    val fr = remember { FocusRequester() }
    FocusFirstSelected(fr)
    @Suppress("UNUSED_VARIABLE") val tick = ui.settingsTick
    val modes = listOf(
        AspectRatioFrameLayout.RESIZE_MODE_FIT to "Fit (original)",
        AspectRatioFrameLayout.RESIZE_MODE_ZOOM to "Fill screen (crop)",
        AspectRatioFrameLayout.RESIZE_MODE_FILL to "Stretch",
    )
    val sizes = listOf("Small", "Medium", "Large", "Extra large")
    val styles = listOf("White with shadow", "On a dark box")
    val colors = listOf("Bright white", "Dim white (70% HDR)", "Soft gray (55% HDR)", "Warm yellow")
    val offsets = listOf("Default position", "Higher", "Highest", "Lower")
    PanelTitle("Picture & subtitles")
    LazyColumn(contentPadding = PaddingValues(bottom = 40.dp)) {
        item { Text("Zoom", color = C.Dim, fontSize = 14.sp, modifier = Modifier.padding(start = 14.dp, bottom = 4.dp)) }
        itemsIndexed(modes) { _, (m, label) ->
            OptionRow(label, ui.resize == m, if (ui.resize == m) fr else null) { host.setResize(m) }
        }
        item { Text("Video & sports", color = C.Dim, fontSize = 14.sp, modifier = Modifier.padding(start = 14.dp, top = 16.dp, bottom = 4.dp)) }
        item {
            OptionRow(
                "Software video decoder", ui.forceSwVideo,
                sub = "Turn on if this stream shows green or corrupt frames",
            ) { host.toggleSoftwareVideo() }
        }
        item {
            OptionRow(
                "Spoiler-free mode", ui.spoilerFree,
                sub = "Hides total duration and end time on replays",
            ) { host.setSpoilerFree(!ui.spoilerFree) }
        }
        item { Text("Subtitle size", color = C.Dim, fontSize = 14.sp, modifier = Modifier.padding(start = 14.dp, top = 16.dp, bottom = 4.dp)) }
        itemsIndexed(sizes) { i, label -> OptionRow(label, host.subSize() == i) { host.setSubSize(i) } }
        item { Text("Subtitle style", color = C.Dim, fontSize = 14.sp, modifier = Modifier.padding(start = 14.dp, top = 16.dp, bottom = 4.dp)) }
        itemsIndexed(styles) { i, label -> OptionRow(label, host.subStyle() == i) { host.setSubStyle(i) } }
        item { Text("Subtitle color (HDR)", color = C.Dim, fontSize = 14.sp, modifier = Modifier.padding(start = 14.dp, top = 16.dp, bottom = 4.dp)) }
        itemsIndexed(colors) { i, label -> OptionRow(label, host.subColor() == i) { host.setSubColor(i) } }
        item { Text("Subtitle height", color = C.Dim, fontSize = 14.sp, modifier = Modifier.padding(start = 14.dp, top = 16.dp, bottom = 4.dp)) }
        itemsIndexed(offsets) { i, label -> OptionRow(label, host.subOffset() == i) { host.setSubOffset(i) } }
    }
}

@Composable
private fun EpisodesPanel(host: PlayerHost) {
    val fr = remember { FocusRequester() }
    FocusFirstSelected(fr)
    val current = host.episodes.indexOfFirst { it.id == host.currentVideoId }.coerceAtLeast(0)
    PanelTitle("Episodes")
    LazyColumn(contentPadding = PaddingValues(bottom = 40.dp)) {
        itemsIndexed(host.episodes) { i, ep ->
            OptionRow(ep.title, ep.id == host.currentVideoId, if (i == current) fr else null, sub = ep.label) {
                if (ep.id != host.currentVideoId) host.openEpisode(ep.id)
            }
        }
    }
}

@Composable
private fun InfoPanel(ui: PlayerUiState) {
    val fr = remember { FocusRequester() }
    FocusFirstSelected(fr)
    PanelTitle("Playback info")
    Box(Modifier.focusRequester(fr).focusable()) {
        Text(ui.info, color = Color(0xFFDDDDDD), fontSize = 15.sp, lineHeight = 24.sp)
    }
}

/** Offered after repeated stalls: this copy needs more speed than the connection gives. */
@Composable
private fun TooHeavyCard(host: PlayerHost, needMbps: Int, haveMbps: Int, modifier: Modifier) {
    val fr = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        withFrameNanos { }
        tryFocus(fr)
    }
    Column(
        modifier.width(560.dp).background(Color(0xF0141414), RoundedCornerShape(12.dp)).padding(24.dp),
    ) {
        // Your connection is plenty for it: the source itself is slow, not too big.
        val sourceSlow = needMbps > 0 && haveMbps > 0 && haveMbps >= needMbps * 2
        Text(
            if (sourceSlow) "This source keeps stopping to load" else "This copy is too heavy for your connection",
            color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            when {
                sourceSlow -> "Your connection is fine (about $haveMbps Mbps; this needs about $needMbps). The source is slow to send it — another one will likely play smoothly."
                needMbps > 0 && haveMbps > 0 -> "It needs about $needMbps Mbps; your TV is getting about $haveMbps Mbps, so it keeps stopping to load."
                else -> "It keeps stopping to load: the source can't keep up."
            },
            color = C.Dim, fontSize = 15.sp, lineHeight = 21.sp,
        )
        Spacer(Modifier.height(18.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            ActionButton(
                text = if (sourceSlow) "Try another source" else "Switch to a lighter copy",
                icon = PlayerIcons.Play, focusRequester = fr, onClick = { host.switchLighter() },
            )
            ActionButton(text = "Keep this one", onClick = { host.keepHeavy() })
        }
        Spacer(Modifier.height(10.dp))
        Text("Keep this one (or Back) waits for a longer buffer, about a minute, then carries on.", color = Color(0xFF8A8A8A), fontSize = 12.sp)
    }
}


@Composable
private fun SourcesPanel(host: PlayerHost, ui: PlayerUiState) {
    val fr = remember { FocusRequester() }
    FocusFirstSelected(fr)
    PanelTitle("Switch source")
    LazyColumn(contentPadding = PaddingValues(bottom = 40.dp)) {
        itemsIndexed(ui.sources) { _, src ->
            val sel = src.index == ui.sourceIndex
            OptionRow(src.label, sel, if (sel) fr else null, sub = src.detail.ifBlank { null }) {
                if (!sel) host.switchSource(src.index)
            }
        }
    }
}

@Composable
private fun ChannelsPanel(host: PlayerHost, ui: PlayerUiState) {
    val fr = remember { FocusRequester() }
    FocusFirstSelected(fr)
    PanelTitle("Live games")
    LazyColumn(contentPadding = PaddingValues(bottom = 40.dp)) {
        if (ui.multiviewTitle != null) {
            item {
                OptionRow("Exit 2-Up Split-Screen", false, fr, sub = "Return to single full-screen game") { host.stopMultiview() }
            }
            item {
                OptionRow("Swap audio focus", false, sub = "Currently listening to " + if (ui.multiviewFocus == 0) host.title else ui.multiviewTitle) {
                    host.swapMultiviewAudio()
                }
            }
            item {
                OptionRow("Expand active game full-screen", false) { host.expandMultiview() }
            }
        }
        ui.lastChannel?.let { prev ->
            item {
                OptionRow("Back to ${prev.name}", false, if (ui.multiviewTitle == null) fr else null, sub = "Last watched game") {
                    host.switchLastChannel()
                }
            }
        }
        itemsIndexed(ui.channels) { i, ch ->
            val isCurrent = ch.id == host.currentVideoId || ch.name.equals(host.title, ignoreCase = true)
            val useFr = i == 0 && ui.multiviewTitle == null && ui.lastChannel == null
            OptionRow(ch.name, isCurrent, if (useFr) fr else null, sub = ch.row.ifBlank { "Watch full-screen" }) {
                if (!isCurrent) host.switchChannel(ch)
            }
            if (!isCurrent) {
                OptionRow("  ↳ Open in 2-Up Split-Screen", false, sub = "Watch alongside ${host.title}") {
                    host.startMultiview(ch)
                }
            }
        }
    }
}

@Composable
private fun ChaptersPanel(host: PlayerHost, ui: PlayerUiState) {
    val fr = remember { FocusRequester() }
    FocusFirstSelected(fr)
    val currentIdx = ui.chapters.indexOfLast { it.first <= ui.position }.coerceAtLeast(0)
    PanelTitle("Chapters")
    LazyColumn(contentPadding = PaddingValues(bottom = 40.dp)) {
        itemsIndexed(ui.chapters) { i, (ms, name) ->
            OptionRow(name.ifBlank { "Chapter ${i + 1}" }, i == currentIdx, if (i == currentIdx) fr else null, sub = formatTime(ms)) {
                host.seekToChapter(ms)
            }
        }
    }
}

@Composable
private fun SleepPanel(host: PlayerHost, ui: PlayerUiState) {
    val fr = remember { FocusRequester() }
    FocusFirstSelected(fr)
    val presets = listOf(0 to "Off", 15 to "15 minutes", 30 to "30 minutes", 45 to "45 minutes", 60 to "60 minutes", 90 to "90 minutes")
    PanelTitle("Sleep timer")
    LazyColumn(contentPadding = PaddingValues(bottom = 40.dp)) {
        itemsIndexed(presets) { i, (min, label) ->
            val selected = !ui.sleepEndOfEp && ((min == 0 && ui.sleepTimerSec <= 0) || (min > 0 && ui.sleepTimerSec > 0 && (ui.sleepTimerSec + 59) / 60 in (min - 1)..min))
            OptionRow(label, selected, if (i == 0) fr else null) { host.setSleepTimer(min, endOfEpisode = false) }
        }
        if (host.next != null || !ui.live) {
            item {
                OptionRow("End of current video", ui.sleepEndOfEp, sub = "Pauses and exits when this finishes") {
                    host.setSleepTimer(0, endOfEpisode = true)
                }
            }
        }
    }
}
