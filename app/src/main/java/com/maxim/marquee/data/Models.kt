package com.maxim.marquee.data

import android.net.Uri
import org.json.JSONObject

data class Resource(val name: String, val types: List<String>, val idPrefixes: List<String>?)

data class Extra(val name: String, val isRequired: Boolean)

data class Catalog(val type: String, val id: String, val name: String, val extras: List<Extra>) {
    val browsable get() = extras.none { it.isRequired }
    val supportsSearch get() = extras.any { it.name == "search" } &&
        extras.none { it.isRequired && it.name != "search" }
    val supportsSkip get() = extras.any { it.name == "skip" }
}

data class Addon(
    val transportUrl: String,
    val id: String,
    val name: String,
    val resources: List<Resource>,
    val catalogs: List<Catalog>,
) {
    val base: String = transportUrl
        .replaceFirst("stremio://", "https://")
        .substringBefore("/manifest.json")
        .trimEnd('/')

    val isLocal: Boolean get() {
        val host = safe { Uri.parse(base).host } ?: return false
        return host == "127.0.0.1" || host == "localhost"
    }

    fun supports(resource: String, type: String, id: String): Boolean = resources.any { r ->
        r.name == resource &&
            (r.types.isEmpty() || type in r.types) &&
            (r.idPrefixes.isNullOrEmpty() || r.idPrefixes.any { id.startsWith(it) })
    }

    companion object {
        fun parse(o: JSONObject): Addon? {
            val url = o.str("transportUrl") ?: return null
            val m = o.obj("manifest") ?: return null
            val types = m.arr("types").strings()
            val prefixes = m.arr("idPrefixes")?.strings()
            val resArr = m.arr("resources")
            val resources = mutableListOf<Resource>()
            if (resArr != null) {
                for (i in 0 until resArr.length()) {
                    when (val r = resArr.opt(i)) {
                        is String -> resources += Resource(r, types, prefixes)
                        is JSONObject -> {
                            val name = r.str("name") ?: continue
                            resources += Resource(
                                name,
                                r.arr("types")?.strings() ?: types,
                                r.arr("idPrefixes")?.strings() ?: prefixes,
                            )
                        }
                    }
                }
            }
            val catalogs = m.arr("catalogs").objects().mapNotNull { c ->
                val type = c.str("type") ?: return@mapNotNull null
                val id = c.str("id") ?: return@mapNotNull null
                val extras = mutableListOf<Extra>()
                c.arr("extra").objects().forEach { e ->
                    val n = e.str("name") ?: return@forEach
                    extras += Extra(n, e.optBoolean("isRequired", false))
                }
                // Legacy manifest fields.
                c.arr("extraRequired").strings().forEach { n ->
                    if (extras.none { it.name == n }) extras += Extra(n, true)
                }
                c.arr("extraSupported").strings().forEach { n ->
                    if (extras.none { it.name == n }) extras += Extra(n, false)
                }
                Catalog(type, id, c.str("name") ?: id, extras)
            }
            return Addon(
                transportUrl = url,
                id = m.str("id") ?: url,
                name = m.str("name") ?: "Addon",
                resources = resources,
                catalogs = catalogs,
            )
        }
    }
}

data class Video(
    val id: String,
    val title: String,
    val season: Int,
    val episode: Int,
    val thumbnail: String?,
    val overview: String?,
    /** Air date (epoch ms), 0 if unknown. */
    val released: Long = 0,
) {
    val label get() = "S$season:E$episode"

    companion object {
        fun parse(o: JSONObject): Video? {
            val id = o.str("id") ?: return null
            val ep = o.int("episode") ?: o.int("number") ?: 0
            return Video(
                id = id,
                title = o.str("title") ?: o.str("name") ?: "Episode $ep",
                season = o.int("season") ?: 0,
                episode = ep,
                thumbnail = o.str("thumbnail"),
                overview = o.str("overview") ?: o.str("description"),
                released = parseIso(o.str("released") ?: o.str("firstAired")),
            )
        }
    }
}

