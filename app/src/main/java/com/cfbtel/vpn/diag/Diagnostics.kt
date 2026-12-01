// SPDX-License-Identifier: MIT
// Copyright (C) 2026 CFBTEL. All Rights Reserved.

package com.cfbtel.vpn.diag

import android.annotation.SuppressLint
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.provider.Settings
import com.cfbtel.vpn.AppLog
import com.cfbtel.vpn.BuildConfig
import com.cfbtel.vpn.data.Office
import com.cfbtel.vpn.portal.Http
import com.cfbtel.vpn.portal.Portal
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.security.MessageDigest
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.random.Random

enum class Status(val label: String) { OK("OK"), WARN("WARNING"), FAIL("PROBLEM"), INFO("INFO") }

data class Check(val group: String, val name: String, val status: Status, val detail: String)

/** One office as the checks see it. No private or preshared keys. */
data class OfficeInfo(
    val office: Office,
    val connected: Boolean,
    val state: String,
    /** Milliseconds since the last handshake, -1 = never. */
    val handshakeAgoMs: Long,
    val rx: String,
    val tx: String,
)

data class Iface(val name: String, val up: Boolean, val addrs: List<String>)

data class SystemInfo(val app: String, val os: String, val phone: String, val deviceId: String, val ifaces: List<Iface>)

data class DiagResult(val system: SystemInfo, val checks: List<Check>, val report: String, val problems: Int, val warnings: Int, val publicKeys: List<String>)

/** The CFBTEL VPN connection checks and the support report, the same as on Windows and Mac. */
class Diagnostics(private val context: Context, private val portal: Portal) {
    companion object {
        const val ME = "This phone"
        const val INTERNET_URL = "https://www.cloudflare.com/cdn-cgi/trace"
        const val DNS_NAME = "www.microsoft.com"
        const val UDP_SERVER = "1.1.1.1"
        val APP = "CFBTEL VPN ${BuildConfig.VERSION_NAME} for Android"

        fun human(n: Long): String = when {
            n >= 1L shl 30 -> String.format(Locale.US, "%.2f GB", n / 1073741824.0)
            n >= 1L shl 20 -> String.format(Locale.US, "%.1f MB", n / 1048576.0)
            n >= 1L shl 10 -> String.format(Locale.US, "%.1f KB", n / 1024.0)
            else -> "$n B"
        }

        fun ago(ms: Long): String {
            val s = ms / 1000
            return when {
                s < 60 -> "${s}s"
                s < 3600 -> "${s / 60}m ${s % 60}s"
                else -> "${s / 3600}h ${s % 3600 / 60}m"
            }
        }
    }

