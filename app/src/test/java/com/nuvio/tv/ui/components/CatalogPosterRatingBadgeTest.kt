package com.nuvio.tv.ui.components

import com.nuvio.tv.domain.model.PosterRatingSource
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CatalogPosterRatingBadgeTest {
    @Test
    fun missingAndInvalidCatalogScoresAreHidden() {
        listOf(null, 0f, -1f, 10.1f, Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY)
            .forEach { assertNull("Unexpected badge for $it", catalogPosterRatingText(it, Locale.US)) }
    }

    @Test
    fun validScoresUseOneDecimalAndTheDisplayLanguage() {
        assertEquals("7,8", catalogPosterRatingText(7.8f, Locale.FRANCE))
        assertEquals("7.8", catalogPosterRatingText(7.8f, Locale.US))
        assertEquals("10,0", catalogPosterRatingText(10f, Locale.FRANCE))
    }

    @Test
    fun accentColorsDistinguishCatalogImdbAndTmdbSources() {
        val catalogColor = posterRatingAccentColor(PosterRatingSource.CATALOG)
        val imdbColor = posterRatingAccentColor(PosterRatingSource.IMDB)
        val tmdbColor = posterRatingAccentColor(PosterRatingSource.TMDB)

        assertEquals(PosterRatingColorCatalog, catalogColor)
        assertEquals(PosterRatingColorImdb, imdbColor)
        assertEquals(PosterRatingColorTmdb, tmdbColor)
        assertNotEquals(catalogColor, imdbColor)
        assertNotEquals(catalogColor, tmdbColor)
        assertNotEquals(imdbColor, tmdbColor)
    }
}
