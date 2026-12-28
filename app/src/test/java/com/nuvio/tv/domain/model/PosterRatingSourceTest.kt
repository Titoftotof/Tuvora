package com.nuvio.tv.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PosterRatingSourceTest {

    @Test
    fun `catalog source always prefers catalog score even when external scores exist`() {
        assertEquals(
            6.8f,
            PosterRatingSource.CATALOG.resolveRating(
                catalogRating = 6.8f,
                posterImdbRating = 8.4f,
                posterTmdbRating = 7.9f
            )
        )
        assertFalse(PosterRatingSource.CATALOG.requiresMdbListLookup)
    }

    @Test
    fun `imdb source uses imdb rating and falls back to catalog score`() {
        assertTrue(PosterRatingSource.IMDB.requiresMdbListLookup)
        assertEquals(
            8.4f,
            PosterRatingSource.IMDB.resolveRating(
                catalogRating = 6.8f,
                posterImdbRating = 8.4f,
                posterTmdbRating = 7.9f
            )
        )
        assertEquals(
            6.8f,
            PosterRatingSource.IMDB.resolveRating(
                catalogRating = 6.8f,
                posterImdbRating = null,
                posterTmdbRating = 7.9f
            )
        )
    }

    @Test
    fun `tmdb source uses normalized tmdb rating and falls back to catalog score`() {
        assertTrue(PosterRatingSource.TMDB.requiresMdbListLookup)
        assertEquals(
            7.8f,
            PosterRatingSource.TMDB.resolveRating(
                catalogRating = 6.8f,
                posterImdbRating = 8.4f,
                posterTmdbRating = PosterRatingSource.normalizeTmdbScore(78.0)
            )
        )
        assertEquals(
            6.8f,
            PosterRatingSource.TMDB.resolveRating(
                catalogRating = 6.8f,
                posterImdbRating = 8.4f,
                posterTmdbRating = null
            )
        )
    }

    @Test
    fun `score normalization rejects invalid and out-of-range values`() {
        assertEquals(8.2f, PosterRatingSource.normalizeImdbScore(8.2))
        assertNull(PosterRatingSource.normalizeImdbScore(0.0))
        assertNull(PosterRatingSource.normalizeImdbScore(-1.0))
        assertNull(PosterRatingSource.normalizeImdbScore(10.5))
        assertNull(PosterRatingSource.normalizeImdbScore(Double.NaN))

        assertEquals(7.8f, PosterRatingSource.normalizeTmdbScore(78.0))
        assertEquals(10.0f, PosterRatingSource.normalizeTmdbScore(100.0))
        assertNull(PosterRatingSource.normalizeTmdbScore(0.0))
        assertNull(PosterRatingSource.normalizeTmdbScore(-5.0))
        assertNull(PosterRatingSource.normalizeTmdbScore(101.0))
        assertNull(PosterRatingSource.normalizeTmdbScore(Double.POSITIVE_INFINITY))
    }

    @Test
    fun `meta preview resolves rating per selected source`() {
        val preview = MetaPreview(
            id = "tt1375666",
            type = ContentType.MOVIE,
            name = "Inception",
            poster = null,
            posterShape = PosterShape.POSTER,
            background = null,
            logo = null,
            description = null,
            releaseInfo = "2010",
            imdbRating = 7.1f,
            genres = emptyList(),
            posterImdbRating = 8.8f,
            posterTmdbRating = 8.4f
        )

        assertEquals(7.1f, preview.resolvedPosterRating(PosterRatingSource.CATALOG))
        assertEquals(8.8f, preview.resolvedPosterRating(PosterRatingSource.IMDB))
        assertEquals(8.4f, preview.resolvedPosterRating(PosterRatingSource.TMDB))

        assertEquals(
            ResolvedPosterRating(7.1f, PosterRatingSource.CATALOG),
            preview.resolvedPosterRatingWithSource(PosterRatingSource.CATALOG)
        )
        assertEquals(
            ResolvedPosterRating(8.8f, PosterRatingSource.IMDB),
            preview.resolvedPosterRatingWithSource(PosterRatingSource.IMDB)
        )
        assertEquals(
            ResolvedPosterRating(8.4f, PosterRatingSource.TMDB),
            preview.resolvedPosterRatingWithSource(PosterRatingSource.TMDB)
        )
    }

    @Test
    fun `resolveRatingWithSource reports CATALOG when external source falls back`() {
        assertEquals(
            ResolvedPosterRating(6.8f, PosterRatingSource.CATALOG),
            PosterRatingSource.IMDB.resolveRatingWithSource(
                catalogRating = 6.8f,
                posterImdbRating = null,
                posterTmdbRating = 7.9f
            )
        )
        assertEquals(
            ResolvedPosterRating(6.8f, PosterRatingSource.CATALOG),
            PosterRatingSource.TMDB.resolveRatingWithSource(
                catalogRating = 6.8f,
                posterImdbRating = 8.4f,
                posterTmdbRating = null
            )
        )
        assertNull(
            PosterRatingSource.IMDB.resolveRatingWithSource(
                catalogRating = null,
                posterImdbRating = null,
                posterTmdbRating = 7.9f
            )
        )
    }
}
