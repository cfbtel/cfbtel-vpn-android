// SPDX-License-Identifier: MIT
// Copyright (C) 2026 CFBTEL. All Rights Reserved.

package com.cfbtel.vpn.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cfbtel.vpn.speed.SpeedTest

data class SpeedUi(
    val running: Boolean = false,
    val phase: SpeedTest.Phase = SpeedTest.Phase.IDLE,
    val fraction: Double = 0.0,
    val live: Double = 0.0,
    val result: SpeedTest.Result? = null,
    val error: String? = null,
)

@Composable
fun SpeedScreen(s: SpeedUi, vpnOn: Boolean, start: () -> Unit, stop: () -> Unit) {
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 22.dp, vertical = 18.dp),
    ) {
        PageHead(
            "Speed test",
            if (vpnOn) "How fast this phone's internet is right now, measured through your office (the VPN is on)."
            else "How fast this phone's internet is right now.",
        )
        Card {
            Column(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                val big = when {
                    s.running && (s.phase == SpeedTest.Phase.DOWNLOAD || s.phase == SpeedTest.Phase.UPLOAD) -> mbps(s.live)
                    s.result != null && s.phase == SpeedTest.Phase.DONE -> mbps(s.result.downMbps)
                    else -> "—"
                }
                Text(big, color = C.text, fontSize = 60.sp, lineHeight = 64.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-1).sp, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                Text("Mbps", color = C.text3, fontSize = 14.sp)
                val phase = when {
                    s.error != null -> "Stopped"
                    !s.running && s.phase == SpeedTest.Phase.DONE -> "Done"
                    s.phase == SpeedTest.Phase.LATENCY -> "Measuring ping…"
                    s.phase == SpeedTest.Phase.DOWNLOAD -> "Download…"
                    s.phase == SpeedTest.Phase.UPLOAD -> "Upload…"
                    else -> "Ready"
                }
                Text(phase, color = C.text2, fontSize = 15.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(top = 8.dp))
                val frac by animateFloatAsState(s.fraction.toFloat(), tween(200), label = "bar")
                Box(Modifier.padding(top = 12.dp).fillMaxWidth(0.7f).height(4.dp).clip(RoundedCornerShape(2.dp)).background(C.tile)) {
                    Box(Modifier.fillMaxHeight().fillMaxWidth(frac).background(C.cyan))
                }
            }
            Box(Modifier.padding(vertical = 16.dp)) {
                if (s.running) BigButton("Stop", Btn.SLATE, onClick = stop) else BigButton(if (s.result != null) "Test again" else "Start test", Btn.CYAN, onClick = start)
            }
            val r = s.result
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Result("Download", r?.downMbps?.takeIf { it > 0 }?.let { mbps(it) + " Mbps" }, C.down, Modifier.weight(1f))
                    Result("Upload", r?.upMbps?.takeIf { it > 0 }?.let { mbps(it) + " Mbps" }, C.up, Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Result("Ping", r?.pingMs?.takeIf { it > 0 }?.let { "%.0f ms".format(it) }, C.text, Modifier.weight(1f))
                    Result("Jitter", r?.jitterMs?.takeIf { r.pingMs > 0 }?.let { "%.1f ms".format(it) }, C.text, Modifier.weight(1f))
                }
            }
            val meta = when {
                s.error != null -> s.error
                r != null && r.server.isNotEmpty() -> "Measured on Cloudflare's network (${r.server})" + (if (r.isp.isNotEmpty()) " from ${r.isp}" else "") + ". A test uses about 100–300 MB — on mobile data that counts toward your plan."
                else -> "Measured on Cloudflare's network. A test uses about 100–300 MB — on mobile data that counts toward your plan."
            }
            Text(meta, color = if (s.error != null) C.bad else C.text3, fontSize = 12.5.sp, lineHeight = 18.sp, modifier = Modifier.padding(top = 14.dp))
        }
    }
}

@Composable
private fun Result(label: String, value: String?, color: Color, modifier: Modifier) {
    Column(
        modifier
            .clip(RoundedCornerShape(11.dp))
            .background(C.bg)
            .border(BorderStroke(1.dp, C.line), RoundedCornerShape(11.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        Label(label)
        Text(value ?: "—", color = color, fontSize = 19.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Start)
    }
}

private fun mbps(v: Double) = if (v >= 100) "%.0f".format(v) else "%.1f".format(v)
