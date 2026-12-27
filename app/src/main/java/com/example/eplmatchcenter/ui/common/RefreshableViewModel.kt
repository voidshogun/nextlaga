package com.example.eplmatchcenter.ui.common

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.eplmatchcenter.di.ServiceLocator
import com.example.eplmatchcenter.data.repository.RefreshOutcome
import com.example.eplmatchcenter.widget.EplWidgetUpdater
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * Base for screen ViewModels: loads cached data on start, performs a manual
 * refresh (always forcing the network, updating widgets afterwards) and
 * exposes freshness + connection metadata from the settings store.
 */
abstract class RefreshableViewModel(application: Application) : AndroidViewModel(application) {

    protected val useCases get() = ServiceLocator.useCases

    private val _refreshing = MutableStateFlow(false)
    val refreshing: StateFlow<Boolean> = _refreshing.asStateFlow()

    val lastUpdatedMillis: StateFlow<Long> = ServiceLocator.settingsRepository.lastUpdatedMillis
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0L)

    val lastOutcome: StateFlow<RefreshOutcome?> = ServiceLocator.settingsRepository.lastRefreshOutcome
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    init {
        // Deliberately launched on Dispatchers.Default (NOT Main.immediate):
        // Main.immediate would start executing loadData() synchronously during
        // construction — before subclass property initializers (_today etc.)
        // have run — which crashed the app on open. Errors are contained so a
        // data failure can never kill the process; the UI shows empty states.
        viewModelScope.launch(Dispatchers.Default) {
            try {
                loadData()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Screen keeps its default (empty/loading) state; manual
                // refresh can be retried by the user.
            }
        }
    }

    /** Reload all screen data from the local caches. */
    protected abstract suspend fun loadData()

    /**
     * Manual refresh. [force] = true always hits the network; the repository
     * mutex coalesces concurrent refreshes so no duplicate requests are made.
     */
    fun refresh(force: Boolean = true) {
        if (_refreshing.value) return
        viewModelScope.launch {
            _refreshing.value = true
            try {
                useCases.refresh(force)
                EplWidgetUpdater.updateAll(getApplication())
            } finally {
                _refreshing.value = false
                loadData()
            }
        }
    }
}
