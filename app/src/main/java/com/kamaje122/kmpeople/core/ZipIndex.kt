package com.kamaje122.kmpeople.core

import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import java.util.zip.Inflater
import java.util.zip.InflaterInputStream

/**
 * 看壓縮檔的目錄，要哪個檔案才讀哪個。平台給的下載檔常常好幾 GB，不能整個解開。
 * 系統的 ZipFile 只收檔案路徑，別的 App 給的檔案沒有路徑，所以自己讀目錄。
 */
class ZipIndex(private val ch: FileChannel) : Closeable {
    class Entry(val name: String, val size: Long, val packed: Long, val method: Int, val at: Long)
    val entries: List<Entry>

    init {
        val total = ch.size(); val tail = read(maxOf(0, total - 65_600), minOf(total, 65_600).toInt()); val base = total - tail.limit()
        val end = (tail.limit() - 22 downTo 0).firstOrNull { tail.getInt(it) == 0x06054b50 } ?: throw IOException("沒有目錄")
        var size = u32(tail, end + 12); var off = u32(tail, end + 16)
        if (size == MAX32 || off == MAX32 || u16(tail, end + 10) == 0xFFFF) {
            // 超過 4 GB 的格式：大小另外寫在前面
            val loc = read(base + end - 20, 20); if (loc.getInt(0) != 0x07064b50) throw IOException("目錄不完整")
            val big = read(loc.getLong(8), 56); if (big.getInt(0) != 0x06064b50) throw IOException("目錄不完整")
            size = big.getLong(40); off = big.getLong(48)
        }
        if (size < 0 || off < 0 || size > 200_000_000L || off + size > total) throw IOException("目錄不完整")
        val d = read(off, size.toInt()); val out = ArrayList<Entry>(); var p = 0
        while (p + 46 <= d.limit() && d.getInt(p) == 0x02014b50) {
            val flags = u16(d, p + 8); val method = u16(d, p + 10); var packed = u32(d, p + 20); var full = u32(d, p + 24); var at = u32(d, p + 42)
            val n = u16(d, p + 28); val x = u16(d, p + 30); val next = p + 46 + n + x + u16(d, p + 32); if (next > d.limit()) throw IOException("目錄不完整")
            val name = String(ByteArray(n).also { b -> for (i in 0 until n) b[i] = d.get(p + 46 + i) }, Charsets.UTF_8)
            var q = p + 46 + n; val stop = q + x
            while (q + 4 <= stop) {
                val len = u16(d, q + 2); if (u16(d, q) == 1) { var v = q + 4; fun big(): Long { if (v + 8 > minOf(stop, q + 4 + len)) throw IOException("目錄不完整"); return d.getLong(v).also { v += 8 } }; if (full == MAX32) full = big(); if (packed == MAX32) packed = big(); if (at == MAX32) at = big() }
                q += 4 + len
            }
            if (flags and 1 == 0 && (method == 0 || method == 8) && !name.endsWith("/")) out += Entry(name, full, packed, method, at)
            p = next
        }
        entries = out
    }

    fun open(e: Entry): InputStream {
        val h = read(e.at, 30); if (h.getInt(0) != 0x04034b50) throw IOException("檔案壞了")
        val raw = Part(e.at + 30 + u16(h, 26) + u16(h, 28), e.packed, e.method == 8)
        if (e.method == 0) return raw
        val inf = Inflater(true)
        return object : InflaterInputStream(raw, inf, 32_768) { override fun close() { super.close(); inf.end() } }
    }

    override fun close() = ch.close()

    /** 檔案中間的一段。解壓縮時最後要多給一個 0，是 Inflater 的規定。 */
    private inner class Part(private var pos: Long, private var left: Long, private var pad: Boolean) : InputStream() {
        override fun read(): Int { val b = ByteArray(1); return if (read(b, 0, 1) < 0) -1 else b[0].toInt() and 0xFF }
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (len == 0) return 0
            if (left <= 0) { if (!pad) return -1; pad = false; b[off] = 0; return 1 }
            val n = ch.read(ByteBuffer.wrap(b, off, minOf(len.toLong(), left).toInt()), pos); if (n <= 0) throw IOException("檔案不完整")
            pos += n; left -= n; return n
        }
    }

    private fun read(at: Long, n: Int): ByteBuffer {
        if (at < 0) throw IOException("檔案不完整")
        val b = ByteBuffer.allocate(n).order(ByteOrder.LITTLE_ENDIAN)
        while (b.hasRemaining()) { val r = ch.read(b, at + b.position()); if (r <= 0) throw IOException("檔案不完整") }
        b.flip(); return b
    }
    private fun u16(b: ByteBuffer, i: Int) = b.getShort(i).toInt() and 0xFFFF
    private fun u32(b: ByteBuffer, i: Int) = b.getInt(i).toLong() and MAX32
    private companion object { const val MAX32 = 0xFFFFFFFFL }
}
