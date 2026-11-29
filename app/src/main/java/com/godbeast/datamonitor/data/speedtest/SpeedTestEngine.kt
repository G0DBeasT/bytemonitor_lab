package com.godbeast.datamonitor.data.speedtest

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.BufferedInputStream
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.NetworkInterface
import java.net.URL
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.random.Random

/**
 * Pure-JDK multi-stream internet speed test engine using Cloudflare's global Anycast edge
 * endpoints (speed.cloudflare.com). Zero third-party networking dependencies.
 *
 * Phases:
 * 1. Metadata lookup (client IPv4/IPv6, nearest edge city/country/colo, ISP organization)
 * 2. Latency & Jitter (12 sequential probes, discarding 2 warm-up RTTs)
 * 3. Download (4 parallel uncached binary streams over 10s, 1.5s TCP slow-start warm-up discard)
 * 4. Upload (3 parallel streaming POST requests over 10s with incompressible random payload)
 * 5. Packet Loss (20 rapid probes measuring timeout/failure ratio)
 */
class SpeedTestEngine {

    private val json = Json { ignoreUnknownKeys = true }

    interface Listener {
        fun onMetadata(metadata: ConnectionMetadata)
        fun onPhaseChanged(phase: SpeedTestPhase, progress: Float)
        fun onLatencyResult(latencyMs: Double, jitterMs: Double)
        fun onDownloadSample(currentMbps: Double, peakMbps: Double, averageMbps: Double, progress: Float)
        fun onDownloadComplete(finalMbps: Double, peakMbps: Double)
        fun onUploadSample(currentMbps: Double, peakMbps: Double, averageMbps: Double, progress: Float)
        fun onUploadComplete(finalMbps: Double, peakMbps: Double)
        fun onPacketLossProgress(progress: Float)
        fun onPacketLossComplete(lossPercent: Int)
    }

    suspend fun runFullTest(listener: Listener) = withContext(Dispatchers.IO) {
        // 1. Fetch connection metadata (IPv4/IPv6, server colo, ISP)
        listener.onPhaseChanged(SpeedTestPhase.CONNECTING, 0.02f)
        val metadata = fetchConnectionMetadata()
        listener.onMetadata(metadata)

        // 2. Measure Latency & Jitter
        listener.onPhaseChanged(SpeedTestPhase.LATENCY, 0.05f)
        val (latencyMs, jitterMs) = measureLatencyAndJitter { frac ->
            listener.onPhaseChanged(SpeedTestPhase.LATENCY, 0.05f + frac * 0.12f)
        }
        listener.onLatencyResult(latencyMs, jitterMs)

        // 3. Measure Download Speed (4 parallel streams, 10s)
        listener.onPhaseChanged(SpeedTestPhase.DOWNLOAD, 0.18f)
        val (finalDownMbps, peakDownMbps) = measureDownload { current, peak, avg, frac ->
            listener.onDownloadSample(current, peak, avg, 0.18f + frac * 0.37f)
        }
        listener.onDownloadComplete(finalDownMbps, peakDownMbps)

        // 4. Measure Upload Speed (3 parallel streams, 10s)
        listener.onPhaseChanged(SpeedTestPhase.UPLOAD, 0.56f)
        val (finalUpMbps, peakUpMbps) = measureUpload { current, peak, avg, frac ->
            listener.onUploadSample(current, peak, avg, 0.56f + frac * 0.30f)
        }
        listener.onUploadComplete(finalUpMbps, peakUpMbps)

        // 5. Measure Packet Loss (20 rapid probes)
        listener.onPhaseChanged(SpeedTestPhase.PACKET_LOSS, 0.87f)
        val lossPercent = measurePacketLoss { frac ->
            listener.onPacketLossProgress(0.87f + frac * 0.13f)
        }
        listener.onPacketLossComplete(lossPercent)
    }

