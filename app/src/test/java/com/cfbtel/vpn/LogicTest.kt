// SPDX-License-Identifier: MIT
// Copyright (C) 2026 CFBTEL. All Rights Reserved.

package com.cfbtel.vpn

import com.cfbtel.vpn.data.OfficeStore
import com.cfbtel.vpn.diag.Clash
import com.cfbtel.vpn.diag.Iface
import com.cfbtel.vpn.portal.Portal
import com.cfbtel.vpn.portal.PortalException
import com.cfbtel.vpn.update.Updater
import com.wireguard.config.Config
import com.wireguard.crypto.KeyPair
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LogicTest {
    @Test fun versions() {
        assertTrue(Updater.newer("1.0.10", "1.0.9"))
        assertTrue(Updater.newer("v1.1", "1.0.9"))
        assertFalse(Updater.newer("1.0.0", "1.0.0"))
        assertFalse(Updater.newer("1.0", "1.0.0"))
        assertFalse(Updater.newer("0.9.9", "1.0.0"))
    }

    @Test fun uniqueNames() {
        assertEquals("HQ", OfficeStore.uniqueName("HQ", listOf("Branch")))
        assertEquals("HQ (2)", OfficeStore.uniqueName("HQ", listOf("hq")))
        assertEquals("HQ (3)", OfficeStore.uniqueName("HQ", listOf("HQ", "HQ (2)")))
        assertEquals("CFBTEL office", OfficeStore.uniqueName("  ", emptyList()))
    }

    private fun answer() = JSONObject()
        .put("name", "CFBTEL-HQ").put("office", "HQ").put("device", "Pixel")
        .put("address", "10.0.70.9/32").put("dns", JSONArray(listOf("10.0.0.1"))).put("mtu", 1420)
        .put("peer_public_key", KeyPair().publicKey.toBase64()).put("preshared_key", KeyPair().privateKey.toBase64())
        .put("endpoint", "vpn.example.com:51820").put("allowed_ips", JSONArray(listOf("0.0.0.0/0", "::/0")))
        .put("persistent_keepalive", 25)

    @Test fun signInAnswerMakesAWorkingConfig() {
        val keys = KeyPair()
        val t = Portal.parseAnswer(answer())
        val conf = Config.parse(Portal.config(keys.privateKey, t).byteInputStream())
        assertEquals(keys.publicKey.toBase64(), conf.`interface`.keyPair.publicKey.toBase64())
        assertEquals("10.0.70.9/32", conf.`interface`.addresses.first().toString())
        assertEquals(1420, conf.`interface`.mtu.get())
        assertEquals("vpn.example.com:51820", conf.peers.first().endpoint.get().toString())
        assertEquals(25, conf.peers.first().persistentKeepalive.get())
        assertEquals(2, conf.peers.first().allowedIps.size)
    }

    @Test(expected = PortalException::class) fun rejectsUnsafeValues() {
        Portal.parseAnswer(answer().put("endpoint", "x.example.com:51820\nPostUp = evil"))
    }

    @Test(expected = PortalException::class) fun rejectsMissingValues() {
        Portal.parseAnswer(answer().put("allowed_ips", JSONArray()))
    }

    @Test fun addressClash() {
        val home = listOf(Iface("wlan0", true, listOf("192.168.1.23/24")), Iface("tun0", true, listOf("10.0.70.9/32")))
        assertEquals(1, Clash.find(listOf("192.168.1.0/24", "10.20.0.0/16"), "10.0.70.9/32", home).size)
        assertEquals(0, Clash.find(listOf("0.0.0.0/0"), "10.0.70.9/32", home).size)
        assertEquals(0, Clash.find(listOf("10.20.0.0/16"), "10.0.70.9/32", home).size)
    }
}
