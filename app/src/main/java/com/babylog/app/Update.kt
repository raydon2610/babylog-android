package com.babylog.app

import android.annotation.SuppressLint
import android.app.DownloadManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.Environment
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

const val REPO = "raydon2610/babylog-android"
const val APK_URL = "https://github.com/$REPO/releases/latest/download/BabyLog.apk"

data class Rel(val build: Int, val notes: String, val url: String)

/** Looks for a newer build on GitHub Releases and installs it. */
object Updater {
    val latest = MutableStateFlow<Rel?>(null)
    val downloading = MutableStateFlow(false)

    fun current(c: Context): Int = runCatching { c.packageManager.getPackageInfo(c.packageName, 0).longVersionCode.toInt() }.getOrDefault(0)
    fun currentName(c: Context): String = runCatching { c.packageManager.getPackageInfo(c.packageName, 0).versionName }.getOrNull() ?: ""

    private suspend fun fetch(): Rel? = withContext(Dispatchers.IO) {
        runCatching {
            val con = URL("https://api.github.com/repos/$REPO/releases/latest").openConnection() as HttpURLConnection
            con.setRequestProperty("Accept", "application/vnd.github+json")
            con.connectTimeout = 10_000; con.readTimeout = 10_000
            if (con.responseCode != 200) return@runCatching null
            val j = JSONObject(con.inputStream.bufferedReader().use { it.readText() })
            val build = j.getString("tag_name").removePrefix("build-").toIntOrNull() ?: return@runCatching null
            var url = APK_URL
            val assets = j.getJSONArray("assets")
            for (i in 0 until assets.length()) {
                val a = assets.getJSONObject(i)
                if (a.getString("name").endsWith(".apk")) url = a.getString("browser_download_url")
            }
            Rel(build, j.optString("body", "").trim(), url)
        }.getOrNull()
    }

    /** Returns the newer release, or null when up to date; throws nothing. `ok` is false when GitHub could not be reached. */
    suspend fun check(c: Context): Pair<Boolean, Rel?> {
        val r = fetch()
        Prefs.lastUpdCheck = now()
        latest.value = r?.takeIf { it.build > current(c) }
        return (r != null) to latest.value
    }

    fun download(c: Context, r: Rel) {
        val app = c.applicationContext
        if (!app.packageManager.canRequestPackageInstalls()) {
            Repo.toast("請允許安裝此來源的應用程式，再按一次下載")
            c.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + app.packageName)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return
        }
        try {
            val dm = app.getSystemService(DownloadManager::class.java)
            val id = dm.enqueue(DownloadManager.Request(Uri.parse(r.url))
                .setTitle(tr("寶寶成長記錄") + " #${r.build}")
                .setMimeType("application/vnd.android.package-archive")
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE)
                .setDestinationInExternalFilesDir(app, Environment.DIRECTORY_DOWNLOADS, "BabyLog-${r.build}.apk"))
            downloading.value = true
            val rcv = object : BroadcastReceiver() {
                override fun onReceive(ctx: Context, i: Intent) {
                    if (i.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1) != id) return
                    runCatching { app.unregisterReceiver(this) }
                    downloading.value = false
                    val uri = dm.getUriForDownloadedFile(id) ?: run { openInBrowser(app, r.url); return }
                    val install = Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                    notifyReady(app, install)
                    runCatching { app.startActivity(install) }
                }
            }
            ContextCompat.registerReceiver(app, rcv, IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE), ContextCompat.RECEIVER_EXPORTED)
            Repo.toast("下載中，完成後會自動開啟安裝")
        } catch (e: Exception) {
            downloading.value = false
            openInBrowser(app, r.url)
        }
    }

    private fun openInBrowser(c: Context, url: String) {
        runCatching { c.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    @SuppressLint("MissingPermission")
    private fun notifyReady(c: Context, install: Intent) {
        runCatching {
            NotificationManagerCompat.from(c).notify(5, NotificationCompat.Builder(c, Notifs.CH_UPDATE).setSmallIcon(R.drawable.ic_stat)
                .setContentTitle(tr("寶寶成長記錄")).setContentText(t("新版本下載完成，點一下安裝", "Update downloaded — tap to install"))
                .setAutoCancel(true).setContentIntent(PendingIntent.getActivity(c, 9, install, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
                .build())
        }
    }

    /** Called from the background worker: at most every 6 hours, and one notification per new build. */
    suspend fun backgroundCheck(c: Context) {
        if (now() - Prefs.lastUpdCheck < 6 * 3_600_000L) return
        val (_, r) = check(c)
        if (r != null && r.build > Prefs.notifiedBuild) {
            Prefs.notifiedBuild = r.build
            Notifs.update(c, r)
        }
    }
}
