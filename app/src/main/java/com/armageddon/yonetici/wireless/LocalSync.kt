package com.armageddon.yonetici.wireless

import com.armageddon.yonetici.shizuku.SharedPaths
import java.io.DataInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.CodingErrorAction

/**
 * AOSP file sync protocol, limited to LST2/LIS2/RECV. No shell, SEND, delete,
 * arbitrary-service dispatch, or user-provided absolute path.
 * https://android.googlesource.com/platform/packages/modules/adb/+/refs/heads/main/file_sync_protocol.h
 */
internal object LocalSync {
    private const val FILE = 0x8000
    private const val DIR = 0x4000
    private const val MODE_MASK = 0xf000
    private const val MAX_CHUNK = 64 * 1024
    internal data class Entry(val name: String, val directory: Boolean)
    internal data class Stat(val mode: Int, val size: Long)

    fun port(value: String): Int? = value.toIntOrNull()?.takeIf { it in 1024..65535 && it != 5555 }
    fun code(value: String) = value.length == 6 && value.all { it in '0'..'9' }

    fun absolute(user: Int, relative: String): String {
        require(user >= 0 && SharedPaths.valid(relative))
        return "/storage/emulated/$user/$relative"
    }

    private fun inputInt(input: DataInputStream): Int {
        val bytes = ByteArray(4)
        input.readFully(bytes)
        return ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).int
    }
    private fun inputLong(input: DataInputStream): Long {
        val bytes = ByteArray(8)
        input.readFully(bytes)
        return ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).long
    }
    private fun id(input: DataInputStream): String = ByteArray(4).also { input.readFully(it) }.toString(Charsets.US_ASCII)
    private fun discard(input: DataInputStream, count: Int) = input.readFully(ByteArray(count))

    private fun request(out: OutputStream, verb: String, path: String) {
        check(verb in listOf("LST2", "LIS2", "RECV"))
        val bytes = path.toByteArray(Charsets.UTF_8)
        require(bytes.size in 1..1024 && '\u0000' !in path)
        out.write(verb.toByteArray(Charsets.US_ASCII))
        out.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(bytes.size).array())
        out.write(bytes)
        out.flush()
    }

    /** File type is checked from lstat, not from a user supplied name or extension. */
    fun stat(input: InputStream, output: OutputStream, path: String): Stat {
        request(output, "LST2", path)
        val data = DataInputStream(input)
        if (id(data) != "LST2") throw IOException("Unexpected stat response")
        val error = inputInt(data)
        discard(data, 16)
        val mode = inputInt(data)
        discard(data, 12)
        val size = inputLong(data)
        discard(data, 24)
        if (error != 0 || size < 0) throw IOException("File not accessible")
        return Stat(mode and MODE_MASK, size)
    }

    fun verifyPath(input: InputStream, output: OutputStream, user: Int, relative: String, isDirectory: Boolean): Stat {
        absolute(user, relative)
        val components = relative.split('/')
        var path = "/storage/emulated/$user"
        var result: Stat? = null
        components.forEachIndexed { i, part ->
            path += "/$part"
            val found = stat(input, output, path)
            val required = if (i < components.lastIndex || isDirectory) DIR else FILE
            if (found.mode != required) throw IOException("Not an ordinary file or directory")
            result = found
        }
        return result ?: throw IOException("Invalid path")
    }

    fun list(input: InputStream, output: OutputStream, user: Int, relative: String): List<Entry> {
        verifyPath(input, output, user, relative, true)
        request(output, "LIS2", absolute(user, relative))
        val data = DataInputStream(input)
        val entries = mutableListOf<Entry>()
        var visited = 0
        while (true) {
            when (id(data)) {
                "DONE" -> {
                    discard(data, 72)
                    // adbd returns DONE even if opendir failed; dot entries prove it opened the directory.
                    if (visited == 0) throw IOException("Directory was not opened")
                    return entries.distinctBy { it.name }.sortedWith(compareByDescending<Entry> { it.directory }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.name })
                }
                "DNT2" -> {
                    if (++visited > 10000) throw IOException("Directory exceeds preview limit")
                    val error = inputInt(data)
                    discard(data, 16)
                    val mode = inputInt(data) and MODE_MASK
                    discard(data, 44)
                    val length = inputInt(data)
                    if (length !in 1..255) throw IOException("Invalid directory entry")
                    val bytes = ByteArray(length).also { data.readFully(it) }
                    val name = Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                        .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString()
                    if (error == 0 && (mode == DIR || mode == FILE) && name != "." && name != ".." &&
                        name.isNotEmpty() && '/' !in name && '\u0000' !in name) {
                        entries.add(Entry(name, mode == DIR))
                    }
                }
                else -> throw IOException("Unexpected directory response")
            }
        }
    }

    fun copy(input: InputStream, output: OutputStream, user: Int, relative: String, destination: OutputStream, checkCancelled: () -> Unit) {
        val size = verifyPath(input, output, user, relative, false).size
        request(output, "RECV", absolute(user, relative))
        val data = DataInputStream(input)
        var received = 0L
        val buffer = ByteArray(MAX_CHUNK)
        while (true) {
            checkCancelled()
            val kind = id(data)
            val count = inputInt(data)
            when (kind) {
                "DONE" -> {
                    if (count != 0 || received != size) throw IOException("Incomplete or changed file")
                    return
                }
                "DATA" -> {
                    if (count !in 1..MAX_CHUNK || count.toLong() > size - received) throw IOException("Invalid file block")
                    data.readFully(buffer, 0, count)
                    destination.write(buffer, 0, count)
                    received += count
                }
                else -> throw IOException("File transfer failed")
            }
        }
    }
}
