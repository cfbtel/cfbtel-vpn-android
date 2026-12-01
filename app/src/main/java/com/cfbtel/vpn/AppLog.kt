// SPDX-License-Identifier: MIT
// Copyright (C) 2026 CFBTEL. All Rights Reserved.

package com.cfbtel.vpn

import android.util.Log
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/** The app's own log: the latest 400 lines go into the Diagnostics report (never keys). */
object AppLog {
    private const val MAX = 400
    private val lines = ArrayDeque<String>(MAX)
    private val fmt = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")

    @Synchronized
    fun i(msg: String) {
        Log.i("CFBTEL-VPN", msg)
        if (lines.size >= MAX) lines.removeFirst()
        lines.addLast(LocalDateTime.now().format(fmt) + "  " + msg)
    }

    fun w(msg: String, e: Throwable? = null) = i(if (e == null) "WARNING $msg" else "WARNING $msg: ${e.message ?: e.javaClass.simpleName}")

    @Synchronized
    fun snapshot(): List<String> = lines.toList()
}
