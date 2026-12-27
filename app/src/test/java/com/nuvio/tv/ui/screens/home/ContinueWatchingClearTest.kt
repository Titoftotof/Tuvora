package com.nuvio.tv.ui.screens.home

import com.nuvio.tv.domain.model.WatchProgress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ContinueWatchingClearTest {

    @Test
    fun `movies only scope selects regular and xtream movies but preserves series anime and next up`() {
        val movie = inProgress(contentId = "tt0133093", contentType = "movie")
        val xtreamMovie = inProgress(contentId = "xtream:vod:12345", contentType = "movie")
        val seriesEp = inProgress(contentId = "tt0944947", contentType = "series", season = 1, episode = 2)
        val tvEp = inProgress(contentId = "xtream:series:99", contentType = "tv", season = 2, episode = 5)
        val animeEp = inProgress(contentId = "kitsu:42", contentType = "anime", season = 1, episode = 3)
        val nextUp = ContinueWatchingItem.NextUp(
            info = NextUpInfo(
                contentId = "tt0903747",
                contentType = "series",
                name = "Breaking Bad",
                poster = null,
                backdrop = null,
                logo = null,
                videoId = "tt0903747:1:2",
                season = 1,
                episode = 2,
                episodeTitle = "Cat's in the Bag...",
                episodeDescription = null,
                thumbnail = null,
                released = null,
                hasAired = true,
                airDateLabel = null,
                lastWatched = 100L,
                sortTimestamp = 100L
            )
        )

        val all = listOf(movie, xtreamMovie, seriesEp, tvEp, animeEp, nextUp)

        assertTrue(isMovieContinueWatchingItem(movie))
        assertTrue(isMovieContinueWatchingItem(xtreamMovie))
        assertFalse(isMovieContinueWatchingItem(seriesEp))
        assertFalse(isMovieContinueWatchingItem(tvEp))
        assertFalse(isMovieContinueWatchingItem(animeEp))
        assertFalse(isMovieContinueWatchingItem(nextUp))

        val moviesToClear = all.filter { shouldClearContinueWatchingItem(it, ContinueWatchingClearScope.MOVIES_ONLY) }
        assertEquals(listOf(movie, xtreamMovie), moviesToClear)

        val allToClear = all.filter { shouldClearContinueWatchingItem(it, ContinueWatchingClearScope.ALL) }
        assertEquals(all, allToClear)
    }

    private fun inProgress(
        contentId: String,
        contentType: String,
        season: Int? = null,
        episode: Int? = null
    ) = ContinueWatchingItem.InProgress(
        progress = WatchProgress(
            contentId = contentId,
            contentType = contentType,
            name = contentId,
            poster = null,
            backdrop = null,
            logo = null,
            videoId = contentId,
            season = season,
            episode = episode,
            episodeTitle = null,
            position = 60_000L,
            duration = 3_600_000L,
            lastWatched = 1_000L
        )
    )
}
