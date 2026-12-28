package com.nuvio.tv.domain.model

enum class PosterRatingSource {
    CATALOG,
    IMDB,
    TMDB;

    val requiresMdbListLookup: Boolean
        get() = this != CATALOG

    /**
     * Resolves the 0..10 score to display on a poster badge.
     * Falls back to [catalogRating] when the chosen external source has no score for the item.
     */
    fun resolveRating(
        catalogRating: Float?,
        posterImdbRating: Float?,
        posterTmdbRating: Float?
    ): Float? = when (this) {
        CATALOG -> catalogRating.validPosterScore()
        IMDB -> posterImdbRating.validPosterScore() ?: catalogRating.validPosterScore()
        TMDB -> posterTmdbRating.validPosterScore() ?: catalogRating.validPosterScore()
    }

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
