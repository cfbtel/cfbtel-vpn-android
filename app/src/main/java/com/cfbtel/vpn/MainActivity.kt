// SPDX-License-Identifier: MIT
// Copyright (C) 2026 CFBTEL. All Rights Reserved.

package com.cfbtel.vpn

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.graphics.Color
import androidx.core.net.toUri
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.browser.customtabs.CustomTabColorSchemeParams
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.cfbtel.vpn.portal.PortalException
import com.cfbtel.vpn.ui.AboutBody
import com.cfbtel.vpn.ui.Actions
import com.cfbtel.vpn.ui.AppScreen
import com.cfbtel.vpn.ui.C
import com.cfbtel.vpn.ui.CfbtelTheme
import com.cfbtel.vpn.ui.DiagActions
import com.cfbtel.vpn.ui.DiagScreen
import com.cfbtel.vpn.ui.Dlg
import com.cfbtel.vpn.ui.DlgButton
import com.cfbtel.vpn.ui.HomeScreen
import com.cfbtel.vpn.ui.SpeedScreen
import com.cfbtel.vpn.ui.Tab
import com.cfbtel.vpn.ui.Toast
import com.cfbtel.vpn.vpn.Phase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity(), Actions {
    private val app get() = application as CfbtelApp
    private val model: MainViewModel by viewModels()

    private var tab by mutableStateOf(Tab.HOME)
    private var dialog by mutableStateOf<Dlg?>(null)
    private var toast by mutableStateOf<Toast?>(null)
    private var pendingConnect: String? = null

    private val vpnConsent = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val id = pendingConnect
        pendingConnect = null
        if (r.resultCode == RESULT_OK && id != null) {
            app.vpn.connect(id)
        } else if (id != null) {
            toast("CFBTEL VPN needs your OK to set up the VPN. Tap Connect and choose OK.")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(SystemBarStyle.dark(Color.TRANSPARENT), SystemBarStyle.dark(Color.TRANSPARENT))
        super.onCreate(savedInstanceState)
        savedInstanceState?.getString("tab")?.let { t -> Tab.entries.firstOrNull { it.name == t }?.let { tab = it } }
        handle(intent)
        setContent {
            CfbtelTheme {
                val st by app.vpn.state.collectAsStateWithLifecycle()
                val upd by app.update.collectAsStateWithLifecycle()
                val speed by model.speed.collectAsStateWithLifecycle()
                val diag by model.diag.collectAsStateWithLifecycle()
                LaunchedEffect(upd.message) { upd.message?.let { toast(it, upd.messageOk); app.clearUpdateMessage() } }
                LaunchedEffect(toast) {
                    if (toast != null) {
                        delay(if (toast!!.ok) 3500 else 6000)
                        toast = null
                    }
                }
                AppScreen(
                    tab = tab, onTab = { tab = it }, update = upd, dialog = dialog, toast = toast, act = this,
                    onAbout = ::about, onHelp = { email("CFBTEL VPN for Android", "") },
                ) {
                    when (tab) {
                        Tab.HOME -> HomeScreen(st, this)
                        Tab.SPEED -> SpeedScreen(speed, st.phase != Phase.OFF, model::startSpeed, model::stopSpeed)
                        Tab.DIAG -> DiagScreen(diag, diagActions)
                    }
                }
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString("tab", tab.name)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    override fun onResume() {
        super.onResume()
        app.vpn.reload()
        app.checkForUpdates(quiet = true)
    }

    private fun handle(intent: Intent?) {
        intent ?: return
        intent.getStringExtra("tab")?.let { t -> Tab.entries.firstOrNull { it.name.equals(t, true) }?.let { tab = it } }
        val data = intent.data ?: return
        if (data.scheme == "cfbtelvpn" && data.host == "signin") {
            setIntent(Intent(this, MainActivity::class.java)) // don't finish the same sign-in twice
            tab = Tab.HOME
            lifecycleScope.launch {
                val r = withContext(Dispatchers.IO) { runCatching { app.portal.finishSignIn(data) } }
                r.onSuccess { (answer, config) ->
                    val office = app.vpn.add(answer.office, answer.device, config)
                    toast("${office.office} added. Connecting…", ok = true)
                    connect(office.id)
                }.onFailure { e ->
                    AppLog.w("Sign in", e)
                    toast(if (e is PortalException) e.message!! else "The sign-in didn't finish: ${e.message}")
                }
            }
        }
    }

    // ---------- Actions ----------

    override fun signIn() {
        val uri = try {
            app.portal.startSignIn()
        } catch (e: PortalException) {
            toast(e.message!!)
            return
        }
        val colors = CustomTabColorSchemeParams.Builder().setToolbarColor(Color.rgb(0x0E, 0x22, 0x38)).build()
        val tabs = CustomTabsIntent.Builder()
            .setDefaultColorSchemeParams(colors)
            .setColorScheme(CustomTabsIntent.COLOR_SCHEME_DARK)
            .setShowTitle(true)
            .build()
        try {
            tabs.launchUrl(this, uri)
        } catch (_: ActivityNotFoundException) {
            toast("No web browser is installed. Install Chrome or another browser, then tap Sign in again.")
        }
    }

    override fun connect(id: String) {
        val consent = VpnService.prepare(this)
        if (consent != null) {
            pendingConnect = id
            vpnConsent.launch(consent)
        } else {
            app.vpn.connect(id)
        }
    }

    override fun disconnect() = app.vpn.disconnect()

    override fun select(id: String) = app.vpn.select(id)

    override fun remove(id: String) {
        lifecycleScope.launch { app.vpn.remove(id) }
    }

    override fun email(subject: String, body: String) {
        val i = Intent(Intent.ACTION_SENDTO, ("mailto:" + BuildConfig.SUPPORT_EMAIL).toUri())
            .putExtra(Intent.EXTRA_EMAIL, arrayOf(BuildConfig.SUPPORT_EMAIL))
            .putExtra(Intent.EXTRA_SUBJECT, subject)
        if (body.isNotEmpty()) i.putExtra(Intent.EXTRA_TEXT, body)
        try {
            startActivity(i)
        } catch (_: ActivityNotFoundException) {
            copy("CFBTEL support", BuildConfig.SUPPORT_EMAIL)
            toast("No email app is set up. Write to ${BuildConfig.SUPPORT_EMAIL} (copied).")
        }
    }

    override fun copy(label: String, text: String) {
        getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(label, text))
        // Android 13 and newer show their own "Copied" notice.
        if (Build.VERSION.SDK_INT < 33) toast("Copied.", ok = true)
    }

    override fun toast(message: String, ok: Boolean) {
        toast = Toast(message, ok)
    }

    override fun checkUpdates() = app.checkForUpdates(quiet = false)

    override fun installUpdate() {
        val info = app.update.value.available ?: return
        if (!packageManager.canRequestPackageInstalls()) {
            dialog = Dlg(
                "Allow updates",
                listOf(DlgButton("Later"), DlgButton("Open settings", primary = true) {
                    startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, "package:$packageName".toUri()))
                }),
            ) {
                Text(
                    "Android needs your OK once before CFBTEL VPN can install its own updates. Turn on “Allow from this source” for CFBTEL VPN, come back and tap Install again.",
                    color = C.text2, fontSize = 14.sp, lineHeight = 20.sp,
                )
            }
            return
        }
        val on = app.vpn.state.value.phase != Phase.OFF
        dialog = Dlg(
            "Update CFBTEL VPN",
            listOf(DlgButton("Later"), DlgButton("Install now", primary = true) { doInstall(info, on) }),
        ) {
            Text(
                "Version ${info.version} is ready (you have ${BuildConfig.VERSION_NAME})." +
                    if (on) " Installing disconnects the VPN for a moment; it reconnects by itself when the update is done." else "",
                color = C.text2, fontSize = 14.sp, lineHeight = 20.sp,
            )
        }
    }

    private fun doInstall(info: com.cfbtel.vpn.update.UpdateInfo, wasOn: Boolean) {
        if (wasOn) app.vpn.disconnect(keepForLater = true)
        app.update.value = app.update.value.copy(progress = 0)
        lifecycleScope.launch {
            runCatching {
                app.updater.install(info) { p -> app.update.value = app.update.value.copy(progress = p.coerceAtMost(99)) }
            }.onSuccess {
                app.update.value = app.update.value.copy(progress = 100)
                delay(4000)
                app.update.value = app.update.value.copy(progress = -1)
            }.onFailure { e ->
                AppLog.w("Update install", e)
                app.updateError(e.message ?: "The update couldn't be installed.")
                if (wasOn) app.prefs.lastOn?.let { connect(it) }
            }
        }
    }

    override fun dialog(d: Dlg?) {
        dialog = d
    }

    private fun about() {
        dialog = Dlg(
            "About CFBTEL VPN",
            listOf(DlgButton("Open-source licenses") { licenses() }, DlgButton("Close", primary = true)),
        ) { AboutBody { email("CFBTEL VPN for Android", "") } }
    }

    private fun licenses() {
        val text = resources.openRawResource(R.raw.licenses).bufferedReader().readText()
        dialog = Dlg("Open-source licenses", listOf(DlgButton("Close", primary = true))) {
            Text(text, color = C.text2, fontSize = 12.5.sp, lineHeight = 18.sp)
        }
    }

    private val diagActions = object : DiagActions {
        override fun run() = model.runDiag()
        override fun edit(name: String?, email: String?, message: String?) = model.edit(name, email, message)
        override fun send() = model.send()
        override fun copyReport() {
            model.diag.value.result?.let { copy("CFBTEL VPN report", it.report) }
        }
        override fun emailInstead() {
            val d = model.diag.value
            val r = d.result ?: return
            val body = buildString {
                if (d.message.isNotBlank()) append(d.message.trim()).append("\n\n")
                append("Name: ${d.name}\nEmail: ${d.email}\nPhone: ${r.system.phone}\nDevice ID: ${r.system.deviceId}\n\n")
                append(r.report)
            }
            email(model.subject(), body)
        }
    }
}
