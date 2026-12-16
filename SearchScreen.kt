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

// ---------------------------------------------------------------- search

private val KEYS = ("abcdefghijklmnopqrstuvwxyz1234567890").map { it.toString() }

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SearchScreen(model: AppModel) {
    val b = model.search
    var query by model::searchQuery
    var busy by remember { mutableStateOf(false) }
    val firstKey = remember { FocusRequester() }
    val density = LocalDensity.current
    val rowSpec = remember(density) { PivotSpec(with(density) { 14.dp.toPx() }) }
    val colSpec = remember(density) { PivotSpec(with(density) { 46.dp.toPx() }) }

    LaunchedEffect(Unit) {
        // Coming back from a title: put focus back where it was.
        if (b.lastFocusKey != null) b.pendingFocusKey = b.lastFocusKey
    }
    LaunchedEffect(model.contentFocusTick) {
        if (model.contentFocusTick > model.handledTick) {
            model.handledTick = model.contentFocusTick
            withFrameNanos { }
            tryRequestFocus(firstKey)
        }
    }
    LaunchedEffect(query) {
        if (query == model.searchedQuery) return@LaunchedEffect
        if (query.length < 2) {
            if (query.isEmpty()) { b.reset(emptyList()); model.searchedQuery = "" }
            return@LaunchedEffect
        }
        delay(600)
        busy = true
        val res = Repo.search(query)
        val defs = res.mapIndexed { i, (title, _) -> RowModel("s$i|$title", title, RowSource.Static) }
        b.reset(defs)
        res.forEachIndexed { i, (_, items) ->
            b.rowItems[defs[i].key] = items.map { CardItem(it) }
            b.loaded[defs[i].key] = true
        }
        model.searchedQuery = query
        busy = false
    }

    Row(Modifier.fillMaxSize().padding(start = RAIL + 16.dp, top = 40.dp)) {
        Column(Modifier.width(300.dp)) {
            Text(
                if (query.isEmpty()) "Search" else query,
                color = if (query.isEmpty()) C.Dim else Color.White,
                fontSize = 24.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 4.dp, bottom = 14.dp),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                KeyTile("🎤", Modifier.width(46.dp)) { model.voiceSearch() }
                KeyTile("📱", Modifier.width(46.dp)) { model.stack.add(Screen.PhoneSetup) }
                KeyTile("SPACE", Modifier.weight(1f)) { query += " " }
                KeyTile("⌫", Modifier.width(54.dp)) { query = query.dropLast(1) }
                KeyTile("CLR", Modifier.width(54.dp)) { query = "" }
            }
            Spacer(Modifier.height(6.dp))
            LazyVerticalGrid(
                columns = GridCells.Fixed(6),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth().height(290.dp),
            ) {
                itemsIndexed(KEYS) { i, k ->
                    KeyTile(k.uppercase(), Modifier.fillMaxWidth(), if (i == 0) firstKey else null) { query += k }
                }
            }
        }
        Spacer(Modifier.width(20.dp))
        Box(Modifier.weight(1f).fillMaxHeight()) {
            when {
                busy && b.rows.isEmpty() -> Centered("Searching…")
                query.length >= 2 && model.searchedQuery == query && b.rows.isEmpty() -> Centered("No results", "Try a different title")
                b.rows.isEmpty() -> Centered("Find movies and series", "Uses the search catalogs from your addons")
                else -> CompositionLocalProvider(LocalBringIntoViewSpec provides colSpec) {
                    LazyColumn(Modifier.fillMaxSize(), state = b.columnState, contentPadding = PaddingValues(bottom = 300.dp)) {
                        items(b.rows, key = { it.key }) { row -> CatalogRow(model, b, row, rowSpec) }
                    }
                }
            }
        }
    }
}

@Composable
private fun KeyTile(label: String, modifier: Modifier, fr: FocusRequester? = null, onClick: () -> Unit) {
    Tile(modifier = modifier.height(40.dp), focusedScale = 1.1f, border = false, focusRequester = fr, onClick = onClick) { f ->
        Box(
            Modifier.fillMaxSize().background(if (f) Color.White else Color(0x26FFFFFF)),
            contentAlignment = Alignment.Center,
        ) {
            Text(label, color = if (f) Color.Black else Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

