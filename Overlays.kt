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

internal fun tryRequestFocus(fr: FocusRequester) {
    try {
        fr.requestFocus()
    } catch (e: Exception) {
        // not attached
    }
}

// ---------------------------------------------------------------- long-press menu

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun CardMenuOverlay(model: AppModel) {
    val m = model.cardMenu ?: return
    val meta = m.item.meta
    val firstFr = remember { FocusRequester() }
    LaunchedEffect(m) {
        withFrameNanos { }
        tryRequestFocus(firstFr)
    }
    Box(Modifier.fillMaxSize().background(Color(0xCC000000)), contentAlignment = Alignment.Center) {
        Column(
            Modifier.width(420.dp)
                // Taller than the screen with many options: it scrolls, following the focus.
                .heightIn(max = 500.dp)
                .focusProperties { exit = { FocusRequester.Cancel } }
                .focusGroup()
                .background(Color(0xFF181818), RoundedCornerShape(10.dp))
                .verticalScroll(androidx.compose.foundation.rememberScrollState())
                .padding(24.dp),
        ) {
            val isSport = m.browse?.sportsOnly == true || com.maxim.marquee.data.Repo.isLiveType(meta.type)
            val displayTitle = if (isSport) com.maxim.marquee.data.SportsFormat.cleanTitle(meta.name).first else meta.name
            Text(displayTitle, color = Color.White, fontSize = 21.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            m.item.badge?.let { Text(it, color = C.Dim, fontSize = 13.sp, modifier = Modifier.padding(top = 2.dp)) }
            m.item.progress?.takeIf { m.fromContinue && it < 1f }?.let {
                Spacer(Modifier.height(8.dp))
                ProgressLine(it, Modifier.fillMaxWidth())
            }
            Spacer(Modifier.height(14.dp))
            val titleOpts = mutableListOf<Triple<String, String, () -> Unit>>()
            val rowOpts = mutableListOf<Triple<String, String, () -> Unit>>()
            val series = meta.type == "series"
            val ep = m.item.badge?.substringAfter("· ")?.takeIf { series && it.startsWith("S") }
            if (m.fromContinue && m.item.videoId != null) {
                val started = (m.item.progress ?: 0f) > 0.02f
                titleOpts += Triple("▶", (if (started) "Resume" else "Play") + (ep?.let { " $it" } ?: "")) { model.closeCardMenu(); model.resume(m.item) }
                if (started) titleOpts += Triple("↺", "Start over") { model.closeCardMenu(); model.resume(m.item, startOver = true) }
                if (series) titleOpts += Triple("⏭", "Next episode") { model.closeCardMenu(); model.playNextOf(m.item) }
                titleOpts += Triple("ℹ", if (series) "Episodes & details" else "Details") { model.closeCardMenu(); model.openDetail(meta) }
                titleOpts += Triple("☰", "Choose a source") { model.closeCardMenu(); model.resume(m.item, chooseSource = true) }
                titleOpts += Triple("✓", if (series) "Mark this episode watched" else "Mark as watched") {
                    model.closeCardMenu(); model.markEpisodeWatched(m.item)
                }
            } else {
                if (isSport) {
                    titleOpts += Triple("▶", "Play now") {
                        model.closeCardMenu()
                        model.play(PlayReq(meta.type, meta.id, meta.defaultVideoId ?: meta.id, meta.name, meta.poster, meta.backdropUrl, null))
                    }
                    titleOpts += Triple("☰", "Choose a source") {
                        model.closeCardMenu()
                        model.play(PlayReq(meta.type, meta.id, meta.defaultVideoId ?: meta.id, meta.name, meta.poster, meta.backdropUrl, null), chooseSource = true)
                    }
                }
                titleOpts += Triple("ℹ", "Details") { model.closeCardMenu(); model.openDetail(meta) }
                if (m.item.videoId != null) titleOpts += Triple("▶", "Resume") { model.closeCardMenu(); model.resume(m.item) }
            }
            if (!isSport && !com.maxim.marquee.data.Emby.isEmby(meta.id)) {
                val inList = model.inMyList(meta.id)
                titleOpts += Triple(if (inList) "−" else "+", if (inList) "Remove from My List" else "Add to My List") {
                    model.toggleMyList(meta); model.closeCardMenu()
                }
            }
            if (meta.type == "series" || (meta.type == "movie" && !m.fromContinue)) {
                titleOpts += Triple("✓", if (meta.type == "series") "Mark show as watched" else "Mark as watched") {
                    model.markWatched(meta); model.closeCardMenu()
                }
            }
            if (m.fromContinue) titleOpts += Triple("✕", "Remove from Continue Watching") { model.dismissContinue(m.item); model.closeCardMenu() }
            if (isSport) {
                val teams = com.maxim.marquee.data.SportsFormat.extractTeams(meta.name)
                teams.forEach { team ->
                    val pinned = model.isTeamPinned(team)
                    titleOpts += Triple("★", if (pinned) "Unpin $team" else "Pin $team") {
                        model.closeCardMenu(); model.togglePinnedTeam(team)
                    }
                }
                titleOpts += Triple("★", "Manage pinned teams…") { model.closeCardMenu(); model.openPinnedTeams() }
                titleOpts += Triple("↻", "Refresh sports now") { model.closeCardMenu(); model.refreshSports(force = true) }
            }
            m.rowTitle?.takeIf { !m.fromContinue }?.let { title ->
                val pinnedRow = model.isRowPinned(title)
                rowOpts += Triple("★", if (pinnedRow) "Unpin \"$title\"" else "Pin \"$title\" to top") {
                    model.closeCardMenu(); model.togglePinRow(title)
                }
                rowOpts += Triple("↑", "Move \"$title\" up") { model.closeCardMenu(); model.moveRow(m.browse, title, -1) }
                rowOpts += Triple("↓", "Move \"$title\" down") { model.closeCardMenu(); model.moveRow(m.browse, title, 1) }
                rowOpts += Triple("⊘", "Hide \"$title\"") { model.closeCardMenu(); model.hideRow(title) }
            }

            var optIdx = 0
            @Composable
            fun renderOption(glyph: String, label: String, action: () -> Unit) {
                val isFirst = optIdx == 0
                optIdx++
                Tile(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
                    shape = RoundedCornerShape(8.dp),
                    focusedScale = 1.02f, border = false,
                    focusRequester = if (isFirst) firstFr else null,
                    onClick = action,
                ) { f ->
                    Row(
                        Modifier.fillMaxWidth()
                            .background(if (f) Color.White else Color(0x18FFFFFF), RoundedCornerShape(8.dp))
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            glyph,
                            color = if (f) Color.Black else Color(0xFFBDBDBD),
                            fontSize = 15.sp, fontWeight = FontWeight.Bold,
                            modifier = Modifier.width(24.dp),
                        )
                        Text(
                            label,
                            color = if (f) Color.Black else Color.White,
                            fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            titleOpts.forEach { (g, l, a) -> renderOption(g, l, a) }
            if (rowOpts.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                Box(Modifier.fillMaxWidth().height(1.dp).background(Color(0x26FFFFFF)))
                Spacer(Modifier.height(8.dp))
                Text("ROW LAYOUT", color = Color(0xFF8A8A8A), fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 6.dp, bottom = 4.dp))
                rowOpts.forEach { (g, l, a) -> renderOption(g, l, a) }
            }
        }
    }
}

// ---------------------------------------------------------------- loading overlay

@Composable
fun LoadingOverlay(req: PlayReq) {
    Box(Modifier.fillMaxSize().background(C.Bg)) {
        Backdrop(req.background, Modifier.align(Alignment.TopEnd).fillMaxWidth(0.75f).fillMaxHeight())
        Box(Modifier.fillMaxSize().background(Color(0x88000000)))
        Column(Modifier.align(Alignment.CenterStart).padding(start = 64.dp)) {
            Text(req.name, color = Color.White, fontSize = 34.sp, fontWeight = FontWeight.Bold, maxLines = 2)
            req.episode?.let { Text(it, color = C.Dim, fontSize = 17.sp, modifier = Modifier.padding(top = 6.dp)) }
            Spacer(Modifier.height(24.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(color = C.Red, modifier = Modifier.size(26.dp), strokeWidth = 3.dp)
                Spacer(Modifier.width(14.dp))
                Text("Finding the best source…", color = Color.White, fontSize = 17.sp)
            }
            Spacer(Modifier.height(10.dp))
            Text("Press Back to cancel", color = C.Dim, fontSize = 13.sp)
        }
    }
}


// ---------------------------------------------------------------- update banner

@Composable
fun UpdateBanner(text: String, progress: Float) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopEnd) {
        Column(
            Modifier.padding(top = 24.dp, end = 32.dp).width(360.dp)
                .background(Color(0xF01A1A1A), RoundedCornerShape(8.dp)).padding(16.dp),
        ) {
            Text(text, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            if (progress >= 0f) {
                Spacer(Modifier.height(10.dp))
                ProgressLine(progress, Modifier.fillMaxWidth())
            }
        }
    }
}

