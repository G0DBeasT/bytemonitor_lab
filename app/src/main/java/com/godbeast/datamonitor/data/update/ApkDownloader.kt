package com.godbeast.datamonitor.data.update

import android.content.Context
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn

sealed interface DownloadEvent {
    data class Progress(
        val bytesDownloaded: Long,
        val totalBytes: Long,
    ) : DownloadEvent {
        val fraction: Float
            get() = if (totalBytes > 0L) (bytesDownloaded.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
            else Float.NaN
    }
    data class Completed(val apkFile: File) : DownloadEvent
}

object ApkDownloader {

    fun clearCache(context: Context) {
        File(context.cacheDir, "updates").deleteRecursively()
    }

    fun download(
        context: Context,
        downloadUrl: String,
        fileName: String,
        expectedSizeBytes: Long,
    ): Flow<DownloadEvent> = flow {
        clearCache(context)
        val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }

        val safeName = fileName.replace(Regex("[^A-Za-z0-9._-]"), "_")
        val finalFile = File(updatesDir, safeName)

        val conn = openFollowingRedirects(downloadUrl)
        var pending: File? = null
        try {
            val partFile = File.createTempFile("apk-", ".part", updatesDir)
            pending = partFile
            val code = conn.responseCode
            if (code !in 200..299) {
                throw IOException("Download failed with HTTP $code")
            }

            val totalBytes = conn.contentLengthLong.takeIf { it > 0L } ?: expectedSizeBytes
            emit(DownloadEvent.Progress(0L, totalBytes))

            conn.inputStream.use { input ->
                FileOutputStream(partFile).use { output ->
                    val buffer = ByteArray(16 * 1024)
                    var downloaded = 0L
                    var lastEmitMs = 0L

                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val read = input.read(buffer)
                        if (read == -1) break
                        output.write(buffer, 0, read)
                        downloaded += read

                        val now = System.currentTimeMillis()
                        if (now - lastEmitMs >= 50L || downloaded == totalBytes) {
                            emit(DownloadEvent.Progress(downloaded, totalBytes))
                            lastEmitMs = now
                        }
                    }
                    output.flush()
                }
            }

            currentCoroutineContext().ensureActive()
            val size = partFile.length()
            if (size <= 0L) throw IOException("Downloaded APK is empty")
            if ((totalBytes > 0L && size != totalBytes) || (expectedSizeBytes > 0L && size != expectedSizeBytes)) {
                throw IOException("Downloaded APK size does not match the release")
            }
            if (!partFile.renameTo(finalFile)) {
                throw IOException("Failed to finalize downloaded APK")
            }
            emit(DownloadEvent.Completed(finalFile))
        } catch (t: Throwable) {
            pending?.delete()
            throw t
        } finally {
            conn.disconnect()
        }
    }.flowOn(Dispatchers.IO)

    private fun openFollowingRedirects(startUrl: String, maxRedirects: Int = 5): HttpURLConnection {
        var currentUrl = startUrl
        repeat(maxRedirects) {
            val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                requestMethod = "GET"
                setRequestProperty("User-Agent", "ByteMonitor-Android-App")
                connectTimeout = 15_000
                readTimeout = 30_000
            }
            val location = try {
                when (conn.responseCode) {
                    301, 302, 303, 307, 308 -> conn.getHeaderField("Location")
                    else -> return conn
                }
            } catch (failure: Throwable) {
                conn.disconnect()
                throw failure
            }
            conn.disconnect()
            if (location.isNullOrBlank()) throw IOException("Redirect without Location header")
            currentUrl = URL(URL(currentUrl), location).toString()
        }
        throw IOException("Too many redirects while downloading APK")
    }
}
