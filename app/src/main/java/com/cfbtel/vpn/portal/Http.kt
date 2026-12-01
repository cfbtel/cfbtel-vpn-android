// SPDX-License-Identifier: MIT
// Copyright (C) 2026 CFBTEL. All Rights Reserved.

package com.cfbtel.vpn.portal

import com.cfbtel.vpn.BuildConfig
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** A small blocking HTTP client (call it off the main thread). */
object Http {
    val userAgent = "CFBTEL-VPN-Android/${BuildConfig.VERSION_NAME}"

    data class Response(val code: Int, val body: String)

    fun get(url: String, timeoutMs: Int = 15_000, accept: String = "application/json"): Response =
        request(url, "GET", null, null, timeoutMs, accept)

    fun postForm(url: String, form: Map<String, String>, timeoutMs: Int = 30_000): Response {
        val body = form.entries.joinToString("&") { URLEncoder.encode(it.key, "UTF-8") + "=" + URLEncoder.encode(it.value, "UTF-8") }
        return request(url, "POST", body.toByteArray(), "application/x-www-form-urlencoded", timeoutMs)
    }

    fun postJson(url: String, json: String, timeoutMs: Int = 30_000): Response =
        request(url, "POST", json.toByteArray(), "application/json", timeoutMs)

    private fun request(url: String, method: String, body: ByteArray?, type: String?, timeoutMs: Int, accept: String = "application/json"): Response {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.requestMethod = method
            c.connectTimeout = timeoutMs
            c.readTimeout = timeoutMs
            c.instanceFollowRedirects = true
            c.setRequestProperty("User-Agent", userAgent)
            c.setRequestProperty("Accept", accept)
            if (body != null) {
                c.doOutput = true
                c.setRequestProperty("Content-Type", type)
                c.setFixedLengthStreamingMode(body.size)
                c.outputStream.use { it.write(body) }
            }
            val code = c.responseCode
            val stream = if (code >= 400) c.errorStream else c.inputStream
            val text = stream?.use { readLimited(it, 256 * 1024) } ?: ""
            return Response(code, text)
        } finally {
            c.disconnect()
        }
    }

    /** Reads at most [limit] bytes as UTF-8 (InputStream.readNBytes needs Android 13). */
    private fun readLimited(s: java.io.InputStream, limit: Int): String {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(8192)
        while (out.size() < limit) {
            val n = s.read(buf, 0, minOf(buf.size, limit - out.size()))
            if (n < 0) break
            out.write(buf, 0, n)
        }
        return out.toString("UTF-8")
    }
}
