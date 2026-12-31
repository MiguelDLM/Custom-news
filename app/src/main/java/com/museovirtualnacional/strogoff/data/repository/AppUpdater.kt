package com.museovirtualnacional.strogoff.data.repository

import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

data class ReleaseApkAsset(
    val name: String,
    val downloadUrl: String,
    val size: Long,
    val sha256: String? = null
) {
    val isArm64: Boolean get() = name.lowercase().contains("arm64")
}

data class AppReleaseInfo(
    val tag: String,
    val version: String,
    val name: String,
    val notes: String,
    val htmlUrl: String,
    val apkAssets: List<ReleaseApkAsset>
) {
    fun pickApk(preferArm64: Boolean): ReleaseApkAsset? {
        if (apkAssets.isEmpty()) return null
        if (preferArm64) {
            apkAssets.firstOrNull { it.isArm64 }?.let { return it }
        }
        return apkAssets.firstOrNull { !it.isArm64 } ?: apkAssets.first()
    }

    fun isNewerThan(installedVersion: String): Boolean =
        AppUpdater.compareVersions(version, installedVersion) > 0
}

object AppUpdater {
    const val RELEASES_LATEST_URL =
        "https://api.github.com/repos/MiguelDLM/strogoff/releases/latest"

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    fun stripV(raw: String): String {
        val t = raw.trim()
        return if (t.startsWith("v") || t.startsWith("V")) t.substring(1) else t
    }

    fun compareVersions(a: String, b: String): Int {
        val pa = splitVersion(a)
        val pb = splitVersion(b)
        val len = maxOf(pa.first.size, pb.first.size)
        for (i in 0 until len) {
            val x = pa.first.getOrElse(i) { 0 }
            val y = pb.first.getOrElse(i) { 0 }
            if (x != y) return if (x < y) -1 else 1
        }
        val ba = pa.second
        val bb = pb.second
        if (ba != null && bb != null && ba != bb) {
            return if (ba < bb) -1 else 1
        }
        return 0
    }

    private fun splitVersion(raw: String): Pair<List<Int>, Int?> {
        var t = stripV(raw)
        var build: Int? = null
        val plus = t.indexOf('+')
        if (plus >= 0) {
            build = t.substring(plus + 1).trim().toIntOrNull()
            t = t.substring(0, plus)
        }
        val dash = t.indexOf('-')
        if (dash >= 0) t = t.substring(0, dash)
        val core = t.split('.').mapNotNull { it.trim().toIntOrNull() }
        return core to build
    }

    fun parseReleaseJson(rawJson: String): AppReleaseInfo? {
        val json = JSONObject(rawJson)
        if (json.optBoolean("draft", false) || json.optBoolean("prerelease", false)) {
            return null
        }
        val tag = json.optString("tag_name", "").trim()
        if (tag.isEmpty()) return null

        val assetsArr = json.optJSONArray("assets")
        val apks = mutableListOf<ReleaseApkAsset>()
        if (assetsArr != null) {
            for (i in 0 until assetsArr.length()) {
                val a = assetsArr.optJSONObject(i) ?: continue
                val name = a.optString("name", "").trim()
                val state = a.optString("state", "uploaded").trim()
                if (!name.lowercase().endsWith(".apk") || state != "uploaded") continue
                val downloadUrl = a.optString("browser_download_url", "").trim()
                if (downloadUrl.isEmpty()) continue
                val digest = a.optString("digest", "").trim()
                val sha = if (digest.startsWith("sha256:") && digest.length == 71) {
                    digest.substring(7).lowercase()
                } else {
                    null
                }
                apks.add(
                    ReleaseApkAsset(
                        name = name,
                        downloadUrl = downloadUrl,
                        size = a.optLong("size", 0L),
                        sha256 = sha
                    )
                )
            }
        }

        val name = json.optString("name", "").trim().ifEmpty { tag }
        return AppReleaseInfo(
            tag = tag,
            version = stripV(tag),
            name = name,
            notes = json.optString("body", "").trim(),
            htmlUrl = json.optString("html_url", "").trim(),
            apkAssets = apks
        )
    }

    suspend fun checkLatestRelease(): Result<AppReleaseInfo> = withContext(Dispatchers.IO) {
        try {
            val req = Request.Builder()
                .url(RELEASES_LATEST_URL)
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "StrogoffUpdater/1.0")
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return@withContext Result.failure(IllegalStateException("HTTP ${resp.code}"))
                }
                val body = resp.body?.string().orEmpty()
                val parsed = parseReleaseJson(body)
                    ?: return@withContext Result.failure(IllegalStateException("No published release"))
                Result.success(parsed)
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun downloadAndVerifyApk(
        context: Context,
        asset: ReleaseApkAsset,
        onProgress: (Float) -> Unit
    ): Result<File> = withContext(Dispatchers.IO) {
        try {
            val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
            val targetFile = File(updatesDir, asset.name)
            val tmpFile = File(updatesDir, "${asset.name}.part")

            val req = Request.Builder()
                .url(asset.downloadUrl)
                .header("User-Agent", "StrogoffUpdater/1.0")
                .build()

            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return@withContext Result.failure(IllegalStateException("HTTP ${resp.code}"))
                }
                val body = resp.body ?: return@withContext Result.failure(IllegalStateException("Empty body"))
                val total = if (body.contentLength() > 0) body.contentLength() else asset.size
                val digest = MessageDigest.getInstance("SHA-256")
                var readTotal = 0L

                body.byteStream().use { input ->
                    FileOutputStream(tmpFile).use { output ->
                        val buffer = ByteArray(16 * 1024)
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            output.write(buffer, 0, read)
                            digest.update(buffer, 0, read)
                            readTotal += read
                            if (total > 0) {
                                onProgress((readTotal.toFloat() / total.toFloat()).coerceIn(0f, 1f))
                            }
                        }
                    }
                }

                if (asset.sha256 != null) {
                    val actual = digest.digest().joinToString("") { "%02x".format(it) }
                    if (!actual.equals(asset.sha256, ignoreCase = true)) {
                        tmpFile.delete()
                        return@withContext Result.failure(SecurityException("SHA-256 mismatch"))
                    }
                }
            }

            if (targetFile.exists()) targetFile.delete()
            tmpFile.renameTo(targetFile)
            onProgress(1f)
            Result.success(targetFile)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun installApk(context: Context, apkFile: File) {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apkFile
        )
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(intent)
    }

    fun prefersArm64(): Boolean =
        Build.SUPPORTED_ABIS.any { it.equals("arm64-v8a", ignoreCase = true) }
}
