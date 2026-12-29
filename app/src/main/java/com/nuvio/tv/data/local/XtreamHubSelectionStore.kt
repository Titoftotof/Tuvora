package com.nuvio.tv.data.local

import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import com.nuvio.tv.core.profile.ProfileManager
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

/** What the IPTV hub remembered from the last visit: provider id + section tab name + multi-selections + per-section order. */
data class RememberedHubSelection(
    val accountId: String? = null,
    val section: String? = null,
    val vodAccountIds: Set<String> = emptySet(),
    val liveAccountIds: Set<String> = emptySet(),
    val vodAccountOrder: List<String> = emptyList(),
    val liveAccountOrder: List<String> = emptyList(),
)

/**
 * Profile-scoped persistence of the hub's last selection (Fix 1: sticky provider) — the provider
 * dropdown pick and the Live/Movies/Series tab, restored on the next entry. Mirrors
 * [XtreamLiveStore]'s key-in-the-IPTV-DataStore idiom.
 *
 * Deliberately DEVICE-LOCAL UI state: it lives in this DataStore, not on the [com.nuvio.tv.core.iptv.XtreamAccount],
 * precisely so it never rides the account sync — which device you were browsing on which provider
 * is not a fact about the playlist. Category and scroll state stay session-only on purpose.
 */