data class MetaItem(
    val id: String,
    val type: String,
    val name: String,
    val poster: String? = null,
    val background: String? = null,
    val logo: String? = null,
    val description: String? = null,
    val releaseInfo: String? = null,
    val imdbRating: String? = null,
    val runtime: String? = null,
    val genres: List<String> = emptyList(),
    val cast: List<String> = emptyList(),
    val videos: List<Video> = emptyList(),
    val defaultVideoId: String? = null,
    /** YouTube id of a trailer, when the metadata addon provides one. */
    val trailer: String? = null,
    /** Every trailer/teaser YouTube id known, best first (some can't be embedded, so there are fallbacks). */
    val trailers: List<String> = listOfNotNull(trailer),
    /** "poster" (2:3), "landscape" (16:9) or "square", as declared by the addon. */
    val posterShape: String? = null,
    /** Age rating ("TV-MA", "PG-13", "14A"…) when known. */
    val certification: String? = null,
    /** When it was added to your Emby server (epoch ms), 0 if unknown. */
    val added: Long = 0,
) {
    val isSeries get() = type != "movie" && videos.isNotEmpty()

    /** The title's logo artwork: the addon's, or the community artwork for IMDb titles. */
    val logoUrl: String? get() = logo ?: if (id.startsWith("tt")) "https://images.metahub.space/logo/medium/${id.substringBefore(':')}/img" else null

    /**
     * Wide artwork for the billboard and expanded cards: the addon's backdrop, a landscape
     * thumbnail (sports / live TV), or the community backdrop for IMDb titles.
     */
    val backdropUrl: String?
        get() = background?.takeIf { cleanArt(it) }
            ?: poster.takeIf { posterShape.equals("landscape", true) }
            ?: if (id.startsWith("tt")) "https://images.metahub.space/background/medium/${id.substringBefore(':')}/img" else background

    /**
     * Artwork without anything printed on it. Some addons serve backdrops with rating badges
     * drawn in (IMDb / Rotten Tomatoes strips): for IMDb titles those are swapped for the plain
     * community backdrop. Known plain sources (TMDB, fanart, TVDB, your Emby server) are kept.
     */
    private fun cleanArt(url: String): Boolean {
        if (!id.startsWith("tt")) return true
        val u = url.lowercase()
        if (BADGED.any { it in u }) return false
        if ("/items/" in u && "/images/" in u) return true // Emby / Jellyfin
        val host = runCatching { java.net.URI(url).host?.lowercase() }.getOrNull() ?: return true
        return CLEAN_HOSTS.any { host == it || host.endsWith(".$it") }
    }

    /** Number of real seasons (specials excluded). */
    val seasonCount: Int get() = videos.map { it.season }.filter { it > 0 }.distinct().size

    companion object {
        private val CLEAN_HOSTS = listOf(
            "image.tmdb.org", "metahub.space", "fanart.tv", "thetvdb.com", "media-amazon.com", "ytimg.com", "tvmaze.com",
        )
        private val BADGED = listOf("ratingposterdb", "rpdb", "rating", "badge", "erdb", "top-poster", "topposter", "posterdb", "imdb-badge", "rt-badge", "metacritic", "stremio-rpdb")

        fun parse(o: JSONObject, fallbackType: String? = null): MetaItem? {
            val id = o.str("id") ?: o.str("imdb_id") ?: return null
            val name = o.str("name") ?: o.str("title") ?: return null
            val legacy = o.arr("trailers").objects()
            val yt = (
                o.arr("trailerStreams").objects().mapNotNull { it.str("ytId") } +
                    legacy.filter { (it.str("type") ?: "Trailer") == "Trailer" }.mapNotNull { it.str("source") } +
                    legacy.mapNotNull { it.str("source") }
                ).filter { it.length in 6..20 }.distinct()
            return MetaItem(
                id = id,
                type = o.str("type") ?: fallbackType ?: "movie",
                name = name,
                poster = lightPoster(o.str("poster")),
                background = o.str("background"),
                logo = o.str("logo"),
                description = o.str("description"),
                releaseInfo = o.str("releaseInfo") ?: o.str("year"),
                imdbRating = o.str("imdbRating"),
                runtime = o.str("runtime"),
                genres = (o.arr("genres") ?: o.arr("genre")).strings(),
                cast = o.arr("cast").strings(),
                videos = Episodes.clean(o.arr("videos").objects().mapNotNull { Video.parse(it) }),
                defaultVideoId = o.obj("behaviorHints")?.str("defaultVideoId"),
                trailer = yt.firstOrNull(),
                trailers = yt,
                posterShape = o.str("posterShape"),
                certification = o.str("certification") ?: o.str("ageRating"),
            )
        }
    }
}

