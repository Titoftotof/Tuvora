package com.nuvio.tv.core.tracking

import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withContext

data class TrackingProgressRefreshFailure(
    val providerId: TrackingProviderId,
    val cause: Throwable
)

@Singleton
class TrackingProgressRefreshCoordinator(
    private val providers: TrackingProgressProviderRegistry,
    /**
     * Where the refresh runs. Callers include MainActivity.onResume (Main thread): reading each
     * provider's isAuthenticated can wait on a DataStore lock, so the whole sweep is moved off the
     * caller's context. Injectable so tests can keep it on their own dispatcher.
     */
    private val dispatcher: CoroutineDispatcher
) {
    @Inject
    constructor(providers: TrackingProgressProviderRegistry) : this(providers, Dispatchers.Default)

    suspend fun refreshConnected(intent: TrackingRefreshIntent): List<TrackingProgressRefreshFailure> =
        withContext(dispatcher) {
            supervisorScope {
                providers.providers()
                    .filter { provider -> provider.isAuthenticated.first() }
                    .map { provider ->
                        async {
                            try {
                                provider.refresh(intent)
                                null
                            } catch (error: CancellationException) {
                                throw error
                            } catch (error: Throwable) {
                                TrackingProgressRefreshFailure(provider.providerId, error)
                            }
                        }
                    }
                    .mapNotNull { operation -> operation.await() }
            }
        }
}
