// SPDX-License-Identifier: MIT
// Copyright (C) 2026 CFBTEL. All Rights Reserved.

package com.cfbtel.vpn.speed

import com.cfbtel.vpn.portal.Http
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.coroutineContext
import kotlin.math.abs
import kotlin.math.min

/**
 * Ping, jitter, download and upload speed on Cloudflare's speed test network (speed.cloudflare.com), the same
 * test as CFBTEL VPN for Windows and Mac: 4 staggered streams per direction, pieces growing from 1 MB, the first
 * second not counted, a pause and retry when Cloudflare asks for one (HTTP 429).
 */
class SpeedTest(
    private val base: String = "https://speed.cloudflare.com",
    private val pings: Int = 20,
    private val durationMs: Long = 10_000,
    private val warmupMs: Long = 1_000,
    private val streams: Int = 4,
    private val chunkDown: Long = 25_000_000,
    private val chunkUp: Long = 4_000_000,
) {
    enum class Phase { IDLE, LATENCY, DOWNLOAD, UPLOAD, DONE }

    data class Result(
        val pingMs: Double = 0.0,
        val jitterMs: Double = 0.0,
        val downMbps: Double = 0.0,
        val upMbps: Double = 0.0,
        val server: String = "",
        val ip: String = "",
        val isp: String = "",
    )

    data class Progress(val phase: Phase, val fraction: Double, val mbps: Double, val result: Result)

    class BusyException : Exception("Cloudflare's speed test is busy for your internet address right now. Wait a minute and try again.")

    suspend fun run(progress: (Progress) -> Unit): Result = withContext(Dispatchers.IO) {
        var res = meta()
        progress(Progress(Phase.LATENCY, 0.0, 0.0, res))
        val (ping, jitter) = latency { f -> progress(Progress(Phase.LATENCY, f * 0.1, 0.0, res)) }
        res = res.copy(pingMs = ping, jitterMs = jitter)
        val down = transfer(false) { f, mbps -> progress(Progress(Phase.DOWNLOAD, 0.1 + f * 0.45, mbps, res)) }
        res = res.copy(downMbps = down)
        val up = transfer(true) { f, mbps -> progress(Progress(Phase.UPLOAD, 0.55 + f * 0.45, mbps, res)) }
        res = res.copy(upMbps = up)
        progress(Progress(Phase.DONE, 1.0, 0.0, res))
        res
    }

    private fun open(url: String, method: String = "GET"): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 8_000
            readTimeout = 15_000
            setRequestProperty("User-Agent", Http.userAgent)
            setRequestProperty("Referer", "$base/")
        }

    private fun meta(): Result = runCatching {
        val r = Http.get("$base/meta", 5_000)
        val j = JSONObject(r.body)
        val obj = j.optJSONObject("colo")
        val server = if (obj != null) {
            obj.optString("iata") + (obj.optString("city").takeIf { it.isNotEmpty() }?.let { " ($it)" } ?: "")
        } else {
            j.optString("colo")
        }
        Result(server = server, ip = j.optString("clientIp"), isp = j.optString("asOrganization"))
    }.getOrDefault(Result())

    private suspend fun latency(progress: (Double) -> Unit): Pair<Double, Double> {
        val rtts = mutableListOf<Double>()
        for (i in 0..pings) {
            coroutineContext.ensureActive()
            val c = open("$base/__down?bytes=0")
            val start = System.nanoTime()
            val code = try {
                c.responseCode
            } catch (e: Exception) {
                c.disconnect()
                throw Exception("Can't reach the speed test server: ${e.message ?: e.javaClass.simpleName}")
            }
            val ms = (System.nanoTime() - start) / 1e6
            runCatching { c.inputStream.use { it.readBytes() } }
            if (code == 429) throw BusyException()
            if (code != 200) throw Exception("The speed test server answered HTTP $code")
            if (i > 0) rtts += ms // the first request opens the connection
            progress(i.toDouble() / pings)
        }
        if (rtts.isEmpty()) throw Exception("No ping results")
        var jitter = 0.0
        for (i in 1 until rtts.size) jitter += abs(rtts[i] - rtts[i - 1])
        if (rtts.size > 1) jitter /= (rtts.size - 1)
        val s = rtts.sorted()
        val n = s.size
        val ping = if (n % 2 == 0) (s[n / 2 - 1] + s[n / 2]) / 2 else s[n / 2]
        return ping to jitter
    }

    private suspend fun transfer(upload: Boolean, progress: (Double, Double) -> Unit): Double = coroutineScope {
        val count = AtomicLong(0)
        val refused = AtomicLong(0)
        val failed = AtomicReference<Exception?>(null)
        val total = warmupMs + durationMs
        val start = System.currentTimeMillis()
        val deadline = start + total
        val limit = if (upload) chunkUp else chunkDown

        val workers = (0 until streams).map { i ->
            async(Dispatchers.IO) {
                delay(i * 150L)
                var chunk = min(1_000_000L, limit)
                val buf = ByteArray(64 * 1024)
                while (isActive && System.currentTimeMillis() < deadline && failed.get() == null) {
                    val c = if (upload) open("$base/__up", "POST") else open("$base/__down?bytes=$chunk")
                    try {
                        if (upload) {
                            c.doOutput = true
                            c.setFixedLengthStreamingMode(chunk)
                            c.setRequestProperty("Content-Type", "application/octet-stream")
                            c.outputStream.use { out ->
                                var left = chunk
                                while (left > 0 && System.currentTimeMillis() < deadline) {
                                    val n = min(left, buf.size.toLong()).toInt()
                                    out.write(buf, 0, n)
                                    left -= n
                                    count.addAndGet(n.toLong())
                                }
                                if (left > 0) return@async // time is up mid-piece
                            }
                        }
                        val code = c.responseCode
                        if (code == 429 || code >= 500) {
                            refused.incrementAndGet()
                            runCatching { c.errorStream?.use { it.readBytes() } }
                            delay(1000)
                            continue
                        }
                        if (code != 200) {
                            failed.compareAndSet(null, Exception("The speed test server answered HTTP $code"))
                            return@async
                        }
                        c.inputStream.use { inp ->
                            while (System.currentTimeMillis() < deadline) {
                                val n = inp.read(buf)
                                if (n < 0) break
                                if (!upload) count.addAndGet(n.toLong())
                            }
                        }
                        chunk = min(chunk * 2, limit)
                    } catch (e: Exception) {
                        if (System.currentTimeMillis() < deadline && isActive) failed.compareAndSet(null, e)
                        return@async
                    } finally {
                        c.disconnect()
                    }
                }
            }
        }

        var counted = -1L
        var countedAt = start
        val window = ArrayDeque<Pair<Long, Long>>().apply { addLast(start to 0L) }
        val ticker = launch {
            while (isActive) {
                delay(200)
                val now = System.currentTimeMillis()
                val n = count.get()
                if (counted < 0 && now - start >= warmupMs) {
                    counted = n; countedAt = now
                }
                window.addLast(now to n)
                while (window.size > 2 && now - window.first().first > 1000) window.removeFirst()
                val dt = (now - window.first().first) / 1000.0
                val live = if (dt > 0) (n - window.first().second) * 8 / dt / 1e6 else 0.0
                progress(min(1.0, (now - start).toDouble() / total), live)
            }
        }
        withTimeoutOrNull(total + 20_000) { workers.awaitAll() }
        ticker.cancel()
        val end = System.currentTimeMillis()
        failed.get()?.let { throw Exception("Speed test interrupted: ${it.message ?: it.javaClass.simpleName}") }
        if (count.get() == 0L && refused.get() > 0) throw BusyException()
        if (counted < 0) { counted = 0; countedAt = start }
        val secs = (end - countedAt) / 1000.0
        if (secs <= 0) throw Exception("The test was too short")
        (count.get() - counted) * 8 / secs / 1e6
    }
}
