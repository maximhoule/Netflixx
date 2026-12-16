package com.maxim.marquee.ui

import androidx.compose.foundation.layout.heightIn

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.maxim.marquee.AppModel
import com.maxim.marquee.BrowseState
import com.maxim.marquee.PlayReq
import com.maxim.marquee.RowModel
import com.maxim.marquee.RowSource
import com.maxim.marquee.Screen
import com.maxim.marquee.data.Addon
import com.maxim.marquee.data.CardItem
import com.maxim.marquee.data.MetaItem
import com.maxim.marquee.data.Repo
import com.maxim.marquee.data.Store
import com.maxim.marquee.data.StreamItem
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// ---------------------------------------------------------------- settings

@Composable
fun SettingsScreen(model: AppModel) {
    var version by remember { mutableIntStateOf(0) }
    val firstFr = remember { FocusRequester() }
    val scope = rememberCoroutineScope()
    LaunchedEffect(model.contentFocusTick) {
        if (model.contentFocusTick > model.handledTick) {
            model.handledTick = model.contentFocusTick
            withFrameNanos { }
            tryRequestFocus(firstFr)
        }
    }
    fun onOff(v: Boolean) = if (v) "On" else "Off"
    if (version < 0) return // reading version re-renders the values below after each toggle
    val langName = Store.subtitleLanguages.firstOrNull { it.first == Store.subLang }?.second ?: Store.subLang

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(start = RAIL + 24.dp, end = 120.dp, top = 36.dp, bottom = 80.dp),
        verticalArrangement = Arrangement.spacedBy(26.dp),
    ) {
        Text("Settings", color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.Bold)
        SettingsGroup("Account", "Who's watching and how you sign in") {
            SettingRow(
                "Profile", Store.activeProfile.name,
                "Each profile has its own Stremio account, Continue Watching, My List and settings · select to switch or add",
                firstFr,
            ) { model.openProfiles() }
            model.copySources().forEach { p ->
                SettingRow("Copy addons from ${p.name}", "", "Replaces this account's Stremio addons with ${p.name}'s") { model.offerCopyFrom = p }
            }
            SettingRow("Set up from your phone", "", "Scan a QR code to sign in to Stremio, Emby, Trakt and TMDB without the remote") {
                model.stack.add(com.maxim.marquee.Screen.PhoneSetup)
            }
            SettingRow("Signed in as", Store.email ?: "", "Select to sign out") { model.signOut() }
        }
        SettingsGroup("Playback", "How titles start, at what quality, and what comes next") {
            SettingRow("Play the best source automatically", onOff(Store.autoplay), "Off shows the source list every time") {
                Store.autoplay = !Store.autoplay; version++
            }
            SettingRow(
                "Max quality",
                when (Store.maxQuality) { 2160 -> "4K"; 1080 -> "1080p"; 720 -> "720p"; else -> "Best available" },
                "Caps the source picked automatically; lower it if your connection or box struggles",
            ) {
                val opts = listOf(0, 2160, 1080, 720)
                Store.maxQuality = opts[(opts.indexOf(Store.maxQuality).coerceAtLeast(0) + 1) % opts.size]; version++
            }
            SettingRow("Autoplay next episode", onOff(Store.autoNext)) { Store.autoNext = !Store.autoNext; version++ }
            SettingRow("Skip intros automatically", onOff(Store.autoSkipIntro), "Otherwise a Skip Intro button appears (IntroDB data)") {
                Store.autoSkipIntro = !Store.autoSkipIntro; version++
            }
            SettingRow("Match frame rate", onOff(Store.matchFrameRate), "Switches the TV to 24p/25p/etc. for smoother motion") {
                Store.matchFrameRate = !Store.matchFrameRate; version++
            }
            SettingRow(
                "Tunneled 4K/HDR playback", onOff(Store.tunneledPlayback),
                "Hardware A/V sync for smoother 4K60 sports & remuxes (bypasses Night mode / Dialogue boost when active)",
            ) { Store.tunneledPlayback = !Store.tunneledPlayback; version++ }
            SettingRow("Sync progress to Stremio", onOff(Store.syncProgress), "Keeps Continue Watching in step with your other devices") {
                Store.syncProgress = !Store.syncProgress; version++
            }
            SettingRow("Player", if (Store.externalPlayer) "External app" else "Built-in", "External sends videos to VLC, Just Player, MX Player…") {
                Store.externalPlayer = !Store.externalPlayer; version++
            }
        }
        SettingsGroup("Sound", "For TV speakers, a soundbar or a receiver") {
            val presetLabel = when {
                !Store.passthrough && Store.stereoDownmix -> "TV Speakers"
                Store.passthrough && Store.convertDts && Store.stereoDownmix -> "Soundbar"
                Store.passthrough && !Store.convertDts && !Store.stereoDownmix -> "AV Receiver"
                else -> "Custom"
            }
            SettingRow(
                "Audio output preset", presetLabel,
                "One-tap setup for TV speakers, soundbar (Dolby passthrough), or AV receiver (full lossless bitstream)",
            ) {
                when (presetLabel) {
                    "TV Speakers" -> { Store.passthrough = true; Store.convertDts = true; Store.stereoDownmix = true }
                    "Soundbar" -> { Store.passthrough = true; Store.convertDts = false; Store.stereoDownmix = false }
                    else -> { Store.passthrough = false; Store.convertDts = true; Store.stereoDownmix = true }
                }
                version++
            }
            SettingRow(
                "Audio passthrough", if (Store.passthrough) "Auto" else "Off",
                "Auto sends Dolby / DTS straight to your TV or soundbar. Off decodes it here (try this if you get silence or crackling)",
            ) { Store.passthrough = !Store.passthrough; version++ }
            SettingRow(
                "DTS & TrueHD audio", if (Store.convertDts) "Convert here" else "Pass through if supported",
                "Convert plays them as surround sound on any TV. Pass through sends them untouched (lossless, DTS:X / Atmos) to a receiver that supports them",
            ) { Store.convertDts = !Store.convertDts; version++ }
            SettingRow(
                "Surround sound", if (Store.stereoDownmix) "Stereo (TV speakers)" else "Keep all channels",
                "Stereo folds 5.1 / 7.1 into two channels with full-level voices (louder on a TV). Keep all channels for a receiver",
            ) { Store.stereoDownmix = !Store.stereoDownmix; version++ }
            SettingRow("Night mode", onOff(Store.nightMode), "Evens out loud and quiet scenes and lifts voices · also in the player's audio menu") {
                Store.nightMode = !Store.nightMode; version++
            }
            SettingRow(
                "Dialogue boost", when (Store.dialogueBoost) { 1 -> "+3 dB"; 2 -> "+6 dB"; else -> "Off" },
                "Lifts voices independently without compressing dynamic range",
            ) { Store.dialogueBoost = (Store.dialogueBoost + 1) % 3; version++ }
            SettingRow(
                "Volume boost", if (Store.volumeGainDb == 0) "Off" else "+${Store.volumeGainDb} dB",
                "Raises quiet live sports feeds and web streams",
            ) { Store.volumeGainDb = when (Store.volumeGainDb) { 0 -> 3; 3 -> 6; 6 -> 9; else -> 0 }; version++ }
        }
        SettingsGroup("Subtitles", "Language, size and look") {
            SettingRow("Subtitles on by default", onOff(Store.subsOn), "You can always toggle them with CC in the player") {
                Store.subsOn = !Store.subsOn; version++
            }
            SettingRow("Subtitle language", langName) {
                val langs = Store.subtitleLanguages
                val i = langs.indexOfFirst { it.first == Store.subLang }
                Store.subLang = langs[(i + 1) % langs.size].first; version++
            }
            SettingRow("Subtitle size", listOf("Small", "Medium", "Large", "Extra large")[Store.subSize.coerceIn(0, 3)]) {
                Store.subSize = (Store.subSize + 1) % 4; version++
            }
            SettingRow("Subtitle style", if (Store.subStyle == 1) "On a dark box" else "White with shadow") {
                Store.subStyle = (Store.subStyle + 1) % 2; version++
            }
            SettingRow(
                "Subtitle color (HDR)",
                listOf("Bright white", "Dim white (70% HDR)", "Soft gray (55% HDR)", "Warm yellow")[Store.subColor.coerceIn(0, 3)],
                "Dimmer whites reduce eye strain during HDR10 & Dolby Vision movies",
            ) { Store.subColor = (Store.subColor + 1) % 4; version++ }
            SettingRow(
                "Subtitle height",
                listOf("Default", "Higher", "Highest", "Lower")[Store.subOffset.coerceIn(0, 3)],
            ) { Store.subOffset = (Store.subOffset + 1) % 4; version++ }
        }
        SettingsGroup("Home screen", "What it shows and how it moves") {
            SettingRow(
                "Trailers on the home screen",
                when (Store.trailerMode) { 0 -> "Off"; 2 -> "With sound"; else -> "Muted" },
                "Plays the trailer behind the billboard when you rest on a title",
            ) {
                Store.trailerMode = (Store.trailerMode + 1) % 3; version++
            }
            SettingRow("Expanding cards", onOff(Store.expandCards), "Posters widen into a preview when you rest on them") {
                Store.expandCards = !Store.expandCards; version++
            }
            SettingRow("Sports recaps & highlights", if (Store.showRecaps) "Shown" else "Hidden", "Replays of past games in your sports rows") {
                model.setShowRecaps(!Store.showRecaps); version++
            }
            val tzOpts = com.maxim.marquee.data.SportsFormat.timeZoneOptions
            val tzLabel = tzOpts.firstOrNull { it.first == Store.sportsTimeZone }?.second ?: "TV Local (Auto)"
            SettingRow(
                "Sports game time zone", tzLabel,
                "Converts Eastern Time game schedules to Atlantic or your TV's local clock",
            ) {
                val i = tzOpts.indexOfFirst { it.first == Store.sportsTimeZone }.coerceAtLeast(0)
                Store.sportsTimeZone = tzOpts[(i + 1) % tzOpts.size].first
                model.resortSportsRows()
                version++
            }
            SettingRow(
                "Sports card click", if (Store.sportsDirectPlay) "Play immediately" else "Open details",
                "Play starts live games in one click (Hold OK always opens Details, Sources & Pin Team)",
            ) { Store.sportsDirectPlay = !Store.sportsDirectPlay; version++ }
            SettingRow("Spoiler-free sports replays", onOff(Store.spoilerFreeSports), "Hides total duration and end time so overtime isn't spoiled") {
                Store.spoilerFreeSports = !Store.spoilerFreeSports; version++
            }
            SettingRow(
                "Pinned sports teams",
                Store.pinnedTeams.takeIf { it.isNotEmpty() }?.joinToString(", ") ?: "None",
                "Select individual teams (e.g. Montreal Canadiens) to float to the front of Sports",
            ) { model.openPinnedTeams() }
            val hiddenCount = Store.hiddenRows.size
            if (hiddenCount > 0) {
                SettingRow("Hidden rows", "$hiddenCount hidden", "Select to show them all again") { model.showHiddenRows(); version++ }
            }
            if (Store.pinnedRows.isNotEmpty() || Store.rowOrder.isNotEmpty()) {
                SettingRow("Custom row order", "${Store.pinnedRows.size} pinned", "Select to restore default home row order") {
                    model.resetRowOrder(); version++
                }
            }
        }
        SettingsGroup("Services", "Your server, Trakt, TMDB and Stremio addons") {
            if (com.maxim.marquee.data.Emby.connected) {
                SettingRow(
                    "Emby server",
                    "Connected · ${Store.embyUserName ?: ""}",
                    (Store.embyServer ?: "") + " — select to disconnect",
                ) { model.embySignOut(); version++ }
                SettingRow(
                    "Emby rows",
                    when (Store.embyRows) { 1 -> "Series & Movies tabs"; 2 -> "Everywhere"; else -> "Off" },
                    "\"New in …\" rows from your server. Its titles are always in Continue Watching, search and sources",
                ) { model.setEmbyRows((Store.embyRows + 1) % 3); version++ }
            } else {
                SettingRow("Emby server", "Not connected", "Add your Emby (or Jellyfin) server to see its shows here") {
                    model.stack.add(com.maxim.marquee.Screen.EmbyLogin)
                }
            }
            val trakt = com.maxim.marquee.data.Trakt
            when {
                trakt.connected -> SettingRow("Trakt", "Connected", "Scrobbling, watchlist and recommendations · select to disconnect") {
                    model.traktSignOut(); version++
                }
                trakt.hasKeys -> SettingRow("Trakt", "Not connected", "Select to approve Marquee on trakt.tv") {
                    model.stack.add(com.maxim.marquee.Screen.TraktActivate)
                }
                else -> SettingRow("Trakt", "Not set up", "Add your Trakt keys with \"Set up from your phone\"") {
                    model.stack.add(com.maxim.marquee.Screen.PhoneSetup)
                }
            }
            SettingRow(
                "TMDB key", if (com.maxim.marquee.data.Tmdb.configured) "Saved" else "Not set",
                "Enables movie collections on detail pages",
            ) { model.stack.add(com.maxim.marquee.Screen.PhoneSetup) }
            SettingRow("Reload addons", if (model.syncing) "Loading…" else "${model.addonCount} installed", "Pick up changes made in Stremio") {
                scope.launch { model.start() }
            }
        }
        SettingsGroup("App", "Updates and diagnostics") {
            SettingRow(
                "Update automatically",
                onOff(Store.autoUpdate),
                "Checks every time you open Marquee · installed: build ${com.maxim.marquee.Updater.currentBuild(LocalContext.current)}",
            ) { Store.autoUpdate = !Store.autoUpdate; version++ }
            SettingRow("Check for updates now", "") { model.checkForUpdate(manual = true) }
            val act = LocalContext.current as? android.app.Activity
            SettingRow(
                "Performance overlay", onOff(com.maxim.marquee.PerfMonitor.enabled),
                "Shows how fast the TV draws each frame, in the corner. For tracking down stutter",
            ) {
                act?.let { com.maxim.marquee.PerfMonitor.setEnabled(it, !com.maxim.marquee.PerfMonitor.enabled) }; version++
            }
        }
        Text(
            "Addons: " + Repo.addons.joinToString(", ") { it.name },
            color = C.Dim, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(start = 4.dp),
        )
    }
}

