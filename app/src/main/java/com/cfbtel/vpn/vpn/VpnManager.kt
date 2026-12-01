// SPDX-License-Identifier: MIT
// Copyright (C) 2026 CFBTEL. All Rights Reserved.

package com.cfbtel.vpn.vpn

import android.content.Context
import com.cfbtel.vpn.AppLog
import com.cfbtel.vpn.data.Office
import com.cfbtel.vpn.data.OfficeStore
import com.cfbtel.vpn.data.Prefs
import com.wireguard.android.backend.BackendException
import com.wireguard.android.backend.GoBackend
import com.wireguard.android.backend.Tunnel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class Phase { OFF, CONNECTING, ON }

/** Bytes per second down and up at one moment, for the live graph. */
data class Sample(val down: Double, val up: Double)

data class VpnState(
    val offices: List<Office> = emptyList(),
    val selectedId: String? = null,
    /** The office that is connected or connecting. */
    val activeId: String? = null,
    val phase: Phase = Phase.OFF,
    val busy: Boolean = false,
    val since: Long = 0,
    val rx: Long = 0,
    val tx: Long = 0,
    val handshakeAt: Long = 0,
    val downBps: Double = 0.0,
    val upBps: Double = 0.0,
    val samples: List<Sample> = emptyList(),
    val error: String? = null,
) {
    val selected: Office? get() = offices.firstOrNull { it.id == selectedId } ?: offices.firstOrNull()
    val active: Office? get() = offices.firstOrNull { it.id == activeId }
}

/**
 * Runs the WireGuard tunnels with WireGuard's own Go backend (Android's VpnService). One office is connected at a
 * time, like CFBTEL VPN on Windows and Mac.
 */
class VpnManager(context: Context, private val store: OfficeStore, private val prefs: Prefs) {
    private val app = context.applicationContext
    val backend: GoBackend by lazy { GoBackend(app) }

    @OptIn(ExperimentalCoroutinesApi::class)
    private val worker = Dispatchers.IO.limitedParallelism(1)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val _state = MutableStateFlow(VpnState())
    val state: StateFlow<VpnState> = _state.asStateFlow()
    private var poller: Job? = null
    private val tunnels = mutableMapOf<String, OfficeTunnel>()

    private inner class OfficeTunnel(private val id: String) : Tunnel {
        override fun getName() = id
        override fun onStateChange(newState: Tunnel.State) {
            // Called by the backend, e.g. when Android hands the VPN to another app.
            if (newState == Tunnel.State.DOWN && _state.value.activeId == id) {
                AppLog.i("Office $id: the VPN was stopped by Android")
                scope.launch { markOff() }
            }
        }
    }

    private fun tunnel(id: String) = synchronized(tunnels) { tunnels.getOrPut(id) { OfficeTunnel(id) } }

    init {
        reload()
        GoBackend.setAlwaysOnCallback {
            // Android started the VPN by itself (always-on VPN, or after an update): connect the last office.
            val id = prefs.lastOn ?: prefs.selected ?: store.all().firstOrNull()?.id
            AppLog.i("Always-on VPN started by Android; connecting ${id ?: "(no office)"}")
            if (id != null) connect(id)
        }
        scope.launch(worker) {
            val running = runCatching { backend.runningTunnelNames }.getOrDefault(emptySet())
            running.firstOrNull()?.let { id ->
                if (store.get(id) != null) {
                    _state.update { it.copy(activeId = id, phase = Phase.CONNECTING, since = System.currentTimeMillis()) }
                    startPolling(id)
                }
            }
        }
    }

    fun reload() {
        val offices = store.all()
        _state.update { s ->
            s.copy(offices = offices, selectedId = prefs.selected?.takeIf { id -> offices.any { it.id == id } } ?: offices.firstOrNull()?.id)
        }
    }

    fun select(id: String) {
        prefs.selected = id
        _state.update { it.copy(selectedId = id) }
    }

    fun clearError() = _state.update { it.copy(error = null) }

    fun connect(id: String) {
        scope.launch(worker) {
            val office = store.get(id) ?: return@launch
            _state.update { it.copy(busy = true, error = null, selectedId = id) }
            prefs.selected = id
            try {
                val current = _state.value.activeId
                if (current != null && current != id) {
                    runCatching { backend.setState(tunnel(current), Tunnel.State.DOWN, null) }
                    markOff()
                }
                AppLog.i("Connecting to ${office.office} (${office.endpoint})")
                // WireGuard's backend waits only 2 seconds for Android to start its VPN service; the first start
                // on a slow phone can take longer, so try again (the service is running by then).
                var attempt = 1
                while (true) {
                    try {
                        backend.setState(tunnel(id), Tunnel.State.UP, office.parsed)
                        break
                    } catch (e: BackendException) {
                        if (e.reason != BackendException.Reason.UNABLE_TO_START_VPN || attempt >= 3) throw e
                        AppLog.i("Android's VPN service is slow to start; trying again ($attempt)")
                        attempt++
                        Thread.sleep(1000)
                    }
                }
                prefs.lastOn = id
                _state.update { it.copy(activeId = id, phase = Phase.CONNECTING, since = System.currentTimeMillis(), rx = 0, tx = 0, handshakeAt = 0, samples = emptyList(), busy = false) }
                startPolling(id)
            } catch (e: Exception) {
                AppLog.w("Connect to ${office.office} failed", e)
                _state.update { it.copy(busy = false, error = explain(e)) }
            }
        }
    }

