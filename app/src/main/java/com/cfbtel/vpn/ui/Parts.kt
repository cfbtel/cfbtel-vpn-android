// SPDX-License-Identifier: MIT
// Copyright (C) 2026 CFBTEL. All Rights Reserved.

package com.cfbtel.vpn.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.clickable
import java.util.Locale

enum class Btn { CYAN, SLATE, WAIT }

/** The big full-width button of the Windows and Mac apps. */
@Composable
fun BigButton(text: String, kind: Btn, modifier: Modifier = Modifier, height: Dp = 50.dp, enabled: Boolean = true, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val on = enabled && kind != Btn.WAIT
    val bg by animateColorAsState(
        when {
            !on -> C.tile
            kind == Btn.CYAN -> if (pressed) C.cyanHi else C.cyan
            else -> if (pressed) C.slateHi else C.slate
        }, tween(150), label = "btn",
    )
    val scale by animateFloatAsState(if (pressed && on) 0.985f else 1f, tween(80), label = "press")
    Box(
        modifier
            .fillMaxWidth()
            .height(height)
            .scale(scale)
            .clip(RoundedCornerShape(11.dp))
            .background(bg)
            .clickable(interactionSource = interaction, indication = null, enabled = on, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            color = when { !on -> C.text3; kind == Btn.CYAN -> C.bg; else -> C.text },
            fontSize = if (height < 44.dp) 14.sp else 16.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

@Composable
fun Card(modifier: Modifier = Modifier, border: Color = C.line, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier
            .fillMaxWidth()
            .shadow(14.dp, RoundedCornerShape(16.dp), ambientColor = Color(0xFF030C18), spotColor = Color(0xFF030C18))
            .clip(RoundedCornerShape(16.dp))
            .background(C.card)
            .border(BorderStroke(1.dp, border), RoundedCornerShape(16.dp))
            .padding(16.dp),
        content = content,
    )
}

@Composable
fun Label(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier = modifier, color = C.text3, fontSize = 12.5.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.2.sp)
}

/** Page heading with optional status dot and a line below it. */
@Composable
fun PageHead(title: String, sub: String, dot: Color? = null, subStyle: TextStyle = TextStyle(color = C.text3, fontSize = 15.sp)) {
    Column(Modifier.padding(bottom = 16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (dot != null) StatusDot(dot)
            Text(title, color = C.text, fontSize = 25.sp, lineHeight = 31.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.2).sp)
        }
        Text(sub, modifier = Modifier.padding(top = 4.dp), style = subStyle)
    }
}

/** A coloured dot with a soft ring, like the Mac app's status dot. */
@Composable
fun StatusDot(color: Color, size: Dp = 11.dp) {
    Box(
        Modifier
            .size(size + 8.dp)
            .clip(CircleShape)
            .background(color.copy(alpha = 0.18f)),
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(size).clip(CircleShape).background(color))
    }
}

/** A text link in the app's link colour. */
@Composable
fun LinkButton(text: String, color: Color = C.link, bold: Boolean = false, onClick: () -> Unit) {
    TextButton(onClick = onClick, contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp), modifier = Modifier.heightIn(min = 36.dp)) {
        Text(text, color = color, fontSize = 13.5.sp, fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Medium)
    }
}

fun fmtRate(bps: Double): String = when {
    bps >= 1_000_000 -> String.format(Locale.US, "%.1f MB/s", bps / 1_000_000)
    else -> String.format(Locale.US, "%.0f KB/s", bps / 1000)
}

fun fmtTimer(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return String.format(Locale.US, "%02d:%02d:%02d", s / 3600, s % 3600 / 60, s % 60)
}
