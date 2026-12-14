package com.nuvio.tv.core.iptv.content

import android.database.sqlite.SQLiteCantOpenDatabaseException
import android.database.sqlite.SQLiteDatabaseCorruptException
import android.database.sqlite.SQLiteDiskIOException
import android.database.sqlite.SQLiteException
import android.database.sqlite.SQLiteFullException
import android.util.Log

/**
 * Recovery policy for opening a rebuildable SQLite cache database (such as [IptvContentDb]).
 *
 * 1. Open the on-disk database normally.
 * 2. If opening fails with a recoverable corruption or storage error, delete the database files
 *    once and retry opening on disk.
 * 3. If the retry still fails (e.g. device storage full or unwritable), fall back to an in-memory
 *    database so the app stays usable for the session instead of crashing on every IPTV read.
 *
 * Non-storage errors are rethrown immediately.
 */
internal object CacheDbOpenRecoveryPolicy {
    private const val TAG = "CacheDbOpenRecovery"

    fun isRecoverableOpenFailure(error: Throwable): Boolean = when (error) {
        is SQLiteDatabaseCorruptException,
        is SQLiteDiskIOException,
        is SQLiteFullException,
        is SQLiteCantOpenDatabaseException -> true
        is SQLiteException -> {
            val msg = error.message.orEmpty().lowercase()
            msg.contains("corrupt") ||
                msg.contains("disk i/o") ||
                msg.contains("database or disk is full") ||
                msg.contains("unable to open database") ||
                msg.contains("not a database")
        }
        else -> false
    }

    fun <T> openWithRecovery(
        dbName: String,
        openDisk: () -> T,
        deleteDisk: () -> Unit,
        openInMemory: () -> T,
        logWarning: (String, Throwable) -> Unit = { msg, err -> Log.w(TAG, msg, err) },
    ): T {
        val firstError = try {
            return openDisk()
        } catch (e: Throwable) {
            if (!isRecoverableOpenFailure(e)) throw e
            e
        }

        logWarning("Failed to open cache DB '$dbName'; deleting and retrying once", firstError)
        runCatching { deleteDisk() }

        val secondError = try {
            return openDisk()
        } catch (e: Throwable) {
            if (!isRecoverableOpenFailure(e)) throw e
            e
        }

        logWarning("Retry failed for cache DB '$dbName'; falling back to in-memory DB", secondError)
        return openInMemory()
    }
}