    /** [keepForLater]: an update is about to install, so reconnect this office afterwards. */
    fun disconnect(keepForLater: Boolean = false) {
        scope.launch(worker) {
            val id = _state.value.activeId ?: return@launch
            _state.update { it.copy(busy = true) }
            runCatching { backend.setState(tunnel(id), Tunnel.State.DOWN, null) }.onFailure { AppLog.w("Disconnect", it) }
            if (!keepForLater) prefs.lastOn = null
            AppLog.i("Disconnected from ${store.get(id)?.office ?: id}")
            markOff()
        }
    }

    suspend fun remove(id: String) = withContext(worker) {
        if (_state.value.activeId == id) {
            runCatching { backend.setState(tunnel(id), Tunnel.State.DOWN, null) }
            prefs.lastOn = null
            markOff()
        }
        val name = store.get(id)?.office
        store.remove(id)
        if (prefs.selected == id) prefs.selected = null
        AppLog.i("Removed office ${name ?: id}")
        reload()
    }

    suspend fun add(office: String, device: String, config: String): Office = withContext(worker) {
        val o = store.add(office, device, config)
        prefs.selected = o.id
        AppLog.i("Added office ${o.office} as ${o.id}")
        reload()
        o
    }

    private fun markOff() {
        poller?.cancel()
        poller = null
        _state.update { it.copy(activeId = null, phase = Phase.OFF, busy = false, since = 0, rx = 0, tx = 0, handshakeAt = 0, downBps = 0.0, upBps = 0.0, samples = emptyList()) }
    }

    private fun startPolling(id: String) {
        poller?.cancel()
        poller = scope.launch {
            var lastRx = -1L
            var lastTx = -1L
            var lastAt = 0L
            while (isActive) {
                val stats = withContext(worker) { runCatching { backend.getStatistics(tunnel(id)) }.getOrNull() }
                val still = withContext(worker) { runCatching { backend.getState(tunnel(id)) }.getOrNull() }
                if (still == Tunnel.State.DOWN && _state.value.activeId == id) {
                    markOff()
                    break
                }
                if (stats != null) {
                    val now = System.currentTimeMillis()
                    val rx = stats.totalRx()
                    val tx = stats.totalTx()
                    val hs = stats.peers().maxOfOrNull { stats.peer(it)?.latestHandshakeEpochMillis() ?: 0L } ?: 0L
                    val secs = (now - lastAt) / 1000.0
                    val down = if (lastRx >= 0 && secs > 0) ((rx - lastRx).coerceAtLeast(0) / secs) else 0.0
                    val up = if (lastTx >= 0 && secs > 0) ((tx - lastTx).coerceAtLeast(0) / secs) else 0.0
                    lastRx = rx; lastTx = tx; lastAt = now
                    _state.update { s ->
                        if (s.activeId != id) return@update s
                        val samples = (s.samples + Sample(down, up)).takeLast(GRAPH_POINTS)
                        val phase = if (hs > 0) Phase.ON else Phase.CONNECTING
                        if (phase == Phase.ON && s.phase != Phase.ON) AppLog.i("Office ${store.get(id)?.office ?: id} answered (handshake)")
                        s.copy(rx = rx, tx = tx, handshakeAt = hs, downBps = down, upBps = up, samples = samples, phase = phase)
                    }
                }
                delay(1000)
            }
        }
    }

    private fun explain(e: Exception): String {
        if (e is BackendException) {
            return when (e.reason) {
                BackendException.Reason.VPN_NOT_AUTHORIZED -> "Android didn't let CFBTEL VPN start the VPN. Tap Connect again and choose OK."
                BackendException.Reason.DNS_RESOLUTION_FAILURE -> "Can't look up the office address. Check that this phone is online."
                BackendException.Reason.UNABLE_TO_START_VPN -> "Android couldn't start the VPN. If another VPN app is set to “Always-on”, turn that off in Settings › Network › VPN."
                BackendException.Reason.TUN_CREATION_ERROR -> "Android couldn't create the VPN connection. Restart the phone and try again."
                else -> "The VPN couldn't start (${e.reason.name.lowercase().replace('_', ' ')})."
            }
        }
        return e.message ?: "The VPN couldn't start."
    }

    companion object {
        const val GRAPH_POINTS = 60
    }
}
