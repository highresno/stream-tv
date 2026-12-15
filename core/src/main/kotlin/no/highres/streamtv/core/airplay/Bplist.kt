package no.highres.streamtv.core.airplay

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer

/**
 * Minimal binary property list (bplist00) writer and reader.
 * Supports: Map<String, Any?>, List, String, Boolean, Int/Long, Double/Float, ByteArray.
 */
object Bplist {
    fun encode(root: Any): ByteArray {
        val objects = ArrayList<Any>()
        val refs = ArrayList<IntArray?>()

        fun flatten(o: Any): Int {
            val idx = objects.size
            objects.add(o)
            refs.add(null)
            when (o) {
                is Map<*, *> -> {
                    val keys = o.keys.map { flatten(it as String) }
                    val values = o.values.map { flatten(it ?: "") }
                    refs[idx] = (keys + values).toIntArray()
                }
                is List<*> -> refs[idx] = o.map { flatten(it ?: "") }.toIntArray()
            }
            return idx
        }
        flatten(root)

        val refSize = if (objects.size < 256) 1 else 2
        val out = ByteArrayOutputStream()
        out.write("bplist00".toByteArray())
        val offsets = LongArray(objects.size)

        fun writeLen(type: Int, len: Int) {
            if (len < 15) out.write(type shl 4 or len) else {
                out.write(type shl 4 or 0xF)
                writeInt(out, len.toLong())
            }
        }
        fun writeRef(r: Int) {
            if (refSize == 1) out.write(r) else { out.write(r shr 8); out.write(r and 0xff) }
        }

        objects.forEachIndexed { i, o ->
            offsets[i] = out.size().toLong()
            when (o) {
                is Boolean -> out.write(if (o) 0x09 else 0x08)
                is Int, is Long -> writeInt(out, (o as Number).toLong())
                is Double, is Float -> {
                    out.write(0x23)
                    out.write(ByteBuffer.allocate(8).putDouble((o as Number).toDouble()).array())
                }
                is ByteArray -> { writeLen(0x4, o.size); out.write(o) }
                is String -> {
                    if (o.all { it.code < 128 }) { writeLen(0x5, o.length); out.write(o.toByteArray(Charsets.US_ASCII)) }
                    else { writeLen(0x6, o.length); out.write(o.toByteArray(Charsets.UTF_16BE)) }
                }
                is Map<*, *> -> { writeLen(0xD, o.size); refs[i]!!.forEach { writeRef(it) } }
                is List<*> -> { writeLen(0xA, o.size); refs[i]!!.forEach { writeRef(it) } }
                else -> error("unsupported plist type ${o::class}")
            }
        }
        val tableOffset = out.size().toLong()
        val offSize = when {
            tableOffset < 0x100 -> 1
            tableOffset < 0x10000 -> 2
            else -> 4
        }
        offsets.forEach { writeSized(out, it, offSize) }
        out.write(ByteArray(6))
        out.write(offSize)
        out.write(refSize)
        writeSized(out, objects.size.toLong(), 8)
        writeSized(out, 0, 8)
        writeSized(out, tableOffset, 8)
        return out.toByteArray()
    }

    private fun writeInt(out: ByteArrayOutputStream, v: Long) {
        when {
            v in 0..0xff -> { out.write(0x10); writeSized(out, v, 1) }
            v in 0..0xffff -> { out.write(0x11); writeSized(out, v, 2) }
            v in 0..0xffffffffL -> { out.write(0x12); writeSized(out, v, 4) }
            else -> { out.write(0x13); writeSized(out, v, 8) }
        }
    }

    private fun writeSized(out: ByteArrayOutputStream, v: Long, size: Int) {
        for (i in size - 1 downTo 0) out.write((v ushr (8 * i)).toInt() and 0xff)
    }

    fun decode(data: ByteArray): Any? {
        require(data.size >= 40 && String(data, 0, 8, Charsets.US_ASCII).startsWith("bplist")) { "not a bplist" }
        val t = data.size - 32
        val offSize = data[t + 6].toInt() and 0xff
        val refSize = data[t + 7].toInt() and 0xff
        val count = readSized(data, t + 8, 8).toInt()
        val top = readSized(data, t + 16, 8).toInt()
        val tableOffset = readSized(data, t + 24, 8).toInt()
        val offsets = IntArray(count) { readSized(data, tableOffset + it * offSize, offSize).toInt() }

        fun parse(idx: Int, depth: Int): Any? {
            require(depth < 64) { "plist too deep" }
            var p = offsets[idx]
            val marker = data[p].toInt() and 0xff
            val type = marker shr 4
            var info = marker and 0xf
            p++
            fun len(): Int {
                if (info != 0xf) return info
                val m = data[p].toInt() and 0xff
                val n = 1 shl (m and 0xf)
                val v = readSized(data, p + 1, n).toInt()
                p += 1 + n
                return v
            }
            return when (type) {
                0x0 -> when (info) { 0x8 -> false; 0x9 -> true; else -> null }
                0x1 -> { val n = 1 shl info; val v = readSized(data, p, n); if (n == 8) v else v }
                0x2 -> if (info == 2) ByteBuffer.wrap(data, p, 4).float.toDouble() else ByteBuffer.wrap(data, p, 8).double
                0x3 -> ByteBuffer.wrap(data, p, 8).double // date as seconds since 2001
                0x4 -> { val l = len(); data.copyOfRange(p, p + l) }
                0x5 -> { val l = len(); String(data, p, l, Charsets.US_ASCII) }
                0x6 -> { val l = len(); String(data, p, l * 2, Charsets.UTF_16BE) }
                0x8 -> { info += 1; data.copyOfRange(p, p + info) } // UID
                0xA -> { val l = len(); List(l) { parse(readSized(data, p + it * refSize, refSize).toInt(), depth + 1) } }
                0xD -> {
                    val l = len()
                    val m = LinkedHashMap<String, Any?>()
                    for (i in 0 until l) {
                        val k = parse(readSized(data, p + i * refSize, refSize).toInt(), depth + 1).toString()
                        m[k] = parse(readSized(data, p + (l + i) * refSize, refSize).toInt(), depth + 1)
                    }
                    m
                }
                else -> null
            }
        }
        return parse(top, 0)
    }

    private fun readSized(d: ByteArray, at: Int, size: Int): Long {
        var v = 0L
        for (i in 0 until size) v = (v shl 8) or (d[at + i].toLong() and 0xff)
        return v
    }
}
