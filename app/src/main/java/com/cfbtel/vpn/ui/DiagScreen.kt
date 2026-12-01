// SPDX-License-Identifier: MIT
// Copyright (C) 2026 CFBTEL. All Rights Reserved.

package com.cfbtel.vpn.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cfbtel.vpn.diag.Check
import com.cfbtel.vpn.diag.DiagResult
import com.cfbtel.vpn.diag.Status

data class DiagUi(
    val running: Boolean = false,
    val checks: List<Check> = emptyList(),
    val result: DiagResult? = null,
    val name: String = "",
    val email: String = "",
    val message: String = "",
    val sending: Boolean = false,
    val sendStatus: String? = null,
    val sendOk: Boolean = false,
)

interface DiagActions {
    fun run()
    fun edit(name: String? = null, email: String? = null, message: String? = null)
    fun send()
    fun emailInstead()
    fun copyReport()
}

@Composable
fun DiagScreen(d: DiagUi, a: DiagActions) {
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 22.dp, vertical = 18.dp),
    ) {
        val sub = when {
            d.running -> "Checking this phone, the internet and each office…"
            d.result != null -> "${d.result.problems} problem(s), ${d.result.warnings} warning(s). You can send this report to CFBTEL support below."
            else -> "Checks this phone, the internet and each office, then lets you send the report to CFBTEL support."
        }
        PageHead("Diagnostics", sub, subStyle = androidx.compose.ui.text.TextStyle(color = C.text3, fontSize = 14.5.sp, lineHeight = 20.sp))
        if (d.running) BigButton("Checking…", Btn.WAIT) {} else BigButton(if (d.result == null) "Run the checks" else "Run the checks again", Btn.CYAN) { a.run() }

        if (d.checks.isNotEmpty()) {
            Column(Modifier.padding(vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                var group = ""
                d.checks.forEach { c ->
                    if (c.group != group) {
                        group = c.group
                        Label(group, Modifier.padding(start = 2.dp, top = 8.dp))
                    }
                    CheckRow(c)
                }
            }
        }

        if (d.result != null && !d.running) {
            Card {
                Label("Send to CFBTEL support", Modifier.padding(bottom = 10.dp))
                Field(d.name, "Your name", KeyboardType.Text, KeyboardCapitalization.Words) { a.edit(name = it) }
                Field(d.email, "Your email", KeyboardType.Email, KeyboardCapitalization.None) { a.edit(email = it) }
                Field(d.message, "What isn't working? (optional)", KeyboardType.Text, KeyboardCapitalization.Sentences, lines = 3) { a.edit(message = it) }
                Column(Modifier.padding(top = 6.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (d.sending) BigButton("Sending…", Btn.WAIT, height = 44.dp) {} else BigButton("Send", Btn.CYAN, height = 44.dp) { a.send() }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        BigButton("Email instead", Btn.SLATE, Modifier.weight(1f), height = 44.dp) { a.emailInstead() }
                        BigButton("Copy report", Btn.SLATE, Modifier.weight(1f), height = 44.dp) { a.copyReport() }
                    }
                }
                d.sendStatus?.let {
                    Text(it, color = if (d.sendOk) C.down else C.bad, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(top = 10.dp))
                }
            }
        }
    }
}

@Composable
private fun CheckRow(c: Check) {
    val (icon, tint) = when (c.status) {
        Status.OK -> Ico.ok to C.down
        Status.WARN -> Ico.warn to C.wait
        Status.FAIL -> Ico.fail to C.bad
        Status.INFO -> Ico.info to C.text3
    }
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(11.dp))
            .background(C.card)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Icon(icon, c.status.label, tint = tint, modifier = Modifier.padding(top = 1.dp).size(18.dp))
        Column(Modifier.padding(start = 10.dp)) {
            Text(c.name, color = C.text, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold)
            SelectionContainer { Text(c.detail, color = C.text2, fontSize = 13.sp, lineHeight = 18.sp) }
        }
    }
}

@Composable
private fun Field(value: String, hint: String, type: KeyboardType, caps: KeyboardCapitalization, lines: Int = 1, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        placeholder = { Text(hint, color = C.text3) },
        singleLine = lines == 1,
        minLines = lines,
        keyboardOptions = KeyboardOptions(keyboardType = type, capitalization = caps, imeAction = if (lines == 1) ImeAction.Next else ImeAction.Default),
        shape = RoundedCornerShape(10.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = C.cyan,
            unfocusedBorderColor = C.line,
            focusedContainerColor = C.bg,
            unfocusedContainerColor = C.bg,
            cursorColor = C.cyan,
            focusedTextColor = C.text,
            unfocusedTextColor = C.text,
        ),
        modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
    )
}
