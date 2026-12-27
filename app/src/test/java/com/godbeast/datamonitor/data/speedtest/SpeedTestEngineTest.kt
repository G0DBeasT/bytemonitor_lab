package com.godbeast.datamonitor.data.speedtest

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.net.InetAddress
import java.net.ServerSocket

class SpeedTestEngineTest {
    @Test fun cancellationAtFirstPhaseDoesNotStartTransfers() = runBlocking {
        val phases = mutableListOf<Pair<SpeedTestPhase, Float>>()
        val job = launch {
            val owner = coroutineContext[Job]!!
            SpeedTestEngine().runFullTest(listener { phase, progress ->
                phases.add(phase to progress)
                owner.cancel()
            })
        }
        job.join()
        assertTrue(job.isCancelled && job.isCompleted)
        assertEquals(listOf(SpeedTestPhase.LATENCY to 0.03f), phases)
    }

    @Test fun cancellingAfterOneProbeNeverPublishesLatencyOrStartsDownload() = runBlocking {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/__down") { it.use { exchange -> exchange.sendResponseHeaders(200, -1) } }
        server.start()
        try {
            val phases = mutableListOf<SpeedTestPhase>()
            val job = launch {
                val owner = coroutineContext[Job]!!
                SpeedTestEngine("http://127.0.0.1:${server.address.port}").runFullTest(listener { phase, progress ->
                    phases.add(phase)
                    if (progress > 0.03f) owner.cancel()
                })
            }
            withTimeout(5000) { job.join() }
            assertTrue(job.isCancelled)
            assertEquals(listOf(SpeedTestPhase.LATENCY, SpeedTestPhase.LATENCY), phases)
        } finally {
            server.stop(0)
        }
    }

    @Test fun cancellationClosesBlockedProbeBeforeReadTimeout() = runBlocking {
        ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { server ->
            server.soTimeout = 8000
            val job = launch {
                SpeedTestEngine("http://127.0.0.1:${server.localPort}").runFullTest(listener { _, _ -> })
            }
            try {
                withContext(Dispatchers.IO) {
                    server.accept().use { socket ->
                        socket.soTimeout = 2500
                        val reader = socket.getInputStream().bufferedReader()
                        while (!reader.readLine().isNullOrEmpty()) { /* Consume headers and stall. */ }
                        withTimeout(2500) { job.cancelAndJoin() }
                        assertEquals(-1, reader.read())
                    }
                }
            } finally {
                job.cancelAndJoin()
            }
        }
    }

    private fun listener(onPhase: (SpeedTestPhase, Float) -> Unit) = object : SpeedTestEngine.Listener {
        override fun onPhaseChanged(phase: SpeedTestPhase, progress: Float) {
            onPhase(phase, progress)
        }
        override fun onLatencyResult(latencyMs: Double, jitterMs: Double) = error("cancelled")
        override fun onDownloadSample(currentMBps: Double, peakMBps: Double, averageMBps: Double, phaseFraction: Float, overallProgress: Float) = error("cancelled")
        override fun onUploadSample(currentMBps: Double, peakMBps: Double, averageMBps: Double, phaseFraction: Float, overallProgress: Float) = error("cancelled")
        override fun onDownloadComplete(finalMBps: Double, peakMBps: Double) = error("cancelled")
        override fun onUploadComplete(finalMBps: Double, peakMBps: Double) = error("cancelled")
    }
}
