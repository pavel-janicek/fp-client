package com.fpclient.android.una

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID

/**
 * Wire format of UNA Watch's Bluetooth File Transfer Service (PLAN "UNA Watch import over
 * Bluetooth"): Adafruit's CircuitPython BLE File Transfer protocol (version 4) plus UNA's
 * version-5 extensions (windowed reads, DIGEST). Source: una-sdk `Docs/BLE-File-Transfer-Service.md`.
 *
 * Only what a read-only import needs is here: LISTDIR, READ/READ_PACING and DIGEST. FP Client
 * never writes, moves or deletes anything on the watch.
 */
object UnaFts {
    val SERVICE: UUID = UUID.fromString("0000FEBB-0000-1000-8000-00805F9B34FB")
    val VERSION: UUID = UUID.fromString("ADAF0001-4669-6C65-5472-616E73666572")
    val RAW_TRANSFER: UUID = UUID.fromString("ADAF0002-4669-6C65-5472-616E73666572")
    val CCCD: UUID = UUID.fromString("00002902-0000-1000-8000-00805F9B34FB")

    const val READ: Byte = 0x10
    const val READ_DATA: Byte = 0x11
    const val READ_PACING: Byte = 0x12
    const val LISTDIR: Byte = 0x50
    const val LISTDIR_ENTRY: Byte = 0x51
    const val DIGEST: Byte = 0x70
    const val DIGEST_STATUS: Byte = 0x71

    const val STATUS_OK = 0x01
    const val STATUS_NO_FILE = 0x03

    /** The window a version-5 watch fills with a burst of notifications ("Recommended window: 4096 bytes"). */
    const val READ_WINDOW = 4096

    private fun buffer(size: Int): ByteBuffer = ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN)

    fun listDir(path: String): ByteArray {
        val p = path.toByteArray(Charsets.UTF_8)
        return buffer(4 + p.size).put(LISTDIR).put(0).putShort(p.size.toShort()).put(p).array()
    }

    fun read(path: String, offset: Int, size: Int): ByteArray {
        val p = path.toByteArray(Charsets.UTF_8)
        return buffer(12 + p.size).put(READ).put(0).putShort(p.size.toShort()).putInt(offset).putInt(size).put(p).array()
    }

    fun readPacing(offset: Int, size: Int): ByteArray =
        buffer(12).put(READ_PACING).put(STATUS_OK.toByte()).putShort(0).putInt(offset).putInt(size).array()

    fun digest(path: String): ByteArray {
        val p = path.toByteArray(Charsets.UTF_8)
        return buffer(4 + p.size).put(DIGEST).put(0).putShort(p.size.toShort()).put(p).array()
    }

    /** One LISTDIR answer; the terminating one has [name] empty and [entryNumber] == [totalEntries]. */
    data class Entry(
        val status: Int,
        val entryNumber: Int,
        val totalEntries: Int,
        val isDirectory: Boolean,
        val modifiedEpochMs: Long,
        val size: Long,
        val name: String,
    ) {
        val isTerminator: Boolean get() = name.isEmpty() && entryNumber >= totalEntries
    }

    fun parseEntry(bytes: ByteArray): Entry? {
        if (bytes.size < 2 || bytes[0] != LISTDIR_ENTRY) return null
        val status = bytes[1].toInt() and 0xFF
        if (bytes.size < 28) return Entry(status, 0, 0, false, 0, 0, "")
        val b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val nameLength = b.getShort(2).toInt() and 0xFFFF
        val name = String(bytes, 28, minOf(nameLength, bytes.size - 28), Charsets.UTF_8)
        return Entry(
            status = status,
            entryNumber = b.getInt(4),
            totalEntries = b.getInt(8),
            isDirectory = (b.getInt(12) and 1) != 0,
            modifiedEpochMs = b.getLong(16) / 1_000_000,
            size = b.getInt(24).toLong() and 0xFFFFFFFFL,
            name = name,
        )
    }

    /** One READ_DATA notification; [data] holds only the bytes actually delivered. */
    class ReadData(val status: Int, val chunkOffset: Int, val totalLength: Int, val data: ByteArray)

    fun parseReadData(bytes: ByteArray): ReadData? {
        if (bytes.size < 2 || bytes[0] != READ_DATA) return null
        val status = bytes[1].toInt() and 0xFF
        if (bytes.size < 16) return ReadData(status, 0, 0, ByteArray(0))
        val b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        // Never trust chunkLength beyond what the notification carried.
        val length = minOf(b.getInt(12), bytes.size - 16).coerceAtLeast(0)
        return ReadData(status, b.getInt(4), b.getInt(8), bytes.copyOfRange(16, 16 + length))
    }

    class Digest(val status: Int, val size: Long, val crc32: Long)

    fun parseDigest(bytes: ByteArray): Digest? {
        if (bytes.size < 2 || bytes[0] != DIGEST_STATUS) return null
        val status = bytes[1].toInt() and 0xFF
        if (bytes.size < 12) return Digest(status, 0, 0)
        val b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        return Digest(status, b.getInt(4).toLong() and 0xFFFFFFFFL, b.getInt(8).toLong() and 0xFFFFFFFFL)
    }
}

/**
 * Reassembles a file from READ_DATA chunks by offset (a version-5 burst may arrive out of order
 * or with a gap). [contiguousEnd] is the first byte not yet received: where the next READ_PACING
 * has to ask from, so a dropped notification is re-requested rather than skipped.
 */
class UnaReadAssembler {
    var total: Int = -1
        private set
    private var buffer = ByteArray(0)
    private val have = sortedMapOf<Int, Int>() // start -> end (exclusive), merged ranges
    var contiguousEnd: Int = 0
        private set

    val isComplete: Boolean get() = total >= 0 && contiguousEnd >= total

    fun add(chunk: UnaFts.ReadData) {
        if (total < 0) {
            total = chunk.totalLength.coerceAtLeast(0)
            buffer = ByteArray(total)
        }
        val start = chunk.chunkOffset
        val end = minOf(start + chunk.data.size, total)
        if (start < 0 || start >= end) return
        System.arraycopy(chunk.data, 0, buffer, start, end - start)
        have[start] = maxOf(have[start] ?: 0, end)
        var reach = 0
        for ((s, e) in have) {
            if (s > reach) break
            if (e > reach) reach = e
        }
        contiguousEnd = reach
    }

    fun bytes(): ByteArray = buffer.copyOf(maxOf(total, 0))
}
