package com.maxim.marquee.data

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

/**
 * Cleans up sports/live-TV catalog titles, raw IPTV channel names, duplicate hero metadata,
 * individual team names (for single-team pinning), and Eastern-to-local time zone conversion.
 */
object SportsFormat {
    data class Display(
        val title: String,
        val badges: List<String>,
        val timeLabel: String?,
        val description: String?,
        val isChannel: Boolean,
    )

    private val SPORTS_TYPE_WORDS = setOf("sport", "sports", "event", "events", "live", "channel", "channels", "tv")

    /** Removes redundant "Sport" / "Live TV" suffixes on sports rows ("Hockey Sport" -> "Hockey"). */
    fun cleanRowTitle(c: Catalog): String {
        val raw = c.name.trim()
        val lower = raw.lowercase(Locale.US)
        if (Repo.isLiveType(c.type) || lower.contains("sport") || lower.contains("live") || lower.contains("ppv")) {
            return raw
                .replace(Regex("""\s+(?:sports?|events?)$""", RegexOption.IGNORE_CASE), "")
                .trim()
                .ifBlank { raw }
        }
        if (lower.contains("movie") || lower.contains("series") || lower.contains("show") || lower.contains("film")) return raw
        return "$raw ${typeLabel(c.type)}"
    }

    private val REGION_PREFIX = Regex("""^\s*(?:\[?(US|USA|CA|CAN|UK|AU|AUS|EU|FR|DE|ES|IT|NL|NZ|IE|IN|ZA|BR|MX|INT|VIP|PPV)\]?\s*[:|\-–—]+\s*)+""", RegexOption.IGNORE_CASE)
    private val BRACKET_TAG = Regex("""\[(4K|UHD|FHD|HD|SD|HEVC|H265|RAW|LIVE|VIP|50FPS|60FPS|US|CA|UK|AU)\]""", RegexOption.IGNORE_CASE)
    private val TRAILING_QUAL = Regex("""(?:\s+|\|)(4K|UHD|FHD|HD|SD|HEVC|50FPS|60FPS)\s*$""", RegexOption.IGNORE_CASE)
    private val PIPE_SEP = Regex("""^\s*\|\s*|\s*\|\s*$""")
    private val INTERNAL_IPTV = Regex("""Live\s+IPTV\s+Recording.*|Live\s+on\s+\d{3,}[A-Za-z0-9_\-.]+.*""", RegexOption.IGNORE_CASE)
    private val MATCHUP_SPLIT = Regex("""\s+(?:vs\.?|v\.?|@|at)\s+""", RegexOption.IGNORE_CASE)
    private val LEAD_LEAGUE = Regex("""^\s*(?:NHL|NBA|NFL|MLB|UFC|MMA|PWHL|NCAA|NCAAB|NCAAF|MLS|EPL|UCL|F1|WWE|AEW|ATP|WTA|PGA|CFL|WNBA)\s*[:|\-–—]\s*""", RegexOption.IGNORE_CASE)
    private val TRAIL_PARENS_TIME = Regex("""\s*[\(\[]\s*\d{1,2}[:.]\d{2}.*?[\)\]]\s*$""")
    private val TRAIL_DASH_TIME = Regex("""\s*[-–—·|]\s*(?:\d{1,2}\s+[A-Za-z]{3,9}\s+\d{4}.*|\d{1,2}:\d{2}\s*(?:AM|PM)?.*)$""", RegexOption.IGNORE_CASE)

    /** True when the item looks like a 24/7 TV channel rather than an individual scheduled matchup. */
    fun isChannelName(rawName: String, desc: String? = null): Boolean {
        if (MATCHUP_SPLIT.containsMatchIn(rawName)) return false
        if (REGION_PREFIX.containsMatchIn(rawName)) return true
        if (BRACKET_TAG.containsMatchIn(rawName)) return true
        if (desc != null && INTERNAL_IPTV.containsMatchIn(desc)) return true
        val low = rawName.lowercase(Locale.US)
        return listOf("tsn ", "sportsnet", "espn", "fox sports", "sky sports", "tnt sports", "bein ", "dazn", "nbc sports", "cbs sports", "rds ", "tva sports", "nfl network", "nba tv", "nhl network", "mlb network")
            .any { low.contains(it) }
    }