    @SuppressLint("HardwareIds")
    fun systemInfo(): SystemInfo {
        val androidId = runCatching { Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID) }.getOrNull() ?: Build.MODEL
        val sum = MessageDigest.getInstance("SHA-256").digest("cfbtel-vpn:$androidId".toByteArray())
        val id = "CFB-" + sum.joinToString("") { "%02x".format(it) }.substring(0, 12).uppercase()
        val phone = "${Build.MANUFACTURER.replaceFirstChar { it.uppercase() }} ${Build.MODEL} (${portal.deviceName()})"
        return SystemInfo(APP, "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})", phone, id, interfaces())
    }

    private fun interfaces(): List<Iface> = runCatching {
        NetworkInterface.getNetworkInterfaces().toList().filter { !it.isLoopback }.map { ni ->
            Iface(ni.name, ni.isUp, ni.interfaceAddresses.mapNotNull { a -> a.address?.hostAddress?.substringBefore('%')?.let { "$it/${a.networkPrefixLength}" } })
        }
    }.getOrDefault(emptyList())

    suspend fun run(offices: List<OfficeInfo>, ourVpnOn: Boolean, progress: (Check) -> Unit): DiagResult = withContext(Dispatchers.IO) {
        val out = mutableListOf<Check>()
        fun add(c: Check) {
            out += c
            progress(c)
        }
        val sys = systemInfo()
        val base = portal.base()

        runCatching { Http.get(INTERNET_URL, 10_000, "*/*") }.fold(
            { if (it.code >= 500) add(Check(ME, "Internet (HTTPS)", Status.FAIL, "Web pages answer with an error (HTTP ${it.code}).")) else add(Check(ME, "Internet (HTTPS)", Status.OK, "Web pages open.")) },
            { add(Check(ME, "Internet (HTTPS)", Status.FAIL, "Can't open a secure web page: ${short(it)}. The internet connection itself is down or blocked — the VPN can't work until it's back.")) },
        )
        lookup(DNS_NAME).fold(
            { add(Check(ME, "Name lookup (DNS)", Status.OK, "$DNS_NAME → $it")) },
            { add(Check(ME, "Name lookup (DNS)", Status.FAIL, "Can't look up $DNS_NAME: ${short(it)}")) },
        )
        udpDns(UDP_SERVER, 3_000).fold(
            { add(Check(ME, "UDP traffic out", Status.OK, "UDP works ($it ms).")) },
            { add(Check(ME, "UDP traffic out", Status.FAIL, "No answer over UDP from $UDP_SERVER:53: ${short(it)}. This network may block UDP, which the VPN needs. Try another network (e.g. mobile data instead of Wi-Fi).")) },
        )
        if (base != null) {
            runCatching { Http.get("$base/vpn", 10_000, "text/html") }.fold(
                { if (it.code >= 500) add(Check(ME, "CFBTEL VPN service", Status.WARN, "The CFBTEL VPN page answers with an error (HTTP ${it.code}).")) else add(Check(ME, "CFBTEL VPN service", Status.OK, "Reachable.")) },
                { add(Check(ME, "CFBTEL VPN service", Status.WARN, "The CFBTEL VPN page doesn't answer: ${short(it)}")) },
            )
        } else {
            add(Check(ME, "CFBTEL VPN service", Status.WARN, "This copy of CFBTEL VPN doesn't know your company's VPN page."))
        }
        if (!ourVpnOn && otherVpnOn()) {
            add(Check(ME, "Other VPN app", Status.WARN, "Another VPN app is on. Android runs one VPN at a time: connecting CFBTEL VPN turns the other one off."))
        }
        if (offices.isEmpty()) {
            add(Check(ME, "Offices", Status.WARN, "No office is set up in CFBTEL VPN. Use “Add an office (sign in)” on the Home tab."))
        }
        for (o in offices) checkOffice(o, sys, base, ::add)

        val problems = out.count { it.status == Status.FAIL }
        val warnings = out.count { it.status == Status.WARN }
        DiagResult(sys, out.toList(), report(sys, offices, out, problems, warnings), problems, warnings, offices.map { it.office.publicKey })
    }

    private fun checkOffice(o: OfficeInfo, sys: SystemInfo, base: String?, add: (Check) -> Unit) {
        val g = o.office.office
        val host = o.office.endpointHost
        val port = o.office.endpoint.substringAfterLast(':', "")
        if (host.isEmpty()) {
            add(Check(g, "Office address", Status.FAIL, "The connection has no valid office address."))
            return
        }
        val ip: String? = if (host.first().isDigit() || host.contains(':')) {
            add(Check(g, "Office address", Status.INFO, "${o.office.endpoint} (UDP)"))
            host.trim('[', ']')
        } else {
            lookup(host).fold(
                { add(Check(g, "Office address", Status.OK, "$host → $it, UDP port $port")); it },
                { add(Check(g, "Office address", Status.FAIL, "Can't look up $host: ${short(it)}")); null },
            ) ?: return
        }
        if (ip != null) {
            ping(ip, 3).fold(
                { add(Check(g, "Office firewall answers ping", Status.OK, "$ip in $it ms.")) },
                { add(Check(g, "Office firewall answers ping", Status.WARN, "No ping answer from $ip (${short(it)}). Many firewalls don't answer ping, so this alone isn't a problem.")) },
            )
        }

        if (base != null) {
            val st = runCatching { portal.status(o.office.publicKey) }
            st.fold({ s ->
                val msg = s?.optString("message").orEmpty()
                when {
                    s == null -> add(Check(g, "Office firewall (checked by CFBTEL)", Status.WARN, "Couldn't ask CFBTEL about the firewall."))
                    !s.optBoolean("device_active") -> add(Check(g, "This device at the office", Status.FAIL, msg.ifEmpty { "This device was removed from the VPN. Sign in again with “Add an office”, or ask your administrator for access." }))
                    !s.optBoolean("access_allowed") -> add(Check(g, "This device at the office", Status.FAIL, msg.ifEmpty { "You don't have access to this office any more. Ask your administrator." }))
                    !s.optBoolean("firewall_reachable") -> add(Check(g, "Office firewall (checked by CFBTEL)", Status.WARN, msg.ifEmpty { "CFBTEL can't reach the office firewall right now. The office internet or firewall may be down." }))
                    !s.optBoolean("tunnel_found") || !s.optBoolean("tunnel_enabled") -> add(Check(g, "Office firewall (checked by CFBTEL)", Status.FAIL, msg.ifEmpty { "The VPN is not running on the office firewall." }))
                    !s.optBoolean("peer_present") -> add(Check(g, "Office firewall (checked by CFBTEL)", Status.FAIL, msg.ifEmpty { "The firewall doesn't know this device yet. It's added within 15 minutes; if it stays like this, contact support." }))
                    s.optInt("listen_port") > 0 && port.isNotEmpty() && s.optInt("listen_port").toString() != port ->
                        add(Check(g, "Office firewall (checked by CFBTEL)", Status.WARN, "The firewall listens on UDP ${s.optInt("listen_port")} but this device uses $port. Sign in again to get the new settings."))
                    else -> add(Check(g, "Office firewall (checked by CFBTEL)", Status.OK, "The office firewall is up, the VPN is running and this device is allowed."))
                }
            }, { add(Check(g, "Office firewall (checked by CFBTEL)", Status.WARN, "Couldn't ask CFBTEL about the firewall: ${short(it)}")) })
        }

        for (c in Clash.find(o.office.allowedIps, o.office.address, sys.ifaces)) add(Check(g, "Address clash", Status.WARN, c))

        if (!o.connected) {
            add(Check(g, "Connection", Status.INFO, "Not connected (${o.state})."))
            return
        }
        when {
            o.handshakeAgoMs < 0 -> add(Check(g, "Connection", Status.FAIL, "Connected, but the office firewall never answered. UDP port $port may be blocked by this network, or the office firewall is down."))
            o.handshakeAgoMs > 180_000 -> add(Check(g, "Connection", Status.FAIL, "No answer from the office firewall for ${ago(o.handshakeAgoMs)}. UDP port $port may be blocked, or the office internet is down."))
            else -> add(Check(g, "Connection", Status.OK, "Office firewall answered ${ago(o.handshakeAgoMs)} ago. Received ${o.rx}, sent ${o.tx}."))
        }
        o.office.dns.firstOrNull { it.first().isDigit() }?.let { d ->
            ping(d, 3).fold(
                { add(Check(g, "Office network ($d)", Status.OK, "Answers through the VPN in $it ms.")) },
                { add(Check(g, "Office network ($d)", Status.WARN, "No ping answer through the VPN: ${short(it)}")) },
            )
            udpDns(d, 4_000).fold(
                { add(Check(g, "Office DNS ($d)", Status.OK, "Name lookups work.")) },
                { add(Check(g, "Office DNS ($d)", Status.WARN, "Name lookups through the office DNS fail: ${short(it)}")) },
            )
        }
    }

    private fun otherVpnOn(): Boolean = runCatching {
        val cm = context.getSystemService(ConnectivityManager::class.java)
        @Suppress("DEPRECATION")
        cm.allNetworks.any { cm.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true }
    }.getOrDefault(false)

    private fun lookup(name: String): Result<String> {
        val ex = Executors.newSingleThreadExecutor()
        return try {
            val f = ex.submit<String> { InetAddress.getAllByName(name).let { all -> (all.firstOrNull { it is Inet4Address } ?: all.first()).hostAddress!! } }
            runCatching { f.get(5, TimeUnit.SECONDS) }.recoverCatching { throw (it.cause ?: if (it is java.util.concurrent.TimeoutException) Exception("timed out") else it) }
        } finally {
            ex.shutdownNow()
        }
    }

    /** One DNS question over UDP; returns the time in ms. */
    private fun udpDns(server: String, timeoutMs: Int): Result<Long> = runCatching {
        DatagramSocket().use { s ->
            s.soTimeout = timeoutMs
            val id = Random.nextInt(1, 65535)
            val q = dnsQuery(id, DNS_NAME)
            val start = System.nanoTime()
            s.send(DatagramPacket(q, q.size, InetSocketAddress(server, 53)))
            val buf = ByteArray(1500)
            val p = DatagramPacket(buf, buf.size)
            s.receive(p)
            if (p.length < 12 || ((buf[0].toInt() and 0xff) shl 8 or (buf[1].toInt() and 0xff)) != id) throw Exception("bad answer")
            if ((buf[3].toInt() and 0x0f) != 0) throw Exception("DNS error ${buf[3].toInt() and 0x0f}")
            (System.nanoTime() - start) / 1_000_000
        }
    }

    private fun dnsQuery(id: Int, name: String): ByteArray {
        val b = java.io.ByteArrayOutputStream()
        b.write(byteArrayOf((id shr 8).toByte(), id.toByte(), 1, 0, 0, 1, 0, 0, 0, 0, 0, 0))
        for (label in name.split('.')) {
            b.write(label.length)
            b.write(label.toByteArray())
        }
        b.write(byteArrayOf(0, 0, 1, 0, 1))
        return b.toByteArray()
    }

    /** ICMP ping with Android's own ping tool; returns the time in ms. */
    private fun ping(ip: String, timeoutSec: Int): Result<Long> = runCatching {
        val p = ProcessBuilder("/system/bin/ping", "-c", "1", "-W", timeoutSec.toString(), ip).redirectErrorStream(true).start()
        if (!p.waitFor(timeoutSec + 2L, TimeUnit.SECONDS)) {
            p.destroy()
            throw Exception("timed out")
        }
        val text = p.inputStream.bufferedReader().readText()
        Regex("time[=<]([0-9.]+) ?ms").find(text)?.groupValues?.get(1)?.toDouble()?.toLong()
            ?: throw Exception(if (p.exitValue() == 1) "no answer" else text.lineSequence().firstOrNull { it.isNotBlank() }?.take(80) ?: "no answer")
    }

    private fun short(e: Throwable): String {
        val m = (e.message ?: e.javaClass.simpleName).replace(Regex("\\s+"), " ")
        return if (m.length > 140) m.take(140) + "…" else m
    }

    fun report(sys: SystemInfo, offices: List<OfficeInfo>, checks: List<Check>, problems: Int, warnings: Int): String = buildString {
        append("CFBTEL VPN diagnostic report\n")
        append("Created:   ${ZonedDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss z"))}\n")
        append("App:       ${sys.app}\n")
        append("Android:   ${sys.os}\n")
        append("Phone:     ${sys.phone}\n")
        append("Device ID: ${sys.deviceId}\n")
        append("Result:    $problems problem(s), $warnings warning(s)\n")
        append("\n== Offices ==\n")
        if (offices.isEmpty()) append("(none)\n")
        for (o in offices) {
            val f = o.office
            append("- ${f.office}: ${o.state}\n")
            append("    VPN address: ${f.address}   Office: ${f.endpoint}   DNS: ${f.dns.joinToString(", ")}\n")
            append("    Routed: ${f.allowedIps.joinToString(", ")}\n")
            append("    Device public key: ${f.publicKey}\n")
            append("    Office public key: ${f.serverKey}\n")
            if (o.connected) {
                val hs = if (o.handshakeAgoMs < 0) "never" else ago(o.handshakeAgoMs) + " ago"
                append("    Last handshake: $hs   Received: ${o.rx}   Sent: ${o.tx}\n")
            }
        }
        append("\n== Checks ==\n")
        var group = ""
        for (c in checks) {
            if (c.group != group) {
                group = c.group
                append("[$group]\n")
            }
            append("  ${c.status.label.padEnd(8)} ${c.name}: ${c.detail}\n")
        }
        append("\n== Network adapters ==\n")
        for (i in sys.ifaces) append("- ${i.name} (${if (i.up) "up" else "down"}) ${i.addrs.joinToString(", ")}\n")
        append("\n== Log (latest) ==\n")
        AppLog.snapshot().forEach { append(it).append('\n') }
    }
}
