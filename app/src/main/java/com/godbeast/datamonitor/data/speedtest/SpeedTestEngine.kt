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
import java.io.BufferedInputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs
import kotlin.random.Random

/**
 * Pure-JDK multi-stream internet speed test engine using Cloudflare's global Anycast edge
 * endpoints (speed.cloudflare.com).
 *
 * Phases:
 * 1. Latency & Jitter (12 sequential probes, discarding 2 warm-up RTTs)
 * 2. Download (4 parallel uncached binary streams over 10s, 1.5s TCP slow-start warm-up discard)
 * 3. Upload (3 parallel streaming POST requests over 10s with incompressible random payload)
 */
class SpeedTestEngine {

    interface Listener {
        fun onPhaseChanged(phase: SpeedTestPhase, progress: Float)
        fun onLatencyResult(latencyMs: Double, jitterMs: Double)
        fun onDownloadSample(
            currentMbps: Double,
            peakMbps: Double,
            averageMbps: Double,
            phaseFraction: Float,
            overallProgress: Float,
        )
        fun onDownloadComplete(finalMbps: Double, peakMbps: Double)
        fun onUploadSample(
            currentMbps: Double,
            peakMbps: Double,
            averageMbps: Double,
            phaseFraction: Float,
            overallProgress: Float,
        )
        fun onUploadComplete(finalMbps: Double, peakMbps: Double)
    }

    suspend fun runFullTest(listener: Listener) = withContext(Dispatchers.IO) {
        // 1. Measure Latency & Jitter
        listener.onPhaseChanged(SpeedTestPhase.LATENCY, 0.03f)
        val (latencyMs, jitterMs) = measureLatencyAndJitter { frac ->
            listener.onPhaseChanged(SpeedTestPhase.LATENCY, 0.03f + frac * 0.14f)
        }
        listener.onLatencyResult(latencyMs, jitterMs)

        // 2. Measure Download Speed (4 parallel streams, 10s)
        listener.onPhaseChanged(SpeedTestPhase.DOWNLOAD, 0.18f)
        val (finalDownMbps, peakDownMbps) = measureDownload { current, peak, avg, frac ->
            listener.onDownloadSample(current, peak, avg, frac, 0.18f + frac * 0.42f)
        }
        listener.onDownloadComplete(finalDownMbps, peakDownMbps)

        // 3. Measure Upload Speed (3 parallel streams, 10s)
        listener.onPhaseChanged(SpeedTestPhase.UPLOAD, 0.61f)
        val (finalUpMbps, peakUpMbps) = measureUpload { current, peak, avg, frac ->
            listener.onUploadSample(current, peak, avg, frac, 0.61f + frac * 0.39f)
        }
        listener.onUploadComplete(finalUpMbps, peakUpMbps)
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
        onSample: (currentMbps: Double, peakMbps: Double, averageMbps: Double, phaseFraction: Float) -> Unit,
    ): Pair<Double, Double> = coroutineScope {
        val totalBytes = AtomicLong(0L)
        val testStartNs = System.nanoTime()
        val durationMs = DOWNLOAD_DURATION_MS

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

        val result = sampleSmoothedThroughput(
            testStartNs = testStartNs,
            durationMs = durationMs,
            warmupMs = WARMUP_DISCARD_MS,
            totalBytes = totalBytes,
            onSample = onSample,
        )

        workerJobs.forEach { it.cancel() }
        result
    }

    private suspend fun measureUpload(
        onSample: (currentMbps: Double, peakMbps: Double, averageMbps: Double, phaseFraction: Float) -> Unit,
    ): Pair<Double, Double> = coroutineScope {
        val payloadBlock = ByteArray(32 * 1024).also { Random.nextBytes(it) }
        val totalBytes = AtomicLong(0L)
        val testStartNs = System.nanoTime()
        val durationMs = UPLOAD_DURATION_MS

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

        val result = sampleSmoothedThroughput(
            testStartNs = testStartNs,
            durationMs = durationMs,
            warmupMs = WARMUP_DISCARD_MS,
            totalBytes = totalBytes,
            onSample = onSample,
        )

        workerJobs.forEach { it.cancel() }
        result
    }

    /**
     * Samples cumulative bytes at 10 Hz using a rolling 800ms sliding window + EMA smoothing
     * so brief TCP ACK stalls never emit 0.0 Mbps sawtooth dropouts.
     */
    private suspend fun sampleSmoothedThroughput(
        testStartNs: Long,
        durationMs: Long,
        warmupMs: Long,
        totalBytes: AtomicLong,
        onSample: (smoothedMbps: Double, peakMbps: Double, averageMbps: Double, phaseFraction: Float) -> Unit,
    ): Pair<Double, Double> = coroutineScope {
        val windowHistory = ArrayDeque<Pair<Long, Long>>() // (timeNs, cumulativeBytes)
        windowHistory.addLast(testStartNs to 0L)
        var emaMbps: Double? = null
        var warmupBytes = -1L
        var warmupTimeNs = -1L
        var peakMbps = 0.0
        var lastAvgMbps = 0.0

        while (isActive) {
            delay(SAMPLE_INTERVAL_MS)
            val nowNs = System.nanoTime()
            val elapsedTotalMs = (nowNs - testStartNs) / 1_000_000L
            val currentBytes = totalBytes.get()

            windowHistory.addLast(nowNs to currentBytes)
            val windowCutoffNs = nowNs - SMOOTH_WINDOW_MS * 1_000_000L
            while (windowHistory.size > 2 && windowHistory.first().first < windowCutoffNs) {
                windowHistory.removeFirst()
            }

            val (oldestNs, oldestBytes) = windowHistory.first()
            val windowSec = ((nowNs - oldestNs) / 1_000_000_000.0).coerceAtLeast(0.10)
            val rawWindowMbps = bytesToMbps((currentBytes - oldestBytes).coerceAtLeast(0L), windowSec)

            val smoothedMbps = when (val prev = emaMbps) {
                null -> rawWindowMbps
                else -> (EMA_ALPHA * rawWindowMbps) + ((1.0 - EMA_ALPHA) * prev)
            }
            emaMbps = smoothedMbps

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

            if (smoothedMbps > peakMbps) peakMbps = smoothedMbps
            lastAvgMbps = avgMbps

            val phaseFrac = (elapsedTotalMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
            onSample(smoothedMbps, peakMbps, avgMbps, phaseFrac)

            if (elapsedTotalMs >= durationMs) break
        }

        lastAvgMbps to peakMbps
    }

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
        const val SAMPLE_INTERVAL_MS = 100L
        private const val SMOOTH_WINDOW_MS = 800L
        private const val EMA_ALPHA = 0.35
        private const val DOWNLOAD_CHUNK_BYTES = 25_000_000
        private const val UPLOAD_CHUNK_BYTES = 4_000_000
    }
}
