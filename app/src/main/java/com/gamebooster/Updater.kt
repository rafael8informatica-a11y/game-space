package com.gamebooster
import android.app.Activity
import android.app.DownloadManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.Environment
import android.provider.Settings

/** Atualização pelo próprio app: procura a última Release do GitHub, baixa o APK e abre o instalador (instala por cima, sem desinstalar). */
object Updater {
    class Info(val tag: String, val code: Long, val url: String, val notes: String)

    fun currentCode(c: Context): Long = try { c.packageManager.getPackageInfo(c.packageName, 0).longVersionCode } catch (e: Exception) { 0L }

    /** Retorna a última Release com APK, ou null se não houver / sem internet. Chamar fora da thread principal. */
    fun check(repo: String): Info? {
        val cn = java.net.URL("https://api.github.com/repos/$repo/releases/latest").openConnection() as java.net.HttpURLConnection
        cn.connectTimeout = 8000; cn.readTimeout = 8000; cn.setRequestProperty("Accept", "application/vnd.github+json")
        return try {
            if (cn.responseCode != 200) null else {
                val j = org.json.JSONObject(cn.inputStream.bufferedReader().readText())
                val tag = j.optString("tag_name")
                val code = Regex("\\d+").find(tag.substringAfterLast('-'))?.value?.toLongOrNull() ?: 0L
                var url = ""
                val assets = j.optJSONArray("assets")
                if (assets != null) for (i in 0 until assets.length()) {
                    val a = assets.getJSONObject(i)
                    if (a.optString("name").endsWith(".apk")) { url = a.optString("browser_download_url"); break }
                }
                if (url.isEmpty()) null else Info(tag, code, url, j.optString("body"))
            }
        } catch (e: Exception) { null } finally { cn.disconnect() }
    }

    /** Baixa o APK e, ao terminar, abre o instalador do Android. */
    fun download(act: Activity, url: String, onMsg: (String) -> Unit) {
        if (!act.packageManager.canRequestPackageInstalls()) {
            act.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${act.packageName}")))
            onMsg("Permita instalar apps deste app e toque em Atualizar de novo"); return
        }
        java.io.File(act.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), "update.apk").delete()
        val dm = act.getSystemService(DownloadManager::class.java)
        val id = dm.enqueue(DownloadManager.Request(Uri.parse(url)).setTitle("Game Booster - atualização")
            .setDestinationInExternalFilesDir(act, Environment.DIRECTORY_DOWNLOADS, "update.apk")
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED))
        onMsg("Baixando a atualização…")
        val rx = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                if (i.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1) != id) return
                try { act.unregisterReceiver(this) } catch (_: Exception) {}
                val uri = dm.getUriForDownloadedFile(id) ?: run { onMsg("Falha ao baixar a atualização"); return }
                act.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        }
        act.registerReceiver(rx, IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE))
    }
}
