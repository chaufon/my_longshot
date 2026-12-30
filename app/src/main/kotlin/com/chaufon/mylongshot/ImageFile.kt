package com.chaufon.mylongshot

import java.io.BufferedOutputStream
import java.io.Closeable
import java.io.DataOutputStream
import java.io.File
import java.io.OutputStream
import java.io.RandomAccessFile
import java.util.zip.CRC32
import java.util.zip.Deflater
import java.util.zip.DeflaterOutputStream
import java.util.zip.Inflater

/**
 * Keeps finished rows in a temporary file, so the length of a capture isn't limited by memory, and
 * then writes them as one PNG, in either order. Pixels are ints with red in the lowest byte.
 */
class RowStore(private val w: Int, private val temp: File) : RowSink, Closeable {
    private val file = RandomAccessFile(temp, "rw").apply { setLength(0) }
    private val block = ByteArray(BLOCK * w * 3)
    private val packed = ByteArray(block.size + block.size / 100 + 1024)
    private val offsets = ArrayList<Long>()
    private val deflater = Deflater(Deflater.BEST_SPEED)
    private var filled = 0
    var rows = 0
        private set

    override fun row(pixels: IntArray, offset: Int) {
        var o = filled * w * 3
        for (i in offset until offset + w) {
            val p = pixels[i]
            block[o++] = p.toByte()
            block[o++] = (p shr 8).toByte()
            block[o++] = (p shr 16).toByte()
        }
        rows++
        if (++filled == BLOCK) writeBlock()
    }

    private fun writeBlock() {
        deflater.reset()
        deflater.setInput(block, 0, filled * w * 3)
        deflater.finish()
        offsets.add(file.length())
        file.seek(file.length())
        while (!deflater.finished()) file.write(packed, 0, deflater.deflate(packed))
        filled = 0
    }

    fun writePng(out: OutputStream, reversed: Boolean) {
        if (filled > 0) writeBlock()
        val png = PngWriter(out, w, rows)
        val current = ByteArray(w * 3)
        for (n in 0 until rows) {
            load(if (reversed) rows - 1 - n else n, current)
            png.row(current)
        }
        png.finish()
    }

    private var loaded = -1

    private fun load(row: Int, into: ByteArray) {
        val b = row / BLOCK
        if (b != loaded) {
            val end = if (b + 1 < offsets.size) offsets[b + 1] else file.length()
            val bytes = ByteArray((end - offsets[b]).toInt())
            file.seek(offsets[b])
            file.readFully(bytes)
            val inflater = Inflater()
            inflater.setInput(bytes)
            var n = 0
            while (!inflater.finished() && n < block.size) n += inflater.inflate(block, n, block.size - n)
            inflater.end()
            loaded = b
        }
        System.arraycopy(block, row % BLOCK * w * 3, into, 0, into.size)
    }

    override fun close() {
        deflater.end()
        file.close()
        temp.delete()
    }

    private companion object { const val BLOCK = 128 }
}

/** Writes a PNG one row at a time, 3 bytes per pixel. Does not close [out]. */
class PngWriter(out: OutputStream, w: Int, rows: Int) {
    private val stream = DataOutputStream(BufferedOutputStream(out, 1 shl 16))
    private val level = Deflater(3)
    private val data = DeflaterOutputStream(IdatStream(stream), level, 1 shl 16)
    private val line = ByteArray(w * 3 + 1).also { it[0] = 2 } // filter "up": difference from the row above
    private val above = ByteArray(w * 3)

    init {
        stream.writeLong(-0x76afb1b8f2f5e5f6L) // PNG signature
        val header = java.nio.ByteBuffer.allocate(13)
            .putInt(w).putInt(rows).put(8).put(2).put(0).put(0).put(0)
        chunk(stream, "IHDR", header.array(), 13)
    }

    fun row(rgb: ByteArray) {
        for (i in above.indices) line[i + 1] = (rgb[i] - above[i]).toByte()
        data.write(line)
        System.arraycopy(rgb, 0, above, 0, above.size)
    }

    fun finish() {
        data.finish()
        level.end()
        chunk(stream, "IEND", ByteArray(0), 0)
        stream.flush()
    }

    /** Wraps each buffer it receives in one IDAT chunk. */
    private class IdatStream(private val out: DataOutputStream) : OutputStream() {
        override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)
        override fun write(b: ByteArray, off: Int, len: Int) {
            if (len > 0) chunk(out, "IDAT", if (off == 0) b else b.copyOfRange(off, off + len), len)
        }
    }

    private companion object {
        fun chunk(out: DataOutputStream, type: String, data: ByteArray, len: Int) {
            val name = type.toByteArray(Charsets.US_ASCII)
            val crc = CRC32().apply { update(name); update(data, 0, len) }
            out.writeInt(len)
            out.write(name)
            out.write(data, 0, len)
            out.writeInt(crc.value.toInt())
        }
    }
}
