// SPDX-License-Identifier: MIT
// Copyright (C) 2026 CFBTEL. All Rights Reserved.

package com.cfbtel.vpn.ui

import androidx.compose.runtime.Composable

/** What the screens can ask the app to do (MainActivity carries them out). */
interface Actions {
    fun signIn()
    fun connect(id: String)
    fun disconnect()
    fun select(id: String)
    fun remove(id: String)
    fun email(subject: String, body: String)
    fun copy(label: String, text: String)
    fun toast(message: String, ok: Boolean = false)
    fun checkUpdates()
    fun installUpdate()
    fun dialog(d: Dlg?)
}

data class DlgButton(val label: String, val primary: Boolean = false, val danger: Boolean = false, val onClick: () -> Unit = {})

/** A modal sheet like the Mac app's: a title, some content and buttons (any button closes it). */
data class Dlg(val title: String, val buttons: List<DlgButton>, val body: @Composable () -> Unit)
