package com.nuvio.tv.core.epg

import com.nuvio.tv.core.iptv.IptvStoredLineup
import com.nuvio.tv.core.iptv.XtreamAccount
import com.nuvio.tv.core.network.SyncBackendSupabaseProvider
import com.nuvio.tv.data.local.XtreamAccountStore
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Verifies that an unindexed playlist returning null from [IptvStoredLineup.forEach] is never
 * put into the 6h EPG remap cooldown, and that [EpgMirrorRepository.onPlaylistLineupReady] maps
 * it as soon as its stored lineup finishes indexing.
 */
class EpgMirrorLineupReadyTest {

    @Test
    fun `unindexed playlist does not trigger 6h cooldown and maps immediately once stored lineup is ready`() = runTest {
        val acc = XtreamAccount(
            id = "acc-new",
            name = "New Playlist",
            baseUrl = "http://new.invalid",
            username = "u",
            password = "p",
        )
        val meta = mutableMapOf(
            "synced_at" to System.currentTimeMillis().toString(),
            "generation" to "gen-1",
        )
        var savedMappings: List<EpgMappingRow> = emptyList()
        val db = mockk<EpgMirrorDb>(relaxed = true) {
            coEvery { meta(any()) } answers { meta[firstArg()] }
            coEvery { setMeta(any(), any()) } answers { meta[firstArg()] = secondArg() }
            coEvery { deleteMeta(any()) } answers { meta.remove(firstArg()) }
            coEvery { indexIsEmpty() } returns false
            coEvery { sourcesAreEmpty() } returns false
            coEvery { forEachIndexRow(any()) } answers {
                val sink = firstArg<(EpgIndexRow) -> Unit>()
                sink(EpgIndexRow(slug = "fr", epgId = "france2.fr", name = "France 2"))
            }
            coEvery { replaceMapping(acc.id, any()) } answers {
                savedMappings = secondArg()
            }
        }
        val supabaseProvider = mockk<SyncBackendSupabaseProvider>(relaxed = true)
        val accountStore = mockk<XtreamAccountStore> {
            every { accounts } returns flowOf(listOf(acc))
        }
        var lineupReady = false
        val storedLineup = mockk<IptvStoredLineup> {
            coEvery { forEach(acc, any()) } answers {
                if (!lineupReady) {
                    null
                } else {
                    val sink = secondArg<(Int, String, String?) -> Unit>()
                    sink(42, "FR | France 2 HD", null)
                    1
                }
            }
        }

        val repo = EpgMirrorRepository(db, supabaseProvider, accountStore, storedLineup)

        // First sync runs while the new playlist's lineup is NOT stored on disk yet.
        repo.ensureFresh()

        assertNull("must NOT stamp 6h cooldown attemptAt when lineup is not indexed yet", meta["acct_attempt_ms:${acc.id}"])
        assertNull("not mapped yet", meta["acct_mapped_gen:${acc.id}"])

        // Lineup finishes indexing -> onPlaylistLineupReady triggers immediate mapping without waiting 6h.
        lineupReady = true
        repo.onPlaylistLineupReady(acc.id)

        assertEquals("gen-1", meta["acct_mapped_gen:${acc.id}"])
        assertEquals(listOf(42 to "france2.fr"), savedMappings.map { it.streamId to it.epgId })
        coVerify(exactly = 1) { db.replaceMapping(acc.id, any()) }
    }
}
