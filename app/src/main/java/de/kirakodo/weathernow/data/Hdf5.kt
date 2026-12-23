package de.kirakodo.weathernow.data

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.Inflater

/**
 * Kleiner Leser für HDF5-Dateien (Radarbilder von MeteoSchweiz, ODIM-Format), ohne Zusatz-Bibliothek.
 * Kann nur, was diese Dateien brauchen: Gruppen, Zahlen-/Text-Attribute und 2D-Datensätze
 * (am Stück oder in Kacheln, unkomprimiert oder Deflate, mit/ohne Shuffle).
 * Unbekanntes führt zu einer Exception; der Aufrufer lässt die Quelle dann weg.
 */
class Hdf5(private val b: ByteArray) {
    class Grid(val rows: Int, val cols: Int, val values: DoubleArray)

    private class Msg(val type: Int, val pos: Int, val size: Int)
    private class Type(val cls: Int, val size: Int, val signed: Boolean, val order: ByteOrder)

    private val buf = ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN)
    private var so = 8 // Größe einer Datei-Adresse
    private var sl = 8 // Größe einer Längenangabe
    private val root: Int

    init {
        require(b.size > 64 && b[0] == 0x89.toByte() && ascii(1, 3) == "HDF") { "keine HDF5-Datei" }
        when (val v = u8(8)) {
            0, 1 -> {
                so = u8(13); sl = u8(14)
                val p = (if (v == 0) 24 else 28) + 4 * so
                root = off(p + so) // Wurzel-Eintrag: Name, dann Adresse des Objekt-Kopfs
            }
            2, 3 -> { so = u8(9); sl = u8(10); root = off(12 + 3 * so) }
            else -> error("HDF5-Version $v")
        }
    }

    /** Attribut eines Objekts (Double oder String), null wenn nicht vorhanden. */
    fun attr(path: String, name: String): Any? {
        val o = find(path) ?: return null
        for (m in messages(o)) if (m.type == 0x0C) attribute(m)?.let { (n, v) -> if (n == name) return v() }
        return null
    }

    fun grid(path: String): Grid {
        val msgs = messages(find(path) ?: error("$path fehlt"))
        val dims = dims(msgs.first { it.type == 0x01 }.pos)
        require(dims.size == 2) { "kein 2D-Raster" }
        val rows = dims[0]; val cols = dims[1]
        require(rows in 1..5000 && cols in 1..5000) { "Raster $rows x $cols" }
        val t = type(msgs.first { it.type == 0x03 }.pos)
        val filters = msgs.firstOrNull { it.type == 0x0B }?.let { filters(it.pos) } ?: emptyList()
        val p = msgs.first { it.type == 0x08 }.pos
        require(u8(p) == 3) { "Layout-Version ${u8(p)}" }
        val out = DoubleArray(rows * cols)
        when (val cls = u8(p + 1)) {
            0 -> for (i in out.indices) out[i] = number(buf, p + 4 + i * t.size, t)
            1 -> { val a = off(p + 2); for (i in out.indices) out[i] = number(buf, a + i * t.size, t) }
            2 -> {
                val nd = u8(p + 2)
                val tree = off(p + 3)
                val ch = i32(p + 3 + so); val cw = i32(p + 7 + so)
                chunks(tree, nd) { size, mask, r0, c0, addr ->
                    val raw = ByteBuffer.wrap(unfilter(b.copyOfRange(addr, addr + size), filters, mask, t.size))
                    for (r in 0 until minOf(ch, rows - r0)) for (c in 0 until minOf(cw, cols - c0)) {
                        out[(r0 + r) * cols + c0 + c] = number(raw, (r * cw + c) * t.size, t)
                    }
                }
            }
            else -> error("Layout $cls")
        }
        return Grid(rows, cols, out)
    }

    // ---- Objekte und Gruppen ----

    private fun find(path: String): Int? {
        var o = root
        for (part in path.split('/').filter { it.isNotEmpty() }) o = child(o, part) ?: return null
        return o
    }

    private fun child(o: Int, name: String): Int? {
        for (m in messages(o)) when (m.type) {
            0x11 -> { // alte Gruppen: B-Baum + Namens-Speicher
                val heapData = off(off(m.pos + so) + 8 + 2 * sl)
                symbol(off(m.pos), heapData, name)?.let { return it }
            }
            0x06 -> { // neue Gruppen: Link steht direkt im Kopf
                val flags = u8(m.pos + 1)
                var p = m.pos + 2
                var kind = 0
                if (flags and 8 != 0) kind = u8(p++)
                if (flags and 4 != 0) p += 8
                if (flags and 16 != 0) p++
                val n = 1 shl (flags and 3)
                val len = uint(p, n); p += n
                if (kind == 0 && ascii(p, len) == name) return off(p + len)
            }
        }
        return null
    }

    private fun symbol(node: Int, heap: Int, name: String): Int? {
        if (ascii(node, 4) == "SNOD") {
            for (i in 0 until u16(node + 6)) {
                val e = node + 8 + i * (2 * so + 24)
                if (cstr(heap + off(e)) == name) return off(e + so)
            }
            return null
        }
        require(ascii(node, 4) == "TREE") { "Gruppen-Baum" }
        for (i in 0 until u16(node + 6)) {
            symbol(off(node + 8 + 2 * so + sl + i * (sl + so)), heap, name)?.let { return it }
        }
        return null
    }

    private fun messages(o: Int): List<Msg> {
        val out = ArrayList<Msg>()
        val blocks = ArrayDeque<Pair<Int, Int>>()
        if (ascii(o, 4) == "OHDR") {
            val flags = u8(o + 5)
            var p = o + 6
            if (flags and 0x20 != 0) p += 16
            if (flags and 0x10 != 0) p += 4
            val n = 1 shl (flags and 3)
            val size = uint(p, n); p += n
            val head = if (flags and 4 != 0) 6 else 4
            blocks.add(p to p + size)
            while (blocks.isNotEmpty()) {
                var (q, end) = blocks.removeFirst()
                while (q + head <= end) {
                    val m = Msg(u8(q), q + head, u16(q + 1))
                    if (m.type == 0x10) { val a = off(m.pos); blocks.add(a + 4 to a + len(m.pos + so) - 4) } else out.add(m)
                    q = m.pos + m.size
                }
            }
        } else {
            require(u8(o) == 1) { "Objekt-Kopf" }
            blocks.add(o + 16 to o + 16 + i32(o + 8))
            while (blocks.isNotEmpty()) {
                var (q, end) = blocks.removeFirst()
                while (q + 8 <= end) {
                    val m = Msg(u16(q), q + 8, u16(q + 2))
                    if (m.type == 0x10) { val a = off(m.pos); blocks.add(a to a + len(m.pos + so)) } else out.add(m)
                    q = m.pos + m.size
                }
            }
        }
        return out
    }

    private fun attribute(m: Msg): Pair<String, () -> Any?>? {
        val v = u8(m.pos)
        val nl = u16(m.pos + 2); val tl = u16(m.pos + 4); val dl = u16(m.pos + 6)
        var p = m.pos + if (v == 3) 9 else 8
        fun step(n: Int) = if (v == 1) (n + 7) / 8 * 8 else n
        val name = cstr(p); p += step(nl)
        val tp = p; p += step(tl)
        val dp = p; p += step(dl)
        val data = p
        return name to {
            val t = type(tp)
            if (dims(dp).any { it == 0 }) null
            else when (t.cls) {
                0, 1 -> number(buf, data, t)
                3 -> ascii(data, t.size).trimEnd('\u0000', ' ')
                else -> null
            }
        }
    }

    // ---- Datentypen und Kacheln ----

    private fun type(p: Int): Type {
        val cls = u8(p) and 15
        val bits = u8(p + 1)
        return Type(cls, i32(p + 4), bits and 8 != 0, if (bits and 1 != 0) ByteOrder.BIG_ENDIAN else ByteOrder.LITTLE_ENDIAN)
    }

    private fun dims(p: Int): List<Int> {
        val n = u8(p + 1)
        val start = p + if (u8(p) == 1) 8 else 4
        return List(n) { len(start + it * sl) }
    }

    private fun filters(p: Int): List<Pair<Int, Int>> {
        val v = u8(p)
        var q = p + if (v == 1) 8 else 2
        return List(u8(p + 1)) {
            val id = u16(q); q += 2
            val nameLen = if (v == 1 || id >= 256) { q += 2; u16(q - 2) } else 0
            q += 2
            val n = u16(q); q += 2
            q += if (v == 1) (nameLen + 7) / 8 * 8 else nameLen
            val first = if (n > 0) i32(q) else 0
            q += 4 * n
            if (v == 1 && n % 2 == 1) q += 4
            id to first
        }
    }

    private fun chunks(node: Int, nd: Int, f: (Int, Int, Int, Int, Int) -> Unit) {
        require(ascii(node, 4) == "TREE" && u8(node + 4) == 1) { "Kachel-Baum" }
        val level = u8(node + 5)
        val key = 8 + 8 * nd
        for (i in 0 until u16(node + 6)) {
            val k = node + 8 + 2 * so + i * (key + so)
            val child = off(k + key)
            if (level > 0) chunks(child, nd, f)
            else f(i32(k), i32(k + 4), buf.getLong(k + 8).toInt(), buf.getLong(k + 16).toInt(), child)
        }
    }

    private fun unfilter(data: ByteArray, filters: List<Pair<Int, Int>>, mask: Int, size: Int): ByteArray {
        var d = data
        for (i in filters.indices.reversed()) {
            if (mask shr i and 1 != 0) continue
            d = when (val id = filters[i].first) {
                1 -> inflate(d)
                2 -> unshuffle(d, filters[i].second.takeIf { it > 0 } ?: size)
                3 -> d.copyOf(d.size - 4) // Prüfsumme
                else -> error("Filter $id")
            }
        }
        return d
    }

    private fun inflate(d: ByteArray): ByteArray {
        val inf = Inflater().apply { setInput(d) }
        val out = ByteArrayOutputStream(d.size * 8)
        val tmp = ByteArray(65536)
        try {
            while (!inf.finished()) {
                val n = inf.inflate(tmp)
                require(n > 0) { "Daten unvollständig" }
                out.write(tmp, 0, n)
            }
        } finally {
            inf.end()
        }
        return out.toByteArray()
    }

    private fun unshuffle(d: ByteArray, size: Int): ByteArray {
        val n = d.size / size
        val out = d.copyOf()
        for (i in 0 until n) for (j in 0 until size) out[i * size + j] = d[j * n + i]
        return out
    }

    private fun number(src: ByteBuffer, p: Int, t: Type): Double {
        src.order(t.order)
        val v = when {
            t.cls == 1 && t.size == 4 -> src.getFloat(p).toDouble()
            t.cls == 1 && t.size == 8 -> src.getDouble(p)
            t.cls != 0 -> error("Datentyp ${t.cls}")
            t.size == 1 -> if (t.signed) src.get(p).toDouble() else (src.get(p).toInt() and 0xFF).toDouble()
            t.size == 2 -> if (t.signed) src.getShort(p).toDouble() else (src.getShort(p).toInt() and 0xFFFF).toDouble()
            t.size == 4 -> if (t.signed) src.getInt(p).toDouble() else (src.getInt(p).toLong() and 0xFFFFFFFFL).toDouble()
            t.size == 8 -> src.getLong(p).toDouble()
            else -> error("Zahl mit ${t.size} Byte")
        }
        src.order(ByteOrder.LITTLE_ENDIAN)
        return v
    }

    // ---- Bytes ----

    private fun u8(p: Int) = b[p].toInt() and 0xFF
    private fun u16(p: Int) = buf.getShort(p).toInt() and 0xFFFF
    private fun i32(p: Int) = buf.getInt(p)
    private fun uint(p: Int, n: Int): Int {
        var v = 0L
        for (i in n - 1 downTo 0) v = (v shl 8) or u8(p + i).toLong()
        require(v in 0..Int.MAX_VALUE) { "Adresse $v" }
        return v.toInt()
    }
    private fun off(p: Int) = uint(p, so)
    private fun len(p: Int) = uint(p, sl)
    private fun ascii(p: Int, n: Int) = String(b, p, n, Charsets.ISO_8859_1)
    private fun cstr(p: Int): String { var e = p; while (b[e] != 0.toByte()) e++; return ascii(p, e - p) }
}
