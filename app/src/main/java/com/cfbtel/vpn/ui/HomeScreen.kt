// SPDX-License-Identifier: MIT
// Copyright (C) 2026 CFBTEL. All Rights Reserved.

package com.cfbtel.vpn.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cfbtel.vpn.data.Office
import com.cfbtel.vpn.diag.Diagnostics
import com.cfbtel.vpn.vpn.Phase
import com.cfbtel.vpn.vpn.VpnState
import kotlinx.coroutines.delay

@Composable
fun HomeScreen(st: VpnState, act: Actions) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(st.phase) {
        while (st.phase != Phase.OFF) {
            now = System.currentTimeMillis()
            delay(1000)
        }
    }
    val office = st.active ?: st.selected
    val on = st.phase == Phase.ON
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 22.dp, vertical = 18.dp),
    ) {
        when {
            st.error != null -> PageHead("Not connected", st.error, null, TextStyle(color = C.bad, fontSize = 14.5.sp, lineHeight = 20.sp))
            st.phase == Phase.ON -> PageHead("Securely connected", fmtTimer(now - st.since), C.down, TextStyle(color = C.text2, fontSize = 18.sp, letterSpacing = 0.4.sp, fontWeight = FontWeight.Medium))
            st.phase == Phase.CONNECTING -> PageHead("Connecting…", "Waiting for ${st.active?.office ?: "the office"} to answer", C.wait)
            st.offices.isEmpty() -> PageHead("Not connected", "Sign in to add your office")
            else -> PageHead("Not connected", "Choose an office and connect")
        }

        val border by animateColorAsState(if (on) C.down.copy(alpha = 0.55f) else C.line, label = "card")
        Card(border = border) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 14.dp)) {
                Box(Modifier.size(46.dp).clip(RoundedCornerShape(12.dp)).background(C.tile), contentAlignment = Alignment.Center) {
                    Icon(Ico.server, contentDescription = null, tint = C.cyan, modifier = Modifier.size(23.dp))
                }
                Column(Modifier.padding(start = 12.dp).weight(1f)) {
                    Text(office?.office ?: "No office yet", color = C.text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(office?.endpointHost ?: "Your administrator gives you access", color = C.text3, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            when {
                st.busy -> BigButton("Please wait…", Btn.WAIT) {}
                office == null -> BigButton("Sign in to CFBTEL", Btn.CYAN) { act.signIn() }
                st.phase == Phase.OFF -> BigButton("Connect", Btn.CYAN) { act.connect(office.id) }
                st.phase == Phase.CONNECTING -> BigButton("Cancel", Btn.SLATE) { act.disconnect() }
                else -> BigButton("Disconnect", Btn.SLATE) { act.disconnect() }
            }

            var details by rememberSaveable { mutableStateOf(false) }
            Row(Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Label("Traffic", Modifier.weight(1f))
                Box(
                    Modifier
                        .clip(RoundedCornerShape(50))
                        .border(BorderStroke(1.dp, C.line), RoundedCornerShape(50))
                        .clickable(role = Role.Button) { details = !details }
                        .heightIn(min = 30.dp)
                        .padding(horizontal = 12.dp, vertical = 5.dp),
                    contentAlignment = Alignment.Center,
                ) { Text(if (details) "Show graph" else "More details", color = C.link, fontSize = 12.5.sp, fontWeight = FontWeight.Medium) }
            }
            // The graph and the details share the same 104dp, so the card never changes height.
            Box(Modifier.fillMaxWidth().height(104.dp)) {
                if (details) {
                    Details(st, now)
                } else if (st.phase == Phase.OFF) {
                    TrafficGraph(emptyList(), Modifier.fillMaxSize())
                    Text("Connect to see live traffic", color = C.text3, fontSize = 13.sp, modifier = Modifier.align(Alignment.Center))
                } else {
                    TrafficGraph(st.samples, Modifier.fillMaxSize())
                }
            }
            Row(Modifier.fillMaxWidth().padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Ico.down, null, tint = C.down, modifier = Modifier.size(12.dp))
                Text(fmtRate(st.downBps), color = C.down, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 4.dp, end = 14.dp))
                Icon(Ico.up, null, tint = C.up, modifier = Modifier.size(12.dp))
                Text(fmtRate(st.upBps), color = C.up, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 4.dp))
                Spacer(Modifier.weight(1f))
                val hs = when {
                    st.phase == Phase.OFF -> ""
                    st.handshakeAt <= 0 -> "No answer yet"
                    else -> "Answered ${Diagnostics.ago(now - st.handshakeAt)} ago"
                }
                Text(hs, color = C.text3, fontSize = 12.5.sp)
            }
        }

        Label("Your offices", Modifier.padding(start = 2.dp, top = 22.dp, bottom = 8.dp))
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            st.offices.forEach { o -> OfficeRow(o, st, act) }
        }
        AddRow(Modifier.padding(top = 6.dp)) { act.signIn() }
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun Details(st: VpnState, now: Long) {
    val o = st.active ?: st.selected
    val rows = listOf(
        "Received in total" to if (st.phase == Phase.OFF) "—" else Diagnostics.human(st.rx),
        "Sent in total" to if (st.phase == Phase.OFF) "—" else Diagnostics.human(st.tx),
        "Connected for" to if (st.phase == Phase.OFF) "—" else fmtTimer(now - st.since),
        "Your VPN address" to (o?.address ?: "—"),
        "Office address" to (o?.endpoint ?: "—"),
    )
    SelectionContainer {
        Column(Modifier.fillMaxSize()) {
            rows.forEachIndexed { i, (k, v) ->
                Row(
                    Modifier.fillMaxWidth().weight(1f).drawBehind {
                        if (i < rows.lastIndex) drawLine(C.line, androidx.compose.ui.geometry.Offset(0f, size.height), androidx.compose.ui.geometry.Offset(size.width, size.height), 1f)
                    },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(k, color = C.text3, fontSize = 13.sp, modifier = Modifier.weight(1f))
                    Text(v, color = C.text, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
private fun OfficeRow(o: Office, st: VpnState, act: Actions) {
    val isActive = st.activeId == o.id
    val selected = (st.selectedId ?: st.offices.firstOrNull()?.id) == o.id
    val dot = when {
        isActive && st.phase == Phase.ON -> C.down
        isActive -> C.wait
        else -> C.text3
    }
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 50.dp)
            .clip(RoundedCornerShape(11.dp))
            .background(C.card)
            .border(BorderStroke(1.dp, if (selected) C.line else C.card), RoundedCornerShape(11.dp))
            .clickable { act.select(o.id) }
            .padding(start = 14.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(dot))
        Text(o.office, color = C.text, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(start = 10.dp))
        when {
            isActive && st.phase == Phase.ON -> LinkButton("Disconnect", C.down) { act.disconnect() }
            isActive -> LinkButton("Connecting…", C.wait) {}
            else -> LinkButton("Connect", enabled(st)) { act.connect(o.id) }
        }
        Box(
            Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(8.dp))
                .clickable(role = Role.Button) { officeMenu(o, act) },
            contentAlignment = Alignment.Center,
        ) { Icon(Ico.more, "More for ${o.office}", tint = C.text3, modifier = Modifier.size(18.dp)) }
    }
}

private fun enabled(st: VpnState) = if (st.busy) C.text3 else C.link

private fun officeMenu(o: Office, act: Actions) {
    act.dialog(
        Dlg(
            o.office,
            listOf(
                DlgButton("Remove…", danger = true) {
                    act.dialog(
                        Dlg(
                            "Remove ${o.office}?",
                            listOf(DlgButton("Cancel"), DlgButton("Remove", primary = true, danger = true) { act.remove(o.id) }),
                        ) {
                            Text(
                                "This phone forgets the office. To use it again, tap “Add an office (sign in)”. Your administrator can also remove the device in CFBTEL.",
                                color = C.text2, fontSize = 14.sp, lineHeight = 20.sp,
                            )
                        },
                    )
                },
                DlgButton("Close", primary = true),
            ),
        ) {
            SelectionContainer {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(
                        "Device name" to o.device.ifEmpty { "—" },
                        "Office address" to o.endpoint,
                        "Your VPN address" to o.address,
                        "Office DNS" to o.dns.joinToString(", ").ifEmpty { "—" },
                        "Goes through the VPN" to o.allowedIps.joinToString(", "),
                        "This phone's VPN key" to o.publicKey,
                    ).forEach { (k, v) ->
                        Column {
                            Text(k, color = C.text3, fontSize = 12.sp)
                            Text(v, color = C.text, fontSize = 13.5.sp)
                        }
                    }
                }
            }
        },
    )
}

@Composable
private fun AddRow(modifier: Modifier = Modifier, onClick: () -> Unit) {
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(11.dp))
            .drawBehind {
                drawRoundRect(
                    C.line, cornerRadius = CornerRadius(11.dp.toPx()),
                    style = Stroke(width = 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx()))),
                )
            }
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Ico.plus, null, tint = C.link, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(8.dp))
        Text("Add an office (sign in)", color = C.link, fontSize = 14.5.sp, fontWeight = FontWeight.Medium)
    }
}
