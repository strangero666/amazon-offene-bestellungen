package com.sellerorders.app.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.sellerorders.app.api.Order
import com.sellerorders.app.api.SpApiException
import com.sellerorders.app.api.sortedByUrgency
import com.sellerorders.app.data.AppSettings
import com.sellerorders.app.data.OrderCache
import com.sellerorders.app.data.OrdersRepository
import com.sellerorders.app.data.SettingsStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

sealed interface Screen {
    data object List : Screen
    data class Detail(val orderId: String) : Screen
    data object Settings : Screen
}

data class UiState(
    val screen: Screen = Screen.List,
    val settings: AppSettings? = null,
    val orders: List<Order> = emptyList(),
    val fetchedAtEpochMs: Long? = null,
    val piiIncluded: Boolean = true,
    val warnings: List<String> = emptyList(),
    val loading: Boolean = false,
    val error: String? = null,
    val detailLoading: Boolean = false,
    val detailError: String? = null,
    /** Vollständig geladene Bestellungen (getOrder), nach ID. */
    val details: Map<String, Order> = emptyMap(),
    val search: String = "",
) {
    val isConfigured: Boolean get() = settings?.demoMode == true || settings?.api?.isComplete == true
}

class OrdersViewModel(app: Application) : AndroidViewModel(app) {
    private val repo = OrdersRepository(SettingsStore(app), OrderCache(app))
    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state

    init {
        val settings = repo.settings()
        val cached = repo.cached()
        _state.value = UiState(
            screen = if (settings.demoMode || settings.api.isComplete) Screen.List else Screen.Settings,
            settings = settings,
            orders = cached?.orders?.sortedByUrgency() ?: emptyList(),
            fetchedAtEpochMs = cached?.fetchedAtEpochMs,
            piiIncluded = cached?.piiIncluded ?: true,
            warnings = cached?.warnings ?: emptyList(),
        )
        // Beim Start automatisch laden, wenn der letzte Abruf älter als 5 Minuten ist.
        val stale = cached == null || System.currentTimeMillis() - cached.fetchedAtEpochMs > 5 * 60_000
        if (_state.value.isConfigured && stale) refresh()
    }

    fun refresh() {
        if (_state.value.loading) return
        _state.update { it.copy(loading = true, error = null) }
        viewModelScope.launch {
            try {
                val data = repo.refresh()
                _state.update {
                    it.copy(
                        loading = false,
                        orders = data.orders.sortedByUrgency(),
                        fetchedAtEpochMs = data.fetchedAtEpochMs,
                        piiIncluded = data.piiIncluded,
                        warnings = data.warnings,
                        details = emptyMap(),
                    )
                }
            } catch (e: SpApiException) {
                _state.update { it.copy(loading = false, error = e.message) }
            } catch (e: Exception) {
                _state.update { it.copy(loading = false, error = "Unerwarteter Fehler: ${e.message ?: e.javaClass.simpleName}") }
            }
        }
    }

    fun openOrder(orderId: String) {
        _state.update { it.copy(screen = Screen.Detail(orderId), detailError = null) }
        val order = _state.value.orders.firstOrNull { it.orderId == orderId }
        // Wenn in der Liste keine Positionen enthalten sind, die Bestellung einzeln nachladen.
        if (order != null && order.orderItems.isNotEmpty()) return
        if (_state.value.details.containsKey(orderId)) return
        _state.update { it.copy(detailLoading = true) }
        viewModelScope.launch {
            try {
                val full = repo.loadOrderDetails(orderId)
                _state.update {
                    it.copy(
                        detailLoading = false,
                        details = if (full != null) it.details + (orderId to full) else it.details,
                    )
                }
            } catch (e: Exception) {
                _state.update { it.copy(detailLoading = false, detailError = e.message) }
            }
        }
    }

    fun openSettings() = _state.update { it.copy(screen = Screen.Settings) }

    fun back() = _state.update { it.copy(screen = Screen.List) }

    fun setSearch(text: String) = _state.update { it.copy(search = text) }

    fun saveSettings(settings: AppSettings) {
        val changed = settings != _state.value.settings
        repo.saveSettings(settings)
        _state.update {
            if (changed) {
                it.copy(settings = settings, screen = Screen.List, orders = emptyList(), fetchedAtEpochMs = null,
                    warnings = emptyList(), error = null, details = emptyMap())
            } else {
                it.copy(screen = Screen.List)
            }
        }
        if (changed && _state.value.isConfigured) refresh()
    }
}
