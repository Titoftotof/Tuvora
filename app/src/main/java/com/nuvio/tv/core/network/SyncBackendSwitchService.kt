package com.nuvio.tv.core.network

import android.content.Context
import com.nuvio.tv.core.auth.AuthManager
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Switch only at a process boundary. No client or DataStore is ever retargeted in a live process:
 * outstanding responses remain bound to the outgoing backend and its files.
 */
@Singleton
class SyncBackendSwitchService @Inject constructor(
    private val syncBackendRepository: SyncBackendRepository,
    private val authManager: AuthManager,
    @ApplicationContext private val context: Context,
) {
    private val mutex = Mutex()

    suspend fun refreshSelection() = mutex.withLock {
        syncBackendRepository.refreshFromManifest()
        Unit
    }

    suspend fun switchDebugBackend(backend: SyncBackendConfig): Result<Unit> = mutex.withLock {
        Result.failure(UnsupportedOperationException("Switching to the official server is disabled"))
    }
}
