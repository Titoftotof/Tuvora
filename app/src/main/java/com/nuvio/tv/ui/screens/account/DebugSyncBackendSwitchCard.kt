@file:OptIn(ExperimentalTvMaterial3Api::class)

package com.nuvio.tv.ui.screens.account

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.tv.material3.ExperimentalTvMaterial3Api

/** Disabled: this fork is pinned exclusively to the personal self-hosted backend. */
@Suppress("UNUSED_PARAMETER")
@Composable
fun DebugSyncBackendSwitchCard(
    uiState: AccountUiState,
    requireConfirmation: Boolean,
    modifier: Modifier = Modifier,
    onSwitchBackend: () -> Unit,
) {
    // Intentionally empty — switching to the official server is permanently disabled.
}
