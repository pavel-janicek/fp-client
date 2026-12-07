package com.fpclient.android.una

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * The UNA File Transfer wire format and the read-only client, against a fake watch that answers
 * as `Docs/BLE-File-Transfer-Service.md` describes (classic version 4 and windowed version 5).
 */
class UnaFtsClientTest {

    private fun le(size: Int) = ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN)

    private fun entry(name: String, number: Int, total: Int, dir: Boolean = false, size: Int = 0, mtimeMs: Long = 0, status: Int = 1): ByteArray {
        val n = name.toByteArray()
        return le(28 + n.size).put(0x51).put(status.toByte()).putShort(n.size.toShort()).putInt(number).putInt(total)
            .putInt(if (dir) 1 else 0).putLong(mtimeMs * 1_000_000).putInt(size).put(n).array()
    }

    private fun readData(offset: Int, total: Int, data: ByteArray, status: Int = 1, claimedLength: Int = data.size) =
        le(16 + data.size).put(0x11).put(status.toByte()).putShort(0).putInt(offset).putInt(total).putInt(claimedLength).put(data).array()

    /** A watch with a file system; answers requests like the firmware would. */
    private class FakeWatch(
        override val protocolVersion: Int,
        val dirs: Map<String, List<ByteArray>>,
        val files: Map<String, ByteArray>,
        val mtu: Int = 64,
        /** Offsets of READ_DATA notifications to drop once (a lost notification). */
        val dropOnce: MutableSet<Int> = mutableSetOf(),
    ) : UnaFtsTransport {
        val queue = ArrayDeque<ByteArray>()
        val sent = mutableListOf<ByteArray>()
        private var readPath: String? = null

        override suspend fun send(request: ByteArray) {
            sent += request
            val b = ByteBuffer.wrap(request).order(ByteOrder.LITTLE_ENDIAN)
            when (request[0]) {
                UnaFts.LISTDIR -> {
                    val path = String(request, 4, b.getShort(2).toInt())
                    val listing = dirs[path]
                    if (listing == null) {
                        queue += ByteBuffer.allocate(28).order(ByteOrder.LITTLE_ENDIAN).put(0x51).put(3).array()
                    } else {
                        queue += listing
                        queue += ByteBuffer.allocate(28).order(ByteOrder.LITTLE_ENDIAN).put(0x51).put(1).putShort(0)
                            .putInt(listing.size).putInt(listing.size).array()
                    }
                }
                UnaFts.READ -> {
                    readPath = String(request, 12, b.getShort(2).toInt())
                    answerRead(b.getInt(4), b.getInt(8))
                }
                UnaFts.READ_PACING -> answerRead(b.getInt(4), b.getInt(8))
                UnaFts.DIGEST -> {
                    val data = files.getValue(String(request, 4, b.getShort(2).toInt()))
                    val crc = java.util.zip.CRC32().apply { update(data) }.value
                    queue += ByteBuffer.allocate(12).order(ByteOrder.LITTLE_ENDIAN).put(0x71).put(1).putShort(0)
                        .putInt(data.size).putInt(crc.toInt()).array()
                }
            }
        }

        private fun answerRead(offset: Int, size: Int) {
            val data = files[readPath] ?: run {
                queue += ByteBuffer.allocate(16).order(ByteOrder.LITTLE_ENDIAN).put(0x11).put(3).array()
                return
            }
            val perPacket = mtu - 3 - 16
            // Version 4 answers one packet per request whatever the size; version 5 fills the window.
            val end = if (protocolVersion >= 5) minOf(offset + size, data.size) else minOf(offset + perPacket, data.size)
            var at = offset
            do {
                val chunk = data.copyOfRange(at, minOf(at + perPacket, end))
                if (!dropOnce.remove(at)) {
                    queue += ByteBuffer.allocate(16 + chunk.size).order(ByteOrder.LITTLE_ENDIAN).put(0x11).put(1).putShort(0)
                        .putInt(at).putInt(data.size).putInt(chunk.size).put(chunk).array()
                }
                at += chunk.size
            } while (at < end)
        }

        override suspend fun receive(timeoutMs: Long): ByteArray? = queue.removeFirstOrNull()
        override fun drain() = queue.clear()
    }

    @Test
    fun `requests are little-endian with the path length in front`() {
        val read = UnaFts.read("/a", 0x0102, 4096)
        assertArrayEquals(byteArrayOf(0x10, 0, 2, 0, 2, 1, 0, 0, 0, 0x10, 0, 0, '/'.code.toByte(), 'a'.code.toByte()), read)
        assertArrayEquals(byteArrayOf(0x50, 0, 2, 0, '/'.code.toByte(), 'x'.code.toByte()), UnaFts.listDir("/x"))
        assertArrayEquals(byteArrayOf(0x12, 1, 0, 0, 8, 0, 0, 0, 0, 0x10, 0, 0), UnaFts.readPacing(8, 4096))
    }

    @Test
    fun `a listing entry carries name, size, flags and time`() {
        val parsed = UnaFts.parseEntry(entry("202607", 0, 2, dir = true, mtimeMs = 1_700_000_000_000))!!
        assertEquals("202607", parsed.name)
        assertTrue(parsed.isDirectory)
        assertEquals(1_700_000_000_000, parsed.modifiedEpochMs)
        val file = UnaFts.parseEntry(entry("a.fit", 1, 2, size = 123456))!!
        assertEquals(123456L, file.size)
    }

    @Test
    fun `chunkLength beyond the notification is not trusted`() {
        val parsed = UnaFts.parseReadData(readData(0, 100, byteArrayOf(1, 2, 3), claimedLength = 50))!!
        assertEquals(3, parsed.data.size)
    }

    @Test
    fun `the assembler joins chunks by offset and reports the first gap`() {
        val assembler = UnaReadAssembler()
        assembler.add(UnaFts.ReadData(1, 4, 8, byteArrayOf(5, 6, 7, 8)))
        assertEquals(0, assembler.contiguousEnd)
        assembler.add(UnaFts.ReadData(1, 0, 8, byteArrayOf(1, 2, 3, 4)))
        assertTrue(assembler.isComplete)
        assertArrayEquals(byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8), assembler.bytes())
    }

    private val fit = ByteArray(1000) { (it * 7).toByte() }

    private fun watch(version: Int, dropOnce: MutableSet<Int> = mutableSetOf()) = FakeWatch(
        protocolVersion = version,
        dirs = mapOf(
            "/Apps" to listOf(entry("Workout", 0, 3, dir = true), entry("Clock", 1, 3, dir = true), entry("readme.txt", 2, 3)),
            "/Apps/Workout/Activity" to listOf(entry("202607", 0, 2, dir = true), entry("loose.fit", 1, 2, size = 10, mtimeMs = 5)),
            "/Apps/Workout/Activity/202607" to listOf(
                entry("activity_2.fit", 0, 3, size = 1000, mtimeMs = 20),
                entry("activity_1.FIT", 1, 3, size = 1000, mtimeMs = 10),
                entry("notes.json", 2, 3, size = 4),
            ),
        ),
        files = mapOf("/Apps/Workout/Activity/202607/activity_2.fit" to fit),
        dropOnce = dropOnce,
    )

    @Test
    fun `workouts are found in every app's Activity folder, oldest first`() = runTest {
        val found = findUnaWorkouts(UnaFtsClient(watch(5)))
        assertEquals(
            listOf(
                "/Apps/Workout/Activity/loose.fit",
                "/Apps/Workout/Activity/202607/activity_1.FIT",
                "/Apps/Workout/Activity/202607/activity_2.fit",
            ),
            found.map { it.path },
        )
    }

    @Test
    fun `a missing folder lists as null`() = runTest {
        assertNull(UnaFtsClient(watch(5)).listDir("/Apps/Clock/Activity"))
    }

    @Test
    fun `a classic version 4 watch is read packet by packet`() = runTest {
        val w = watch(4)
        assertArrayEquals(fit, UnaFtsClient(w).read("/Apps/Workout/Activity/202607/activity_2.fit"))
        assertNull(UnaFtsClient(w).digest("/Apps/Workout/Activity/202607/activity_2.fit"))
    }

    @Test
    fun `a version 5 watch is read in windows, and a dropped notification is asked for again`() = runTest {
        val w = watch(5, dropOnce = mutableSetOf(45))
        val client = UnaFtsClient(w)
        assertArrayEquals(fit, client.read("/Apps/Workout/Activity/202607/activity_2.fit"))
        val digest = client.digest("/Apps/Workout/Activity/202607/activity_2.fit")!!
        assertEquals(java.util.zip.CRC32().apply { update(fit) }.value, digest.crc32)
        assertEquals(1000L, digest.size)
    }
}
