// SPDX-License-Identifier: MIT
// Copyright (C) 2026 CFBTEL. All Rights Reserved.

package com.cfbtel.vpn.ui

import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.text.selection.LocalTextSelectionColors

/** CFBTEL VPN colours: the same as the Windows and Mac apps (navy #0E2238, cyan #33C5F3, text tinted from navy). */
object C {
    val bg = Color(0xFF0E2238)
    val card = Color(0xFF132C47)
    val cardHover = Color(0xFF183656)
    val tile = Color(0xFF1E3A5C)
    val line = Color(0xFF24405F)
    val text = Color(0xFFFFFFFF)
    val text2 = Color(0xFFA9C1DA)
    val text3 = Color(0xFF8FA9C4)
    val link = Color(0xFF7FD8F7)
    val cyan = Color(0xFF33C5F3)
    val cyanHi = Color(0xFF5CD3F7)
    val down = Color(0xFF2FD3A0)
    val up = Color(0xFFF5A524)
    val wait = Color(0xFFF5C54A)
    val bad = Color(0xFFFF7A7A)
    val slate = Color(0xFF3B4D6B)
    val slateHi = Color(0xFF475B7C)
    val okToastBg = Color(0xFF12362F)
    val okToastText = Color(0xFFD5FBEF)
    val errToastBg = Color(0xFF3A1F2B)
    val errToastText = Color(0xFFFFD9D9)
}

@Composable
fun CfbtelTheme(content: @Composable () -> Unit) {
    val scheme = darkColorScheme(
        primary = C.cyan,
        onPrimary = C.bg,
        secondary = C.slate,
        background = C.bg,
        onBackground = C.text,
        surface = C.card,
        onSurface = C.text,
        surfaceVariant = C.tile,
        onSurfaceVariant = C.text2,
        outline = C.line,
        error = C.bad,
    )
    MaterialTheme(colorScheme = scheme) {
        CompositionLocalProvider(LocalTextSelectionColors provides TextSelectionColors(handleColor = C.cyan, backgroundColor = C.cyan.copy(alpha = 0.35f))) {
            content()
        }
    }
}
