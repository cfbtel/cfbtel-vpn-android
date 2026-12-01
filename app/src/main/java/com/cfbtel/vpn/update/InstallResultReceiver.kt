// SPDX-License-Identifier: MIT
// Copyright (C) 2026 CFBTEL. All Rights Reserved.

package com.cfbtel.vpn.update

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import com.cfbtel.vpn.AppLog
import com.cfbtel.vpn.CfbtelApp

/** Android's installer reports here: show its confirm screen, or tell the app why the update didn't install. */
class InstallResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirm = if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                else @Suppress("DEPRECATION") intent.getParcelableExtra(Intent.EXTRA_INTENT)
                confirm?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                runCatching { context.startActivity(confirm) }.onFailure { AppLog.w("Can't open the installer", it) }
            }
            PackageInstaller.STATUS_SUCCESS -> AppLog.i("Update installed")
            else -> {
                val msg = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "status $status"
                AppLog.i("Update not installed: $msg")
                if (status != PackageInstaller.STATUS_FAILURE_ABORTED) {
                    (context.applicationContext as? CfbtelApp)?.updateError("The update wasn't installed: $msg")
                }
            }
        }
    }
}