data class SubTrack(val url: String, val lang: String, val label: String) {
    companion object {
        fun parse(o: JSONObject, source: String): SubTrack? {
            val url = o.str("url") ?: return null
            val lang = o.str("lang") ?: "und"
            return SubTrack(url, lang, "${lang.uppercase()} · $source")
        }
    }
}

/** What a source's name/description says about it: resolution, HDR, audio, size. */
data class Quality(val res: Int, val dv: Boolean, val hdr: String?, val badges: List<String>, val av1: Boolean = false, val sizeMb: Double? = null) {
    /** Dolby Vision without an HDR10 fallback layer: shows wrong colours on TVs without DV. */
    val dvOnly get() = dv && hdr == null

    companion object {
        fun sizeLabel(mb: Double): String =
            if (mb >= 1024) String.format(java.util.Locale.US, "%.1f GB", mb / 1024) else "${mb.toInt()} MB"

        private val SIZE = Regex("""(\d+(?:[.,]\d+)?)\s?(GB|MB|GiB|MiB)""", RegexOption.IGNORE_CASE)

        fun parse(text: String, sizeBytes: Long? = null): Quality {
            // Addons like to decorate ("𝟰𝗞 ᵈᵛ"): fancy letters and digits become plain ones first.
            val text = java.text.Normalizer.normalize(text, java.text.Normalizer.Form.NFKC)
            val t = text.lowercase()
            fun has(vararg k: String) = k.any { Regex("(^|[^a-z0-9])" + Regex.escape(it) + "($|[^a-z0-9])").containsMatchIn(t) }
            val res = when {
                has("2160p", "4k", "uhd") -> 2160
                has("1440p", "2k") -> 1440
                has("1080p", "fhd") -> 1080
                has("720p") -> 720
                has("576p", "480p", "sd") -> 480
                else -> 0
            }
            val dv = has("dv", "dovi", "dolby vision", "dolbyvision")
            val hdr = when {
                has("hdr10+", "hdr10plus") -> "HDR10+"
                has("hdr10", "hdr") -> "HDR"
                has("hlg") -> "HLG"
                else -> null
            }
            val badges = mutableListOf<String>()
            when (res) {
                2160 -> badges += "4K"
                1440 -> badges += "1440p"
                1080 -> badges += "1080p"
                720 -> badges += "720p"
                480 -> badges += "SD"
            }
            if (dv) badges += "DV"
            hdr?.let { badges += it }
            when {
                has("atmos") -> badges += "Atmos"
                has("truehd") -> badges += "TrueHD"
                has("dts-hd", "dts-x", "dts:x", "dtsx") -> badges += "DTS-HD"
                has("dts") -> badges += "DTS"
            }
            when {
                has("7.1") -> badges += "7.1"
                has("5.1") -> badges += "5.1"
            }
            if (has("remux")) badges += "REMUX"
            val av1 = has("av1")
            if (av1) badges += "AV1"
            val size = SIZE.find(text)
            var mb = size?.let { m ->
                val v = m.groupValues[1].replace(',', '.').toDoubleOrNull() ?: return@let null
                if (m.groupValues[2].uppercase().startsWith("G")) v * 1024 else v
            }
            // The addon's own figure for the file when the text doesn't say.
            if (mb == null && sizeBytes != null && sizeBytes > 1_000_000) mb = sizeBytes / 1_048_576.0
            mb?.let { badges += sizeLabel(it) }
            return Quality(res, dv, hdr, badges, av1, mb)
        }
    }
}

