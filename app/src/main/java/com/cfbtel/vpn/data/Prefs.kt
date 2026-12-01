// SPDX-License-Identifier: MIT
// Copyright (C) 2026 CFBTEL. All Rights Reserved.

package com.cfbtel.vpn.data

import android.content.Context
import androidx.core.content.edit

/** Small UI settings (no secrets). */
class Prefs(context: Context) {
    private val p = context.getSharedPreferences("ui", Context.MODE_PRIVATE)

    var selected: String?
        get() = p.getString("selected", null)
        set(v) = p.edit { putString("selected", v) }

    /** The office that was connected, so always-on VPN and the Quick Settings tile know what to start. */
    var lastOn: String?
        get() = p.getString("last_on", null)
        set(v) = p.edit { putString("last_on", v) }

    var supportName: String
        get() = p.getString("support_name", "") ?: ""
        set(v) = p.edit { putString("support_name", v) }

    var supportEmail: String
        get() = p.getString("support_email", "") ?: ""
        set(v) = p.edit { putString("support_email", v) }

    var lastUpdateCheck: Long
        get() = p.getLong("last_update_check", 0)
        set(v) = p.edit { putLong("last_update_check", v) }
}