    /** True for scheduled sports matchups (used to filter Calendar so 24/7 channels don't crowd it). */
    fun isScheduledGame(meta: MetaItem): Boolean =
        MATCHUP_SPLIT.containsMatchIn(meta.name) || (!isChannelName(meta.name, meta.description) && extractTimeString(meta) != null)

    /** Cleans raw IPTV names ("CA : TSN 1 FHD" -> title="TSN 1", badges=["CA", "FHD"]). */
    fun cleanTitle(rawName: String): Pair<String, List<String>> {
        val badges = LinkedHashSet<String>()
        var s = rawName.trim()

        // Extract leading country/region codes like "CA : " or "AU : "
        val regMatch = REGION_PREFIX.find(s)
        if (regMatch != null) {
            Regex("""(USA|US|CAN|CA|UK|AUS|AU|EU|FR|DE|ES|IT|NL|NZ|IE|IN|ZA|BR|MX|PPV)""", RegexOption.IGNORE_CASE)
                .findAll(regMatch.value)
                .forEach { m ->
                    val code = m.value.uppercase(Locale.US).let { if (it == "CAN") "CA" else if (it == "USA") "US" else if (it == "AUS") "AU" else it }
                    badges += code
                }
            s = s.substring(regMatch.range.last + 1).trim()
        }

        // Extract bracketed tags like [FHD], [4K]
        BRACKET_TAG.findAll(s).forEach { m -> badges += m.groupValues[1].uppercase(Locale.US) }
        s = BRACKET_TAG.replace(s, " ").replace(PIPE_SEP, "").trim()

        // Strip trailing quality tokens on IPTV channel names
        if (!MATCHUP_SPLIT.containsMatchIn(s)) {
            while (true) {
                val m = TRAILING_QUAL.find(s) ?: break
                badges += m.groupValues[1].uppercase(Locale.US)
                s = s.substring(0, m.range.first).trim()
            }
        }

        s = s.replace(Regex("""\s{2,}"""), " ").trim(' ', '|', '-', '–', ':')
        // Normalize ALL CAPS IPTV channel names ("FOX SPORTS 506" -> "Fox Sports 506", keeping acronyms like TSN/ESPN/UFC/NHL)
        if (s.length >= 6 && s == s.uppercase(Locale.US) && s.any { it.isLetter() }) {
            val acronyms = setOf("TSN", "ESPN", "ESPN2", "ESPNU", "NBC", "CBS", "ABC", "FOX", "TNT", "TBS", "USA", "UK", "CA", "AU", "NHL", "NBA", "NFL", "MLB", "UFC", "MMA", "WWE", "AEW", "F1", "PWHL", "MLS", "RDS", "TVA", "CBC", "CTV", "DAZN", "FS1", "FS2", "BTN", "ACC", "SEC", "HBO", "PPV", "TV", "SN", "SN1", "SNE", "SNO", "SNW", "SNP", "HD", "4K")
            s = s.split(' ').joinToString(" ") { w ->
                val clean = w.trim('(', ')', ':', '-', '/')
                if (clean in acronyms || clean.all { it.isDigit() }) w
                else w.lowercase(Locale.US).replaceFirstChar { it.uppercase(Locale.US) }
            }
        }
        return (s.ifBlank { rawName.trim() }) to badges.toList().take(3)
    }

