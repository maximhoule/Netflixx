package com.maxim.marquee.data

import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.BaseColumns
import androidx.tvprovider.media.tv.TvContractCompat
import androidx.tvprovider.media.tv.WatchNextProgram
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Syncs Marquee's Continue Watching list to the Android TV home screen "Watch Next" row, so
 * tapping a tile on the launcher deep-links straight back into playback. Safe no-op on API < 26
 * or devices without the TV provider.
 */
object WatchNext {
    private const val MAX_ITEMS = 8

    suspend fun sync(ctx: Context, items: List<CardItem>) = withContext(Dispatchers.IO) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return@withContext
        runCatching {
            val cr = ctx.contentResolver
            val uri = TvContractCompat.WatchNextPrograms.CONTENT_URI
            val existing = HashMap<String, Long>()
            cr.query(
                uri,
                arrayOf(BaseColumns._ID, TvContractCompat.WatchNextPrograms.COLUMN_INTERNAL_PROVIDER_ID),
                null,
                null,
                null,
            )?.use { c ->
                val idCol = c.getColumnIndex(BaseColumns._ID)
                val keyCol = c.getColumnIndex(TvContractCompat.WatchNextPrograms.COLUMN_INTERNAL_PROVIDER_ID)
                while (c.moveToNext()) {
                    if (idCol >= 0 && keyCol >= 0) {
                        val key = c.getString(keyCol) ?: continue
                        existing[key] = c.getLong(idCol)
                    }
                }
            }

            val top = items.filter { it.meta.type == "movie" || it.meta.type == "series" }.take(MAX_ITEMS)
            val keep = HashSet<String>()
            val now = System.currentTimeMillis()
            top.forEachIndexed { idx, card ->
                val m = card.meta
                val key = "${m.type}:${m.id}"
                keep += key
                val vid = card.videoId ?: m.id
                val deepLink = Uri.Builder()
                    .scheme("marquee")
                    .authority("watch")
                    .appendQueryParameter("type", m.type)
                    .appendQueryParameter("id", m.id)
                    .appendQueryParameter("videoId", vid)
                    .appendQueryParameter("name", m.name)
                    .build()
                val art = m.backdropUrl ?: m.poster
                val prog = WatchNextProgram.Builder()
                    .setType(if (m.type == "series") TvContractCompat.PreviewPrograms.TYPE_TV_EPISODE else TvContractCompat.PreviewPrograms.TYPE_MOVIE)
                    .setWatchNextType(
                        if ((card.progress ?: 0f) > 0.02f) TvContractCompat.WatchNextPrograms.WATCH_NEXT_TYPE_CONTINUE
                        else TvContractCompat.WatchNextPrograms.WATCH_NEXT_TYPE_NEXT,
                    )
                    .setTitle(m.name)
                    .setDescription(card.badge ?: m.description ?: "")
                    .setInternalProviderId(key)
                    .setIntentUri(deepLink)
                    .setLastEngagementTimeUtcMillis(now - idx * 1000L)
                    .apply {
                        art?.let { setPosterArtUri(Uri.parse(it)) }
                        val lp = Store.progress(vid)
                        if (lp != null && lp.duration > 0) {
                            setDurationMillis(lp.duration.toInt())
                            setLastPlaybackPositionMillis(lp.position.toInt())
                        }
                    }
                    .build()
                val oldId = existing[key]
                if (oldId != null) {
                    cr.update(TvContractCompat.buildWatchNextProgramUri(oldId), prog.toContentValues(), null, null)
                } else {
                    cr.insert(uri, prog.toContentValues())
                }
            }

            existing.forEach { (key, rowId) ->
                if (key !in keep) {
                    runCatching { cr.delete(TvContractCompat.buildWatchNextProgramUri(rowId), null, null) }
                }
            }
        }
    }

    /** Background sync from local saved progress (used by WarmWorker). */
    suspend fun syncFromStore(ctx: Context) {
        val cards = Store.allProgress()
            .filter { (it.type == "movie" || it.type == "series") && it.duration > 0 && it.position < it.duration * 0.92 }
            .sortedByDescending { it.updated }
            .distinctBy { it.metaId }
            .take(MAX_ITEMS)
            .map { p ->
                val frac = (p.position.toFloat() / p.duration.coerceAtLeast(1)).coerceIn(0f, 1f)
                CardItem(MetaItem(id = p.metaId, type = p.type, name = p.name, poster = p.poster), videoId = p.videoId, progress = frac)
            }
        if (cards.isNotEmpty()) sync(ctx, cards)
    }
}