    private suspend fun fetchConnectionMetadata(): ConnectionMetadata {
        var ipv4: String? = null
        var ipv6: String? = null
        var serverLabel: String? = null
        var providerLabel: String? = null

        try {
            withConnection(
                urlString = "$BASE_URL/meta",
                connectTimeoutMs = 5_000,
                readTimeoutMs = 5_000,
            ) { conn ->
                if (conn.responseCode in 200..299) {
                    val body = conn.inputStream.bufferedReader().use { it.readText() }
                    val obj = json.parseToJsonElement(body).jsonObject
                    val clientIp = obj["clientIp"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }
                    if (clientIp != null) {
                        if (clientIp.contains(':')) ipv6 = clientIp else ipv4 = clientIp
                    }
                    val city = obj["city"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }
                    val country = obj["country"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }
                    val colo = obj["colo"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }
                    serverLabel = buildString {
                        if (city != null) append(city)
                        if (country != null) {
                            if (isNotEmpty()) append(", ")
                            append(country)
                        }
                        if (colo != null) {
                            if (isNotEmpty()) append(" ")
                            append("($colo)")
                        }
                    }.takeIf { it.isNotBlank() }

                    providerLabel = obj["asOrganization"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            // Fallback to local interface inspection if metadata endpoint is unreachable
        }

        // Fill in any missing IP family from local non-loopback network interfaces if available
        if (ipv4 == null || ipv6 == null) {
            runCatching {
                val interfaces = NetworkInterface.getNetworkInterfaces()
                while (interfaces != null && interfaces.hasMoreElements()) {
                    val iface = interfaces.nextElement()
                    if (!iface.isUp || iface.isLoopback) continue
                    val addrs = iface.inetAddresses
                    while (addrs.hasMoreElements()) {
                        val addr = addrs.nextElement()
                        if (addr.isLoopbackAddress || addr.isLinkLocalAddress) continue
                        if (addr is Inet4Address && ipv4 == null && !addr.isSiteLocalAddress) {
                            ipv4 = addr.hostAddress
                        } else if (addr is Inet6Address && ipv6 == null && !addr.isSiteLocalAddress) {
                            ipv6 = addr.hostAddress?.substringBefore('%')
                        }
                    }
                }
            }
        }

        return ConnectionMetadata(
            ipv4 = ipv4,
            ipv6 = ipv6,
            serverLabel = serverLabel,
            providerLabel = providerLabel,
        )
    }

    private suspend fun measureLatencyAndJitter(
        onProgress: (Float) -> Unit,
    ): Pair<Double, Double> = coroutineScope {
        val totalProbes = 12
        val warmupCount = 2
        val samplesMs = mutableListOf<Double>()

        for (i in 0 until totalProbes) {
            if (!isActive) throw CancellationException()
            val startNs = System.nanoTime()
            try {
                withConnection(
                    urlString = "$BASE_URL/__down?bytes=0&r=${System.nanoTime()}",
                    connectTimeoutMs = 4_000,
                    readTimeoutMs = 4_000,
                ) { conn ->
                    conn.inputStream.use { it.readBytes() }
                }
                val elapsedMs = (System.nanoTime() - startNs) / 1_000_000.0
                if (i >= warmupCount) {
                    samplesMs.add(elapsedMs)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                // Skip failed individual probe during latency measurement
            }
            onProgress((i + 1).toFloat() / totalProbes.toFloat())
            delay(40L)
        }

        if (samplesMs.isEmpty()) {
            throw IllegalStateException("Unable to reach speed test server. Check your internet connection.")
        }

        val sorted = samplesMs.sorted()
        val medianLatency = if (sorted.size % 2 == 1) {
            sorted[sorted.size / 2]
        } else {
            (sorted[sorted.size / 2 - 1] + sorted[sorted.size / 2]) / 2.0
        }

        val jitter = if (samplesMs.size >= 2) {
            var diffSum = 0.0
            for (idx in 1 until samplesMs.size) {
                diffSum += abs(samplesMs[idx] - samplesMs[idx - 1])
            }
            diffSum / (samplesMs.size - 1)
        } else {
            0.0
        }

        medianLatency to jitter
    }

    private suspend fun measureDownload(
        onSample: (currentMbps: Double, peakMbps: Double, averageMbps: Double, fraction: Float) -> Unit,
    ): Pair<Double, Double> = coroutineScope {
        val totalBytes = AtomicLong(0L)
        val testStartNs = System.nanoTime()
        val durationMs = DOWNLOAD_DURATION_MS
        val warmupMs = WARMUP_DISCARD_MS

        val workerJobs = mutableListOf<Job>()
        repeat(DOWNLOAD_STREAMS) { streamIndex ->
            workerJobs += launch(Dispatchers.IO) {
                if (streamIndex > 0) delay(streamIndex * 150L)
                val buffer = ByteArray(32 * 1024)
                while (isActive && elapsedMs(testStartNs) < durationMs) {
                    try {
                        withConnection(
                            urlString = "$BASE_URL/__down?bytes=$DOWNLOAD_CHUNK_BYTES&s=$streamIndex&t=${System.nanoTime()}",
                            connectTimeoutMs = 6_000,
                            readTimeoutMs = 8_000,
                        ) { conn ->
                            val input = BufferedInputStream(conn.inputStream, buffer.size)
                            input.use { stream ->
                                while (isActive && elapsedMs(testStartNs) < durationMs) {
                                    val read = stream.read(buffer)
                                    if (read <= 0) break
                                    totalBytes.addAndGet(read.toLong())
                                }
                            }
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Throwable) {
                        if (isActive && elapsedMs(testStartNs) < durationMs) delay(150L)
                    }
                }
            }
        }

        var prevBytes = 0L
        var prevTimeNs = testStartNs
        var warmupBytes = -1L
        var warmupTimeNs = -1L
        var peakMbps = 0.0
        var lastAvgMbps = 0.0

        while (isActive) {
            delay(SAMPLE_INTERVAL_MS)
            val nowNs = System.nanoTime()
            val elapsedTotalMs = (nowNs - testStartNs) / 1_000_000L
            val currentBytes = totalBytes.get()

            val intervalSec = ((nowNs - prevTimeNs) / 1_000_000_000.0).coerceAtLeast(0.05)
            val intervalBytes = (currentBytes - prevBytes).coerceAtLeast(0L)
            val instantMbps = bytesToMbps(intervalBytes, intervalSec)

            prevBytes = currentBytes
            prevTimeNs = nowNs

            if (elapsedTotalMs >= warmupMs && warmupBytes < 0L) {
                warmupBytes = currentBytes
                warmupTimeNs = nowNs
            }

            val avgMbps = if (warmupBytes >= 0L && nowNs > warmupTimeNs) {
                val measuredSec = ((nowNs - warmupTimeNs) / 1_000_000_000.0).coerceAtLeast(0.1)
                bytesToMbps((currentBytes - warmupBytes).coerceAtLeast(0L), measuredSec)
            } else {
                val totalSec = ((nowNs - testStartNs) / 1_000_000_000.0).coerceAtLeast(0.1)
                bytesToMbps(currentBytes, totalSec)
            }

            if (instantMbps > peakMbps) peakMbps = instantMbps
            lastAvgMbps = avgMbps

            val frac = (elapsedTotalMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
            onSample(instantMbps, peakMbps, avgMbps, frac)

            if (elapsedTotalMs >= durationMs) break
        }

        workerJobs.forEach { it.cancel() }
        lastAvgMbps to peakMbps
    }

    private suspend fun measureUpload(
        onSample: (currentMbps: Double, peakMbps: Double, averageMbps: Double, fraction: Float) -> Unit,
    ): Pair<Double, Double> = coroutineScope {
        // Pre-allocate incompressible random payload shared across upload workers
        val payloadBlock = ByteArray(32 * 1024).also { Random.nextBytes(it) }
        val totalBytes = AtomicLong(0L)
        val testStartNs = System.nanoTime()
        val durationMs = UPLOAD_DURATION_MS
        val warmupMs = WARMUP_DISCARD_MS

        val workerJobs = mutableListOf<Job>()
        repeat(UPLOAD_STREAMS) { streamIndex ->
            workerJobs += launch(Dispatchers.IO) {
                if (streamIndex > 0) delay(streamIndex * 180L)
                while (isActive && elapsedMs(testStartNs) < durationMs) {
                    try {
                        withConnection(
                            urlString = "$BASE_URL/__up?s=$streamIndex&t=${System.nanoTime()}",
                            method = "POST",
                            connectTimeoutMs = 6_000,
                            readTimeoutMs = 8_000,
                            configure = {
                                doOutput = true
                                setRequestProperty("Content-Type", "application/octet-stream")
                                setFixedLengthStreamingMode(UPLOAD_CHUNK_BYTES)
                            },
                        ) { conn ->
                            conn.outputStream.use { out ->
                                var remaining = UPLOAD_CHUNK_BYTES
                                while (remaining > 0 && isActive && elapsedMs(testStartNs) < durationMs) {
                                    val toWrite = minOf(remaining, payloadBlock.size)
                                    out.write(payloadBlock, 0, toWrite)
                                    remaining -= toWrite
                                    totalBytes.addAndGet(toWrite.toLong())
                                }
                                out.flush()
                            }
                            // Read small response so keep-alive / server receipt completes cleanly
                            runCatching { conn.inputStream.use { it.readBytes() } }
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Throwable) {
                        if (isActive && elapsedMs(testStartNs) < durationMs) delay(150L)
                    }
                }
            }
        }

        var prevBytes = 0L
        var prevTimeNs = testStartNs
        var warmupBytes = -1L
        var warmupTimeNs = -1L
        var peakMbps = 0.0
        var lastAvgMbps = 0.0

        while (isActive) {
            delay(SAMPLE_INTERVAL_MS)
            val nowNs = System.nanoTime()
            val elapsedTotalMs = (nowNs - testStartNs) / 1_000_000L
            val currentBytes = totalBytes.get()

            val intervalSec = ((nowNs - prevTimeNs) / 1_000_000_000.0).coerceAtLeast(0.05)
            val intervalBytes = (currentBytes - prevBytes).coerceAtLeast(0L)
            val instantMbps = bytesToMbps(intervalBytes, intervalSec)

            prevBytes = currentBytes
            prevTimeNs = nowNs

            if (elapsedTotalMs >= warmupMs && warmupBytes < 0L) {
                warmupBytes = currentBytes
                warmupTimeNs = nowNs
            }

            val avgMbps = if (warmupBytes >= 0L && nowNs > warmupTimeNs) {
                val measuredSec = ((nowNs - warmupTimeNs) / 1_000_000_000.0).coerceAtLeast(0.1)
                bytesToMbps((currentBytes - warmupBytes).coerceAtLeast(0L), measuredSec)
            } else {
                val totalSec = ((nowNs - testStartNs) / 1_000_000_000.0).coerceAtLeast(0.1)
                bytesToMbps(currentBytes, totalSec)
            }

            if (instantMbps > peakMbps) peakMbps = instantMbps
            lastAvgMbps = avgMbps

            val frac = (elapsedTotalMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
            onSample(instantMbps, peakMbps, avgMbps, frac)

            if (elapsedTotalMs >= durationMs) break
        }

        workerJobs.forEach { it.cancel() }
        lastAvgMbps to peakMbps
    }

    private suspend fun measurePacketLoss(
        onProgress: (Float) -> Unit,
    ): Int = coroutineScope {
        val totalProbes = 20
        var failedCount = 0

        for (i in 0 until totalProbes) {
            if (!isActive) throw CancellationException()
            try {
                withConnection(
                    urlString = "$BASE_URL/__down?bytes=0&pl=$i&t=${System.nanoTime()}",
                    connectTimeoutMs = 1_500,
                    readTimeoutMs = 1_500,
                ) { conn ->
                    val code = conn.responseCode
                    if (code !in 200..299) {
                        failedCount++
                    } else {
                        conn.inputStream.use { it.readBytes() }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                failedCount++
            }
            onProgress((i + 1).toFloat() / totalProbes.toFloat())
            delay(50L)
        }

        ((failedCount.toDouble() / totalProbes.toDouble()) * 100.0).roundToInt().coerceIn(0, 100)
    }

    /**
     * Opens an [HttpURLConnection] and registers an immediate [HttpURLConnection.disconnect]
     * callback on the active coroutine's [Job] so cancellation unblocks socket I/O at once.
     */
    private suspend inline fun <T> withConnection(
        urlString: String,
        method: String = "GET",
        connectTimeoutMs: Int,
        readTimeoutMs: Int,
        configure: HttpURLConnection.() -> Unit = {},
        block: (HttpURLConnection) -> T,
    ): T {
        val context = currentCoroutineContext()
        context.ensureActive()
        val conn = openConnection(urlString, method, connectTimeoutMs, readTimeoutMs).apply(configure)
        val cancelHandle = context[Job]?.invokeOnCompletion {
            runCatching { conn.disconnect() }
        }
        return try {
            context.ensureActive()
            block(conn)
        } finally {
            cancelHandle?.dispose()
            runCatching { conn.disconnect() }
        }
    }

    private fun openConnection(
        urlString: String,
        method: String = "GET",
        connectTimeoutMs: Int,
        readTimeoutMs: Int,
    ): HttpURLConnection {
        val conn = URL(urlString).openConnection() as HttpURLConnection
        conn.requestMethod = method
        conn.connectTimeout = connectTimeoutMs
        conn.readTimeout = readTimeoutMs
        conn.useCaches = false
        conn.setRequestProperty("Cache-Control", "no-store, no-cache")
        conn.setRequestProperty("Accept-Encoding", "identity")
        conn.setRequestProperty("User-Agent", "ByteMonitor-SpeedTest/2.4")
        return conn
    }

    private fun elapsedMs(startNs: Long): Long = (System.nanoTime() - startNs) / 1_000_000L

    private fun bytesToMbps(bytes: Long, seconds: Double): Double =
        (bytes.toDouble() * 8.0) / (seconds * 1_000_000.0)

    companion object {
        private const val BASE_URL = "https://speed.cloudflare.com"
        private const val DOWNLOAD_STREAMS = 4
        private const val UPLOAD_STREAMS = 3
        private const val DOWNLOAD_DURATION_MS = 10_000L
        private const val UPLOAD_DURATION_MS = 10_000L
        private const val WARMUP_DISCARD_MS = 1_500L
        private const val SAMPLE_INTERVAL_MS = 250L
        private const val DOWNLOAD_CHUNK_BYTES = 25_000_000
        private const val UPLOAD_CHUNK_BYTES = 4_000_000
    }
}
