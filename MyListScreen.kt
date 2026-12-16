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

// ---------------------------------------------------------------- my list

@Composable
fun MyListScreen(model: AppModel) {
    var typeFilter by remember { mutableIntStateOf(0) }
    var sortAlpha by remember { mutableStateOf(false) }
    val raw = model.library.filter { it.inMyList }
    val items = remember(raw, typeFilter, sortAlpha) {
        val filtered = when (typeFilter) {
            1 -> raw.filter { it.type == "movie" }
            2 -> raw.filter { it.type == "series" }
            3 -> raw.filter { com.maxim.marquee.data.Emby.isEmby(it.id) || com.maxim.marquee.data.Emby.hasTitle(it.id) }
            else -> raw
        }
        if (sortAlpha) filtered.sortedBy { it.name.lowercase() } else filtered.sortedByDescending { it.mtime }
    }
    var focusedMeta by remember { mutableStateOf<MetaItem?>(null) }
    val firstFr = remember { FocusRequester() }
    LaunchedEffect(model.contentFocusTick, items.isNotEmpty()) {
        if (model.contentFocusTick > model.handledTick && items.isNotEmpty()) {
            model.handledTick = model.contentFocusTick
            withFrameNanos { }
            tryRequestFocus(firstFr)
        }
    }
    Box(Modifier.fillMaxSize()) {
        val bgUrl = focusedMeta?.backdropUrl ?: items.firstOrNull()?.let { MetaItem(id = it.id, type = it.type, name = it.name, poster = it.poster).backdropUrl }
        if (bgUrl != null) {
            Backdrop(bgUrl, Modifier.fillMaxSize(), wide = true, dim = 0.62f)
        }
        Column(Modifier.fillMaxSize().padding(start = RAIL + 24.dp, top = 26.dp, end = 24.dp)) {
            Row(verticalAlignment = Alignment.Bottom, modifier = Modifier.fillMaxWidth()) {
                Text("My List", color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.width(12.dp))
                Text("${items.size} titles", color = Color(0xFFA0A0A0), fontSize = 14.sp, modifier = Modifier.padding(bottom = 4.dp))
                focusedMeta?.let { fm ->
                    Spacer(Modifier.width(20.dp))
                    val cached = Repo.cachedMeta(fm.type, fm.id)
                    val summary = listOfNotNull(
                        fm.name,
                        cached?.releaseInfo,
                        cached?.imdbRating?.let { "★ $it" },
                    ).joinToString("  ·  ")
                    Text(
                        summary,
                        color = Color(0xFFDADADA), fontSize = 14.sp, fontWeight = FontWeight.Medium,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(bottom = 4.dp),
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChipPill("All", typeFilter == 0) { typeFilter = 0 }
                FilterChipPill("Movies", typeFilter == 1) { typeFilter = 1 }
                FilterChipPill("Series", typeFilter == 2) { typeFilter = 2 }
                if (com.maxim.marquee.data.Emby.connected) FilterChipPill("On Server", typeFilter == 3) { typeFilter = 3 }
                FilterChipPill(if (sortAlpha) "Sort: A–Z" else "Sort: Recent", sortAlpha) { sortAlpha = !sortAlpha }
            }
            Spacer(Modifier.height(12.dp))
            if (items.isEmpty()) {
                Centered("Your list is empty", "Titles you add to your Stremio library show up here")
            } else {
                LazyVerticalGrid(
                    state = model.myListGrid,
                    columns = GridCells.Adaptive(CARD_W),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                    contentPadding = PaddingValues(8.dp, 8.dp, 8.dp, 80.dp),
                ) {
                    itemsIndexed(items, key = { _, e -> e.id }) { i, e ->
                        val meta = MetaItem(id = e.id, type = e.type, name = e.name, poster = e.poster, posterShape = e.posterShape)
                        val fr = if (i == 0) firstFr else remember { FocusRequester() }
                        LaunchedEffect(Unit) {
                            if (i == model.myListFocus) {
                                withFrameNanos { }
                                tryRequestFocus(fr)
                                model.myListFocus = -1
                            }
                        }
                        val prog = model.progressByMeta[e.id]
                        PosterCard(
                            item = CardItem(meta, progress = prog),
                            width = CARD_W,
                            ribbon = model.ribbonFor(meta),
                            focusRequester = fr,
                            onFocus = { focusedMeta = meta },
                            onClick = { model.myListFocus = i; model.openDetail(meta) },
                        )
                    }
                }
            }
        }
    }
}