data class StreamItem(
    val name: String,
    val title: String,
    val url: String,
    val headers: Map<String, String>,
    val subtitles: List<SubTrack>,
    /** Set when this source is your Emby server; progress is reported there too. */
    val embyId: String? = null,
    /** The file's name, when the addon gives it. */
    val fileName: String? = null,
    /** Episodes this one file holds when it's a double episode (e.g. 3..4), known from the server. */
    val span: IntRange? = null,
    /** The file's size when the addon states it. */
    val sizeBytes: Long? = null,
) {
    val quality: Quality by lazy { Quality.parse("$name $title ${fileName ?: ""}", sizeBytes) }

    /** The release this is (its file name), to remember which ones played badly. */
    val sourceKey: String by lazy {
        (fileName ?: title.lineSequence().firstOrNull() ?: name).lowercase().replace(Regex("\\s+"), " ").trim().take(140)
    }

    /**
     * Episodes in this file: from the server, or read from the name ("S04E03-E04", "S04E03E04",
     * "S04E03-04"). Null for a normal single-episode file.
     */
    val episodeSpan: IntRange? by lazy {
        span ?: run {
            val text = "$name $title ${fileName ?: ""}"
            val m = MULTI_EP.find(text) ?: return@run null
            val a = m.groupValues[2].toIntOrNull() ?: return@run null
            val b = (m.groupValues[3].ifEmpty { m.groupValues[4] }).toIntOrNull() ?: return@run null
            if (b > a && b - a <= 3) a..b else null
        }
    }

    companion object {
        private val MULTI_EP = Regex("(?i)\\bS(\\d{1,2})[ ._]?E(\\d{1,3})(?:[-_ .]?E(\\d{1,3})|-(\\d{1,3})(?![\\dp]))")

        fun parse(o: JSONObject, addonName: String): StreamItem? {
            val url = o.str("url") ?: return null // torrent-only (infoHash) streams need a debrid addon
            if (!url.startsWith("http")) return null
            val headers = mutableMapOf<String, String>()
            o.obj("behaviorHints")?.obj("proxyHeaders")?.obj("request")?.let { h ->
                h.keys().forEach { k -> h.str(k)?.let { headers[k] = it } }
            }
            return StreamItem(
                name = o.str("name") ?: addonName,
                title = o.str("title") ?: o.str("description") ?: "",
                url = url,
                headers = headers,
                subtitles = o.arr("subtitles").objects().mapNotNull { SubTrack.parse(it, addonName) },
                fileName = o.obj("behaviorHints")?.str("filename"),
                sizeBytes = o.obj("behaviorHints")?.optLong("videoSize", 0)?.takeIf { it > 0 },
            )
        }
    }
}

data class LibEntry(
    val id: String,
    val type: String,
    val name: String,
    val poster: String?,
    val removed: Boolean,
    val temp: Boolean,
    val mtime: Long,
    val lastWatched: Long,
    val videoId: String?,
    val timeOffset: Long,
    val duration: Long,
    val posterShape: String? = null,
    /** User turned off new-episode notifications for this show in Stremio. */
    val noNotif: Boolean = false,
) {
    val inMyList get() = !removed && !temp && (type == "movie" || type == "series")

    companion object {
        fun parse(o: JSONObject): LibEntry? {
            val id = o.str("_id") ?: return null
            val st = o.obj("state")
            return LibEntry(
                id = id,
                type = o.str("type") ?: "other",
                name = o.str("name") ?: "",
                poster = lightPoster(o.str("poster")),
                removed = o.optBoolean("removed", false),
                temp = o.optBoolean("temp", false),
                mtime = parseIso(o.str("_mtime")),
                lastWatched = parseIso(st?.str("lastWatched")),
                videoId = st?.str("video_id"),
                timeOffset = st?.long("timeOffset") ?: 0,
                duration = st?.long("duration") ?: 0,
                posterShape = o.str("posterShape"),
                noNotif = st?.optBoolean("noNotif", false) ?: false,
            )
        }
    }
}

private val TMDB_BIG = Regex("(image\\.tmdb\\.org/t/p/)(original|w1280|w780|w500)/")

/**
 * Posters are shown about 240 pixels wide: ask the picture services for that size instead of the
 * big version (a third of the download, and much less work to decode on the TV).
 */
fun lightPoster(url: String?): String? = url
    ?.replace(TMDB_BIG, "$1w342/")
    ?.replace("images.metahub.space/poster/large/", "images.metahub.space/poster/medium/")

/** A tile on screen: a title plus optional resume info. */
data class CardItem(
    val meta: MetaItem,
    val videoId: String? = null,
    val progress: Float? = null,
    val badge: String? = null,
)

/** Looks like an addon's error placeholder ("debrid expired", "invalid API key"…) rather than a real source. */
private val ERROR_TEXT = Regex(
    "(expired|subscription|not premium|premium (required|needed|account)|invalid (api )?(key|token)|unauthori[sz]ed|" +
        "account (is )?(locked|banned|disabled|suspended)|payment required|no debrid|debrid (error|service unavailable)|❌|\\[error\\])",
    RegexOption.IGNORE_CASE,
)

fun StreamItem.looksLikeError(): Boolean = ERROR_TEXT.containsMatchIn("$name $title")
