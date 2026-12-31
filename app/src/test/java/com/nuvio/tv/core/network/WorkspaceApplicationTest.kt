package com.nuvio.tv.core.network

import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], application = Application::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
class WorkspaceApplicationTest {

    private class TestWorkspaceApplication : WorkspaceApplication() {
        fun attachWithWorkspace(base: Context, workspace: Context) {
            attachWorkspace(base, workspace)
        }

        fun attachWithoutWorkspace(base: Context) {
            super.attachBaseContext(base)
        }
    }

    private fun resetWorkspaceSingleton() {
        val field = BackendWorkspaceStore::class.java.getDeclaredField("selected")
        field.isAccessible = true
        field.set(BackendWorkspaceStore, null)
    }

    @Before
    fun setUp() {
        resetWorkspaceSingleton()
    }

    @After
    fun tearDown() {
        resetWorkspaceSingleton()
    }

    @Test
    fun `keeps raw base context intact for Fire OS receiver dispatch while delegating storage`() {
        val rawBase = ApplicationProvider.getApplicationContext<Application>().baseContext
        val identity = BackendWorkspaceStore.identity(SyncBackendDefaults.hosted())
        val expected = BackendWorkspaceStore.Workspace(SYNC_BACKEND_HOSTED_ID, identity, legacy = false)
        val workspace = BackendWorkspaceStore.contextFor(rawBase, expected)
        val app = TestWorkspaceApplication()

        app.attachWithWorkspace(rawBase, workspace)

        // Fire OS 8 ActivityThread.handleReceiver casts Application.getBaseContext() to ContextImpl.
        assertSame(rawBase, app.baseContext)
        assertNotSame(workspace, app.baseContext)
        assertSame(rawBase, BackendWorkspaceStore.deviceContext(app))
        assertEquals(expected, BackendWorkspaceStore.workspaceFor(app))
        assertEquals(expected, BackendWorkspaceStore.workspaceFor(ContextWrapper(app)))
        assertSame(app, BackendWorkspaceStore.wrap(app))

        // Storage paths must match the isolated WorkspaceContext byte-for-byte.
        assertEquals(workspace.filesDir, app.filesDir)
        assertEquals(workspace.cacheDir, app.cacheDir)
        assertEquals(workspace.noBackupFilesDir, app.noBackupFilesDir)
        assertEquals(workspace.getDatabasePath("xtream_match.db"), app.getDatabasePath("xtream_match.db"))
        assertEquals(rawBase.getDatabasePath("androidx.work.workdb"), app.getDatabasePath("androidx.work.workdb"))

        // SharedPreferences writes through app are visible in workspace and isolated from rawBase.
        app.getSharedPreferences("playlist_test_prefs", Context.MODE_PRIVATE)
            .edit().putString("k", "v").commit()
        assertEquals(
            "v",
            workspace.getSharedPreferences("playlist_test_prefs", Context.MODE_PRIVATE).getString("k", null)
        )
        assertNull(
            rawBase.getSharedPreferences("playlist_test_prefs", Context.MODE_PRIVATE).getString("k", null)
        )

        // Files written through workspace are preserved when reopened via WorkspaceApplication.
        File(workspace.filesDir, "existing_playlist.dat").writeText("preserved")
        assertTrue(File(app.filesDir, "existing_playlist.dat").exists())
        assertEquals("preserved", File(app.filesDir, "existing_playlist.dat").readText())
    }

    @Test
    fun `legacy workspace preserves in-place storage paths through WorkspaceApplication`() {
        val rawBase = ApplicationProvider.getApplicationContext<Application>().baseContext
        val identity = BackendWorkspaceStore.identity(SyncBackendDefaults.hosted())
        val expected = BackendWorkspaceStore.Workspace(SYNC_BACKEND_HOSTED_ID, identity, legacy = true)
        val workspace = BackendWorkspaceStore.contextFor(rawBase, expected)
        val app = TestWorkspaceApplication()

        app.attachWithWorkspace(rawBase, workspace)

        assertSame(rawBase, app.baseContext)
        assertEquals(expected, BackendWorkspaceStore.workspaceFor(app))
        assertEquals(rawBase.filesDir, app.filesDir)
        assertEquals(rawBase.cacheDir, app.cacheDir)
        assertEquals(rawBase.getDatabasePath("xtream_match.db"), app.getDatabasePath("xtream_match.db"))
    }

    @Test
    fun `restart process without workspace falls back safely to baseContext`() {
        val rawBase = ApplicationProvider.getApplicationContext<Application>().baseContext
        val app = TestWorkspaceApplication()

        app.attachWithoutWorkspace(rawBase)

        assertSame(rawBase, app.baseContext)
        assertNull(BackendWorkspaceStore.workspaceFor(app))
        assertSame(rawBase, BackendWorkspaceStore.deviceContext(app))
        assertEquals(rawBase.filesDir, app.filesDir)
    }
}
