package com.nuvio.tv.core.iptv.content

import android.database.sqlite.SQLiteCantOpenDatabaseException
import android.database.sqlite.SQLiteDatabaseCorruptException
import android.database.sqlite.SQLiteDiskIOException
import android.database.sqlite.SQLiteFullException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
class CacheDbOpenRecoveryTest {

    @Test
    fun `returns disk db on first try without deleting or falling back`() {
        var deletes = 0
        var memoryOpens = 0

        val result = CacheDbOpenRecoveryPolicy.openWithRecovery(
            dbName = "test.db",
            openDisk = { "disk-ok" },
            deleteDisk = { deletes++ },
            openInMemory = { memoryOpens++; "mem" },
            logWarning = { _, _ -> },
        )

        assertEquals("disk-ok", result)
        assertEquals(0, deletes)
        assertEquals(0, memoryOpens)
    }

    @Test
    fun `deletes and retries once on corrupt disk db`() {
        var diskAttempts = 0
        var deletes = 0
        var memoryOpens = 0

        val result = CacheDbOpenRecoveryPolicy.openWithRecovery(
            dbName = "test.db",
            openDisk = {
                diskAttempts++
                if (diskAttempts == 1) throw SQLiteDatabaseCorruptException("corrupt")
                "disk-rebuilt"
            },
            deleteDisk = { deletes++ },
            openInMemory = { memoryOpens++; "mem" },
            logWarning = { _, _ -> },
        )

        assertEquals("disk-rebuilt", result)
        assertEquals(2, diskAttempts)
        assertEquals(1, deletes)
        assertEquals(0, memoryOpens)
    }

    @Test
    fun `falls back to in-memory db when disk retry also fails`() {
        var diskAttempts = 0
        var deletes = 0
        var memoryOpens = 0

        val result = CacheDbOpenRecoveryPolicy.openWithRecovery(
            dbName = "test.db",
            openDisk = {
                diskAttempts++
                throw SQLiteFullException("disk full")
            },
            deleteDisk = { deletes++ },
            openInMemory = { memoryOpens++; "mem-ok" },
            logWarning = { _, _ -> },
        )

        assertEquals("mem-ok", result)
        assertEquals(2, diskAttempts)
        assertEquals(1, deletes)
        assertEquals(1, memoryOpens)
    }

    @Test
    fun `rethrows non-recoverable exceptions immediately`() {
        var deletes = 0
        var memoryOpens = 0

        try {
            CacheDbOpenRecoveryPolicy.openWithRecovery(
                dbName = "test.db",
                openDisk = { throw IllegalStateException("bug") },
                deleteDisk = { deletes++ },
                openInMemory = { memoryOpens++; "mem" },
                logWarning = { _, _ -> },
            )
            fail("Expected IllegalStateException")
        } catch (e: IllegalStateException) {
            assertEquals("bug", e.message)
        }

        assertEquals(0, deletes)
        assertEquals(0, memoryOpens)
    }

    @Test
    fun `classifies SQLite storage failures as recoverable`() {
        assertTrue(CacheDbOpenRecoveryPolicy.isRecoverableOpenFailure(SQLiteDatabaseCorruptException()))
        assertTrue(CacheDbOpenRecoveryPolicy.isRecoverableOpenFailure(SQLiteDiskIOException()))
        assertTrue(CacheDbOpenRecoveryPolicy.isRecoverableOpenFailure(SQLiteFullException()))
        assertTrue(CacheDbOpenRecoveryPolicy.isRecoverableOpenFailure(SQLiteCantOpenDatabaseException()))
        assertFalse(CacheDbOpenRecoveryPolicy.isRecoverableOpenFailure(IllegalArgumentException("bad arg")))
    }

    @Test
    fun `IptvContentDb recovers automatically from a corrupted database file on disk`() = runTest {
        val context = RuntimeEnvironment.getApplication()
        val dbFile = context.getDatabasePath(IptvContentDb.DB_NAME)
        dbFile.parentFile?.mkdirs()
        dbFile.writeBytes("not a valid sqlite database header at all".repeat(64).toByteArray())

        val db = IptvContentDb(context, com.nuvio.tv.core.security.TestCacheSecrets.codec())
        val pid = "m3u:corrupt-recovery"
        db.ingest(pid) { w ->
            w.addChannel(ContentChannel(1, "Recovered Channel", null, null, "LIVE", "http://example/1.ts"))
        }

        val channels = db.channelsFor(pid, null)
        assertEquals(listOf("Recovered Channel"), channels.map { it.name })
    }
}
