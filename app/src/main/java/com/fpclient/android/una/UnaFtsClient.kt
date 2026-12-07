package com.fpclient.android.una

/** What [UnaFtsClient] needs from the Bluetooth link; [UnaBleLink] in the app, a fake in tests. */
interface UnaFtsTransport {
    /** The Version characteristic: 4 = classic protocol, 5 or more = UNA's fast-transfer extensions. */
    val protocolVersion: Int

    suspend fun send(request: ByteArray)

    /** The next Raw Transfer notification, or null after [timeoutMs] without one. */
    suspend fun receive(timeoutMs: Long): ByteArray?

    /** Drops notifications left over from an earlier command. */
    fun drain()

    fun close() {}
}

class UnaFtsException(message: String) : Exception(message)

/** Read-only file operations on a UNA Watch (LISTDIR, READ, DIGEST) over [UnaFtsTransport]. */
class UnaFtsClient(private val transport: UnaFtsTransport, private val timeoutMs: Long = 8_000) {

    private suspend fun next(what: String): ByteArray =
        transport.receive(timeoutMs) ?: throw UnaFtsException("The watch stopped answering ($what)")

    /** The entries of [path], or null when the directory does not exist. */
    suspend fun listDir(path: String): List<UnaFts.Entry>? {
        transport.drain()
        transport.send(UnaFts.listDir(path))
        val entries = mutableListOf<UnaFts.Entry>()
        while (true) {
            val entry = UnaFts.parseEntry(next("listing $path")) ?: continue
            when (entry.status) {
                UnaFts.STATUS_OK -> Unit
                UnaFts.STATUS_NO_FILE -> return null
                else -> throw UnaFtsException("The watch could not list $path (status ${entry.status})")
            }
            if (entry.isTerminator) return entries
            entries += entry
        }
    }

    /** The whole file at [path]. */
    suspend fun read(path: String): ByteArray {
        transport.drain()
        val windowed = transport.protocolVersion >= 5
        val window = if (windowed) UnaFts.READ_WINDOW else UnaFts.READ_WINDOW / 16
        val assembler = UnaReadAssembler()
        transport.send(UnaFts.read(path, 0, window))
        var windowEnd = window
        var stalls = 0
        while (!assembler.isComplete) {
            val bytes = transport.receive(if (windowed) 1_500 else timeoutMs)
            if (bytes == null) {
                // A dropped notification (or a version-4 watch that sent one packet): ask again
                // from the first missing byte.
                if (++stalls > 5) throw UnaFtsException("The watch stopped sending $path")
                transport.send(UnaFts.readPacing(assembler.contiguousEnd, window))
                windowEnd = assembler.contiguousEnd + window
                continue
            }
            val chunk = UnaFts.parseReadData(bytes) ?: continue
            if (chunk.status == UnaFts.STATUS_NO_FILE) throw UnaFtsException("$path is no longer on the watch")
            if (chunk.status != UnaFts.STATUS_OK) throw UnaFtsException("The watch could not read $path (status ${chunk.status})")
            stalls = 0
            assembler.add(chunk)
            if (assembler.isComplete) break
            // Classic: one packet per request. Windowed: the next window once this one is in.
            if (!windowed || assembler.contiguousEnd >= minOf(windowEnd, assembler.total)) {
                transport.send(UnaFts.readPacing(assembler.contiguousEnd, window))
                windowEnd = assembler.contiguousEnd + window
            }
        }
        return assembler.bytes()
    }

    /** CRC-32 and size of the file as the watch has it, or null on a version-4 watch. */
    suspend fun digest(path: String): UnaFts.Digest? {
        if (transport.protocolVersion < 5) return null
        transport.drain()
        transport.send(UnaFts.digest(path))
        while (true) {
            val digest = UnaFts.parseDigest(next("checking $path")) ?: continue
            if (digest.status != UnaFts.STATUS_OK) throw UnaFtsException("The watch could not check $path (status ${digest.status})")
            return digest
        }
    }
}