    /**
     * Splits a matchup title into individual team names so the user can pin ONLY one team
     * (e.g. "Boston Bruins vs Montreal Canadiens" -> ["Boston Bruins", "Montreal Canadiens"]).
     */
    fun extractTeams(rawTitle: String): List<String> {
        var s = cleanTitle(rawTitle).first
        s = LEAD_LEAGUE.replace(s, "").trim()
        s = TRAIL_PARENS_TIME.replace(s, "").trim()
        s = TRAIL_DASH_TIME.replace(s, "").trim()
        val parts = MATCHUP_SPLIT.split(s).map { part ->
            part.trim(' ', '-', '–', '—', ':', '|', '(', ')')
                .replace(Regex("""^\d+\.\s*"""), "") // strip rankings like "#4 " or "12. "
                .replace(Regex("""^#\d+\s+"""), "")
                .trim()
        }.filter { it.length >= 2 }
        return if (parts.size >= 2) parts.take(2).distinctBy { it.lowercase(Locale.US) }
        else listOfNotNull(s.takeIf { it.length >= 2 })
    }

    /** Common nickname/abbreviation aliases for smarter single-team pinning. */
    private val TEAM_ALIASES = mapOf(
        "montreal canadiens" to listOf("montreal canadiens", "canadiens", "habs", "montreal", "mtl"),
        "montreal victoire" to listOf("montreal victoire", "victoire", "pwhl montreal"),
        "toronto maple leafs" to listOf("toronto maple leafs", "maple leafs", "leafs", "tor"),
        "ottawa senators" to listOf("ottawa senators", "senators", "sens"),
        "boston bruins" to listOf("boston bruins", "bruins"),
        "edmonton oilers" to listOf("edmonton oilers", "oilers"),
        "vancouver canucks" to listOf("vancouver canucks", "canucks"),
        "calgary flames" to listOf("calgary flames", "flames"),
        "winnipeg jets" to listOf("winnipeg jets", "jets"),
        "florida panthers" to listOf("florida panthers", "panthers"),
        "tampa bay lightning" to listOf("tampa bay lightning", "lightning"),
        "new york rangers" to listOf("new york rangers", "rangers"),
        "colorado avalanche" to listOf("colorado avalanche", "avalanche"),
        "vegas golden knights" to listOf("vegas golden knights", "golden knights"),
        "toronto raptors" to listOf("toronto raptors", "raptors"),
        "toronto blue jays" to listOf("toronto blue jays", "blue jays"),
        "buffalo bills" to listOf("buffalo bills", "bills"),
        "kansas city chiefs" to listOf("kansas city chiefs", "chiefs"),
        "new england patriots" to listOf("new england patriots", "patriots"),
    )

    /** True when [meta] matches a user-pinned team/league keyword (with word boundaries for short abbreviations). */
    fun matchesPinnedTeam(meta: MetaItem, pinned: String): Boolean {
        val needle = pinned.trim().lowercase(Locale.US)
        if (needle.isEmpty()) return false
        val hay = "${meta.name} ${meta.description ?: ""}".lowercase(Locale.US)
        val aliases = TEAM_ALIASES[needle] ?: listOf(needle)
        return aliases.any { term ->
            if (term.length <= 4) {
                Regex("""(^|[^a-z0-9])""" + Regex.escape(term) + """($|[^a-z0-9])""").containsMatchIn(hay)
            } else {
                hay.contains(term)
            }
        }
    }

    // ---------------- Time zone conversion (Eastern -> Atlantic / TV Local) ----------------

    val timeZoneOptions = listOf(
        "auto" to "TV Local (Auto)",
        "atlantic" to "Atlantic (AST / ADT)",
        "eastern" to "Eastern (EST / EDT)",
        "central" to "Central (CST / CDT)",
        "mountain" to "Mountain (MST / MDT)",
        "pacific" to "Pacific (PST / PDT)",
        "newfoundland" to "Newfoundland (NST / NDT)",
        "original" to "Original (No conversion)",
    )

