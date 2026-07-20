package me.weishu.kernelsu.ui.util

import android.net.Uri
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.withContext
import me.weishu.kernelsu.data.registry.ExpectedFile
import me.weishu.kernelsu.ksuApp
import me.weishu.kernelsu.ui.util.module.LatestVersionInfo
import okhttp3.Request

/**
 * @author weishu
 * @date 2023/6/22.
 */
suspend fun download(
    url: String,
    fileName: String,
    onDownloaded: (Uri) -> Unit = {},
    onDownloading: () -> Unit = {},
    onProgress: (Int) -> Unit = {},
    expected: ExpectedFile? = null,
    onFailed: (DownloadManager.DownloadState) -> Unit = {},
) {
    onDownloading()

    val downloadId = DownloadManager.enqueue(
        context = ksuApp,
        url = url,
        fileName = fileName,
        onCompleted = onDownloaded,
        expected = expected,
    )

    val finalState = DownloadManager.downloads
        .onEach { map -> map[downloadId]?.let { onProgress(it.progress) } }
        .first { map ->
            val status = map[downloadId]?.status
            status == DownloadManager.Status.COMPLETED ||
                status == DownloadManager.Status.FAILED
        }[downloadId]
    if (finalState?.status == DownloadManager.Status.FAILED) {
        withContext(Dispatchers.Main) { onFailed(finalState) }
    }
}

internal suspend fun isDownloadAvailable(uri: Uri): Boolean = withContext(Dispatchers.IO) {
    runCatching {
        ksuApp.contentResolver.openFileDescriptor(uri, "r").use { it != null }
    }.getOrDefault(false)
}

suspend fun checkNewVersion(): LatestVersionInfo = runCatching {
    val url = "https://api.github.com/repos/bklynali/BK-KSU/releases/latest"
    val request = Request.Builder().url(url).build()
    val json = ksuApp.updateHttpClient.newCall(request).readJson(timeoutMillis = 5_000)
    val changelog = json.optString("body")

    val assets = json.getJSONArray("assets")
    // Match filenames like:
    // BK-KSU_v1.0.1_32221-release.apk
    // BK-KSU_v1.0.1_32221.apk
    val nameRegex = Regex("BK-KSU_(v?\\d+(?:\\.\\d+){1,2})")
    val codeRegex = Regex("BK-KSU_.*?_(\\d+)")
    for (i in 0 until assets.length()) {
        val asset = assets.getJSONObject(i)
        val name = asset.getString("name")
        if (!name.endsWith(".apk")) continue

        val nameMatch = nameRegex.find(name) ?: continue
        val versionName = nameMatch.groupValues.getOrNull(1) ?: continue
        val codeMatch = codeRegex.find(name) ?: continue
        val versionCode = codeMatch.groupValues.getOrNull(1)?.toIntOrNull() ?: continue
        return@runCatching LatestVersionInfo(
            versionCode = versionCode,
            versionName = versionName,
            downloadUrl = asset.getString("browser_download_url"),
            changelog = changelog,
        )
    }
    LatestVersionInfo()
}.getOrElse {
    if (it is CancellationException) throw it
    LatestVersionInfo()
}
