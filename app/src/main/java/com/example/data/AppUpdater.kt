package com.example.data

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.example.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

data class AppRelease(
    val build: Int,
    val url: String,
    val sizeBytes: Long,
    /** The new features, from the release's description. */
    val notes: List<String> = emptyList(),
    val version: String = "",
)

/** Fetches newer builds from the project's GitHub releases and hands them to Android to install. */
class AppUpdater(private val context: Context) {

    private val file get() = File(context.cacheDir, "updates/luma-vault.apk")

    private fun open(url: String) = (URL(url).openConnection() as HttpURLConnection).apply {
        connectTimeout = 15_000
        readTimeout = 30_000
        setRequestProperty("User-Agent", "LumaVault")
    }

    /** The newest release, or null when this build is already up to date. */
    suspend fun check(): AppRelease? = withContext(Dispatchers.IO) {
        val connection = open(LATEST)
        try {
            if (connection.responseCode != 200) throw IOException("GitHub answered ${connection.responseCode}")
            val release = JSONObject(connection.inputStream.bufferedReader().readText())
            val build = release.getString("tag_name").removePrefix("build-").toIntOrNull()
                ?: throw IOException("Unrecognised release name")
            if (build <= BuildConfig.VERSION_CODE) return@withContext null
            val assets = release.getJSONArray("assets")
            val apk = (0 until assets.length()).map { assets.getJSONObject(it) }
                .firstOrNull { it.getString("name").endsWith(".apk") }
                ?: throw IOException("The release has no APK yet")
            val notes = release.optString("body").lines().map { it.trim() }
                .filter { it.startsWith("- ") }.map { it.removePrefix("- ") }
            // The release is titled "Luma Vault 1.1.01"; the tag's build number stays out of sight
            val version = Regex("""\d+\.\d+\.\d+""").find(release.optString("name"))?.value.orEmpty()
            AppRelease(build, apk.getString("browser_download_url"), apk.getLong("size"), notes, version)
        } finally {
            connection.disconnect()
        }
    }

    suspend fun download(release: AppRelease, onProgress: (Int) -> Unit) = withContext(Dispatchers.IO) {
        file.parentFile?.mkdirs()
        val partial = File(file.path + ".part")
        val connection = open(release.url)
        try {
            if (connection.responseCode != 200) throw IOException("Download answered ${connection.responseCode}")
            var done = 0L
            var shown = -1
            connection.inputStream.use { input ->
                partial.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        ensureActive()
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        done += read
                        val percent = (done * 100 / release.sizeBytes.coerceAtLeast(1)).toInt().coerceAtMost(100)
                        if (percent != shown) {
                            shown = percent
                            onProgress(percent)
                        }
                    }
                }
            }
            if (done != release.sizeBytes) throw IOException("Download was incomplete")
            file.delete()
            if (!partial.renameTo(file)) throw IOException("Couldn't save the download")
        } finally {
            connection.disconnect()
            partial.delete()
        }
    }

    /** Android refuses to update across signing keys, so say so before trying. */
    @Suppress("DEPRECATION")
    suspend fun signedLikeThisApp(): Boolean = withContext(Dispatchers.IO) {
        val manager = context.packageManager
        val mine = manager.getPackageInfo(context.packageName, PackageManager.GET_SIGNATURES).signatures
        val theirs = manager.getPackageArchiveInfo(file.path, PackageManager.GET_SIGNATURES)?.signatures
        mine != null && theirs != null && mine.toSet() == theirs.toSet()
    }

    /** False when the user first has to allow this app to install updates; opens that setting. */
    fun install(): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !context.packageManager.canRequestPackageInstalls()) {
            context.startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            return false
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.updates", file)
        context.startActivity(
            Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        )
        return true
    }

    private companion object {
        const val LATEST = "https://api.github.com/repos/sayontheviper/Luma-Vault/releases/latest"
    }
}