    fun targetZone(pref: String): ZoneId? = when (pref.lowercase(Locale.US)) {
        "original" -> null
        "atlantic" -> ZoneId.of("America/Halifax")
        "eastern" -> ZoneId.of("America/New_York")
        "central" -> ZoneId.of("America/Chicago")
        "mountain" -> ZoneId.of("America/Denver")
        "pacific" -> ZoneId.of("America/Los_Angeles")
        "newfoundland" -> ZoneId.of("America/St_Johns")
        else -> ZoneId.systemDefault()
    }

    private val MONTHS = mapOf(
        "jan" to 1, "january" to 1, "feb" to 2, "february" to 2, "mar" to 3, "march" to 3,
        "apr" to 4, "april" to 4, "may" to 5, "jun" to 6, "june" to 6, "jul" to 7, "july" to 7,
        "aug" to 8, "august" to 8, "sep" to 9, "sept" to 9, "september" to 9,
        "oct" to 10, "october" to 10, "nov" to 11, "november" to 11, "dec" to 12, "december" to 12,
    )

    private fun sourceZoneOf(tag: String?): ZoneId = when (tag?.uppercase(Locale.US)) {
        "UTC", "GMT", "Z" -> ZoneId.of("UTC")
        "UK", "BST" -> ZoneId.of("Europe/London")
        "AT", "AST", "ADT" -> ZoneId.of("America/Halifax")
        "CT", "CST", "CDT" -> ZoneId.of("America/Chicago")
        "MT", "MST", "MDT" -> ZoneId.of("America/Denver")
        "PT", "PST", "PDT" -> ZoneId.of("America/Los_Angeles")
        else -> ZoneId.of("America/New_York") // Sports addons default to Eastern Time (ET/EST/EDT)
    }

    private val DATE_TIME_DMY = Regex(
        """(\d{1,2})\s+(Jan(?:uary)?|Feb(?:ruary)?|Mar(?:ch)?|Apr(?:il)?|May|Jun(?:e)?|Jul(?:y)?|Aug(?:ust)?|Sep(?:t(?:ember)?)?|Oct(?:ober)?|Nov(?:ember)?|Dec(?:ember)?)\s+(\d{4})\s*(?:[·•,@|-]\s*|\s+)(\d{1,2}):(\d{2})\s*(AM|PM)?(?:\s*(ET|EST|EDT|CT|CST|CDT|MT|MST|MDT|PT|PST|PDT|AT|AST|ADT|UTC|GMT|UK|BST))?""",
        RegexOption.IGNORE_CASE,
    )
    private val DATE_TIME_MDY = Regex(
        """(Jan(?:uary)?|Feb(?:ruary)?|Mar(?:ch)?|Apr(?:il)?|May|Jun(?:e)?|Jul(?:y)?|Aug(?:ust)?|Sep(?:t(?:ember)?)?|Oct(?:ober)?|Nov(?:ember)?|Dec(?:ember)?)\s+(\d{1,2})(?:,?\s*(\d{4}))?\s*(?:[·•,@|-]\s*|\s+)(\d{1,2}):(\d{2})\s*(AM|PM)?(?:\s*(ET|EST|EDT|CT|CST|CDT|MT|MST|MDT|PT|PST|PDT|AT|AST|ADT|UTC|GMT|UK|BST))?""",
        RegexOption.IGNORE_CASE,
    )
    private val TIME_ONLY = Regex(
        """(\d{1,2}):(\d{2})\s*(AM|PM)(?:\s*(ET|EST|EDT|CT|CST|CDT|MT|MST|MDT|PT|PST|PDT|AT|AST|ADT|UTC|GMT|UK|BST))?""",
        RegexOption.IGNORE_CASE,
    )
    private val ISO_INSTANT = Regex("""(\d{4}-\d{2}-\d{2})T(\d{2}:\d{2})(?::\d{2})?(?:\.\d+)?Z""")

    private val OUT_DATE_TIME = DateTimeFormatter.ofPattern("d MMM yyyy · h:mm a", Locale.US)
    private val OUT_TIME = DateTimeFormatter.ofPattern("h:mm a", Locale.US)

