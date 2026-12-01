// SPDX-License-Identifier: MIT
// Copyright (C) 2026 CFBTEL. All Rights Reserved.

package com.cfbtel.vpn.data

import android.content.Context
import com.wireguard.config.Config
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * One office this phone can connect to. [id] is the WireGuard tunnel name on Android (at most 15 characters);
 * [office] is the name people see. [config] is the full WireGuard configuration, private key included.
 */
data class Office(
    val id: String,
    val office: String,
    val device: String,
    val config: String,
    val addedAt: Long,
) {
    val parsed: Config by lazy { Config.parse(config.byteInputStream()) }
    val publicKey: String get() = parsed.`interface`.keyPair.publicKey.toBase64()
    val endpoint: String get() = parsed.peers.firstOrNull()?.endpoint?.map { it.toString() }?.orElse("") ?: ""
    val endpointHost: String get() = parsed.peers.firstOrNull()?.endpoint?.map { it.host }?.orElse("") ?: ""
    val address: String get() = parsed.`interface`.addresses.joinToString(", ")
    val dns: List<String> get() = parsed.`interface`.dnsServers.mapNotNull { it.hostAddress }
    val allowedIps: List<String> get() = parsed.peers.flatMap { p -> p.allowedIps.map { it.toString() } }
    val serverKey: String get() = parsed.peers.firstOrNull()?.publicKey?.toBase64() ?: ""
}

/** The offices on this phone, kept in one file encrypted with the phone's keystore. */
class OfficeStore(context: Context) {
    private val file = File(context.filesDir, "offices.bin")
    private var cache: MutableList<Office>? = null

    @Synchronized
    fun all(): List<Office> {
        cache?.let { return it.toList() }
        val list = mutableListOf<Office>()
        SecureBox.read(file)?.let { bytes ->
            val arr = JSONArray(String(bytes))
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val office = Office(o.getString("id"), o.getString("office"), o.optString("device"), o.getString("config"), o.optLong("added"))
                // Skip anything that no longer parses rather than failing the whole list.
                if (runCatching { office.parsed }.isSuccess) list += office
            }
        }
        cache = list
        return list.toList()
    }

    @Synchronized
    fun get(id: String?): Office? = all().firstOrNull { it.id == id }

    @Synchronized
    fun add(office: String, device: String, config: String): Office {
        val list = all().toMutableList()
        // Signing in to the same office again adds a second entry: each sign-in is its own device on the firewall.
        val id = nextId(list)
        val o = Office(id, uniqueName(office, list.map { it.office }), device, config, System.currentTimeMillis())
        o.parsed // throws if the configuration is bad
        list += o
        save(list)
        return o
    }

    @Synchronized
    fun remove(id: String) {
        save(all().filterNot { it.id == id })
    }

    private fun save(list: List<Office>) {
        val arr = JSONArray()
        list.forEach {
            arr.put(JSONObject().put("id", it.id).put("office", it.office).put("device", it.device).put("config", it.config).put("added", it.addedAt))
        }
        SecureBox.write(file, arr.toString().toByteArray())
        cache = list.toMutableList()
    }

    private fun nextId(list: List<Office>): String {
        val used = list.map { it.id }.toSet()
        var n = 1
        while ("cfbtel$n" in used) n++
        return "cfbtel$n"
    }

    companion object {
        /** Office, Office (2), … so two sign-ins to the same office stay apart. */
        fun uniqueName(want: String, existing: List<String>): String {
            val name = want.trim().ifEmpty { "CFBTEL office" }
            val taken = existing.map { it.lowercase() }.toSet()
            if (name.lowercase() !in taken) return name
            var i = 2
            while ("$name ($i)".lowercase() in taken) i++
            return "$name ($i)"
        }
    }
}
