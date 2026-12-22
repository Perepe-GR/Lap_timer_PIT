package com.ejemplo.laptimer.util

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.app.Activity
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.core.content.FileProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import com.ejemplo.laptimer.BuildConfig
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.launch

data class UpdateInfo(
    val versionName: String,
    val downloadUrl: String,
    val releaseNotes: String
)

class GitHubUpdater(
    private val context: Context? = null,
    private val githubRepo: String = "Perepe-GR/Lap_timer_PIT"
) {

    suspend fun checkManual(activity: Activity) {
        val latest = checkLatestRelease()
        if (activity.isFinishing) return
        if (latest == null) {
            Toast.makeText(activity, "Could not check updates: check internet connection", Toast.LENGTH_LONG).show()
            return
        }
        val hasUpdate = isNewerVersion(BuildConfig.VERSION_NAME, latest.versionName)
        if (!hasUpdate) {
            Toast.makeText(activity, "App is up to date (v${BuildConfig.VERSION_NAME})", Toast.LENGTH_SHORT).show()
            return
        }
        AlertDialog.Builder(activity)
            .setTitle("Update available")
            .setMessage("Current version: v${BuildConfig.VERSION_NAME}\nLatest version: ${latest.versionName}\n\n${latest.releaseNotes}")
            .setNegativeButton("CLOSE", null)
            .setPositiveButton("UPDATE") { _, _ ->
                CoroutineScope(Dispatchers.Main + SupervisorJob()).launch {
                    downloadAndInstall(latest.downloadUrl, {}, { error ->
                        activity.runOnUiThread {
                            Toast.makeText(activity, "Update error: $error", Toast.LENGTH_LONG).show()
                        }
                    })
                }
            }
            .show()
    }

    suspend fun checkForUpdate(currentVersion: String): UpdateInfo? {
        val latest = checkLatestRelease() ?: return null
        return latest.takeIf { isNewerVersion(currentVersion, it.versionName) }
    }

    suspend fun checkLatestRelease(): UpdateInfo? = withContext(Dispatchers.IO) {
        try {
            val url = URL("https://api.github.com/repos/$githubRepo/releases/latest")
            val connection = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                setRequestProperty("User-Agent", "LapTimer-Android-App")
                setRequestProperty("Accept", "application/vnd.github+json")
                connectTimeout = 10000
                readTimeout = 10000
            }

            if (connection.responseCode == HttpURLConnection.HTTP_OK) {
                val responseString = connection.inputStream.bufferedReader().use { it.readText() }
                val json = JSONObject(responseString)
                val tagName = json.optString("tag_name", "")
                val body = json.optString("body", "")
                val assets = json.optJSONArray("assets") ?: JSONArray()

                var apkUrl: String? = null
                for (i in 0 until assets.length()) {
                    val asset = assets.getJSONObject(i)
                    val name = asset.optString("name", "")
                    if (name.endsWith(".apk", ignoreCase = true)) {
                        apkUrl = asset.optString("browser_download_url", "")
                        break
                    }
                }

                if (tagName.isNotEmpty() && apkUrl != null) {
                    return@withContext UpdateInfo(
                        versionName = tagName,
                        downloadUrl = apkUrl,
                        releaseNotes = body
                    )
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
        null
    }

    suspend fun downloadAndInstall(
        downloadUrl: String,
        onProgress: (Int) -> Unit,
        onError: (String) -> Unit
    ): Boolean = withContext(Dispatchers.IO) {
        val ctx = context ?: run {
            onError("Context not provided")
            return@withContext false
        }
        try {
            val url = URL(downloadUrl)
            val connection = (url.openConnection() as HttpURLConnection).apply {
                connectTimeout = 15000
                readTimeout = 30000
            }

            if (connection.responseCode != HttpURLConnection.HTTP_OK && connection.responseCode != HttpURLConnection.HTTP_ACCEPTED) {
                onError("Error HTTP al descarregar: ${connection.responseCode}")
                return@withContext false
            }

            val file = File(ctx.cacheDir, "update.apk")
            if (file.exists()) file.delete()

            val fileLength = connection.contentLength
            connection.inputStream.use { input ->
                FileOutputStream(file).use { output ->
                    val buffer = ByteArray(8192)
                    var bytesRead: Int
                    var totalBytesRead = 0L
                    while (input.read(buffer).also { bytesRead = it } != -1) {
                        output.write(buffer, 0, bytesRead)
                        totalBytesRead += bytesRead
                        if (fileLength > 0) {
                            val progress = ((totalBytesRead * 100) / fileLength).toInt()
                            onProgress(progress)
                        }
                    }
                }
            }

            withContext(Dispatchers.Main) {
                installApk(file)
            }
            true
        } catch (e: Exception) {
            e.printStackTrace()
            onError(e.localizedMessage ?: "Error desconegut en descarregar")
            false
        }
    }

    private fun installApk(file: File) {
        val ctx = context ?: return
        try {
            val uri: Uri = FileProvider.getUriForFile(
                ctx,
                "${ctx.packageName}.fileprovider",
                file
            )
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION
            }
            ctx.startActivity(intent)
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    fun isNewerVersion(currentVersion: String, remoteVersion: String): Boolean {
        val cleanCurrent = currentVersion.removePrefix("v").trim()
        val cleanRemote = remoteVersion.removePrefix("v").trim()
        val currentParts = cleanCurrent.split(".").mapNotNull { it.toIntOrNull() }
        val remoteParts = cleanRemote.split(".").mapNotNull { it.toIntOrNull() }

        for (i in 0 until maxOf(currentParts.size, remoteParts.size)) {
            val curr = currentParts.getOrElse(i) { 0 }
            val rem = remoteParts.getOrElse(i) { 0 }
            if (rem > curr) return true
            if (rem < curr) return false
        }
        return false
    }
}
