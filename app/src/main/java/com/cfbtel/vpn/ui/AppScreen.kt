// SPDX-License-Identifier: MIT
// Copyright (C) 2026 CFBTEL. All Rights Reserved.

package com.cfbtel.vpn.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.cfbtel.vpn.BuildConfig
import com.cfbtel.vpn.R
import com.cfbtel.vpn.UpdateState

enum class Tab(val label: String) { HOME("Home"), SPEED("Speed test"), DIAG("Diagnostics") }

data class Toast(val text: String, val ok: Boolean)

@Composable
fun AppScreen(
    tab: Tab,
    onTab: (Tab) -> Unit,
    update: UpdateState,
    dialog: Dlg?,
    toast: Toast?,
    act: Actions,
    onAbout: () -> Unit,
    onHelp: () -> Unit,
    content: @Composable () -> Unit,
) {
    Box(Modifier.fillMaxSize().background(C.bg)) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()) {
            Box(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 14.dp), contentAlignment = Alignment.Center) {
                Image(painterResource(R.drawable.wordmark), contentDescription = "CFBTEL", modifier = Modifier.height(24.dp))
            }
            Tabs(tab, onTab)
            AnimatedVisibility(update.available != null || update.progress >= 0, enter = fadeIn(), exit = fadeOut()) {
                UpdateBanner(update, act)
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                Box(Modifier.fillMaxSize().widthIn(max = 560.dp).align(Alignment.TopCenter)) { content() }
            }
            Footer(act, onHelp, onAbout)
        }
        AnimatedVisibility(toast != null, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(Alignment.BottomCenter)) {
            toast?.let {
                Text(
                    it.text,
                    color = if (it.ok) C.okToastText else C.errToastText,
                    fontSize = 14.sp,
                    lineHeight = 19.sp,
                    modifier = Modifier
                        .navigationBarsPadding()
                        .padding(start = 18.dp, end = 18.dp, bottom = 64.dp)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(11.dp))
                        .background(if (it.ok) C.okToastBg else C.errToastBg)
                        .border(BorderStroke(1.dp, if (it.ok) C.down.copy(alpha = 0.5f) else C.bad.copy(alpha = 0.5f)), RoundedCornerShape(11.dp))
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                )
            }
        }
        dialog?.let { DialogSheet(it, act) }
    }
}

@Composable
private fun Tabs(tab: Tab, onTab: (Tab) -> Unit) {
    Row(
        Modifier
            .padding(horizontal = 22.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(11.dp))
            .background(C.card)
            .border(BorderStroke(1.dp, C.line), RoundedCornerShape(11.dp))
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Tab.entries.forEach { t ->
            val sel = t == tab
            Box(
                Modifier
                    .weight(1f)
                    .heightIn(min = 40.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (sel) C.tile else Color.Transparent)
                    .semantics { selected = sel }
                    .clickable(role = Role.Tab) { onTab(t) },
                contentAlignment = Alignment.Center,
            ) {
                Text(t.label, color = if (sel) C.text else C.text3, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            }
        }
    }
}

@Composable
private fun UpdateBanner(u: UpdateState, act: Actions) {
    Row(
        Modifier
            .padding(start = 22.dp, end = 22.dp, top = 10.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(11.dp))
            .background(C.cyan.copy(alpha = 0.12f))
            .border(BorderStroke(1.dp, C.cyan.copy(alpha = 0.45f)), RoundedCornerShape(11.dp))
            .padding(start = 14.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val text = when {
            u.progress in 0..99 -> "Downloading the update… ${u.progress}%"
            u.progress >= 100 -> "Opening Android's installer…"
            else -> "CFBTEL VPN ${u.available?.version} is ready."
        }
        Text(text, color = C.text, fontSize = 14.sp, modifier = Modifier.weight(1f))
        if (u.progress < 0) LinkButton("Install", bold = true) { act.installUpdate() }
    }
}

@Composable
private fun Footer(act: Actions, onHelp: () -> Unit, onAbout: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .drawBehind { drawLine(C.line, Offset(0f, 0f), Offset(size.width, 0f), 1.dp.toPx()) }
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("v${BuildConfig.VERSION_NAME}", color = C.text3, fontSize = 12.5.sp, modifier = Modifier.padding(end = 2.dp))
        Dot()
        LinkButton("Check for updates") { act.checkUpdates() }
        Dot()
        LinkButton("Help", onClick = onHelp)
        Dot()
        LinkButton("About", onClick = onAbout)
    }
}

@Composable
private fun Dot() = Text("·", color = C.text3.copy(alpha = 0.6f), fontSize = 13.sp)

@Composable
private fun DialogSheet(d: Dlg, act: Actions) {
    Dialog(onDismissRequest = { act.dialog(null) }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier
                .padding(20.dp)
                .widthIn(max = 440.dp)
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(C.card)
                .border(BorderStroke(1.dp, C.line), RoundedCornerShape(16.dp))
                .padding(20.dp),
        ) {
            Text(d.title, color = C.text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(bottom = 10.dp))
            Box(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState())) { d.body() }
            Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                d.buttons.forEach { b ->
                    val kind = if (b.primary) Btn.CYAN else Btn.SLATE
                    Box(Modifier.widthIn(min = 92.dp)) {
                        if (b.danger && b.primary) {
                            DangerButton(b.label) { act.dialog(null); b.onClick() }
                        } else {
                            BigButton(b.label, kind, Modifier.padding(horizontal = 0.dp), height = 42.dp) { act.dialog(null); b.onClick() }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DangerButton(text: String, onClick: () -> Unit) {
    Box(
        Modifier
            .heightIn(min = 42.dp)
            .clip(RoundedCornerShape(11.dp))
            .background(C.bad)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 18.dp),
        contentAlignment = Alignment.Center,
    ) { Text(text, color = C.bg, fontSize = 14.sp, fontWeight = FontWeight.SemiBold) }
}

/** The About sheet: version, copyright, support address, WireGuard notice. */
@Composable
fun AboutBody(onEmail: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            // painterResource can't draw adaptive icons, so draw the same icon: CFBTEL mark on cyan.
            Box(Modifier.size(56.dp).clip(RoundedCornerShape(14.dp)).background(C.cyan)) {
                Image(painterResource(R.drawable.ic_launcher_foreground), null, Modifier.fillMaxSize())
            }
            Column(Modifier.padding(start = 12.dp)) {
                Text("CFBTEL VPN ${BuildConfig.VERSION_NAME}", color = C.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                Text("for Android", color = C.text3, fontSize = 13.sp)
            }
        }
        Text("Copyright © 2026 CFBTEL. All rights reserved.", color = C.text2, fontSize = 14.sp)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Support: ", color = C.text2, fontSize = 14.sp)
            Text(
                BuildConfig.SUPPORT_EMAIL, color = C.link, fontSize = 14.sp,
                modifier = Modifier.clickable(role = Role.Button, onClick = onEmail).semantics { contentDescription = "Email ${BuildConfig.SUPPORT_EMAIL}" },
            )
        }
        Text("Uses WireGuard® technology. WireGuard is a registered trademark of Jason A. Donenfeld.", color = C.text3, fontSize = 12.5.sp, lineHeight = 17.sp)
    }
}
