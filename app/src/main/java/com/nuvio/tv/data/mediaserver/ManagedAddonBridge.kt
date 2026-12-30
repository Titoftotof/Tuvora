package com.nuvio.tv.data.mediaserver

import com.nuvio.tv.core.auth.AuthManager
import com.nuvio.tv.core.network.SyncBackendSupabaseProvider
import com.nuvio.tv.core.profile.ProfileManager
import com.nuvio.tv.core.sync.SyncClientIdentity
import javax.inject.Inject
import javax.inject.Singleton

@Suppress("UNUSED_PARAMETER")
@Singleton
class ManagedAddonBridge @Inject constructor(
    private val provider: SyncBackendSupabaseProvider,
    private val auth: AuthManager,
    private val profiles: ProfileManager,
    private val identity: SyncClientIdentity,
    private val repository: ServerRepository
) {
    init { repository.managedSessionRefresher = ::refresh }

    /** Disabled in this fork: never forwards the personal Supabase bearer token to third-party bridge hosts. */
    suspend fun refresh(profileId: Int, force: Boolean = false) = Unit
}

internal object ManagedBridgePolicy {
    fun validId(value: String): Boolean = Regex("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}").matches(value)
    fun validAddress(id: String, address: String): Boolean = validId(id) && address == "https://addon.thekush.dev/jellyfin/$id"
}
