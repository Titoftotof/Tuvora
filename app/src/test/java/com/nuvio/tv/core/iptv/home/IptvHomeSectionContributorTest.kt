package com.nuvio.tv.core.iptv.home

import com.nuvio.tv.core.iptv.IptvClientFactory
import com.nuvio.tv.core.iptv.XtreamAccount
import com.nuvio.tv.core.iptv.XtreamItemRegistry
import com.nuvio.tv.core.iptv.content.ContentVod
import com.nuvio.tv.core.iptv.content.ContentSeries
import com.nuvio.tv.core.iptv.content.IptvContentDb
import com.nuvio.tv.core.iptv.match.XtreamMatchIndex
import com.nuvio.tv.core.profile.ProfileManager
import com.nuvio.tv.data.local.IptvHomeCategoryStore
import com.nuvio.tv.data.local.XtreamAccountStore
import com.nuvio.tv.ui.screens.home.toCatalogRow
import com.nuvio.tv.core.contracts.ContributedRows
import com.nuvio.tv.domain.model.legacyKey
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class IptvHomeSectionContributorTest {
    private val active = MutableStateFlow(1)
    private val profile = mockk<ProfileManager> { every { activeProfileId } returns active }
    private val categories = mockk<IptvHomeCategoryStore>()
    private val accounts = mockk<XtreamAccountStore>()
    private val db = mockk<IptvContentDb>()
    private val factory = mockk<IptvClientFactory>(relaxed = true)
    private val index = mockk<XtreamMatchIndex>(relaxed = true)
    private val registry = mockk<XtreamItemRegistry>(relaxed = true)
    private val contributor = IptvHomeSectionContributor(categories, accounts, db, profile, factory, index, registry)
    private val a = XtreamAccount("Aa", "Provider A", "", "", "", sourceType = XtreamAccount.SOURCE_URL)
    private val b = a.copy(id = "BB", name = "Provider B")

    private fun selection(account: XtreamAccount, type: IptvHomeContentType = IptvHomeContentType.MOVIES) =
        IptvHomeCategorySelection(account.id, account.name, type, "category", "Category")

    @Test fun `providers with colliding Java hashes keep separate rows pages and content identities`() = runTest {
        assertEquals(a.id.hashCode(), b.id.hashCode())
        assertNotEquals(selection(a).sourceKey, selection(b).sourceKey)
        coEvery { categories.getSelectionsForProfile(1) } returns listOf(selection(a), selection(b))
        coEvery { accounts.accountsForProfile(1) } returns listOf(a, b)
        coEvery { db.pageVod(a.id, "category", 0, 21) } returns
            (1..21).map { ContentVod(it, "A$it", null, "category", "https://a/$it", "mp4") }
        coEvery { db.pageVod(b.id, "category", 0, 21) } returns
            listOf(ContentVod(1, "B1", null, "category", "https://b/1", "mp4"))
        val rows = contributor.sections(false)
        assertEquals(2, rows.size)
        assertEquals(20, rows[0].items.size)
        assertTrue(rows[0].hasMore)
        assertFalse(rows[1].hasMore)
        assertEquals(XtreamItemRegistry.vodId(a.id, 1), rows[0].items[0].id)
        assertEquals(XtreamItemRegistry.vodId(b.id, 1), rows[1].items[0].id)
        coEvery { db.pageVod(a.id, "category", 20, 51) } returns
            (21..71).map { ContentVod(it, "A$it", null, "category", "https://a/$it", "mp4") }
        val page = contributor.loadSourcePage(rows[0].sourceKey, rows[0].listId, 20)
        assertEquals(50, page.items.size)
        assertEquals(70, page.nextSkip)
        assertEquals(XtreamItemRegistry.vodId(a.id, 21), page.items.first().id)
    }

    @Test fun `series retain their type in ordering keys and end pagination exactly`() = runTest {
        val selection = selection(a, IptvHomeContentType.SERIES)
        coEvery { categories.getSelectionsForProfile(1) } returns listOf(selection)
        coEvery { accounts.accountsForProfile(1) } returns listOf(a)
        coEvery { db.pageSeries(a.id, "category", 0, 21) } returns listOf(ContentSeries(7, "Series", null, "category"))
        val row = contributor.sections(false).single()
        assertEquals("series", row.toCatalogRow().apiType)
        assertEquals(ContributedRows.homeKey(row.key, "series"), row.toCatalogRow().legacyKey())
        assertEquals("series", contributor.declaredRows().single().rawType)
        coEvery { db.pageSeries(a.id, "category", 0, 51) } returns listOf(ContentSeries(7, "Series", null, "category"))
        val page = contributor.loadSourcePage(row.sourceKey, row.listId, null)
        assertEquals(XtreamItemRegistry.seriesId(a.id, 7), page.items.single().id)
        assertNull(page.nextSkip)
    }

    @Test fun `home and see all enforce content type and category restrictions`() = runTest {
        coEvery { categories.getSelectionsForProfile(1) } returns listOf(selection(a))
        for (restricted in listOf(
            a.copy(contentTypes = setOf(XtreamAccount.TYPE_SERIES)),
            a.copy(categorySelections = com.nuvio.tv.core.iptv.CategorySelections(movies = emptyList()))
        )) {
            coEvery { accounts.accountsForProfile(1) } returns listOf(restricted)
            assertTrue(contributor.sections(false).isEmpty())
            assertTrue(contributor.loadSourcePage(selection(a).sourceKey, "movies:category", 0).items.isEmpty())
        }
        io.mockk.coVerify(exactly = 0) { db.pageVod(any(), any(), any(), any()) }
    }

    @Test fun `a failed preview stays retryable without breaking other rows`() = runTest {
        coEvery { categories.getSelectionsForProfile(1) } returns listOf(selection(a), selection(b))
        coEvery { accounts.accountsForProfile(1) } returns listOf(a, b)
        coEvery { db.pageVod(a.id, "category", 0, 21) } throws java.io.IOException()
        coEvery { db.pageVod(b.id, "category", 0, 21) } returns listOf(ContentVod(1, "B", null, "category", "https://b/1", null))
        val rows = contributor.sections(false)
        assertTrue(rows.first().loadFailed)
        assertTrue(rows.first().hasMore)
        assertFalse(rows.last().loadFailed)
        coEvery { db.pageVod(a.id, "category", 0, 21) } returns listOf(ContentVod(1, "A", null, "category", "https://a/1", null))
        assertFalse(contributor.row(selection(a).rowKey)!!.loadFailed)
    }

    @Test fun `disabled accounts and profile switches cannot publish old rows`() = runTest {
        coEvery { categories.getSelectionsForProfile(1) } returns listOf(selection(a))
        coEvery { accounts.accountsForProfile(1) } returns listOf(a.copy(enabled = false))
        assertTrue(contributor.sections(false).isEmpty())
        assertTrue(contributor.loadSourcePage(selection(a).sourceKey, "movies:category", 0).items.isEmpty())
        coEvery { accounts.accountsForProfile(1) } returns listOf(a)
        coEvery { db.pageVod(a.id, "category", 0, 21) } answers {
            active.value = 2
            listOf(ContentVod(1, "Old profile", null, "category", "https://a/1", null))
        }
        assertTrue(contributor.sections(false).isEmpty())
        assertTrue(contributor.declaredRows().isEmpty())
    }

    @Test fun `indexed xtream home rows stay cached until index builtAt changes`() = runTest {
        val xtream = XtreamAccount("p1", "Panel", "http://panel.test", "u", "p", sourceType = XtreamAccount.SOURCE_XTREAM, autoRefreshHours = 24)
        val sel = selection(xtream, IptvHomeContentType.MOVIES)
        var builtAt = 1_000_000L
        var now = 1_000_000L
        contributor.clockMs = { now }
        val xtreamClient = mockk<com.nuvio.tv.core.iptv.XtreamClient>(relaxed = true)
        every { factory.clientFor(xtream) } returns xtreamClient
        every { xtreamClient.buildStreamUrl(xtream, "movie", any(), any()) } answers { "http://panel.test/movie/${arg<Int>(2)}.mp4" }
        coEvery { categories.getSelectionsForProfile(1) } returns listOf(sel)
        coEvery { accounts.accountsForProfile(1) } returns listOf(xtream)
        coEvery { index.builtAt(xtream.id, com.nuvio.tv.core.iptv.match.MatchKind.MOVIE) } answers { builtAt }
        coEvery { index.itemsFor(xtream.id, com.nuvio.tv.core.iptv.match.MatchKind.MOVIE, "category", 0, 21) } returns listOf(
            com.nuvio.tv.core.iptv.match.IndexedItem(sid = 1, name = "Movie 1", year = 2025, tmdb = null, ext = "mp4", rating = 7.5f)
        )

        assertEquals(1, contributor.sections(false).single().items.size)
        // Advance clock by 12 hours: same builtAt => cache hit, no extra SQLite scan.
        now += 12L * 3_600_000L
        assertEquals(1, contributor.sections(false).single().items.size)
        io.mockk.coVerify(exactly = 1) { index.itemsFor(xtream.id, com.nuvio.tv.core.iptv.match.MatchKind.MOVIE, "category", 0, 21) }

        // Daily index rebuild updates builtAt => cache invalidates immediately.
        builtAt = 2_000_000L
        coEvery { index.itemsFor(xtream.id, com.nuvio.tv.core.iptv.match.MatchKind.MOVIE, "category", 0, 21) } returns listOf(
            com.nuvio.tv.core.iptv.match.IndexedItem(sid = 2, name = "New Movie", year = 2026, tmdb = null, ext = "mp4", rating = 8.0f)
        )
        assertEquals("New Movie", contributor.sections(false).single().items.single().name)
        io.mockk.coVerify(exactly = 2) { index.itemsFor(xtream.id, com.nuvio.tv.core.iptv.match.MatchKind.MOVIE, "category", 0, 21) }
    }

    @Test fun `m3u home rows respect autoRefreshHours instead of 60 second expiry`() = runTest {
        val m3u = a.copy(autoRefreshHours = 24)
        var now = 10_000_000L
        contributor.clockMs = { now }
        coEvery { categories.getSelectionsForProfile(1) } returns listOf(selection(m3u))
        coEvery { accounts.accountsForProfile(1) } returns listOf(m3u)
        coEvery { db.pageVod(m3u.id, "category", 0, 21) } returns
            listOf(ContentVod(1, "M3U Movie", null, "category", "https://a/1", "mp4"))

        assertEquals("M3U Movie", contributor.sections(false).single().items.single().name)
        // 6 hours later (< 24h): still cached.
        now += 6L * 3_600_000L
        assertEquals("M3U Movie", contributor.sections(false).single().items.single().name)
        io.mockk.coVerify(exactly = 1) { db.pageVod(m3u.id, "category", 0, 21) }

        // 24 hours after initial load: stale => reloads.
        now += 18L * 3_600_000L
        assertEquals("M3U Movie", contributor.sections(false).single().items.single().name)
        io.mockk.coVerify(exactly = 2) { db.pageVod(m3u.id, "category", 0, 21) }
    }

    @Test fun `prewarmLocalSections skips unindexed xtream rows without network calls`() = runTest {
        val xtream = XtreamAccount("p2", "Panel", "http://panel.test", "u", "p", sourceType = XtreamAccount.SOURCE_XTREAM)
        val sel = selection(xtream, IptvHomeContentType.MOVIES)
        val xtreamClient = mockk<com.nuvio.tv.core.iptv.XtreamClient>(relaxed = true)
        every { factory.clientFor(xtream) } returns xtreamClient
        coEvery { categories.getSelectionsForProfile(1) } returns listOf(sel)
        coEvery { accounts.accountsForProfile(1) } returns listOf(xtream)
        coEvery { index.builtAt(xtream.id, com.nuvio.tv.core.iptv.match.MatchKind.MOVIE) } returns null

        contributor.prewarmLocalSections()

        io.mockk.coVerify(exactly = 0) { xtreamClient.vodMovies(any(), any()) }
    }

    @Test fun `indexed xtream movies with unknown ext leave streamUrl blank for play-time resolution`() = runTest {
        val realRegistry = XtreamItemRegistry()
        val localContributor = IptvHomeSectionContributor(categories, accounts, db, profile, factory, index, realRegistry)
        val xtream = XtreamAccount("p3", "Panel", "http://panel.test", "u", "p", sourceType = XtreamAccount.SOURCE_XTREAM)
        val sel = selection(xtream, IptvHomeContentType.MOVIES)
        val xtreamClient = mockk<com.nuvio.tv.core.iptv.XtreamClient>()
        every { factory.clientFor(xtream) } returns xtreamClient
        every { xtreamClient.buildStreamUrl(xtream, "movie", 2, "mkv") } returns "http://panel.test/movie/u/p/2.mkv"
        coEvery { categories.getSelectionsForProfile(1) } returns listOf(sel)
        coEvery { accounts.accountsForProfile(1) } returns listOf(xtream)
        coEvery { index.builtAt(xtream.id, com.nuvio.tv.core.iptv.match.MatchKind.MOVIE) } returns 1_000L
        coEvery { index.itemsFor(xtream.id, com.nuvio.tv.core.iptv.match.MatchKind.MOVIE, "category", 0, 21) } returns listOf(
            com.nuvio.tv.core.iptv.match.IndexedItem(sid = 1, name = "Unknown Ext", year = 2026, tmdb = null, ext = null),
            com.nuvio.tv.core.iptv.match.IndexedItem(sid = 2, name = "Known Mkv", year = 2026, tmdb = null, ext = "mkv"),
        )

        localContributor.sections(false)

        assertEquals("", realRegistry.get(XtreamItemRegistry.vodId(xtream.id, 1))?.streamUrl)
        assertEquals("http://panel.test/movie/u/p/2.mkv", realRegistry.get(XtreamItemRegistry.vodId(xtream.id, 2))?.streamUrl)
    }
}
