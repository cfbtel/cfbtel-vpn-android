// SPDX-License-Identifier: MIT
// Copyright (C) 2026 CFBTEL. All Rights Reserved.

package com.cfbtel.vpn

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.cfbtel.vpn.data.OfficeStore
import com.cfbtel.vpn.data.Prefs
import com.cfbtel.vpn.diag.Diagnostics
import com.cfbtel.vpn.portal.Portal
import com.cfbtel.vpn.update.UpdateInfo
import com.cfbtel.vpn.update.Updater
import com.cfbtel.vpn.vpn.VpnManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class UpdateState(
    val available: UpdateInfo? = null,
    val checking: Boolean = false,
    val progress: Int = -1,
    val message: String? = null,
    val messageOk: Boolean = false,
)

class CfbtelApp : Application() {
    lateinit var prefs: Prefs
    lateinit var store: OfficeStore
    lateinit var vpn: VpnManager
    lateinit var portal: Portal
    lateinit var diagnostics: Diagnostics
    lateinit var updater: Updater
    val update = MutableStateFlow(UpdateState())
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    override fun onCreate() {
        super.onCreate()
        prefs = Prefs(this)
        store = OfficeStore(this)
        portal = Portal(this)
        vpn = VpnManager(this, store, prefs)
        diagnostics = Diagnostics(this, portal)
        updater = Updater(this)
        AppLog.i("${Diagnostics.APP} started")
    }

    /** Checks GitHub for a newer version; [quiet] = the daily check (no message when there's nothing new). */
    fun checkForUpdates(quiet: Boolean) {
        if (update.value.checking) return
        if (quiet && System.currentTimeMillis() - prefs.lastUpdateCheck < 24 * 3600_000L) return
        update.update { it.copy(checking = true, message = null) }
        scope.launch {
            val r = runCatching { updater.check() }
            prefs.lastUpdateCheck = System.currentTimeMillis()
            r.onSuccess { info ->
                if (info != null) AppLog.i("Update ${info.version} is available")
                update.update {
                    it.copy(checking = false, available = info, message = if (quiet || info != null) null else "You have the newest version (${BuildConfig.VERSION_NAME}).", messageOk = true)
                }
            }.onFailure { e ->
                AppLog.w("Update check", e)
                update.update { it.copy(checking = false, message = if (quiet) null else "Couldn't check for updates: ${e.message}", messageOk = false) }
            }
        }
    }

    fun updateError(msg: String) = update.update { it.copy(progress = -1, message = msg, messageOk = false) }

    fun clearUpdateMessage() = update.update { it.copy(message = null) }
}

/** After an update is installed, reconnect the office that was on before it. */
class PackageReplacedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val app = context.applicationContext as CfbtelApp
        AppLog.i("CFBTEL VPN was updated to ${BuildConfig.VERSION_NAME}")
        val id = app.prefs.lastOn ?: return
        if (android.net.VpnService.prepare(context) == null) app.vpn.connect(id)
    }
}
