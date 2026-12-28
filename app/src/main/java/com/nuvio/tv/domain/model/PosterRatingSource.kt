package com.nuvio.tv.domain.model

import androidx.compose.runtime.Immutable

@Immutable
data class ResolvedPosterRating(
    val score: Float,
    val source: PosterRatingSource
)

enum class PosterRatingSource {
    CATALOG,
    IMDB,
    TMDB;

    val requiresMdbListLookup: Boolean
        get() = this != CATALOG

    /**
     * Resolves the 0..10 score and the effective source that produced it.
     * Falls back to [CATALOG] when the chosen external source has no score for the item.
     */
    fun resolveRatingWithSource(
        catalogRating: Float?,
        posterImdbRating: Float?,
        posterTmdbRating: Float?
    ): ResolvedPosterRating? = when (this) {
        CATALOG -> catalogRating.validPosterScore()?.let { ResolvedPosterRating(it, CATALOG) }
        IMDB -> posterImdbRating.validPosterScore()?.let { ResolvedPosterRating(it, IMDB) }
            ?: catalogRating.validPosterScore()?.let { ResolvedPosterRating(it, CATALOG) }
        TMDB -> posterTmdbRating.validPosterScore()?.let { ResolvedPosterRating(it, TMDB) }
            ?: catalogRating.validPosterScore()?.let { ResolvedPosterRating(it, CATALOG) }
    }

    /**
     * Resolves the 0..10 score to display on a poster badge.
     * Falls back to [catalogRating] when the chosen external source has no score for the item.
     */
    fun resolveRating(
        catalogRating: Float?,
        posterImdbRating: Float?,
        posterTmdbRating: Float?
    ): Float? = resolveRatingWithSource(
        catalogRating = catalogRating,
        posterImdbRating = posterImdbRating,
        posterTmdbRating = posterTmdbRating
    )?.score

    companion object {
        fun normalizeImdbScore(raw: Double?): Float? =
            raw?.toFloat()?.validPosterScore()

        /**
         * MDBList reports TMDB ratings on a 0–100 percentage scale (e.g. 78.0 -> 7.8/10).
         */
        fun normalizeTmdbScore(raw: Double?): Float? =
            raw?.takeIf { it.isFinite() && it > 0.0 && it <= 100.0 }
                ?.let { (it / 10.0).toFloat() }
                ?.validPosterScore()
    }
}

private fun Float?.validPosterScore(): Float? =
    this?.takeIf { it.isFinite() && it > 0f && it <= 10f }
