package com.godbeast.datamonitor.data.history

import java.io.ByteArrayOutputStream

/**
 * Packs one app's whole day into a single BLOB: a stream of
 * `hour, cellularRx, cellularTx, wifiRx, wifiTx` with the four counters written as
 * variable-length integers. An hour that moved no data costs zero bytes.
 */
internal object HourBlob {

    /** hour → [cellularRx, cellularTx, wifiRx, wifiTx] */
    fun decode(blob: ByteArray): MutableMap<Int, LongArray> {
        val out = HashMap<Int, LongArray>()
        val pos = intArrayOf(0)
        while (pos[0] < blob.size) {
            val hour = blob[pos[0]++].toInt() and 0xFF
            if (hour > 23) break
            out[hour] = longArrayOf(
                readVarint(blob, pos),
                readVarint(blob, pos),
                readVarint(blob, pos),
                readVarint(blob, pos)
            )
        }
        return out
    }

    fun encode(hours: Map<Int, LongArray>): ByteArray {
        val out = ByteArrayOutputStream(hours.size * 14)
        hours.keys.sorted().forEach { hour ->
            val v = hours.getValue(hour)
            out.write(hour)
            writeVarint(out, v.getOrElse(0) { 0 })
            writeVarint(out, v.getOrElse(1) { 0 })
            writeVarint(out, v.getOrElse(2) { 0 })
            writeVarint(out, v.getOrElse(3) { 0 })
        }
        return out.toByteArray()
    }

    private fun writeVarint(out: ByteArrayOutputStream, value: Long) {
        var v = if (value < 0) 0 else value
        while (v >= 0x80) {
            out.write(((v and 0x7F) or 0x80).toInt())
            v = v ushr 7
        }
        out.write(v.toInt())
    }

    private fun readVarint(blob: ByteArray, pos: IntArray): Long {
        var result = 0L
        var shift = 0
        while (pos[0] < blob.size) {
            val b = blob[pos[0]++].toInt() and 0xFF
            result = result or ((b and 0x7F).toLong() shl shift)
            if (b and 0x80 == 0) break
            shift += 7
        }
        return result
    }
}
