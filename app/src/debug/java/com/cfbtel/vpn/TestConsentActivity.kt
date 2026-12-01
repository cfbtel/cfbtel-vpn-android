// SPDX-License-Identifier: MIT
// Copyright (C) 2026 CFBTEL. All Rights Reserved.

package com.cfbtel.vpn

import android.app.Activity
import android.net.VpnService
import android.os.Bundle
import java.io.File

/**
 * Debug builds only: shows Android's "Connection request" (VPN permission) dialog so the CI test can tap OK the
 * way a person does, and writes the result to files/test.txt.
 */
class TestConsentActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val intent = VpnService.prepare(this)
        if (intent == null) {
            done("CONSENT already")
        } else {
            @Suppress("DEPRECATION")
            startActivityForResult(intent, 1)
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: android.content.Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        done(if (resultCode == RESULT_OK) "CONSENT granted" else "CONSENT denied")
    }

    private fun done(line: String) {
        AppLog.i("Test: $line")
        File(filesDir, "test.txt").appendText(line + "\n")
        finish()
    }
}
