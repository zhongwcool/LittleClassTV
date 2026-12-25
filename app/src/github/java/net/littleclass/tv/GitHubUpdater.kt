package net.littleclass.tv

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext

internal class GitHubUpdater(
    private val context: Context,
    private val releaseUrl: String = "https://api.github.com/repos/zhongwcool/LittleClassTV/releases/latest",
    private val assetPrefix: String = "LittleClassTV-",
    private val client: OkHttpClient = downloadClient(),
) : AppUpdater {
    override suspend fun checkForUpdate(): UpdateCheckResult = withContext(Dispatchers.IO) {
        runCatching {
            val request = Request.Builder()
                .url(releaseUrl)
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "LittleClassTV")
                .get()
                .build()
            val release = client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@runCatching UpdateCheckResult.Failed
                val body = response.body?.string() ?: return@runCatching UpdateCheckResult.Failed
                parseGitHubRelease(body)
            }
            val tagName = release.first
            val versionName = tagName.trim().removePrefix("v").removePrefix("V")
            if (parseVersionCode(versionName) == null) return@runCatching UpdateCheckResult.Failed
            if (!isNewerRelease(tagName, currentVersionName())) return@runCatching UpdateCheckResult.UpToDate
            val asset = selectApkAsset(release.third, assetPrefix) ?: return@runCatching UpdateCheckResult.Failed
            if (asset.downloadUrl.isBlank()) return@runCatching UpdateCheckResult.Failed
            UpdateCheckResult.Available(
                AppUpdateInfo(
                    versionName = versionName,
                    releaseNotes = release.second.trim(),
                    apkUrl = asset.downloadUrl,
                    apkFileName = asset.name,
                ),
            )
        }.getOrElse { UpdateCheckResult.Failed }
    }

    override suspend fun downloadAndInstall(
        info: AppUpdateInfo,
        onProgress: (Int) -> Unit,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            if (!canInstallPackages()) {
                withContext(Dispatchers.Main) { openInstallPermissionSettings() }
                error(AppUpdater.PERMISSION_REQUIRED)
            }
            val dest = File(updatesDir(), info.apkFileName)
            download(info.apkUrl, dest, onProgress)
            withContext(Dispatchers.Main) { install(dest) }
        }
    }

    override fun currentVersionName(): String = runCatching {
        val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.packageManager.getPackageInfo(context.packageName, PackageManager.PackageInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageInfo(context.packageName, 0)
        }
        info.versionName.orEmpty().ifBlank { "2.0.0" }
    }.getOrDefault("2.0.0")

    private fun canInstallPackages(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) context.packageManager.canRequestPackageInstalls()
        else true

    private fun openInstallPermissionSettings() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val intent = Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${context.packageName}"),
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }

    private fun install(apkFile: File) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apkFile)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(intent)
    }

    private suspend fun download(url: String, destFile: File, onProgress: (Int) -> Unit) {
        destFile.parentFile?.mkdirs()
        if (destFile.exists()) destFile.delete()
        val tempFile = File(destFile.parentFile, "${destFile.name}.part")
        if (tempFile.exists()) tempFile.delete()
        val request = Request.Builder().url(url).header("Accept", "application/octet-stream").get().build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
            val body = response.body ?: throw IOException("Empty body")
            val contentLength = body.contentLength()
            body.byteStream().use { input ->
                tempFile.outputStream().use { output ->
                    val buffer = ByteArray(8 * 1024)
                    var downloaded = 0L
                    var lastProgress = -1
                    while (true) {
                        coroutineContext.ensureActive()
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        downloaded += read
                        if (contentLength > 0) {
                            val progress = ((downloaded * 100) / contentLength).toInt().coerceIn(0, 100)
                            if (progress != lastProgress) {
                                lastProgress = progress
                                withContext(Dispatchers.Main) { onProgress(progress) }
                            }
                        }
                    }
                    output.flush()
                }
            }
        }
        if (!tempFile.renameTo(destFile)) {
            tempFile.copyTo(destFile, overwrite = true)
            tempFile.delete()
        }
        withContext(Dispatchers.Main) { onProgress(100) }
    }

    private fun updatesDir(): File = File(context.cacheDir, "updates")

    companion object {
        fun downloadClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.MINUTES)
            .writeTimeout(30, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }
}
