// SPDX-License-Identifier: MIT
// Copyright (C) 2026 CFBTEL. All Rights Reserved.

package com.cfbtel.vpn.portal

import android.content.Context
import android.content.RestrictionsManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Base64
import androidx.core.net.toUri
import com.cfbtel.vpn.AppLog
import com.cfbtel.vpn.BuildConfig
import com.cfbtel.vpn.data.SecureBox
import com.wireguard.crypto.Key
import com.wireguard.crypto.KeyPair
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.SecureRandom

class PortalException(message: String) : Exception(message)

/** What the staff VPN page sends back for a finished sign-in. */
data class TunnelAnswer(
    val office: String,
    val device: String,
    val address: String,
    val dns: List<String>,
    val mtu: Int,
    val peerPublicKey: String,
    val presharedKey: String,
    val endpoint: String,
    val allowedIps: List<String>,
    val keepalive: Int,
)

/**
 * The company's CFBTEL staff VPN page (PFCentral). "Sign in to CFBTEL":
 *  1. this phone makes its own WireGuard key pair (the private key never leaves the phone),
 *  2. the browser opens <page>/vpn/app?state=…&cb=android&pub=…&name=…, the person signs in and picks the office,
 *  3. the page sends the browser to cfbtelvpn://signin?code=…&state=…, which opens this app again,
 *  4. the app swaps the one-time code at /vpn/app/token for the tunnel settings.
 */
class Portal(private val context: Context) {
    private val pendingFile = File(context.filesDir, "signin.bin")

    /** The VPN page address, without a trailing slash, or null if this copy doesn't know it. */
    fun base(): String? {
        val managed = runCatching {
            (context.getSystemService(Context.RESTRICTIONS_SERVICE) as RestrictionsManager).applicationRestrictions.getString("portal_url")
        }.getOrNull()?.trim()
        if (managed != null && managed.startsWith("https://")) return managed.trimEnd('/')
        return BuildConfig.PORTAL_URL.takeIf { it.startsWith("https://") }?.trimEnd('/')
    }

    fun requireBase(): String = base() ?: throw PortalException("This copy of CFBTEL VPN doesn't know your company's VPN page. Contact CFBTEL support.")

    fun deviceName(): String {
        val n = runCatching { Settings.Global.getString(context.contentResolver, Settings.Global.DEVICE_NAME) }.getOrNull()
        val raw = if (!n.isNullOrBlank()) n else "${Build.MANUFACTURER.replaceFirstChar { it.uppercase() }} ${Build.MODEL}"
        return raw.replace(Regex("[^A-Za-z0-9 ._'()-]"), "").trim().take(32).ifEmpty { "Phone" }
    }

    /** Starts a sign-in: returns the page to open in the browser. */
    fun startSignIn(): Uri {
        val base = requireBase()
        val keys = KeyPair()
        val stateBytes = ByteArray(32).also { SecureRandom().nextBytes(it) }
        val state = Base64.encodeToString(stateBytes, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)
        val pending = JSONObject().put("state", state).put("key", keys.privateKey.toBase64()).put("at", System.currentTimeMillis())
        SecureBox.write(pendingFile, pending.toString().toByteArray())
        AppLog.i("Sign in started (device key ${keys.publicKey.toBase64().take(8)}…)")
        return "$base/vpn/app".toUri().buildUpon()
            .appendQueryParameter("state", state)
            .appendQueryParameter("cb", "android")
            .appendQueryParameter("pub", keys.publicKey.toBase64())
            .appendQueryParameter("name", deviceName())
            .build()
    }

    /**
     * Finishes a sign-in from the cfbtelvpn://signin link. Returns the office name and the WireGuard configuration
     * to add. Blocking: call it off the main thread.
     */
    fun finishSignIn(link: Uri): Pair<TunnelAnswer, String> {
        val code = link.getQueryParameter("code").orEmpty()
        val state = link.getQueryParameter("state").orEmpty()
        val pending = SecureBox.read(pendingFile)?.let { JSONObject(String(it)) }
        if (pending == null || code.isEmpty() || code.length > 512 || state.isEmpty()) {
            throw PortalException("The sign-in didn't finish. Tap Sign in to CFBTEL to try again.")
        }
        if (pending.getString("state") != state) {
            throw PortalException("This sign-in link doesn't belong to this phone's last sign-in. Tap Sign in to CFBTEL to try again.")
        }
        if (System.currentTimeMillis() - pending.getLong("at") > 20 * 60_000) {
            pendingFile.delete()
            throw PortalException("The sign-in took too long. Tap Sign in to CFBTEL to try again.")
        }
        val res = Http.postForm(requireBase() + "/vpn/app/token", mapOf("code" to code, "state" to state))
        val json = runCatching { JSONObject(res.body) }.getOrNull()
            ?: throw PortalException("The VPN page sent an unexpected answer (HTTP ${res.code}).")
        if (res.code != 200) throw PortalException(json.optString("error").ifEmpty { "The VPN page answered HTTP ${res.code}." })
        val t = parseAnswer(json)
        val key = Key.fromBase64(pending.getString("key"))
        pendingFile.delete()
        AppLog.i("Sign in finished: office ${t.office}, device ${t.device}")
        return t to config(key, t)
    }

