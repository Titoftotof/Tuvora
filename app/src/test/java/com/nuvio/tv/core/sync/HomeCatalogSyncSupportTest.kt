package com.nuvio.tv.core.sync

import com.nuvio.tv.core.contracts.ContributedRows
import com.nuvio.tv.core.iptv.home.IptvHomeCategorySelection
import com.nuvio.tv.core.iptv.home.IptvHomeContentType
import com.nuvio.tv.domain.model.Addon
import com.nuvio.tv.domain.model.AddonResource
import com.nuvio.tv.domain.model.CatalogDescriptor
import com.nuvio.tv.domain.model.Collection
import com.nuvio.tv.domain.model.ContentType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeCatalogSyncSupportTest {

    @Test
    fun `manifest case is synced while old order disabled flags and titles survive`() {
        val addon = testAddon(
            id = "aio-metadata",
            baseUrl = "https://example.com/manifest.json",
            catalogs = listOf(
                CatalogDescriptor(type = ContentType.MOVIE, id = "movies", name = "Movies"),
                CatalogDescriptor(type = ContentType.SERIES, rawType = "Series", id = "series-list", name = "Series")
            )
        )
        val oldKey = "aio-metadata_series_series-list"
        val payload = buildHomeCatalogSyncPayload(
            addons = listOf(addon),
            collections = emptyList(),
            localState = LocalHomeCatalogSettingsState(
                orderKeys = listOf(oldKey),
                disabledKeys = setOf(oldKey),
                customTitles = mapOf(oldKey to "My shows")
            )
        )

        assertEquals("series-list", payload.items.first().catalogId)
        assertEquals("Series", payload.items.first().type)
        assertEquals("My shows", payload.items.first().customTitle)
        assertFalse(payload.items.first().enabled)
        assertEquals(oldKey, homeCatalogKey("aio-metadata", "Series", "series-list"))
        assertEquals(
            homeLegacyDisabledCatalogKey(addon.baseUrl, "series", "series-list", "Series"),
            homeLegacyDisabledCatalogKey(addon.baseUrl, "Series", "series-list", "Series")
        )
    }

    @Test
    fun `build payload keeps disabled catalog when only legacy disable key exists`() {
        val addon = testAddon(
            id = "com.test.addon",
            baseUrl = "https://example.com/manifest.json",
            catalogs = listOf(
                CatalogDescriptor(
                    type = ContentType.MOVIE,
                    id = "top",
                    name = "Top",
                    showInHome = true,
                    hasExplicitShowInHome = true
                )
            )
        )

        val payload = buildHomeCatalogSyncPayload(
            addons = listOf(addon),
            collections = emptyList(),
            localState = LocalHomeCatalogSettingsState(
                disabledKeys = setOf(
                    homeLegacyDisabledCatalogKey(
                        addonBaseUrl = addon.baseUrl,
                        type = "movie",
                        catalogId = "top",
                        catalogName = "Top"
                    )
                )
            )
        )

        assertEquals(1, payload.items.size)
        assertEquals("com.test.addon", payload.items.single().addonId)
        assertFalse(payload.items.single().enabled)
    }

    @Test
    fun `build payload includes all visible catalogs even when saved order is empty`() {
        val firstAddon = testAddon(
            id = "com.test.first",
            baseUrl = "https://first.example/manifest.json",
            catalogs = listOf(
                CatalogDescriptor(
                    type = ContentType.MOVIE,
                    id = "top",
                    name = "Top",
                    showInHome = true,
                    hasExplicitShowInHome = true
                )
            )
        )
        val secondAddon = testAddon(
            id = "com.test.second",
            baseUrl = "https://second.example/manifest.json",
            catalogs = listOf(
                CatalogDescriptor(
                    type = ContentType.SERIES,
                    id = "latest",
                    name = "Latest",
                    showInHome = true,
                    hasExplicitShowInHome = true
                )
            )
        )

        val payload = buildHomeCatalogSyncPayload(
            addons = listOf(firstAddon, secondAddon),
            collections = emptyList(),
            localState = LocalHomeCatalogSettingsState()
        )

        assertEquals(
            listOf(
                homeCatalogKey("com.test.first", "movie", "top"),
                homeCatalogKey("com.test.second", "series", "latest")
            ),
            payload.items.map { homeCatalogKey(it.addonId, it.type, it.catalogId) }
        )
        assertTrue(payload.items.all { it.enabled })
    }

    @Test
    fun `build payload carries hide unreleased content setting`() {
        val payload = buildHomeCatalogSyncPayload(
            addons = emptyList(),
            collections = emptyList(),
            localState = LocalHomeCatalogSettingsState(hideUnreleasedContent = true)
        )

        assertTrue(payload.hideUnreleasedContent)
        assertEquals(emptyList<SyncCatalogItem>(), payload.items)
    }

    @Test
    fun `build payload excludes catalogs from disabled addons`() {
        val addon = testAddon(
            id = "com.test.disabled",
            baseUrl = "https://disabled.example/manifest.json",
            catalogs = listOf(
                CatalogDescriptor(
                    type = ContentType.MOVIE,
                    id = "top",
                    name = "Top",
                    showInHome = true,
                    hasExplicitShowInHome = true
                )
            )
        ).copy(enabled = false)

        val payload = buildHomeCatalogSyncPayload(
            addons = listOf(addon),
            collections = emptyList(),
            localState = LocalHomeCatalogSettingsState()
        )

        assertEquals(emptyList<SyncCatalogItem>(), payload.items)
    }

    @Test
    fun `build payload appends collections after catalogs and preserves disabled collections`() {
        val addon = testAddon(
            id = "com.test.addon",
            baseUrl = "https://example.com/manifest.json",
            catalogs = listOf(
                CatalogDescriptor(
                    type = ContentType.MOVIE,
                    id = "top",
                    name = "Top",
                    showInHome = true,
                    hasExplicitShowInHome = true
                )
            )
        )
        val collection = Collection(id = "col-1", title = "Favorites")

        val payload = buildHomeCatalogSyncPayload(
            addons = listOf(addon),
            collections = listOf(collection),
            localState = LocalHomeCatalogSettingsState(
                disabledKeys = setOf(homeCollectionKey("col-1"))
            )
        )

        assertEquals(2, payload.items.size)
        assertTrue(payload.items.last().isCollection)
        assertEquals("col-1", payload.items.last().collectionId)
        assertFalse(payload.items.last().enabled)
    }

    @Test
    fun `build payload includes enabled iptv home categories in saved order and omits disabled selections`() {
        val addon = testAddon(
            id = "com.test.addon",
            baseUrl = "https://example.com/manifest.json",
            catalogs = listOf(
                CatalogDescriptor(
                    type = ContentType.MOVIE,
                    id = "top",
                    name = "Top",
                    showInHome = true,
                    hasExplicitShowInHome = true
                )
            )
        )
        val moviesRow = IptvHomeCategorySelection(
            providerId = "prov-1",
            providerName = "Mon IPTV",
            contentType = IptvHomeContentType.MOVIES,
            categoryId = "42",
            categoryName = "Films FR",
            enabled = true,
            order = 0
        )
        val disabledRow = IptvHomeCategorySelection(
            providerId = "prov-1",
            providerName = "Mon IPTV",
            contentType = IptvHomeContentType.SERIES,
            categoryId = "99",
            categoryName = "Séries Cachées",
            enabled = false,
            order = 1
        )
        val moviesKey = ContributedRows.homeKey(moviesRow.rowKey, moviesRow.contentType.rawType)
        val addonKey = homeCatalogKey("com.test.addon", "movie", "top")

        val payload = buildHomeCatalogSyncPayload(
            addons = listOf(addon),
            collections = emptyList(),
            localState = LocalHomeCatalogSettingsState(
                orderKeys = listOf(moviesKey, addonKey),
                customTitles = mapOf(moviesKey to "Ciné FR")
            ),
            iptvHomeCategories = listOf(moviesRow, disabledRow)
        )

        assertEquals(2, payload.items.size)
        assertEquals(ContributedRows.ADDON_ID, payload.items[0].addonId)
        assertEquals("movie", payload.items[0].type)
        assertEquals(moviesRow.rowKey, payload.items[0].catalogId)
        assertEquals(0, payload.items[0].order)
        assertEquals("Ciné FR", payload.items[0].customTitle)
        assertTrue(payload.items[0].enabled)
        assertEquals(
            moviesKey,
            homeCatalogKey(payload.items[0].addonId, payload.items[0].type, payload.items[0].catalogId)
        )
        assertEquals("com.test.addon", payload.items[1].addonId)
    }

    @Test
    fun `withLocalServerKeys preserves local iptv rows when remote lacks contributed keys and uses remote order once present`() {
        val iptvA = ContributedRows.homeKey("iptv:movies:abc:1", "movie")
        val iptvB = ContributedRows.homeKey("iptv:series:abc:2", "series")
        val addonKey = homeCatalogKey("com.test.addon", "movie", "top")
        val serverKey = "server.plex_movie_recent"

        val legacyRemote = listOf(addonKey)
        val localOrder = listOf(iptvA, serverKey, addonKey, iptvB)
        assertEquals(
            listOf(iptvA, serverKey, addonKey, iptvB),
            legacyRemote.withLocalServerKeys(localOrder)
        )

        val syncedRemote = listOf(addonKey, iptvB, iptvA)
        assertEquals(
            listOf(addonKey, serverKey, iptvB, iptvA),
            syncedRemote.withLocalServerKeys(localOrder)
        )
    }

    private fun testAddon(
        id: String,
        baseUrl: String,
        catalogs: List<CatalogDescriptor>
    ): Addon {
        return Addon(
            id = id,
            name = id,
            displayName = id,
            version = "1.0.0",
            description = null,
            logo = null,
            baseUrl = baseUrl,
            catalogs = catalogs,
            types = listOf(ContentType.MOVIE, ContentType.SERIES),
            resources = listOf(AddonResource(name = "catalog", types = emptyList(), idPrefixes = null))
        )
    }
}
