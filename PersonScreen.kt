package com.maxim.marquee.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.maxim.marquee.AppModel
import com.maxim.marquee.Screen
import com.maxim.marquee.data.CardItem
import com.maxim.marquee.data.MetaItem
import com.maxim.marquee.data.Repo
import com.maxim.marquee.data.Tmdb

/** Filmography screen opened when selecting a cast member on a title's detail page. */
@Composable
fun PersonScreen(model: AppModel, s: Screen.Person) {
    var loading by remember(s) { mutableStateOf(true) }
    var photo by remember(s) { mutableStateOf<String?>(null) }
    var bio by remember(s) { mutableStateOf<String?>(null) }
    var credits by remember(s) { mutableStateOf<List<MetaItem>>(emptyList()) }
    val firstFr = remember(s) { FocusRequester() }

    LaunchedEffect(s) {
        loading = true
        val tmdb = runCatching { Tmdb.personCredits(s.name) }.getOrNull()
        if (tmdb != null && tmdb.credits.isNotEmpty()) {
            photo = tmdb.photo
            bio = tmdb.bio
            credits = tmdb.credits
        } else {
            credits = runCatching { Repo.search(s.name).flatMap { it.second }.distinctBy { it.id } }.getOrDefault(emptyList())
        }
        loading = false
    }

    LaunchedEffect(loading, credits.isNotEmpty()) {
        if (!loading && credits.isNotEmpty()) {
            repeat(3) {
                withFrameNanos { }
                if (runCatching { firstFr.requestFocus() }.isSuccess) return@LaunchedEffect
            }
        }
    }

    Column(Modifier.fillMaxSize().background(C.Bg).padding(start = 48.dp, top = 34.dp, end = 40.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            photo?.let { url ->
                AsyncImage(
                    model = url,
                    contentDescription = s.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.size(68.dp).clip(CircleShape).background(C.Surface),
                )
                Spacer(Modifier.width(16.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(s.name, color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val subtitle = bio?.takeIf { it.isNotBlank() } ?: if (Tmdb.configured) "${credits.size} titles" else "Search matches · add a TMDB key for full filmographies"
                Text(subtitle, color = C.Dim, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
            }
        }
        Spacer(Modifier.height(16.dp))
        when {
            loading -> Column { repeat(2) { SkeletonRow(withTitle = false) } }
            credits.isEmpty() -> Centered("No titles found for ${s.name}", "Press Back to return")
            else -> LazyVerticalGrid(
                columns = GridCells.Adaptive(CARD_W),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp),
                contentPadding = PaddingValues(start = 8.dp, top = 10.dp, end = 8.dp, bottom = 90.dp),
                modifier = Modifier.fillMaxSize().focusGroup(),
            ) {
                itemsIndexed(credits, key = { i, m -> "$i|${m.id}" }) { i, m ->
                    val fr = if (i == 0) firstFr else remember { FocusRequester() }
                    PosterCard(
                        item = CardItem(m),
                        width = CARD_W,
                        ribbon = model.ribbonFor(m),
                        showRating = true,
                        focusRequester = fr,
                        onClick = { model.openDetail(m) },
                    )
                }
            }
        }
    }
}
