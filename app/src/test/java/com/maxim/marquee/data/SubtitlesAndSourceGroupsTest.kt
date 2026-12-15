package com.maxim.marquee.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.charset.Charset

class SubtitlesAndSourceGroupsTest {

    @Test
    fun decodeUtf8BomUtf16AndWindows1252() {
        val utf8Bom = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + "Hello".toByteArray(Charsets.UTF_8)
        assertEquals("Hello", Subtitles.decode(utf8Bom))

        val utf16Le = byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + "Hi".toByteArray(Charsets.UTF_16LE)
        assertEquals("Hi", Subtitles.decode(utf16Le))

        // Invalid UTF-8 bytes (>3 replacement chars) fall back to Windows-1252.
        val win1252 = "Café résumé naïve façade".toByteArray(Charset.forName("windows-1252"))
        assertEquals("Café résumé naïve façade", Subtitles.decode(win1252))
    }

    @Test
    fun parseSrtAndLookupCuesWithOverlap() {
        val srt = """
            1
            00:00:01,000 --> 00:00:04,000
            <i>First</i> &amp; <b>clean</b>

            2
            00:00:03,000 --> 00:00:06,500
            Second line
        """.trimIndent()

        val cues = Subtitles.parse(srt)
        assertEquals(2, cues.size)
        assertEquals("<i>First</i> & clean", cues[0].text)
        assertNull(Subtitles.at(cues, 500))
        assertEquals("<i>First</i> & clean", Subtitles.at(cues, 2_000)?.text)
        assertEquals("Second line", Subtitles.at(cues, 3_500)?.text)
        assertNull(Subtitles.at(cues, 6_500))
    }

    @Test
    fun parseAssStripsStylingAndDeduplicatesLayers() {
        val ass = """
            [Script Info]
            Title: Test

            [Events]
            Format: Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text
            Dialogue: 0,0:00:02.00,0:00:05.00,Default,,0,0,0,,{\pos(100,200)}{\i1}Hello\Nworld{\i0}
            Dialogue: 1,0:00:02.00,0:00:05.00,Default,,0,0,0,,{\pos(100,200)}{\i1}Hello\Nworld{\i0}
        """.trimIndent()

        val cues = Subtitles.parse(ass)
        assertEquals(1, cues.size)
        assertEquals(2_000L, cues[0].startMs)
        assertEquals(5_000L, cues[0].endMs)
        assertEquals("<i>Hello\nworld</i>", cues[0].text)
    }

    @Test
    fun sourceGroupsKeepEmbyCopiesAndDetectCodecs() {
        val emby = StreamItem("Emby", "Movie.2025.2160p.AV1.mkv", "http://local/1", emptyMap(), emptyList(), embyId = "emby:42")
        val web = StreamItem("Addon", "Movie.2025.1080p.WEB-DL.H.264-GRP.mkv", "http://remote/1", emptyMap(), emptyList())
        val groups = SourceGroups.group(listOf(emby, web))

        assertTrue(groups.any { it.key == "server" && it.items.single().embyId == "emby:42" })
        assertEquals("AV1", SourceGroups.codec(emby))
        assertEquals("H.264", SourceGroups.codec(web))
        assertEquals("WEB", SourceGroups.kind(web))
    }

    @Test
    fun qualityAndErrorStreamDetection() {
        val dvOnly = Quality.parse("Movie.2025.2160p.WEB-DL.DV.Atmos.5.1.mkv 12.5 GB")
        assertEquals(2160, dvOnly.res)
        assertTrue(dvOnly.dv)
        assertTrue(dvOnly.dvOnly)
        assertTrue("Atmos" in dvOnly.badges)
        assertTrue("5.1" in dvOnly.badges)

        val errStream = StreamItem("Debrid", "Your premium subscription expired", "http://x", emptyMap(), emptyList())
        val okStream = StreamItem("Torrentio 4K", "Movie.2025.2160p.REMUX.mkv", "http://x", emptyMap(), emptyList())
        assertTrue(errStream.looksLikeError())
        assertFalse(okStream.looksLikeError())
    }

    @Test
    fun liveSportsAndRecapClassification() {
        assertTrue(Repo.isLiveType("tv"))
        assertTrue(Repo.isLiveType("SPORTS"))
        assertTrue(Repo.isLiveType("events"))
        assertFalse(Repo.isLiveType("movie"))
        assertFalse(Repo.isLiveType("series"))

        val addon = Addon("https://example.com/manifest.json", "sports", "Live Sports", emptyList(), emptyList())
        val liveCat = Catalog("tv", "nhl-live", "NHL Live", emptyList())
        val recapCat = Catalog("movie", "nhl-highlights", "NHL Highlights", emptyList())
        val movieAddon = Addon("https://example.com/manifest.json", "cinemeta", "Cinemeta", emptyList(), emptyList())
        val movieCat = Catalog("movie", "top", "Popular", emptyList())

        assertTrue(Repo.isSports(addon, liveCat))
        assertTrue(Repo.isRecap(recapCat))
        assertFalse(Repo.isRecap(liveCat))
        assertFalse(Repo.isSports(movieAddon, movieCat))
    }
}
