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

// ---------------------------------------------------------------- sources

@Composable
fun StreamsScreen(model: AppModel, s: Screen.Streams) {
    val results = remember(s) { mutableStateMapOf<Int, Pair<Addon, List<StreamItem>>>() }
    var done by remember(s) { mutableStateOf(false) }
    LaunchedEffect(s) {
        Repo.streamsFlow(s.req.type, s.req.videoId).collect { (i, a, list) -> results[i] = a to list }
        done = true
    }
    val flat = results.keys.sorted().flatMap { k -> results.getValue(k).second }
    // A few clear choices instead of the raw list: duplicates folded, best for this TV first,
    // three per quality (the rest one press away).
    val SG = com.maxim.marquee.data.SourceGroups
    val ranked = remember(flat) { model.rankedSources(s.req, flat) }
    val allGroups = remember(ranked) { SG.group(ranked.first, ranked.second) }
    val ordered = remember(ranked) { SG.dedupe(ranked.first) }
    // Quality buttons above the list: "4K" shows only the 4K sections, and so on.
    var filter by remember(s) { mutableStateOf("") }
    val tiers = remember(allGroups) { allGroups.map { it.tier }.filter { it.isNotEmpty() }.distinct() }
    val groups = if (filter.isEmpty() || filter !in tiers) allGroups else allGroups.filter { it.tier == filter || it.key == "server" }
    val open = remember(s) { mutableStateMapOf<String, Boolean>() }
    val firstFr = remember { FocusRequester() }
    val best = allGroups.firstOrNull { it.key == "best" }?.items?.firstOrNull()
    LaunchedEffect(flat.isNotEmpty()) {
        if (flat.isNotEmpty()) {
            withFrameNanos { }
            tryRequestFocus(firstFr)
        }
    }

    // Same look as the title's own page: its artwork behind, tinted with its main colour, and
    // the list in a panel on the right.
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val accent by androidx.compose.runtime.produceState<Accent?>(Accent.cached(s.req.background), s.req.background) {
        value = Accent.of(ctx, s.req.background)
    }
    val shade by androidx.compose.animation.animateColorAsState(accent?.shade ?: C.Bg, tween(450), label = "shade")
    val panel by androidx.compose.animation.animateColorAsState(accent?.panel ?: Color(0xE6151515), tween(450), label = "panel")
    Box(Modifier.fillMaxSize().background(shade)) {
        Backdrop(s.req.background, Modifier.fillMaxSize(), wide = true, dim = 0.4f, shade = shade)
        Row(Modifier.fillMaxSize()) {
            Column(Modifier.width(330.dp).padding(start = 64.dp, top = 44.dp, end = 22.dp)) {
                Text("SOURCES", color = C.Red, fontSize = 12.sp, fontWeight = FontWeight.Black, letterSpacing = 2.sp)
                Spacer(Modifier.height(8.dp))
                Text(s.req.name, color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Bold, lineHeight = 34.sp, maxLines = 3)
                s.req.episode?.let {
                    Spacer(Modifier.height(6.dp))
                    Text(it, color = C.Dim, fontSize = 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                Spacer(Modifier.height(18.dp))
                Text(
                    when {
                        flat.isEmpty() && !done -> "Finding sources…"
                        flat.isEmpty() -> "No playable sources found"
                        ordered.size == 1 -> "1 choice"
                        else -> "${ordered.size} different choices"
                    },
                    color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
                )
                if (flat.size > ordered.size) {
                    Text(
                        "${flat.size} found, ${flat.size - ordered.size} were the same file listed again",
                        color = C.Dim, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(top = 4.dp),
                    )
                }
                if (!done) {
                    Spacer(Modifier.height(14.dp))
                    CircularProgressIndicator(color = C.Red, modifier = Modifier.size(28.dp), strokeWidth = 3.dp)
                }
                if (done && flat.isEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Check that Duck Streams (or another stream addon) is installed and your debrid account is active.",
                        color = C.Dim, fontSize = 13.sp, lineHeight = 18.sp,
                    )
                }
                if (ordered.isNotEmpty()) {
                    Spacer(Modifier.height(16.dp))
                    Text(
                        "Grouped by quality and kind of release, biggest file first.",
                        color = C.Dim, fontSize = 13.sp, lineHeight = 18.sp,
                    )
                }
            }
            Column(
                Modifier.weight(1f).fillMaxHeight()
                    .padding(top = 30.dp, end = 26.dp, bottom = 22.dp)
                    .background(panel, RoundedCornerShape(18.dp))
                    .border(1.dp, Color(0x24FFFFFF), RoundedCornerShape(18.dp))
                    .padding(horizontal = 12.dp, vertical = 12.dp),
            ) {
                if (tiers.size > 1) {
                    Row(Modifier.padding(start = 2.dp, bottom = 4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        (listOf("") + tiers).forEach { t ->
                            val label = when (t) { "" -> "All"; "4k" -> "4K"; "1080" -> "1080p"; "720" -> "720p"; "sd" -> "SD"; else -> "Unknown" }
                            val on = filter == t
                            // (same tabs as on a title's page: moving onto one selects it)
                            Tile(focusedScale = 1f, border = false, shape = RoundedCornerShape(16.dp), onFocus = { filter = t }, onClick = { filter = t }) { f ->
                                Text(
                                    label,
                                    color = if (f) Color.Black else if (on) Color.White else Color(0xFF9E9E9E),
                                    fontSize = 14.sp, fontWeight = if (on || f) FontWeight.Bold else FontWeight.Medium,
                                    modifier = Modifier
                                        .background(if (f) Color.White else if (on) Color(0x26FFFFFF) else Color.Transparent)
                                        .padding(horizontal = 14.dp, vertical = 6.dp),
                                )
                            }
                        }
                    }
                }
                LazyColumn(
                    Modifier.weight(1f).fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    contentPadding = PaddingValues(bottom = 40.dp, top = 2.dp, start = 4.dp, end = 4.dp),
                ) {
                    groups.forEach { g ->
                        val all = open[g.key] == true
                        // (the "another episode" ones stay folded until asked for)
                        val shownCount = if (all) g.items.size else if (g.key == "wrong") 0 else minOf(SOURCES_PER_GROUP, g.items.size)
                        item(key = "h|${g.key}") {
                            Row(Modifier.padding(start = 6.dp, top = 12.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.width(3.dp).height(15.dp).background(C.Red, RoundedCornerShape(2.dp)))
                                Spacer(Modifier.width(9.dp))
                                Text(g.title, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                                Spacer(Modifier.width(10.dp))
                                Text(
                                    g.note ?: if (g.items.size == 1) "1 choice" else "${g.items.size} choices",
                                    color = Color(0xFF8A8A8A), fontSize = 12.sp,
                                )
                            }
                        }
                        items(shownCount, key = { i -> "s|${g.key}|$i|${g.items[i].url}" }) { i ->
                            val st = g.items[i]
                            SourceRow(st, isBest = g.key == "best", fr = if (g.key == "best") firstFr else null) {
                                model.playFromList(s.req, ordered, ordered.indexOf(st).coerceAtLeast(0))
                            }
                        }
                        if (g.items.size > shownCount) item(key = "m|${g.key}") {
                            Tile(
                                modifier = Modifier.padding(start = 8.dp, top = 2.dp),
                                shape = RoundedCornerShape(16.dp),
                                focusedScale = 1.02f, border = false,
                                onClick = { open[g.key] = true },
                            ) { f ->
                                Text(
                                    if (shownCount == 0) "Show them (${g.items.size})" else "Show ${g.items.size - shownCount} more  ›",
                                    color = if (f) Color.Black else Color(0xFFCFCFCF), fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.background(if (f) Color.White else Color(0x1AFFFFFF)).padding(horizontal = 14.dp, vertical = 6.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private const val SOURCES_PER_GROUP = 3

/**
 * One source. Top line: what it is (Blu-ray Remux, WEB…), the cut (IMAX, Extended), picture and
 * sound. Under it the file's name. On the right, large: its size.
 */
@Composable
private fun SourceRow(st: StreamItem, isBest: Boolean, fr: FocusRequester?, onClick: () -> Unit) {
    val SG = com.maxim.marquee.data.SourceGroups
    val size = remember(st) { st.quality.sizeMb?.let { com.maxim.marquee.data.Quality.sizeLabel(it) } }
    val file = remember(st) { (st.fileName ?: st.title.lineSequence().firstOrNull { it.isNotBlank() } ?: st.name).trim() }
    val from = remember(st) { st.name.lineSequence().firstOrNull { it.isNotBlank() }?.trim() ?: "" }
    // Focus the way episodes show it: the row lifts with a white outline.
    Tile(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        focusedScale = 1.02f,
        border = true,
        focusRequester = fr,
        onClick = onClick,
    ) { hasFocus ->
        val f = false // (text keeps its colours; the outline shows the focus)
        Row(
            Modifier.fillMaxWidth()
                .background(if (hasFocus) Color(0xFF2A2A2A) else Color(0x12FFFFFF))
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                // (a second line when there are many, never squeezed)
                @OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
                androidx.compose.foundation.layout.FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    if (isBest) {
                        Text(
                            "BEST MATCH", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Black, letterSpacing = 0.8.sp,
                            modifier = Modifier.height(22.dp).background(C.Red, RoundedCornerShape(4.dp)).padding(horizontal = 7.dp)
                                .wrapContentHeight(Alignment.CenterVertically),
                        )
                    }
                    SourceBadges(st)
                }
                Text(
                    file, color = if (hasFocus) Color(0xFFD0D0D0) else Color(0xFF9A9A9A), fontSize = 12.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 5.dp),
                )
            }
            Spacer(Modifier.width(14.dp))
            Column(horizontalAlignment = Alignment.End, modifier = Modifier.widthIn(min = 84.dp, max = 150.dp)) {
                Text(
                    size ?: "Size unknown", color = if (f) Color.Black else if (size != null) Color.White else Color(0xFF8A8A8A),
                    fontSize = if (size != null) 17.sp else 12.sp, fontWeight = FontWeight.Bold, maxLines = 1,
                )
                if (from.isNotEmpty() && st.embyId == null) {
                    Text(
                        from, color = if (f) Color(0xFF444444) else Color(0xFF8A8A8A), fontSize = 11.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun Badge(text: String, focused: Boolean) {
    val accent = when (text) {
        "4K", "DV", "HDR", "HDR10+", "Atmos", "REMUX" -> true
        else -> false
    }
    Text(
        text,
        color = when {
            focused -> Color.White
            accent -> Color.Black
            else -> Color.White
        },
        fontSize = 11.sp,
        fontWeight = FontWeight.Bold,
        modifier = Modifier
            .background(
                when {
                    focused -> Color(0xFF333333)
                    accent -> Color(0xFFE6E6E6)
                    else -> Color(0x40FFFFFF)
                },
                RoundedCornerShape(3.dp),
            )
            .padding(horizontal = 6.dp, vertical = 2.dp),
    )
}

