package com.maxim.marquee.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.maxim.marquee.AppModel
import com.maxim.marquee.Screen
import com.maxim.marquee.data.SportsFormat
import com.maxim.marquee.data.Store

/**
 * In-app sports team pinning screen: toggle any individual team (e.g. Montreal Canadiens) with one
 * click so only that team's games float to the front of every Sports row.
 */
@Composable
fun PinnedTeamsScreen(model: AppModel) {
    var tick by remember { mutableIntStateOf(0) }
    @Suppress("UNUSED_VARIABLE") val v = tick + model.sportsVersion
    val pinned = Store.pinnedTeams
    val firstFr = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        repeat(3) {
            withFrameNanos { }
            if (runCatching { firstFr.requestFocus() }.isSuccess) return@LaunchedEffect
        }
    }

    Column(Modifier.fillMaxSize().background(C.Bg).padding(start = 48.dp, top = 30.dp, end = 40.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.weight(1f)) {
                Text("Pinned Sports Teams", color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.Bold)
                Text(
                    "Select individual teams to float their live games to the front of Sports rows",
                    color = C.Dim, fontSize = 14.sp, modifier = Modifier.padding(top = 3.dp),
                )
            }
            FilterChipPill("📱 Custom team via Phone", false) { model.stack.add(Screen.PhoneSetup) }
        }
        Spacer(Modifier.height(14.dp))

        if (pinned.isNotEmpty()) {
            Text("Currently Pinned (select to remove)", color = Color(0xFFFFD54F), fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(6.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(vertical = 4.dp)) {
                itemsIndexed(pinned, key = { _, t -> "pin|$t" }) { _, team ->
                    FilterChipPill("★ $team  ✕", true) {
                        model.togglePinnedTeam(team)
                        tick++
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize().focusGroup(),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            contentPadding = PaddingValues(bottom = 80.dp),
        ) {
            itemsIndexed(SportsFormat.presetLeagues, key = { _, (lg, _) -> lg }) { leagueIdx, (league, teams) ->
                Column {
                    Text(league, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = 8.dp))
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 4.dp),
                    ) {
                        itemsIndexed(teams, key = { _, t -> "$league|$t" }) { idx, team ->
                            val isPinned = model.isTeamPinned(team)
                            Tile(
                                shape = RoundedCornerShape(20.dp),
                                focusedScale = 1.05f,
                                border = false,
                                focusRequester = if (leagueIdx == 0 && idx == 0) firstFr else null,
                                onClick = {
                                    model.togglePinnedTeam(team)
                                    tick++
                                },
                            ) { f ->
                                Text(
                                    (if (isPinned) "★ " else "") + team,
                                    color = if (f) Color.Black else Color.White,
                                    fontSize = 14.sp,
                                    fontWeight = if (isPinned || f) FontWeight.Bold else FontWeight.Medium,
                                    modifier = Modifier
                                        .background(
                                            when {
                                                f -> Color.White
                                                isPinned -> C.Red
                                                else -> Color(0x26FFFFFF)
                                            },
                                            RoundedCornerShape(20.dp),
                                        )
                                        .padding(horizontal = 16.dp, vertical = 9.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
