package app.pulse.homelab.ui.dashboard

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.pulse.homelab.ActionResult
import app.pulse.homelab.AppContainer
import app.pulse.homelab.data.AppSettings
import app.pulse.homelab.data.Lab
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import app.pulse.homelab.data.Server
import app.pulse.homelab.net.Metrics
import app.pulse.homelab.net.Reach
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import app.pulse.homelab.data.MetricId
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

enum class PcBusy { NONE, WAKING, SUSPENDING, LOCKING, LOGGING_OUT }

data class DashboardState(
    val servers: List<Server> = emptyList(),
    val results: Map<Long, Reach> = emptyMap(),
    val metrics: Map<Long, Metrics> = emptyMap(),
    val services: Map<Long, String> = emptyMap(),
    val settings: AppSettings = AppSettings(),
    val labs: List<Lab> = emptyList(),
    val checkedAtMillis: Long = 0,
    val refreshing: Boolean = false,
    val busy: Map<Long, PcBusy> = emptyMap(),
) {
    val upCount get() = servers.count { results[it.id] is Reach.Up }
    val computers get() = servers.filter { it.isComputer }
}

private data class Live(
    val results: Map<Long, Reach> = emptyMap(),
    val metrics: Map<Long, Metrics> = emptyMap(),
    val services: Map<Long, String> = emptyMap(),
    val checkedAtMillis: Long = 0,
    val refreshing: Boolean = false,
    val busy: Map<Long, PcBusy> = emptyMap(),
)

class DashboardViewModel(private val c: AppContainer) : ViewModel() {
    private val live = MutableStateFlow(Live())
    private val checkLock = Mutex()
    private val _messages = MutableSharedFlow<ActionResult>(extraBufferCapacity = 4)
    val messages = _messages.asSharedFlow()

    /** Only the active lab's machines are shown and checked. */
    private val labServers = c.settings.settings.map { it.activeLabId }.distinctUntilChanged()
        .flatMapLatest { c.db.servers().observeLab(it) }

    val state: StateFlow<DashboardState> =
        combine(labServers, c.settings.settings, c.db.labs().observeAll(), live) { servers, settings, labs, l ->
            DashboardState(servers, l.results, l.metrics, l.services, settings, labs, l.checkedAtMillis, l.refreshing, l.busy)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DashboardState())

    /** One round of checks; overlapping calls are skipped rather than queued. */
    suspend fun refresh(showIndicator: Boolean = false, wait: Boolean = false) {
        if (wait) checkLock.lock() else if (!checkLock.tryLock()) return
        try {
            if (showIndicator) live.update { it.copy(refreshing = true) }
            val r = c.status.checkAll()
            live.update { it.copy(results = r.servers, metrics = r.metrics, services = r.services, checkedAtMillis = r.checkedAtMillis, refreshing = false) }
        } finally {
            live.update { it.copy(refreshing = false) }
            checkLock.unlock()
        }
    }

    fun pullRefresh() = viewModelScope.launch { refresh(showIndicator = true) }

    /** Arrange mode: [delta] -1 moves [server] earlier among [siblings], +1 later. */
    fun move(server: Server, siblings: List<Server>, delta: Int) = viewModelScope.launch {
        c.db.servers().upsertAll(reorder(state.value.servers, server, siblings, delta))
    }

    /** Metric tile edits read the saved settings fresh, so they never write back an older copy. */
    private fun editMetrics(f: (AppSettings) -> AppSettings) = viewModelScope.launch { c.settings.save(f(c.settings.current())) }
    fun moveMetric(id: MetricId, delta: Int) = editMetrics { it.copy(metricOrder = moveMetric(it.metricOrder, it.metricHidden, id, delta)) }
    fun hideMetric(id: MetricId) = editMetrics { it.copy(metricHidden = it.metricHidden + id) }
    /** Shown again at the end, where it is easy to find. */
    fun showMetric(id: MetricId) = editMetrics { it.copy(metricHidden = it.metricHidden - id, metricOrder = normalizedOrder(it.metricOrder) - id + id) }

    fun switchLab(id: Long) = viewModelScope.launch {
        c.settings.setActiveLab(id)
        live.update { Live() }   // the old lab's results must not show under the new one
        refresh(showIndicator = true, wait = true)   // a check already running is for the old lab: wait for it, then check the new one
    }

    fun wake(server: Server) = pcAction(server.id, PcBusy.WAKING) { c.pc.wake(server) }
    fun suspendPc(server: Server) = pcAction(server.id, PcBusy.SUSPENDING) { c.pc.suspend(c.status.route(server)) }

    fun lockPc(server: Server) = pcAction(server.id, PcBusy.LOCKING) { c.pc.session(c.status.route(server), "lock") }
    fun logoutPc(server: Server) = pcAction(server.id, PcBusy.LOGGING_OUT) { c.pc.session(c.status.route(server), "logout") }

    private fun pcAction(id: Long, kind: PcBusy, block: suspend () -> ActionResult) {
        if (live.value.busy.containsKey(id)) return
        viewModelScope.launch {
            live.update { it.copy(busy = it.busy + (id to kind)) }
            val result = runCatching { block() }.getOrElse { ActionResult(false, it.message ?: "Failed") }
            live.update { it.copy(busy = it.busy - id) }
            _messages.emit(result)
            checkLock.withLock { } // let any in-flight check finish, then show fresh state
            refresh()
        }
    }
}
