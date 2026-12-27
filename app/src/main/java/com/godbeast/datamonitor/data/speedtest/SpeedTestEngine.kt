package com.godbeast.datamonitor.data.speedtest

import com.godbeast.datamonitor.utils.SizeFormatter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okio.BufferedSink
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs
import kotlin.random.Random

/**
 * Multi-stream internet speed test engine using Cloudflare's global Anycast edge
 * endpoints (speed.cloudflare.com).
 *
 * Phases:
 * 1. Latency & Jitter (12 sequential probes, discarding 2 warm-up RTTs)
 * 2. Download (4 parallel uncached binary streams over 10s, 1.5s TCP slow-start warm-up discard)
 * 3. Upload (3 parallel streaming POST requests over 10s with incompressible random payload)
 */
class SpeedTestEngine internal constructor(
    private val baseUrl: String,
    private val downloadDurationMs: Long = DOWNLOAD_DURATION_MS,
    private val uploadDurationMs: Long = UPLOAD_DURATION_MS,
) {
    constructor() : this(BASE_URL)

    interface Listener {
        fun onPhaseChanged(phase: SpeedTestPhase, progress: Float)
        fun onLatencyResult(latencyMs: Double, jitterMs: Double)
        fun onDownloadSample(
            currentMBps: Double,
            peakMBps: Double,
            averageMBps: Double,
            phaseFraction: Float,
            overallProgress: Float,
        )
        fun onDownloadComplete(finalMBps: Double, peakMBps: Double)
        fun onUploadSample(
            currentMBps: Double,
            peakMBps: Double,
            averageMBps: Double,
            phaseFraction: Float,
            overallProgress: Float,
        )
        fun onUploadComplete(finalMBps: Double, peakMBps: Double)
    }

    suspend fun runFullTest(listener: Listener): SpeedTestTransfer = withContext(Dispatchers.IO) {
        val downloaded = AtomicLong()
        val uploaded = AtomicLong()
        // 1. Measure Latency & Jitter
        listener.onPhaseChanged(SpeedTestPhase.LATENCY, 0.03f)
        val (latencyMs, jitterMs) = measureLatencyAndJitter { frac ->
            listener.onPhaseChanged(SpeedTestPhase.LATENCY, 0.03f + frac * 0.14f)
        }
        listener.onLatencyResult(latencyMs, jitterMs)
        ensureActive()

        // 2. Measure Download Speed (4 parallel streams, 10s)
        listener.onPhaseChanged(SpeedTestPhase.DOWNLOAD, 0.18f)
        ensureActive()
        val (finalDownMBps, peakDownMBps) = measureDownload(downloaded) { current, peak, avg, frac ->
            listener.onDownloadSample(current, peak, avg, frac, 0.18f + frac * 0.42f)
        }
        listener.onDownloadComplete(finalDownMBps, peakDownMBps)
        ensureActive()

        // 3. Measure Upload Speed (3 parallel streams, 10s)
        listener.onPhaseChanged(SpeedTestPhase.UPLOAD, 0.61f)
        ensureActive()
        val (finalUpMBps, peakUpMBps) = measureUpload(uploaded) { current, peak, avg, frac ->
            listener.onUploadSample(current, peak, avg, frac, 0.61f + frac * 0.39f)
        }
        listener.onUploadComplete(finalUpMBps, peakUpMBps)

        // Each phase's coroutineScope has joined all workers, including in-flight reads and writes.
        SpeedTestTransfer(downloaded.get(), uploaded.get())
    }

    private suspend fun measureLatencyAndJitter(
        onProgress: (Float) -> Unit,
    ): Pair<Double, Double> = coroutineScope {
        val totalProbes = 12
        val warmupCount = 2
        val samplesMs = ArrayList<Double>(totalProbes - warmupCount)
        val buffer = ByteArray(1024)

        for (i in 0 until totalProbes) {
            if (!isActive) throw CancellationException()
            val startNs = System.nanoTime()
            try {
                withConnection(
                    urlString = "$baseUrl/__down?bytes=0&r=${System.nanoTime()}",
                    probe = true,
                ) { input -> while (input.read(buffer) != -1) ensureActive() }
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
        totalBytes: AtomicLong,
        onSample: (currentMBps: Double, peakMBps: Double, averageMBps: Double, phaseFraction: Float) -> Unit,
    ): Pair<Double, Double> = coroutineScope {
        val testStartNs = System.nanoTime()
        val durationMs = downloadDurationMs

        val workerJobs = mutableListOf<Job>()
        repeat(DOWNLOAD_STREAMS) { streamIndex ->
            workerJobs += launch(Dispatchers.IO) {
                if (streamIndex > 0) delay(streamIndex * 150L)
                val buffer = ByteArray(32 * 1024)
                while (isActive && elapsedMs(testStartNs) < durationMs) {
                    try {
                        withConnection(
                            urlString = "$baseUrl/__down?bytes=$DOWNLOAD_CHUNK_BYTES&s=$streamIndex&t=${System.nanoTime()}",
                        ) { stream ->
                            while (isActive && elapsedMs(testStartNs) < durationMs) {
                                val read = stream.read(buffer)
                                if (read <= 0) break
                                totalBytes.addAndGet(read.toLong())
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
        totalBytes: AtomicLong,
        onSample: (currentMBps: Double, peakMBps: Double, averageMBps: Double, phaseFraction: Float) -> Unit,
    ): Pair<Double, Double> = coroutineScope {
        val payloadBlock = ByteArray(32 * 1024).also { Random.nextBytes(it) }
        val testStartNs = System.nanoTime()
        val durationMs = uploadDurationMs

        val workerJobs = mutableListOf<Job>()
        repeat(UPLOAD_STREAMS) { streamIndex ->
            workerJobs += launch(Dispatchers.IO) {
                if (streamIndex > 0) delay(streamIndex * 180L)
                val responseBuffer = ByteArray(1024)
                val payload = object : RequestBody() {
                    override fun contentType() = "application/octet-stream".toMediaType()
                    override fun contentLength() = UPLOAD_CHUNK_BYTES.toLong()
                    override fun isOneShot() = true

                    override fun writeTo(sink: BufferedSink) {
                        var remaining = UPLOAD_CHUNK_BYTES
                        while (remaining > 0 && isActive && elapsedMs(testStartNs) < durationMs) {
                            val count = minOf(remaining, payloadBlock.size)
                            sink.write(payloadBlock, 0, count)
                            remaining -= count
                            totalBytes.addAndGet(count.toLong())
                        }
                        sink.flush()
                    }
                }
                while (isActive && elapsedMs(testStartNs) < durationMs) {
                    try {
                        withConnection(
                            urlString = "$baseUrl/__up?s=$streamIndex&t=${System.nanoTime()}",
                            body = payload,
                        ) { input -> while (input.read(responseBuffer) != -1) ensureActive() }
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
     * so brief TCP ACK stalls never emit 0.00 MB/s sawtooth dropouts.
     */
    private suspend fun sampleSmoothedThroughput(
        testStartNs: Long,
        durationMs: Long,
        warmupMs: Long,
        totalBytes: AtomicLong,
        onSample: (smoothedMBps: Double, peakMBps: Double, averageMBps: Double, phaseFraction: Float) -> Unit,
    ): Pair<Double, Double> = coroutineScope {
        val windowHistory = ArrayDeque<Pair<Long, Long>>() // (timeNs, cumulativeBytes)
        windowHistory.addLast(testStartNs to 0L)
        var emaMBps: Double? = null
        var warmupBytes = -1L
        var warmupTimeNs = -1L
        var peakMBps = 0.0
        var lastAvgMBps = 0.0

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
            val rawWindowMBps = bytesToMBps((currentBytes - oldestBytes).coerceAtLeast(0L), windowSec)

            val smoothedMBps = when (val prev = emaMBps) {
                null -> rawWindowMBps
                else -> (EMA_ALPHA * rawWindowMBps) + ((1.0 - EMA_ALPHA) * prev)
            }
            emaMBps = smoothedMBps

            if (elapsedTotalMs >= warmupMs && warmupBytes < 0L) {
                warmupBytes = currentBytes
                warmupTimeNs = nowNs
            }

            val avgMBps = if (warmupBytes >= 0L && nowNs > warmupTimeNs) {
                val measuredSec = ((nowNs - warmupTimeNs) / 1_000_000_000.0).coerceAtLeast(0.1)
                bytesToMBps((currentBytes - warmupBytes).coerceAtLeast(0L), measuredSec)
            } else {
                val totalSec = ((nowNs - testStartNs) / 1_000_000_000.0).coerceAtLeast(0.1)
                bytesToMBps(currentBytes, totalSec)
            }

            if (smoothedMBps > peakMBps) peakMBps = smoothedMBps
            lastAvgMBps = avgMBps

            val phaseFrac = (elapsedTotalMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
            onSample(smoothedMBps, peakMBps, avgMBps, phaseFrac)

            if (elapsedTotalMs >= durationMs) break
        }

        lastAvgMBps to peakMBps
    }

    // Runs inside runFullTest's IO context. A cancellation handler must close a blocked
    // socket immediately, before the worker can complete and join its parent.
    private suspend fun withConnection(
        urlString: String,
        probe: Boolean = false,
        body: RequestBody? = null,
        consume: (InputStream) -> Unit,
    ) = suspendCancellableCoroutine<Unit> { continuation ->
        val request = Request.Builder()
            .url(urlString)
            .header("Cache-Control", "no-store, no-cache")
            .header("Accept-Encoding", "identity")
            .header("User-Agent", "ByteMonitor-SpeedTest/2.4")
            .apply {
                if (body != null) post(body)
                if (probe) tag(Probe::class.java, Probe)
            }
            .build()
        val call = client.newCall(request)
        continuation.invokeOnCancellation { call.cancel() }
        continuation.resumeWith(runCatching {
            call.execute().use { response ->
                if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
                consume(response.body.byteStream())
            }
        })
    }

    private object Probe

    private fun elapsedMs(startNs: Long): Long = (System.nanoTime() - startNs) / 1_000_000L

    companion object {
        // Keep full precision for samples, the moving average and the final result.
        internal fun bytesToMBps(bytes: Long, seconds: Double): Double =
            SizeFormatter.megabytes(bytes) / seconds

        private val client by lazy {
            OkHttpClient.Builder()
                .connectTimeout(6, TimeUnit.SECONDS)
                .readTimeout(8, TimeUnit.SECONDS)
                .writeTimeout(8, TimeUnit.SECONDS)
                .retryOnConnectionFailure(false)
                .addInterceptor { chain ->
                    val request = chain.request()
                    if (request.tag(Probe::class.java) == null) chain.proceed(request)
                    else chain.withConnectTimeout(4, TimeUnit.SECONDS)
                        .withReadTimeout(4, TimeUnit.SECONDS)
                        .proceed(request)
                }
                .build()
        }

        private const val BASE_URL = "https://speed.cloudflare.com"
        private const val DOWNLOAD_STREAMS = 4
        private const val UPLOAD_STREAMS = 3
        const val DOWNLOAD_DURATION_MS = 10_000L
        const val UPLOAD_DURATION_MS = 10_000L
        private const val WARMUP_DISCARD_MS = 1_500L
        const val SAMPLE_INTERVAL_MS = 100L
        private const val SMOOTH_WINDOW_MS = 800L
        private const val EMA_ALPHA = 0.35
        private const val DOWNLOAD_CHUNK_BYTES = 25_000_000
        private const val UPLOAD_CHUNK_BYTES = 4_000_000
    }
}