    private fun toHour24(h: Int, ampm: String?): Int? {
        if (ampm.isNullOrBlank()) return h.takeIf { it in 0..23 }
        if (h !in 1..12) return null
        return when (ampm.uppercase(Locale.US)) {
            "AM" -> if (h == 12) 0 else h
            "PM" -> if (h == 12) 12 else h + 12
            else -> null
        }
    }

    private fun shortZone(zdt: ZonedDateTime): String =
        zdt.zone.getDisplayName(TextStyle.SHORT, Locale.US)

    /** Converts dates & game times inside [text] from Eastern/UTC to [targetZonePref] (default: TV local / Atlantic). */
    fun convertTimesInText(text: String, targetZonePref: String, referenceDate: LocalDate = LocalDate.now()): String {
        val dst = targetZone(targetZonePref) ?: return text
        var s = text

        s = ISO_INSTANT.replace(s) { m ->
            runCatching {
                val inst = Instant.parse("${m.groupValues[1]}T${m.groupValues[2]}:00Z")
                val z = inst.atZone(dst)
                "${z.format(OUT_DATE_TIME)} ${shortZone(z)}"
            }.getOrDefault(m.value)
        }

        s = DATE_TIME_DMY.replace(s) { m ->
            runCatching {
                val day = m.groupValues[1].toInt()
                val mon = MONTHS[m.groupValues[2].lowercase(Locale.US)] ?: return@replace m.value
                val yr = m.groupValues[3].toInt()
                val hr = toHour24(m.groupValues[4].toInt(), m.groupValues[6]) ?: return@replace m.value
                val min = m.groupValues[5].toInt()
                val src = sourceZoneOf(m.groupValues[7].ifBlank { null })
                val z = LocalDateTime.of(yr, mon, day, hr, min).atZone(src).withZoneSameInstant(dst)
                "${z.format(OUT_DATE_TIME)} ${shortZone(z)}"
            }.getOrDefault(m.value)
        }

        s = DATE_TIME_MDY.replace(s) { m ->
            runCatching {
                val mon = MONTHS[m.groupValues[1].lowercase(Locale.US)] ?: return@replace m.value
                val day = m.groupValues[2].toInt()
                val yr = m.groupValues[3].toIntOrNull() ?: referenceDate.year
                val hr = toHour24(m.groupValues[4].toInt(), m.groupValues[6]) ?: return@replace m.value
                val min = m.groupValues[5].toInt()
                val src = sourceZoneOf(m.groupValues[7].ifBlank { null })
                val z = LocalDateTime.of(yr, mon, day, hr, min).atZone(src).withZoneSameInstant(dst)
                "${z.format(OUT_DATE_TIME)} ${shortZone(z)}"
            }.getOrDefault(m.value)
        }

        // Convert any standalone "7:00 PM" / "7:00 PM ET" that wasn't already converted with a zone suffix
        s = TIME_ONLY.replace(s) { m ->
            val tag = m.groupValues[4].ifBlank { null }
            // Skip if this token already carries the destination zone abbreviation (from an earlier pass).
            val dstShort = shortZone(ZonedDateTime.of(referenceDate, LocalTime.NOON, dst))
            if (tag != null && tag.equals(dstShort, ignoreCase = true)) return@replace m.value
            runCatching {
                val hr = toHour24(m.groupValues[1].toInt(), m.groupValues[3]) ?: return@replace m.value
                val min = m.groupValues[2].toInt()
                val src = sourceZoneOf(tag)
                val z = LocalDateTime.of(referenceDate, LocalTime.of(hr, min)).atZone(src).withZoneSameInstant(dst)
                "${z.format(OUT_TIME)} ${shortZone(z)}"
            }.getOrDefault(m.value)
        }

        return s
    }

