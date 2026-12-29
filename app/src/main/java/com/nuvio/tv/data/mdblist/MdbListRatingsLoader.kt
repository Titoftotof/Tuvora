package com.nuvio.tv.data.mdblist

import android.util.Log
import com.nuvio.tv.domain.model.MDBListRatings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal data class MdbListMediaRef(val provider: String, val id: String, val mediaType: String)

internal class MdbListRatingsLoader(
    private val client: MdbListRatingsClient,
    private val diskCache: MdbListRatingsDiskCache? = null,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    private val now: () -> Long = System::currentTimeMillis
) {
    private data class RequestKey(
        val mediaProvider: String,
        val mediaType: String,
        val mediaId: String,
        val credential: MdbListRatingsCredential
    )

    private data class CacheEntry(val ratings: MDBListRatings, val expiresAtMs: Long)

    private val lock = Any()
    private val cache = mutableMapOf<RequestKey, CacheEntry>()
    private val inFlight = mutableMapOf<RequestKey, CompletableDeferred<MDBListRatings?>>()
    private val pending = mutableMapOf<RequestKey, CompletableDeferred<MDBListRatings?>>()
    private var batchScheduled = false
    private val dispatch = Mutex()
    private val blockedUntil = mutableMapOf<MdbListRatingsCredential, Long>()

    suspend fun getRatings(
        mediaProvider: String,
        mediaType: String,
        mediaId: String,
        credential: MdbListRatingsCredential
    ): MDBListRatings? {
        val ref = MdbListMediaRef(mediaProvider, mediaId, mediaType)
        return getRatingsBatch(listOf(ref), credential)[ref]
    }

    // Register the whole page before the timer can drain it, even on a slow TV.
    // Missing keys are retryable failures. Empty ratings are confirmed misses.
    suspend fun getRatingsBatch(
        refs: Collection<MdbListMediaRef>,
        credential: MdbListRatingsCredential
    ): Map<MdbListMediaRef, MDBListRatings> {
        client.checkCredential(credential)
        val results = linkedMapOf<MdbListMediaRef, MDBListRatings>()
        val waiting = linkedMapOf<MdbListMediaRef, CompletableDeferred<MDBListRatings?>>()
        val schedule = synchronized(lock) {
            val timestamp = now()
            for (ref in refs) {
                val key = RequestKey(ref.provider, ref.mediaType, ref.id, credential)
                val cached = cache[key]
                if (cached != null && cached.expiresAtMs > timestamp) {
                    results[ref] = cached.ratings
                    continue
                }
                cache.remove(key)
                waiting[ref] = inFlight.getOrPut(key) {
                    CompletableDeferred<MDBListRatings?>().also { pending[key] = it }
                }
            }
            if (pending.isNotEmpty() && !batchScheduled) {
                batchScheduled = true
                true
            } else false
        }
        if (schedule) scope.launch {
            delay(BATCH_WINDOW_MS)
            // Late pages join the next dispatch and observe any 429 from this one.
            dispatch.withLock { flushPending() }
        }
        waiting.forEach { (ref, deferred) -> deferred.await()?.let { results[ref] = it } }
        client.checkCredential(credential)
        return results
    }

    suspend fun getRatings(
        mediaType: String,
        imdbId: String,
        credential: MdbListRatingsCredential
    ): MDBListRatings? = getRatings("imdb", mediaType, imdbId, credential)

    private suspend fun flushPending() {
        val requests = synchronized(lock) {
            batchScheduled = false
            pending.toList().also { pending.clear() }
        }
        val misses = requests.filter { (key, deferred) ->
            val cached = diskCache?.get(key.diskKey())
            if (cached != null) {
                synchronized(lock) {
                    cache[key] = CacheEntry(cached, now() + CACHE_TTL_MS)
                    inFlight.remove(key)
                }
                deferred.complete(cached)
            }
            cached == null
        }
        blockedUntil.entries.removeAll { it.value <= now() }
        misses.groupBy { (key, _) -> Triple(key.mediaProvider, key.mediaType, key.credential) }
            .values.forEach { group ->
                group.chunked(MAX_BATCH_SIZE).forEach { fetchBatch(it) }
            }
    }

    private fun RequestKey.diskKey() = "$mediaProvider:$mediaType:$mediaId"

    private suspend fun fetchBatch(batch: List<Pair<RequestKey, CompletableDeferred<MDBListRatings?>>>) {
        val first = batch.first().first
        try {
            client.checkCredential(first.credential)
            if ((blockedUntil[first.credential] ?: 0L) > now()) {
                synchronized(lock) { batch.forEach { (key, _) -> inFlight.remove(key) } }
                batch.forEach { (_, deferred) -> deferred.complete(null) }
                return
            }
            val ratings = if (batch.size == 1) {
                val media = requireNotNull(client.getMedia(first.mediaProvider, first.mediaType, first.mediaId, first.credential))
                mapOf(first.mediaId to media.toRatings())
            } else {
                val provider = first.mediaProvider
                val response = requireNotNull(client.getMediaBatch(provider, first.mediaType, batch.map { it.first.mediaId }, first.credential))
                response.mapNotNull { media ->
                        val responseId = resolveResponseId(media, provider) ?: return@mapNotNull null
                        responseId to media.toRatings()
                    }.toMap()
            }
            client.checkCredential(first.credential)
            if (com.nuvio.tv.BuildConfig.IS_DEBUG_BUILD) {
                val imdbCount = ratings.values.count { it.imdb != null }
                Log.d("MdbListRatings", "Ratings ${first.mediaProvider}/${first.mediaType}: requested=${batch.size}, matched=${ratings.size}, imdb=$imdbCount")
            }
            val toPersist = mutableMapOf<String, MDBListRatings>()
            for ((key, deferred) in batch) {
                val result = ratings[key.mediaId] ?: MDBListRatings()
                synchronized(lock) {
                    cache[key] = CacheEntry(result, now() + CACHE_TTL_MS)
                    inFlight.remove(key)
                }
                deferred.complete(result)
                if (!result.isEmpty()) toPersist[key.diskKey()] = result
            }
            diskCache?.putAll(toPersist)
        } catch (error: Exception) {
            if (error !is CancellationException) {
                val status = when (error) {
                    is MdbListApiException -> error.status
                    is retrofit2.HttpException -> error.code()
                    else -> null
                }
                if (status == 429) {
                    val timestamp = now()
                    val retryAt = (error as? MdbListApiException)?.retryAtEpochMs
                    blockedUntil[first.credential] = retryAt?.takeIf { it > timestamp } ?: (timestamp + 60_000L)
                }
                val reason = status?.let { "HTTP $it" } ?: error.javaClass.simpleName
                Log.w("MdbListRatings", "Ratings request failed for ${batch.size} items ($reason)")
            }
            synchronized(lock) { batch.forEach { (key, _) -> inFlight.remove(key) } }
            batch.forEach { (_, deferred) ->
                if (error is CancellationException) deferred.completeExceptionally(error)
                else deferred.complete(null)
            }
        }
    }

    private fun resolveResponseId(
        media: com.nuvio.tv.data.remote.dto.mdblist.MDBListMediaResponseDto,
        provider: String
    ): String? {
        if (provider == "imdb") return media.resolvedImdbId()
        val raw = media.ids?.get(provider) ?: return null
        val str = raw.toString()
        return if (str.endsWith(".0")) str.dropLast(2) else str
    }

    private companion object {
        const val MAX_BATCH_SIZE = 200
        const val BATCH_WINDOW_MS = 50L
        const val CACHE_TTL_MS = 30L * 60L * 1000L
    }
}