@Singleton
class XtreamHubSelectionStore @Inject constructor(
    private val factory: ProfileDataStoreFactory,
    private val profileManager: ProfileManager
) {
    private val accountKey = stringPreferencesKey("xtream_hub_selected_account")
    private val sectionKey = stringPreferencesKey("xtream_hub_selected_section")
    private val vodAccountsKey = stringSetPreferencesKey("xtream_hub_selected_vod_accounts")
    private val liveAccountsKey = stringSetPreferencesKey("xtream_hub_selected_live_accounts")
    private val vodAccountOrderKey = stringPreferencesKey("xtream_hub_vod_account_order")
    private val liveAccountOrderKey = stringPreferencesKey("xtream_hub_live_account_order")

    private fun store(pid: Int = profileManager.activeProfileId.value) = factory.get(pid, FEATURE)
    private fun syncedStore(pid: Int = profileManager.activeProfileId.value) = factory.get(pid, SYNCED_FEATURE)

    private fun encodeOrder(ids: List<String>): String = ids.filter { it.isNotBlank() }.distinct().joinToString("\n")
    private fun decodeOrder(raw: String?): List<String> =
        raw?.split("\n")?.map { it.trim() }?.filter { it.isNotEmpty() }?.distinct().orEmpty()

    /** Reactive selected provider for the active profile so split IPTV screens stay in sync. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val selectedAccountId: Flow<String?> = profileManager.activeProfileId
        .flatMapLatest { pid ->
            factory.get(pid, FEATURE).data.map { prefs -> prefs[accountKey] }
        }
        .distinctUntilChanged()

    /** Reactive selected VOD providers (Movies & Series) for the active profile (synced across devices). */
    @OptIn(ExperimentalCoroutinesApi::class)
    val selectedVodAccountIds: Flow<Set<String>> = profileManager.activeProfileId
        .flatMapLatest { pid ->
            factory.get(pid, SYNCED_FEATURE).data.map { prefs -> prefs[vodAccountsKey].orEmpty() }
        }
        .distinctUntilChanged()

    /** Reactive selected Live TV providers for the active profile (synced across devices). */
    @OptIn(ExperimentalCoroutinesApi::class)
    val selectedLiveAccountIds: Flow<Set<String>> = profileManager.activeProfileId
        .flatMapLatest { pid ->
            factory.get(pid, SYNCED_FEATURE).data.map { prefs -> prefs[liveAccountsKey].orEmpty() }
        }
        .distinctUntilChanged()

    /** Reactive per-section playlist order for Movies & Series (synced across devices). */
    @OptIn(ExperimentalCoroutinesApi::class)
    val selectedVodAccountOrder: Flow<List<String>> = profileManager.activeProfileId
        .flatMapLatest { pid ->
            factory.get(pid, SYNCED_FEATURE).data.map { prefs -> decodeOrder(prefs[vodAccountOrderKey]) }
        }
        .distinctUntilChanged()

    /** Reactive per-section playlist order for Live TV (synced across devices). */
    @OptIn(ExperimentalCoroutinesApi::class)
    val selectedLiveAccountOrder: Flow<List<String>> = profileManager.activeProfileId
        .flatMapLatest { pid ->
            factory.get(pid, SYNCED_FEATURE).data.map { prefs -> decodeOrder(prefs[liveAccountOrderKey]) }
        }
        .distinctUntilChanged()

    /** One-shot read for the active profile — the hub restores from this at entry. */
    suspend fun read(): RememberedHubSelection {
        val localPrefs = store().data.first()
        val syncedPrefs = syncedStore().data.first()
        return RememberedHubSelection(
            accountId = localPrefs[accountKey],
            section = localPrefs[sectionKey],
            vodAccountIds = syncedPrefs[vodAccountsKey] ?: localPrefs[vodAccountsKey].orEmpty(),
            liveAccountIds = syncedPrefs[liveAccountsKey] ?: localPrefs[liveAccountsKey].orEmpty(),
            vodAccountOrder = decodeOrder(syncedPrefs[vodAccountOrderKey] ?: localPrefs[vodAccountOrderKey]),
            liveAccountOrder = decodeOrder(syncedPrefs[liveAccountOrderKey] ?: localPrefs[liveAccountOrderKey]),
        )
    }

    /** Persist what is on screen after a user pick — both halves, every time. */
    suspend fun save(accountId: String?, section: String) {
        store().edit { prefs ->
            if (accountId == null) prefs.remove(accountKey) else prefs[accountKey] = accountId
            prefs[sectionKey] = section
        }
    }

    /** Persist only the selected provider (used when a screen's section is fixed by its route). */
    suspend fun saveAccount(accountId: String?) {
        store().edit { prefs ->
            if (accountId == null) prefs.remove(accountKey) else prefs[accountKey] = accountId
        }
    }

    /** Persist the multi-playlist selection for Movies & Series (synced across devices). */
    suspend fun saveVodAccounts(accountIds: Set<String>) {
        syncedStore().edit { prefs ->
            if (accountIds.isEmpty()) prefs.remove(vodAccountsKey) else prefs[vodAccountsKey] = accountIds
        }
    }

    /** Persist the multi-playlist selection for Live TV (synced across devices). */
    suspend fun saveLiveAccounts(accountIds: Set<String>) {
        syncedStore().edit { prefs ->
            if (accountIds.isEmpty()) prefs.remove(liveAccountsKey) else prefs[liveAccountsKey] = accountIds
        }
    }

    /** Persist the playlist display order for Movies & Series (synced across devices). */
    suspend fun saveVodAccountOrder(orderedIds: List<String>) {
        syncedStore().edit { prefs ->
            val encoded = encodeOrder(orderedIds)
            if (encoded.isEmpty()) prefs.remove(vodAccountOrderKey) else prefs[vodAccountOrderKey] = encoded
        }
    }

    /** Persist the playlist display order for Live TV (synced across devices). */
    suspend fun saveLiveAccountOrder(orderedIds: List<String>) {
        syncedStore().edit { prefs ->
            val encoded = encodeOrder(orderedIds)
            if (encoded.isEmpty()) prefs.remove(liveAccountOrderKey) else prefs[liveAccountOrderKey] = encoded
        }
    }

    /**
     * Forget the remembered provider when [shouldForget] says so for it (keeps the section tab). The
     * caller owns the decision — a removed playlist's purge passes its pure policy check.
     */
    suspend fun forgetAccountIf(shouldForget: (rememberedAccountId: String?) -> Boolean) {
        store().edit { prefs ->
            if (shouldForget(prefs[accountKey])) prefs.remove(accountKey)
            pruneMultiSelectionKeys(prefs, shouldForget)
        }
        syncedStore().edit { prefs ->
            pruneMultiSelectionKeys(prefs, shouldForget)
        }
    }

    private fun pruneMultiSelectionKeys(
        prefs: androidx.datastore.preferences.core.MutablePreferences,
        shouldForget: (rememberedAccountId: String?) -> Boolean,
    ) {
        val currentVod = prefs[vodAccountsKey]
        if (!currentVod.isNullOrEmpty()) {
            val remaining = currentVod.filterNot { shouldForget(it) }.toSet()
            if (remaining.isEmpty()) {
                prefs.remove(vodAccountsKey)
            } else if (remaining.size != currentVod.size) {
                prefs[vodAccountsKey] = remaining
            }
        }
        val currentLive = prefs[liveAccountsKey]
        if (!currentLive.isNullOrEmpty()) {
            val remaining = currentLive.filterNot { shouldForget(it) }.toSet()
            if (remaining.isEmpty()) {
                prefs.remove(liveAccountsKey)
            } else if (remaining.size != currentLive.size) {
                prefs[liveAccountsKey] = remaining
            }
        }
        val currentVodOrder = decodeOrder(prefs[vodAccountOrderKey])
        if (currentVodOrder.isNotEmpty()) {
            val remaining = currentVodOrder.filterNot { shouldForget(it) }
            if (remaining.isEmpty()) prefs.remove(vodAccountOrderKey)
            else if (remaining.size != currentVodOrder.size) prefs[vodAccountOrderKey] = encodeOrder(remaining)
        }
        val currentLiveOrder = decodeOrder(prefs[liveAccountOrderKey])
        if (currentLiveOrder.isNotEmpty()) {
            val remaining = currentLiveOrder.filterNot { shouldForget(it) }
            if (remaining.isEmpty()) prefs.remove(liveAccountOrderKey)
            else if (remaining.size != currentLiveOrder.size) prefs[liveAccountOrderKey] = encodeOrder(remaining)
        }
    }

    companion object {
        private const val FEATURE = "xtream_accounts"          // local last-visited provider/tab
        const val SYNCED_FEATURE = "iptv_hub_selection"        // synced multi-playlist picks & per-section order
    }
}