    /** PFCentral's view of the office firewall for one device (Diagnostics). */
    fun status(publicKey: String): JSONObject? {
        val res = Http.postJson(requireBase() + "/vpn/app/status", JSONObject().put("public_key", publicKey).toString(), 20_000)
        if (res.code == 404) {
            return JSONObject().put("device_active", false).put("message", "CFBTEL doesn't know this device. It was probably removed — sign in again with “Add an office”.")
        }
        if (res.code != 200) throw PortalException("CFBTEL answered HTTP ${res.code}")
        return JSONObject(res.body)
    }

    data class Ticket(val reference: String, val emailed: Boolean)

    fun sendSupport(body: JSONObject): Ticket {
        val res = Http.postJson(requireBase() + "/vpn/app/support", body.toString(), 45_000)
        val json = runCatching { JSONObject(res.body) }.getOrNull()
        val ref = json?.optString("reference").orEmpty()
        if (res.code != 200 || ref.isEmpty()) {
            val err = json?.optString("error")?.takeIf { it.isNotEmpty() }
                ?: json?.optString("message")?.takeIf { it.isNotEmpty() }
                ?: "CFBTEL answered HTTP ${res.code}"
            throw PortalException(err)
        }
        return Ticket(ref, json!!.optBoolean("emailed"))
    }

    companion object {
        private val safe = Regex("^[A-Za-z0-9+/=:.,\\[\\]\\-_ ]*$")

        private fun strings(a: JSONArray?): List<String> =
            if (a == null) emptyList() else (0 until a.length()).map { a.optString(it).trim() }.filter { it.isNotEmpty() }

        fun parseAnswer(j: JSONObject): TunnelAnswer {
            val t = TunnelAnswer(
                office = j.optString("office").ifBlank { j.optString("name") }.trim(),
                device = j.optString("device").trim(),
                address = j.optString("address").trim(),
                dns = strings(j.optJSONArray("dns")),
                mtu = j.optInt("mtu", 0),
                peerPublicKey = j.optString("peer_public_key").trim(),
                presharedKey = j.optString("preshared_key").trim(),
                endpoint = j.optString("endpoint").trim(),
                allowedIps = strings(j.optJSONArray("allowed_ips")),
                keepalive = j.optInt("persistent_keepalive", 0),
            )
            val values = listOf(t.address, t.peerPublicKey, t.presharedKey, t.endpoint) + t.dns + t.allowedIps
            if (t.address.isEmpty() || t.peerPublicKey.isEmpty() || t.endpoint.isEmpty() || t.allowedIps.isEmpty() || values.any { !safe.matches(it) }) {
                throw PortalException("The VPN page sent settings this app can't use.")
            }
            return t
        }

        /** The WireGuard configuration made from the page's answer and the private key made on this phone. */
        fun config(key: Key, t: TunnelAnswer): String = buildString {
            append("[Interface]\nPrivateKey = ${key.toBase64()}\nAddress = ${t.address}\n")
            if (t.dns.isNotEmpty()) append("DNS = ${t.dns.joinToString(", ")}\n")
            if (t.mtu > 0) append("MTU = ${t.mtu}\n")
            append("\n[Peer]\nPublicKey = ${t.peerPublicKey}\n")
            if (t.presharedKey.isNotEmpty()) append("PresharedKey = ${t.presharedKey}\n")
            append("AllowedIPs = ${t.allowedIps.joinToString(", ")}\nEndpoint = ${t.endpoint}\n")
            if (t.keepalive > 0) append("PersistentKeepalive = ${t.keepalive}\n")
        }
    }
}
