// SPDX-License-Identifier: MIT
// Copyright (C) 2026 CFBTEL. All Rights Reserved.

package com.cfbtel.vpn.update

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.os.Build
import com.cfbtel.vpn.AppLog
import com.cfbtel.vpn.BuildConfig
import com.cfbtel.vpn.portal.Http
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

data class UpdateInfo(val version: String, val apkUrl: String, val shaUrl: String, val notes: String)

/**
 * Updates from CFBTEL's GitHub releases (cfbtel/cfbtel-vpn-android): checks once a day and on "Check for updates".
 * Before installing, the APK must match its published SHA-256 and be signed by the same CFBTEL key as this app;
 * Android then asks the person to confirm.
 */
class Updater(private val context: Context) {
    companion object {
        private val apkName = Regex("^CFBTEL-VPN-(\\d+(?:\\.\\d+)*)\\.apk$")

        /** true if version a is newer than b (1.0.10 > 1.0.9). */
        fun newer(a: String, b: String): Boolean {
            val x = a.trimStart('v').split('.').map { it.toIntOrNull() ?: 0 }
            val y = b.trimStart('v').split('.').map { it.toIntOrNull() ?: 0 }
            for (i in 0 until maxOf(x.size, y.size)) {
                val d = x.getOrElse(i) { 0 } - y.getOrElse(i) { 0 }
                if (d != 0) return d > 0
            }
            return false
        }
    }

    /** The newest release if it is newer than this app, else null. */
    suspend fun check(): UpdateInfo? = withContext(Dispatchers.IO) {
        val res = Http.get("https://api.github.com/repos/${BuildConfig.RELEASE_REPO}/releases/latest", 20_000, "application/vnd.github+json")
        if (res.code == 404) return@withContext null
        if (res.code != 200) throw Exception("GitHub answered HTTP ${res.code}")
        val j = JSONObject(res.body)
        val assets = j.optJSONArray("assets") ?: return@withContext null
        var apk: Pair<String, String>? = null
        var sha: String? = null
        for (i in 0 until assets.length()) {
            val a = assets.getJSONObject(i)
            val name = a.optString("name")
            val url = a.optString("browser_download_url")
            if (!url.startsWith("https://github.com/")) continue
            apkName.find(name)?.let { apk = it.groupValues[1] to url }
            if (name.endsWith(".apk.sha256")) sha = url
        }
        val (version, url) = apk ?: return@withContext null
        if (sha == null || !newer(version, BuildConfig.VERSION_NAME)) return@withContext null
        UpdateInfo(version, url, sha, j.optString("body"))
    }

    /** Downloads and checks the update, then hands it to Android's installer (which asks the person). */
    suspend fun install(info: UpdateInfo, progress: (Int) -> Unit) = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "update").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val file = File(dir, "CFBTEL-VPN-${info.version}.apk")
        val want = Http.get(info.shaUrl, 20_000, "*/*").also { if (it.code != 200) throw Exception("Can't get the update's checksum (HTTP ${it.code}).") }
            .body.trim().split(Regex("\\s+")).first().lowercase()
        val md = MessageDigest.getInstance("SHA-256")
        val c = URL(info.apkUrl).openConnection() as HttpURLConnection
        c.connectTimeout = 20_000
        c.readTimeout = 60_000
        c.setRequestProperty("User-Agent", Http.userAgent)
        try {
            if (c.responseCode != 200) throw Exception("Download failed (HTTP ${c.responseCode}).")
            val total = c.contentLengthLong
            var done = 0L
            c.inputStream.use { inp ->
                file.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = inp.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        md.update(buf, 0, n)
                        done += n
                        if (total > 0) progress((done * 100 / total).toInt())
                    }
                }
            }
        } finally {
            c.disconnect()
        }
        val got = md.digest().joinToString("") { "%02x".format(it) }
        if (got != want) {
            file.delete()
            throw Exception("The download is damaged (checksum doesn't match). Try again later.")
        }
        if (!sameSigner(file)) {
            file.delete()
            throw Exception("The update isn't signed by CFBTEL, so it wasn't installed.")
        }
        AppLog.i("Update ${info.version} downloaded and checked; opening Android's installer")
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
            if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        val id = installer.createSession(params)
        installer.openSession(id).use { s ->
            s.openWrite("base.apk", 0, file.length()).use { out -> file.inputStream().use { it.copyTo(out) }; s.fsync(out) }
            val pi = PendingIntent.getBroadcast(
                context, id, Intent(context, InstallResultReceiver::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
            )
            s.commit(pi.intentSender)
        }
    }

    @Suppress("DEPRECATION")
    private fun signatures(info: PackageInfo?): Set<String> {
        if (info == null) return emptySet()
        val sigs = if (Build.VERSION.SDK_INT >= 28) {
            info.signingInfo?.let { if (it.hasMultipleSigners()) it.apkContentsSigners else it.signingCertificateHistory }
        } else info.signatures
        return sigs.orEmpty().map { s -> MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) } }.toSet()
    }

    @Suppress("DEPRECATION")
    private fun sameSigner(apk: File): Boolean {
        val flag = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
        val pm = context.packageManager
        val mine = signatures(pm.getPackageInfo(context.packageName, flag))
        val theirs = signatures(pm.getPackageArchiveInfo(apk.path, flag))
        val pkg = pm.getPackageArchiveInfo(apk.path, 0)?.packageName
        return pkg == context.packageName && mine.isNotEmpty() && theirs.isNotEmpty() && theirs.any { it in mine }
    }
}
