package com.nuvio.tv.data.repository

import com.nuvio.tv.core.tmdb.TmdbService
import com.nuvio.tv.data.local.MDBListSettingsDataStore
import com.nuvio.tv.data.mdblist.MdbListRatingsClient
import com.nuvio.tv.data.mdblist.MdbListRatingsDiskCache
import com.nuvio.tv.data.mdblist.MdbListRatingsLoader
import com.nuvio.tv.domain.model.MDBListRatings
import com.nuvio.tv.domain.model.MDBListRatingsResult
import com.nuvio.tv.domain.model.MDBListSettings
import com.nuvio.tv.domain.model.Meta
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.data.mdblist.MdbListMediaRef as MediaRef
import kotlinx.coroutines.flow.first
import javax.inject.Inject
import javax.inject.Singleton

internal data class TmdbPosterLookup(val key: String, val tmdbId: Int, val detailType: String)

private val imdbPattern = Regex("tt\\d+")

@Singleton
class MDBListRepository internal constructor(
    private val api: MdbListRatingsClient,
    private val settingsDataStore: MDBListSettingsDataStore,
    private val tmdbService: TmdbService,
    private val ratingsLoader: MdbListRatingsLoader
) {
    @Inject constructor(
        api: MdbListRatingsClient,
        settingsDataStore: MDBListSettingsDataStore,
        tmdbService: TmdbService,
        @dagger.hilt.android.qualifiers.ApplicationContext context: android.content.Context
    ) : this(api, settingsDataStore, tmdbService, MdbListRatingsLoader(api, MdbListRatingsDiskCache(context)))

    fun isAvailable(settings: MDBListSettings): Boolean = settings.enabled && api.credential(settings.apiKey) != null

    suspend fun getImdbRatingForItem(itemId: String, itemType: String): Double? {
        val settings = settingsDataStore.settings.first()
        if (!settings.enabled) return null
        val credential = api.credential(settings.apiKey) ?: return null

        val mediaType = normalizeMediaType(itemType)
        val ref = resolveMediaRef(
            meta = Meta(
                id = itemId,
                type = when (normalizeMediaType(itemType)) {
                    "show" -> com.nuvio.tv.domain.model.ContentType.SERIES
                    else -> com.nuvio.tv.domain.model.ContentType.MOVIE
                },
                name = itemId,
                poster = null,
                posterShape = com.nuvio.tv.domain.model.PosterShape.POSTER,
                background = null,
                logo = null,
                description = null,
                releaseInfo = null,
                imdbRating = null,
                genres = emptyList(),
                runtime = null,
                director = emptyList(),
                cast = emptyList(),
                videos = emptyList(),
                country = null,
                awards = null,
                language = null,
                links = emptyList()
            ),
            fallbackItemId = itemId,
            fallbackItemType = itemType,
            mediaType = mediaType
        ) ?: return null

        return ratingsLoader.getRatings(ref.provider, ref.mediaType, ref.id, credential)?.imdb
    }

    suspend fun getRatingsForMeta(
        meta: Meta,
        fallbackItemId: String,
        fallbackItemType: String
    ): MDBListRatingsResult? {
        val settings = settingsDataStore.settings.first()
        if (!settings.enabled) return null

        val credential = api.credential(settings.apiKey) ?: return null

        if (!settings.hasEnabledProviders()) return null

        val mediaType = normalizeMediaType(meta.apiType.ifBlank { fallbackItemType })
        val ref = resolveMediaRef(meta, fallbackItemId, fallbackItemType, mediaType) ?: return null

        val allRatings = ratingsLoader.getRatings(ref.provider, ref.mediaType, ref.id, credential) ?: return null
        val ratings = filterForDisplay(allRatings, settings) ?: return null

        return MDBListRatingsResult(ratings, hasImdbRating = ratings.imdb != null)
    }

    /**
     * Fetches unfiltered MDBList ratings for poster score overrides whenever MDBList credentials
     * are available, independent of Hero/Detail provider toggles.
     */
    suspend fun getPosterRatingsForMeta(
        meta: Meta,
        fallbackItemId: String,
        fallbackItemType: String
    ): MDBListRatings? {
        val settings = settingsDataStore.settings.first()
        if (!settings.enabled) return null
        val credential = api.credential(settings.apiKey) ?: return null

        val mediaType = normalizeMediaType(meta.apiType.ifBlank { fallbackItemType })
        val ref = resolveMediaRef(meta, fallbackItemId, fallbackItemType, mediaType) ?: return null

        return ratingsLoader.getRatings(ref.provider, ref.mediaType, ref.id, credential)
            ?.takeUnless { it.isEmpty() }
    }

    internal suspend fun getPosterRatingsForPreviews(
        items: List<MetaPreview>,
        settings: MDBListSettings
    ): Map<String, MDBListRatings> = posterBatch(items, settings, { it.id }) { item ->
        resolveIds(item.id, item.id, normalizeMediaType(item.apiType), { item.imdbId }, { item.tmdbId })
    }

    internal suspend fun getPosterRatingsForTmdbBatch(
        items: List<TmdbPosterLookup>,
        settings: MDBListSettings
    ): Map<String, MDBListRatings> = posterBatch(items, settings, { it.key }) { item ->
        item.tmdbId.takeIf { it > 0 }?.let { MediaRef("tmdb", it.toString(), normalizeMediaType(item.detailType)) }
    }

    // Callers already observe the active profile's settings. Resolve its credential once per page.
    private suspend fun <T> posterBatch(
        items: List<T>,
        settings: MDBListSettings,
        key: (T) -> String,
        resolve: (T) -> MediaRef?
    ): Map<String, MDBListRatings> {
        if (!settings.enabled || items.isEmpty()) return emptyMap()
        val credential = api.credential(settings.apiKey) ?: return emptyMap()
        val refs = items.associate { key(it) to resolve(it) }
        val ratings = ratingsLoader.getRatingsBatch(refs.values.filterNotNull(), credential)
        return buildMap {
            refs.forEach { (id, ref) ->
                // No usable ID is a local miss. A missing network result should be retried later.
                if (ref == null) put(id, MDBListRatings())
                else ratings[ref]?.let { put(id, it) }
            }
        }
    }

    suspend fun getPosterRatingsForTmdb(
        tmdbId: Int,
        mediaType: String
    ): MDBListRatings? {
        if (tmdbId <= 0) return null
        val settings = settingsDataStore.settings.first()
        if (!settings.enabled) return null
        val credential = api.credential(settings.apiKey) ?: return null

        val normalizedType = normalizeMediaType(mediaType)
        return ratingsLoader.getRatings("tmdb", normalizedType, tmdbId.toString(), credential)
            ?.takeUnless { it.isEmpty() }
    }

    fun filterForDisplay(allRatings: MDBListRatings, settings: MDBListSettings): MDBListRatings? {
        if (!settings.hasEnabledProviders()) return null
        return MDBListRatings(
            trakt = allRatings.trakt.takeIf { settings.showTrakt },
            imdb = allRatings.imdb.takeIf { settings.showImdb },
            tmdb = allRatings.tmdb.takeIf { settings.showTmdb },
            letterboxd = allRatings.letterboxd.takeIf { settings.showLetterboxd },
            tomatoes = allRatings.tomatoes.takeIf { settings.showTomatoes },
            audience = allRatings.audience.takeIf { settings.showAudience },
            metacritic = allRatings.metacritic.takeIf { settings.showMetacritic },
            mal = allRatings.mal.takeIf { settings.showMal },
            tomatoesCertified = settings.showTomatoes && allRatings.tomatoesCertified,
            audienceCertified = settings.showAudience && allRatings.audienceCertified
        ).takeUnless { it.isEmpty() }
    }

    private fun MDBListSettings.hasEnabledProviders(): Boolean =
        showTrakt || showImdb || showTmdb || showLetterboxd || showTomatoes || showAudience || showMetacritic || showMal

    private suspend fun resolveMediaRef(
        meta: Meta,
        fallbackItemId: String,
        fallbackItemType: String,
        mediaType: String
    ): MediaRef? = resolveIds(meta.id, fallbackItemId, mediaType, { meta.imdbId }, { meta.tmdbId })

    private inline fun resolveIds(
        id: String,
        fallbackItemId: String,
        mediaType: String,
        imdb: () -> String?,
        tmdb: () -> Int?
    ): MediaRef? {
        extractImdbId(id)?.let { return MediaRef("imdb", it, mediaType) }
        extractImdbId(fallbackItemId)?.let { return MediaRef("imdb", it, mediaType) }
        extractImdbId(imdb())?.let { return MediaRef("imdb", it, mediaType) }

        val tmdbId = tmdb()?.takeIf { it > 0 }?.toString()
            ?: extractPrefixedId(id, "tmdb")
            ?: extractPrefixedId(fallbackItemId, "tmdb")

        if (tmdbId != null) {
            return MediaRef("tmdb", tmdbId, mediaType)
        }

        // 3. Try MAL ID — use media_type "any" since MDBList doesn't distinguish
        //    movie/show for MAL anime entries.
        val malId = extractPrefixedId(id, "mal")
            ?: extractPrefixedId(fallbackItemId, "mal")
        if (malId != null) return MediaRef("mal", malId, "any")

        // 4. Try TVDB ID.
        val tvdbId = extractPrefixedId(id, "tvdb")
            ?: extractPrefixedId(fallbackItemId, "tvdb")
        if (tvdbId != null) return MediaRef("tvdb", tvdbId, mediaType)

        return null
    }

    private fun extractImdbId(rawId: String?): String? {
        if (rawId.isNullOrBlank()) return null
        return imdbPattern.find(rawId)?.value
    }

    private fun extractPrefixedId(rawId: String?, prefix: String): String? {
        if (rawId.isNullOrBlank()) return null
        val trimmed = rawId.trim()
        if (trimmed.startsWith("$prefix:", ignoreCase = true)) {
            return trimmed.substringAfter(':').substringBefore(':').takeIf { it.isNotBlank() }
        }
        return null
    }

    private fun normalizeMediaType(rawType: String): String {
        return when (rawType.lowercase()) {
            "movie", "film" -> "movie"
            "series", "tv", "show", "tvshow" -> "show"
            else -> "movie"
        }
    }
}
