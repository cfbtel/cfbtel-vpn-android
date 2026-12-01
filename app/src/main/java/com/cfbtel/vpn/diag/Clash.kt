// SPDX-License-Identifier: MIT
// Copyright (C) 2026 CFBTEL. All Rights Reserved.

package com.cfbtel.vpn.diag

import java.net.InetAddress

/**
 * Address clashes: an office network can't be reached through the VPN when this phone's own network (e.g. home
 * Wi-Fi) uses the same addresses. Only IPv4, and only real office networks (not "everything", 0.0.0.0/0).
 */
object Clash {
    data class Net(val addr: Long, val bits: Int) {
        private val mask: Long get() = if (bits == 0) 0 else (0xFFFFFFFFL shl (32 - bits)) and 0xFFFFFFFFL
        fun overlaps(o: Net): Boolean {
            val m = minOf(bits, o.bits)
            val mm = if (m == 0) 0L else (0xFFFFFFFFL shl (32 - m)) and 0xFFFFFFFFL
            return (addr and mm) == (o.addr and mm)
        }
        override fun toString(): String {
            val a = addr and mask
            return "${a shr 24 and 255}.${a shr 16 and 255}.${a shr 8 and 255}.${a and 255}/$bits"
        }
    }

    fun parse(cidr: String): Net? {
        val parts = cidr.trim().split('/')
        val ip = parts[0]
        if (!Regex("^\\d{1,3}(\\.\\d{1,3}){3}$").matches(ip)) return null
        val bits = parts.getOrNull(1)?.toIntOrNull() ?: 32
        if (bits !in 0..32) return null
        val b = runCatching { InetAddress.getByName(ip).address }.getOrNull() ?: return null
        val v = b.fold(0L) { acc, x -> (acc shl 8) or (x.toLong() and 0xff) }
        return Net(v, bits)
    }

    fun find(allowedIps: List<String>, vpnAddress: String, ifaces: List<Iface>): List<String> {
        val own = vpnAddress.split(',').mapNotNull { parse(it) }
        val office = allowedIps.mapNotNull { parse(it) }.filter { it.bits in 8..31 }
        val out = mutableListOf<String>()
        for (i in ifaces) {
            if (!i.up || i.name.startsWith("tun")) continue // the VPN itself
            for (a in i.addrs.mapNotNull { parse(it) }.filter { it.bits in 8..30 }) {
                if (own.any { it.overlaps(a) }) continue
                office.firstOrNull { it.overlaps(a) }?.let { n ->
                    out += "This phone's network ${i.name} ($a) uses the same addresses as the office network $n. Office devices in that range can't be reached while on this network. Try mobile data or another Wi-Fi."
                }
            }
        }
        return out.distinct()
    }
}
