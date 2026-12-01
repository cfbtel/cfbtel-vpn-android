// SPDX-License-Identifier: MIT
// Copyright (C) 2026 CFBTEL. All Rights Reserved.

package com.cfbtel.vpn

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Base64
import com.cfbtel.vpn.diag.OfficeInfo
import com.cfbtel.vpn.portal.Http
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.io.File
import java.net.InetAddress

/**
 * Debug builds only. The CI emulator test drives the app with adb broadcasts and reads the results with
 * `adb shell run-as com.cfbtel.vpn cat files/test.txt`:
 *   IMPORT (conf_b64, office) · DIAG · CONNECT · PROBE (url, name) · DISCONNECT · REMOVE_ALL
 */
class TestReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as CfbtelApp
        val out = File(context.filesDir, "test.txt")
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            val line = runCatching {
                when (intent.action) {
                    "com.cfbtel.vpn.test.IMPORT" -> {
                        val conf = String(Base64.decode(intent.getStringExtra("conf_b64"), Base64.DEFAULT))
                        val o = app.vpn.add(intent.getStringExtra("office") ?: "CI Test Office", "CI emulator", conf)
                        "IMPORTED ${o.id}"
                    }
                    "com.cfbtel.vpn.test.CONNECT" -> {
                        val id = app.vpn.state.value.selected?.id ?: error("no office")
                        app.vpn.connect(id)
                        "CONNECTING $id"
                    }
                    "com.cfbtel.vpn.test.PROBE" -> {
                        val st = app.vpn.state.value
                        val url = intent.getStringExtra("url") ?: "http://10.99.0.1/"
                        val page = runCatching { Http.get(url, 10_000, "*/*").body.trim() }.getOrElse { "ERROR ${it.message}" }
                        val name = intent.getStringExtra("name") ?: "www.microsoft.com"
                        val dns = runCatching { InetAddress.getByName(name).hostAddress }.getOrElse { "ERROR ${it.message}" }
                        "PROBE phase=${st.phase} busy=${st.busy} handshake=${st.handshakeAt > 0} rx=${st.rx} tx=${st.tx} page=[$page] dns=[$dns] error=[${st.error ?: ""}]"
                    }
                    "com.cfbtel.vpn.test.DIAG" -> {
                        val st = app.vpn.state.value
                        val offices = st.offices.map { OfficeInfo(it, false, "off", -1, "0 B", "0 B") }
                        val r = app.diagnostics.run(offices, st.phase != com.cfbtel.vpn.vpn.Phase.OFF) {}
                        "DIAG problems=${r.problems} warnings=${r.warnings} checks=${r.checks.size} report=${r.report.length}B " +
                            r.checks.joinToString(" | ") { "${it.status.label}:${it.name}" }
                    }
                    "com.cfbtel.vpn.test.DISCONNECT" -> {
                        app.vpn.disconnect()
                        "DISCONNECTED"
                    }
                    "com.cfbtel.vpn.test.REMOVE_ALL" -> {
                        app.vpn.state.value.offices.forEach { app.vpn.remove(it.id) }
                        "REMOVED"
                    }
                    else -> "UNKNOWN ${intent.action}"
                }
            }.getOrElse { "ERROR ${intent.action}: ${it.message}" }
            AppLog.i("Test: $line")
            out.appendText(line + "\n")
            pending.finish()
        }
    }
}
