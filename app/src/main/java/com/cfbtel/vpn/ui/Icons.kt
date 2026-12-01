// SPDX-License-Identifier: MIT
// Copyright (C) 2026 CFBTEL. All Rights Reserved.

package com.cfbtel.vpn.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

/** The app's line icons (same drawings as the Mac app), one stroke weight. */
object Ico {
    private fun stroke(size: Float, width: Float, vararg paths: String, fill: List<String> = emptyList()) =
        ImageVector.Builder(defaultWidth = size.dp, defaultHeight = size.dp, viewportWidth = size, viewportHeight = size).apply {
            paths.forEach {
                addPath(PathParser().parsePathString(it).toNodes(), stroke = SolidColor(Color.White), strokeLineWidth = width, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round)
            }
            fill.forEach { addPath(PathParser().parsePathString(it).toNodes(), fill = SolidColor(Color.White)) }
        }.build()

    val server = stroke(
        24f, 1.7f,
        "M5.1,4h13.8a1.6,1.6 0 0 1 1.6,1.6v3.3a1.6,1.6 0 0 1 -1.6,1.6h-13.8a1.6,1.6 0 0 1 -1.6,-1.6v-3.3a1.6,1.6 0 0 1 1.6,-1.6z",
        "M5.1,13.5h13.8a1.6,1.6 0 0 1 1.6,1.6v3.3a1.6,1.6 0 0 1 -1.6,1.6h-13.8a1.6,1.6 0 0 1 -1.6,-1.6v-3.3a1.6,1.6 0 0 1 1.6,-1.6z",
        "M11,7.25h6", "M11,16.75h6",
        fill = listOf("M7.3,6.35a0.9,0.9 0 1 1 0,1.8a0.9,0.9 0 1 1 0,-1.8z", "M7.3,15.85a0.9,0.9 0 1 1 0,1.8a0.9,0.9 0 1 1 0,-1.8z"),
    )
    val down = stroke(12f, 1.6f, "M6,1.5v8", "M2.5,6.2L6,9.7L9.5,6.2")
    val up = stroke(12f, 1.6f, "M6,10.5v-8", "M2.5,5.8L6,2.3L9.5,5.8")
    val plus = stroke(16f, 1.7f, "M8,3v10", "M3,8h10")
    val more = stroke(16f, 2.2f, "M3.5,8h0.01", "M8,8h0.01", "M12.5,8h0.01")
    val ok = stroke(18f, 1.8f, "M9,1.8a7.2,7.2 0 1 1 0,14.4a7.2,7.2 0 1 1 0,-14.4z", "M5.8,9.2L8,11.4L12.3,6.9")
    val warn = stroke(18f, 1.8f, "M9,2.2L16.4,15.2H1.6Z", "M9,7v3.6", "M9,13h0.01")
    val fail = stroke(18f, 1.8f, "M9,1.8a7.2,7.2 0 1 1 0,14.4a7.2,7.2 0 1 1 0,-14.4z", "M6.4,6.4L11.6,11.6", "M11.6,6.4L6.4,11.6")
    val info = stroke(18f, 1.8f, "M9,1.8a7.2,7.2 0 1 1 0,14.4a7.2,7.2 0 1 1 0,-14.4z", "M9,8.3v4.4", "M9,5.6h0.01")
}