    /** Extracts a short converted time string ("8:00 PM AST") for a sports card footer, or null. */
    fun extractTimeString(meta: MetaItem, targetZonePref: String = "auto"): String? {
        val blob = listOfNotNull(meta.releaseInfo, meta.description, meta.name).joinToString(" · ")
        val converted = convertTimesInText(blob, targetZonePref)
        return Regex("""\d{1,2}:\d{2}\s*(?:AM|PM)(?:\s+[A-Z]{2,4})?""", RegexOption.IGNORE_CASE)
            .find(converted)?.value
    }

    /** Formats a sports/live-TV MetaItem for clean display on cards & Hero (clean name, converted time, deduplicated description). */
    fun format(meta: MetaItem, targetZonePref: String): Display {
        val (cleanName, badges) = cleanTitle(meta.name)
        val isChan = isChannelName(meta.name, meta.description)
        val relConverted = meta.releaseInfo?.takeIf { it.isNotBlank() }?.let { convertTimesInText(it, targetZonePref) }
        val rawDesc = meta.description
            ?.let { INTERNAL_IPTV.replace(it, "") }
            ?.let { convertTimesInText(it, targetZonePref) }
            ?.trim()

        val timeLbl = extractTimeString(meta, targetZonePref)
        val titleNorm = cleanName.lowercase(Locale.US)
        val relNorm = relConverted?.lowercase(Locale.US)

        val cleanedDesc = rawDesc
            ?.split('
', '·', '•', '|')
            ?.map { it.trim() }
            ?.filter { seg ->
                if (seg.isBlank()) return@filter false
                val low = seg.lowercase(Locale.US)
                if (low == titleNorm || low == meta.name.trim().lowercase(Locale.US)) return@filter false
                if (relNorm != null && (low == relNorm || relNorm.contains(low) || low.contains(relNorm))) return@filter false
                if (low.startsWith("live on ") && low.any { it.isDigit() }) return@filter false
                true
            }
            ?.distinctBy { it.lowercase(Locale.US) }
            ?.joinToString("  ·  ")
            ?.takeIf { it.isNotBlank() }

        return Display(
            title = cleanName,
            badges = badges,
            timeLabel = relConverted ?: timeLbl,
            description = cleanedDesc,
            isChannel = isChan,
        )
    }

    /** Preset popular teams grouped by league for one-click pinning inside the TV app. */
    val presetLeagues: List<Pair<String, List<String>>> = listOf(
        "NHL" to listOf(
            "Montreal Canadiens", "Toronto Maple Leafs", "Ottawa Senators", "Boston Bruins",
            "Edmonton Oilers", "Vancouver Canucks", "Calgary Flames", "Winnipeg Jets",
            "Florida Panthers", "Tampa Bay Lightning", "Colorado Avalanche", "Vegas Golden Knights",
            "New York Rangers", "Detroit Red Wings", "Pittsburgh Penguins", "Carolina Hurricanes",
            "Dallas Stars", "Minnesota Wild", "New Jersey Devils", "Washington Capitals",
        ),
        "PWHL" to listOf(
            "Montreal Victoire", "Toronto Sceptres", "Ottawa Charge", "Boston Fleet",
            "Minnesota Frost", "New York Sirens", "PWHL",
        ),
        "NBA" to listOf(
            "Toronto Raptors", "Boston Celtics", "Denver Nuggets", "Los Angeles Lakers",
            "Golden State Warriors", "Oklahoma City Thunder", "Cleveland Cavaliers", "New York Knicks",
            "San Antonio Spurs", "Miami Heat",
        ),
        "NFL" to listOf(
            "Buffalo Bills", "Kansas City Chiefs", "New England Patriots", "Philadelphia Eagles",
            "Detroit Lions", "Baltimore Ravens", "San Francisco 49ers", "Green Bay Packers",
        ),
        "MLB" to listOf(
            "Toronto Blue Jays", "New York Yankees", "Boston Red Sox", "Los Angeles Dodgers",
        ),
        "Combat & Motorsport" to listOf(
            "UFC", "Formula 1", "F1", "Boxing", "WWE", "AEW", "MotoGP", "NASCAR",
        ),
    )
}
