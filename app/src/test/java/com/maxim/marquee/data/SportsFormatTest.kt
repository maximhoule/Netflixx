package com.maxim.marquee.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class SportsFormatTest {

    @Test
    fun stripsRedundantSportSuffixFromRowTitles() {
        assertEquals("Hockey", SportsFormat.cleanRowTitle(Catalog("sport", "hockey", "Hockey", emptyList())))
        assertEquals("Motor Sports", SportsFormat.cleanRowTitle(Catalog("sport", "ms", "Motor Sports", emptyList())))
        assertEquals("Today", SportsFormat.cleanRowTitle(Catalog("sport", "today", "Today", emptyList())))
        assertEquals("Popular Movies", SportsFormat.cleanRowTitle(Catalog("movie", "top", "Popular", emptyList())))
    }

    @Test
    fun cleansIptvChannelNamesIntoCleanTitleAndBadges() {
        val (t1, b1) = SportsFormat.cleanTitle("AU : FOX SPORTS 506 HD")
        assertEquals("FOX Sports 506", t1)
        assertTrue("AU" in b1)
        assertTrue("HD" in b1)

        val (t2, b2) = SportsFormat.cleanTitle("[FHD] | SKY SPORTS RACING")
        assertEquals("Sky Sports Racing", t2)
        assertTrue("FHD" in b2)

        val (t3, b3) = SportsFormat.cleanTitle("CA : TSN 1")
        assertEquals("TSN 1", t3)
        assertTrue("CA" in b3)
    }

    @Test
    fun extractsIndividualTeamsForSingleTeamPinning() {
        assertEquals(
            listOf("Montreal Canadiens", "Boston Bruins"),
            SportsFormat.extractTeams("NHL: Montreal Canadiens vs Boston Bruins (7:00 PM)"),
        )
        assertEquals(
            listOf("Boston Bruins", "Florida Panthers"),
            SportsFormat.extractTeams("Boston Bruins @ Florida Panthers - 15 Dec 2026"),
        )
    }

    @Test
    fun matchesPinnedTeamSmartly() {
        val habsGame = MetaItem("s1", "tv", "Montreal Canadiens vs Toronto Maple Leafs")
        val bruinsGame = MetaItem("s2", "tv", "Boston Bruins vs Florida Panthers")
        assertTrue(SportsFormat.matchesPinnedTeam(habsGame, "Montreal Canadiens"))
        assertFalse(SportsFormat.matchesPinnedTeam(bruinsGame, "Montreal Canadiens"))
    }

    @Test
    fun convertsEasternTimesToAtlanticTimeWithDstAndRollover() {
        val winterDay = LocalDate.of(2026, 12, 15)
        val winter = SportsFormat.convertTimesInText("15 Dec 2026 · 7:00 PM", "atlantic", winterDay)
        assertTrue("Expected 8:00 PM AST, got: $winter", winter.contains("8:00 PM AST"))

        val rollover = SportsFormat.convertTimesInText("15 Dec 2026 · 11:30 PM ET", "atlantic", winterDay)
        assertTrue("Expected 16 Dec 2026 · 12:30 AM AST, got: $rollover", rollover.contains("16 Dec 2026") && rollover.contains("12:30 AM AST"))

        val summerDay = LocalDate.of(2026, 7, 15)
        val summer = SportsFormat.convertTimesInText("15 Jul 2026 · 7:00 PM ET", "atlantic", summerDay)
        assertTrue("Expected 8:00 PM ADT, got: $summer", summer.contains("8:00 PM ADT"))

        val untouched = SportsFormat.convertTimesInText("15 Dec 2026 · 7:00 PM", "original", winterDay)
        assertEquals("15 Dec 2026 · 7:00 PM", untouched)
    }

    @Test
    fun deduplicatesHeroDescriptionAndDistinguishesChannelsFromGames() {
        val game = MetaItem(
            id = "g1", type = "tv", name = "Boston Bruins vs Florida Panthers",
            releaseInfo = "15 Dec 2026 · 7:00 PM",
            description = "Boston Bruins vs Florida Panthers · 15 Dec 2026 · 7:00 PM",
        )
        val disp = SportsFormat.format(game, "atlantic")
        assertTrue(SportsFormat.isScheduledGame(game))
        assertEquals(null, disp.description)
        assertTrue(disp.timeLabel?.contains("8:00 PM AST") == true)

        val chan = MetaItem(
            id = "c1", type = "tv", name = "CA : TSN 1",
            description = "Live IPTV Recording · Live on 23332CA-TSN-1-HD",
        )
        assertFalse(SportsFormat.isScheduledGame(chan))
        val chanDisp = SportsFormat.format(chan, "atlantic")
        assertEquals("TSN 1", chanDisp.title)
        assertEquals(null, chanDisp.description)
    }
}
