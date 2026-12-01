// SPDX-License-Identifier: MIT
// Copyright (C) 2026 CFBTEL. All Rights Reserved.

package com.cfbtel.vpn.tile

import android.app.PendingIntent
import android.content.Intent
import android.net.VpnService
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.cfbtel.vpn.CfbtelApp
import com.cfbtel.vpn.MainActivity
import com.cfbtel.vpn.R
import com.cfbtel.vpn.vpn.Phase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/** Quick Settings tile: connect or disconnect the last office without opening the app. */
class VpnTileService : TileService() {
    private var scope: CoroutineScope? = null

    private val app get() = application as CfbtelApp

    override fun onStartListening() {
        val s = CoroutineScope(Job() + Dispatchers.Main)
        scope = s
        s.launch { app.vpn.state.collect { render() } }
    }

    override fun onStopListening() {
        scope?.cancel()
        scope = null
    }

    private fun render() {
        val tile = qsTile ?: return
        val st = app.vpn.state.value
        val office = st.active ?: st.selected
        tile.state = when {
            office == null -> Tile.STATE_UNAVAILABLE
            st.phase == Phase.OFF -> Tile.STATE_INACTIVE
            else -> Tile.STATE_ACTIVE
        }
        tile.label = getString(R.string.app_name)
        if (Build.VERSION.SDK_INT >= 29) {
            tile.subtitle = when (st.phase) {
                Phase.OFF -> office?.office ?: getString(R.string.tile_off)
                Phase.CONNECTING -> getString(R.string.tile_connecting)
                Phase.ON -> st.active?.office
            }
        }
        tile.updateTile()
    }

    override fun onClick() {
        val st = app.vpn.state.value
        if (st.phase != Phase.OFF) {
            app.vpn.disconnect()
            return
        }
        val office = st.selected
        if (office == null || VpnService.prepare(this) != null) {
            // No office yet, or Android must ask first: open the app.
            val intent = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (Build.VERSION.SDK_INT >= 34) {
                startActivityAndCollapse(PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE))
            } else {
                @Suppress("DEPRECATION", "StartActivityAndCollapseDeprecated")
                startActivityAndCollapse(intent)
            }
            return
        }
        app.vpn.connect(office.id)
    }
}
