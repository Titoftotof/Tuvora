package com.nuvio.tv.core.network

import android.app.Application
import android.content.Context
import android.content.res.Configuration
import android.database.DatabaseErrorHandler
import android.database.sqlite.SQLiteDatabase

/**
 * Fire OS 8 can cast the application's base context to ContextImpl when delivering
 * a manifest broadcast. Keep the framework base intact and delegate only storage
 * and derived configuration contexts to the same workspace used during recovery.
 */
abstract class WorkspaceApplication : Application() {
    internal var workspaceContext: Context? = null
        private set

    protected fun attachWorkspace(base: Context, workspace: Context) {
        workspaceContext = workspace
        super.attachBaseContext(base)
    }

    // The restart helper deliberately runs without a workspace.
    private val storage: Context get() = workspaceContext ?: baseContext

    override fun getFilesDir() = storage.filesDir
    override fun getCacheDir() = storage.cacheDir
    override fun getNoBackupFilesDir() = storage.noBackupFilesDir
    override fun getSharedPreferences(name: String, mode: Int) = storage.getSharedPreferences(name, mode)
    override fun deleteSharedPreferences(name: String) = storage.deleteSharedPreferences(name)
    override fun getDatabasePath(name: String) = storage.getDatabasePath(name)
    override fun openOrCreateDatabase(name: String, mode: Int, factory: SQLiteDatabase.CursorFactory?) =
        storage.openOrCreateDatabase(name, mode, factory)
    override fun openOrCreateDatabase(
        name: String, mode: Int, factory: SQLiteDatabase.CursorFactory?, errorHandler: DatabaseErrorHandler?
    ) = storage.openOrCreateDatabase(name, mode, factory, errorHandler)
    override fun deleteDatabase(name: String) = storage.deleteDatabase(name)
    override fun databaseList() = storage.databaseList()
    override fun getFileStreamPath(name: String) = storage.getFileStreamPath(name)
    override fun openFileInput(name: String) = storage.openFileInput(name)
    override fun openFileOutput(name: String, mode: Int) = storage.openFileOutput(name, mode)
    override fun deleteFile(name: String) = storage.deleteFile(name)
    override fun fileList() = storage.fileList()
    override fun getDir(name: String, mode: Int) = storage.getDir(name, mode)
    override fun createConfigurationContext(overrideConfiguration: Configuration) =
        storage.createConfigurationContext(overrideConfiguration)
}
