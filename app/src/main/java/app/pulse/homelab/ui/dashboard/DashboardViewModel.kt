package app.pulse.homelab.ui.dashboard

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.pulse.homelab.ActionResult
import app.pulse.homelab.AppContainer
import app.pulse.homelab.data.AppSettings
import app.pulse.homelab.data.Server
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
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

enum class PcBusy { NONE, WAKING, SUSPENDING }

data class DashboardState(
    val servers: List<Server> = emptyList(),
    val results: Map<Long, Reach> = emptyMap(),
    val pc: Reach? = null,
    val settings: AppSettings = AppSettings(),
    val checkedAtMillis: Long = 0,
    val refreshing: Boolean = false,
    val pcBusy: PcBusy = PcBusy.NONE,
) {
    val upCount get() = servers.count { results[it.id] is Reach.Up }
}

private data class Live(
    val results: Map<Long, Reach> = emptyMap(),
    val pc: Reach? = null,
    val checkedAtMillis: Long = 0,
    val refreshing: Boolean = false,
    val pcBusy: PcBusy = PcBusy.NONE,
)

class DashboardViewModel(private val c: AppContainer) : ViewModel() {
    private val live = MutableStateFlow(Live())
    private val checkLock = Mutex()
    private val _messages = MutableSharedFlow<ActionResult>(extraBufferCapacity = 4)
    val messages = _messages.asSharedFlow()

    val state: StateFlow<DashboardState> =
        combine(c.db.servers().observeAll(), c.settings.settings, live) { servers, settings, l ->
            DashboardState(servers, l.results, l.pc, settings, l.checkedAtMillis, l.refreshing, l.pcBusy)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DashboardState())

    /** One round of checks; overlapping calls are skipped rather than queued. */
    suspend fun refresh(showIndicator: Boolean = false) {
        if (!checkLock.tryLock()) return
        try {
            if (showIndicator) live.update { it.copy(refreshing = true) }
            val r = c.status.checkAll()
            live.update { it.copy(results = r.servers, pc = r.pc, checkedAtMillis = r.checkedAtMillis, refreshing = false) }
        } finally {
            live.update { it.copy(refreshing = false) }
            checkLock.unlock()
        }
    }

    fun pullRefresh() = viewModelScope.launch { refresh(showIndicator = true) }

    fun wake() = pcAction(PcBusy.WAKING) { c.pc.wake() }
    fun suspendPc() = pcAction(PcBusy.SUSPENDING) { c.pc.suspend() }

    private fun pcAction(kind: PcBusy, block: suspend () -> ActionResult) {
        if (live.value.pcBusy != PcBusy.NONE) return
        viewModelScope.launch {
            live.update { it.copy(pcBusy = kind) }
            val result = runCatching { block() }.getOrElse { ActionResult(false, it.message ?: "Failed") }
            live.update { it.copy(pcBusy = PcBusy.NONE) }
            _messages.emit(result)
            checkLock.withLock { } // let any in-flight check finish, then show fresh state
            refresh()
        }
    }
}
