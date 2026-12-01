// SPDX-License-Identifier: MIT
// Copyright (C) 2026 CFBTEL. All Rights Reserved.

package com.cfbtel.vpn.ui

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.cfbtel.vpn.vpn.Sample
import com.cfbtel.vpn.vpn.VpnManager

/** Live traffic of the last minute: download in green (filled), upload in orange. */
@Composable
fun TrafficGraph(samples: List<Sample>, modifier: Modifier = Modifier) {
    val last = samples.lastOrNull()
    Canvas(modifier.semantics { contentDescription = "Live traffic graph" + (last?.let { ", down ${fmtRate(it.down)}, up ${fmtRate(it.up)}" } ?: "") }) {
        val w = size.width
        val h = size.height
        // Faint guide lines.
        for (i in 1..3) {
            val y = h * i / 4f
            drawLine(C.line.copy(alpha = 0.55f), Offset(0f, y), Offset(w, y), strokeWidth = 1f)
        }
        if (samples.size < 2) return@Canvas
        val max = maxOf(samples.maxOf { maxOf(it.down, it.up) }, 20_000.0) * 1.15
        val n = VpnManager.GRAPH_POINTS - 1
        val step = w / n
        val x0 = w - (samples.size - 1) * step
        fun y(v: Double) = (h - 2f - (v / max * (h - 6f)).toFloat())

        val downLine = Path()
        samples.forEachIndexed { i, s -> if (i == 0) downLine.moveTo(x0, y(s.down)) else downLine.lineTo(x0 + i * step, y(s.down)) }
        val fill = Path().apply {
            addPath(downLine)
            lineTo(x0 + (samples.size - 1) * step, h)
            lineTo(x0, h)
            close()
        }
        drawPath(fill, Brush.verticalGradient(listOf(C.down.copy(alpha = 0.32f), C.down.copy(alpha = 0.02f))))
        drawPath(downLine, C.down, style = Stroke(width = 4f, cap = StrokeCap.Round, join = StrokeJoin.Round))

        val upLine = Path()
        samples.forEachIndexed { i, s -> if (i == 0) upLine.moveTo(x0, y(s.up)) else upLine.lineTo(x0 + i * step, y(s.up)) }
        drawPath(upLine, C.up, style = Stroke(width = 3.5f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        drawCircle(C.down, 6f, Offset(w - 1f, y(samples.last().down)))
        drawCircle(Color(0xFF132C47), 2.5f, Offset(w - 1f, y(samples.last().down)))
    }
}