/** A titled group of settings in one rounded card. */
@Composable
private fun SettingsGroup(title: String, description: String, content: @Composable () -> Unit) {
    Column {
        Row(Modifier.padding(start = 4.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(3.dp).height(18.dp).background(C.Red, RoundedCornerShape(2.dp)))
            Spacer(Modifier.width(10.dp))
            Text(title, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.width(12.dp))
            Text(description, color = Color(0xFF8C8C8C), fontSize = 13.sp)
        }
        Column(
            Modifier.fillMaxWidth()
                .background(Color(0x14FFFFFF), RoundedCornerShape(14.dp))
                .border(1.dp, Color(0x1AFFFFFF), RoundedCornerShape(14.dp))
                .padding(6.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) { content() }
    }
}

@Composable
private fun SettingRow(title: String, value: String, hint: String? = null, fr: FocusRequester? = null, onClick: () -> Unit) {
    Tile(
        modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(10.dp),
        focusedScale = 1.01f, border = false, focusRequester = fr, onClick = onClick,
    ) { f ->
        Row(
            Modifier.fillMaxWidth().background(if (f) Color.White else Color.Transparent).padding(horizontal = 18.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(title, color = if (f) Color.Black else Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                hint?.let { Text(it, color = if (f) Color(0xFF555555) else Color(0xFF9A9A9A), fontSize = 12.sp, lineHeight = 16.sp) }
            }
            Spacer(Modifier.width(16.dp))
            if (value == "On" || value == "Off") {
                SettingSwitch(value == "On", f)
            } else if (value.isNotEmpty()) {
                Text(value, color = if (f) Color.Black else Color(0xFFCFCFCF), fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Text("  ›", color = if (f) Color(0xFF555555) else Color(0xFF6A6A6A), fontSize = 18.sp)
            } else {
                Text("›", color = if (f) Color(0xFF555555) else Color(0xFF6A6A6A), fontSize = 18.sp)
            }
        }
    }
}

/** On/off as a switch: red track with the dot to the right when on. */
@Composable
private fun SettingSwitch(on: Boolean, focused: Boolean) {
    Box(
        Modifier.width(44.dp).height(24.dp)
            .background(if (on) C.Red else if (focused) Color(0xFFBDBDBD) else Color(0x40FFFFFF), RoundedCornerShape(12.dp))
            .padding(3.dp),
        contentAlignment = if (on) Alignment.CenterEnd else Alignment.CenterStart,
    ) { Box(Modifier.size(18.dp).background(Color.White, RoundedCornerShape(9.dp))) }
}

