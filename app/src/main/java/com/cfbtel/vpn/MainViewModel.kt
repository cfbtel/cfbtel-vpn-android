// SPDX-License-Identifier: MIT
// Copyright (C) 2026 CFBTEL. All Rights Reserved.

package com.cfbtel.vpn

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.cfbtel.vpn.diag.Diagnostics
import com.cfbtel.vpn.diag.OfficeInfo
import com.cfbtel.vpn.speed.SpeedTest
import com.cfbtel.vpn.ui.DiagUi
import com.cfbtel.vpn.ui.SpeedUi
import com.cfbtel.vpn.vpn.Phase
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** Speed test and Diagnostics state, kept while the screen rotates. */
class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as CfbtelApp
    val speed = MutableStateFlow(SpeedUi())
    val diag = MutableStateFlow(DiagUi(name = app.prefs.supportName, email = app.prefs.supportEmail))
    private var speedJob: Job? = null

    fun startSpeed() {
        if (speedJob?.isActive == true) return
        speed.value = SpeedUi(running = true, phase = SpeedTest.Phase.LATENCY)
        AppLog.i("Speed test started")
        speedJob = viewModelScope.launch {
            try {
                val r = SpeedTest().run { p ->
                    speed.update { it.copy(phase = p.phase, fraction = p.fraction, live = p.mbps, result = p.result) }
                }
                AppLog.i("Speed test: down %.1f Mbps, up %.1f Mbps, ping %.0f ms".format(r.downMbps, r.upMbps, r.pingMs))
                speed.update { it.copy(running = false, phase = SpeedTest.Phase.DONE, fraction = 1.0, result = r) }
            } catch (e: CancellationException) {
                speed.update { it.copy(running = false, error = "Stopped.") }
                throw e
            } catch (e: Exception) {
                AppLog.w("Speed test", e)
                speed.update { it.copy(running = false, error = e.message ?: "The speed test failed.") }
            }
        }
    }

    fun stopSpeed() {
        speedJob?.cancel()
    }

    fun runDiag() {
        if (diag.value.running) return
        val st = app.vpn.state.value
        val now = System.currentTimeMillis()
        val offices = st.offices.map { o ->
            val active = st.activeId == o.id && st.phase != Phase.OFF
            OfficeInfo(
                office = o,
                connected = active,
                state = when { !active -> "off"; st.phase == Phase.ON -> "connected"; else -> "connecting" },
                handshakeAgoMs = if (active && st.handshakeAt > 0) now - st.handshakeAt else -1,
                rx = Diagnostics.human(if (active) st.rx else 0),
                tx = Diagnostics.human(if (active) st.tx else 0),
            )
        }
        diag.update { it.copy(running = true, checks = emptyList(), result = null, sendStatus = null) }
        AppLog.i("Diagnostics started")
        viewModelScope.launch {
            val r = app.diagnostics.run(offices, st.phase != Phase.OFF) { c -> diag.update { it.copy(checks = it.checks + c) } }
            AppLog.i("Diagnostics: ${r.problems} problem(s), ${r.warnings} warning(s)")
            diag.update { it.copy(running = false, result = r, checks = r.checks) }
        }
    }

    fun edit(name: String?, email: String?, message: String?) {
        diag.update { it.copy(name = name ?: it.name, email = email ?: it.email, message = message ?: it.message, sendStatus = null) }
        name?.let { app.prefs.supportName = it }
        email?.let { app.prefs.supportEmail = it }
    }

    fun subject(): String = "CFBTEL VPN problem on ${diag.value.result?.system?.phone ?: "Android"}"

    fun send() {
        val d = diag.value
        val r = d.result ?: return
        val email = d.email.trim()
        if (!Regex("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$").matches(email)) {
            diag.update { it.copy(sendStatus = "Enter your email address so CFBTEL support can answer you.", sendOk = false) }
            return
        }
        if (r.publicKeys.isEmpty()) {
            diag.update { it.copy(sendStatus = "This phone has no office set up yet, so CFBTEL can't receive the ticket. Tap “Email instead”.", sendOk = false) }
            return
        }
        diag.update { it.copy(sending = true, sendStatus = null) }
        viewModelScope.launch {
            val body = JSONObject()
                .put("public_keys", JSONArray(r.publicKeys))
                .put("device_id", r.system.deviceId)
                .put("computer", r.system.phone.take(64))
                .put("app", Diagnostics.APP.take(40))
                .put("contact_name", d.name.trim())
                .put("contact_email", email)
                .put("subject", subject().take(150))
                .put("message", d.message.trim().ifEmpty { "(No message — see the diagnostic report.)" })
                .put("problems", r.problems)
                .put("warnings", r.warnings)
                .put("report", r.report)
            val res = withContext(Dispatchers.IO) { runCatching { app.portal.sendSupport(body) } }
            res.onSuccess { t ->
                AppLog.i("Support ticket ${t.reference} sent")
                val msg = if (t.emailed) "Sent. Your ticket is ${t.reference}; CFBTEL support will email you." else "Received as ticket ${t.reference}. CFBTEL support will see it in CFBTEL."
                diag.update { it.copy(sending = false, sendStatus = msg, sendOk = true) }
            }.onFailure { e ->
                AppLog.w("Support ticket", e)
                diag.update { it.copy(sending = false, sendStatus = "Not sent: ${e.message}. Tap “Email instead”.", sendOk = false) }
            }
        }
    }
}
