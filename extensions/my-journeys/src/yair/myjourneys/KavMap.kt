package yair.myjourneys

import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import java.io.ByteArrayInputStream
import java.io.File
import java.io.RandomAccessFile
import java.util.zip.GZIPInputStream
import kotlin.math.floor
import kotlin.math.log2
import kotlin.math.pow

/**
 * Kav's own map, the real streets, under the rider's rides. Read straight from the map file Kav keeps on the phone (a
 * PMTiles archive of vector tiles, files/map/israel.pmtiles) and drawn here, so no map server ever hears where the rider
 * has been. Without the file on the phone there's nothing to read, and the plain map is drawn instead.
 *
 * Only what helps is drawn: from far, the sea, the main roads and the railway; close in, the streets and the parks.
 */
internal class KavMap private constructor(private val file: RandomAccessFile) {
    /** A colour for each thing, as Kav's own styles have them. */
    private class Ink(val water: Int, val park: Int, val road: Int, val street: Int, val edge: Int, val rail: Int, val building: Int)

    private class Entry(val id: Long, val offset: Long, val length: Int, val run: Int)
    private val head = ByteArray(127).also { file.seek(0); file.readFully(it) }
    private fun long(at: Int): Long { var v = 0L; for (i in 7 downTo 0) v = v shl 8 or (head[at + i].toLong() and 255); return v }
    private val leaves = long(40); private val data = long(56)
    private val packed = head[97].toInt(); private val squeezed = head[98].toInt()
    private val least = head[100].toInt(); private val most = head[101].toInt()
    private fun degrees(at: Int): Double { var v = 0; for (i in 3 downTo 0) v = v shl 8 or (head[at + i].toInt() and 255); return v / 1e7 }
    /** What the file covers: around Israel, no more. Null when it doesn't say. */
    private val covers: RectF? = RectF(RouteDrawing.unit(degrees(102), true), RouteDrawing.unit(degrees(114), false), RouteDrawing.unit(degrees(110), true), RouteDrawing.unit(degrees(106), false)).takeIf { it.width() > 10 && it.height() > 10 }
    private val root = entries(read(long(8), long(16).toInt()))
    private val leafs = object : LinkedHashMap<Long, List<Entry>>(16, .75f, true) { override fun removeEldestEntry(e: MutableMap.MutableEntry<Long, List<Entry>>) = size > 24 }

    private fun read(at: Long, n: Int): ByteArray { if (n < 0 || n > 8_000_000) throw IllegalStateException("bad piece"); return ByteArray(n).also { file.seek(at); file.readFully(it) } }
    private fun open(b: ByteArray, how: Int) = when (how) { 2 -> GZIPInputStream(ByteArrayInputStream(b)).use { it.readBytes() }; 0, 1 -> b; else -> throw IllegalStateException("packed another way") }

    private fun entries(raw: ByteArray): List<Entry> {
        val b = Bytes(open(raw, packed))
        val n = b.varint().toInt()
        val ids = LongArray(n); var last = 0L
        for (i in 0 until n) { last += b.varint(); ids[i] = last }
        val runs = IntArray(n) { b.varint().toInt() }
        val sizes = IntArray(n) { b.varint().toInt() }
        val at = LongArray(n)
        for (i in 0 until n) { val v = b.varint(); at[i] = if (v == 0L && i > 0) at[i - 1] + sizes[i - 1] else v - 1 }
        return List(n) { Entry(ids[it], at[it], sizes[it], runs[it]) }
    }

    /** One tile, or null where the map has none. */
    private fun tile(z: Int, x: Int, y: Int): ByteArray? {
        val id = id(z, x, y)
        var dir = root
        repeat(4) {
            var lo = 0; var hi = dir.size - 1
            while (lo <= hi) { val m = (lo + hi) ushr 1; if (dir[m].id <= id) lo = m + 1 else hi = m - 1 }
            val e = dir.getOrNull(hi) ?: return null
            if (e.run > 0) return if (id < e.id + e.run) open(read(data + e.offset, e.length), squeezed) else null
            dir = leafs.getOrPut(e.offset) { entries(read(leaves + e.offset, e.length)) }
        }
        return null
    }

    private class Layers(val z: Double) {
        val water = Path(); val river = Path(); val park = Path(); val building = Path()
        val highway = Path(); val major = Path(); val minor = Path(); val small = Path(); val rail = Path()
    }

    /**
     * The part of the map in area, under m (RouteDrawing's own units to the canvas). u: the canvas's dp. streets: all of
     * them; otherwise only the main roads, however close. False when nothing could be read.
     */
    fun draw(c: Canvas, area: RectF, m: Matrix, u: Float, colors: RouteDrawing.Colors, light: Boolean, streets: Boolean, stop: () -> Boolean): Boolean {
        val back = Matrix().also { if (!m.invert(it)) return false }
        val seen = RectF(area).also { back.mapRect(it) }
        val scale = FloatArray(9).also { m.getValues(it) }[Matrix.MSCALE_X]
        // How close this is, counted as web maps do: the world 512 dp wide at zoom 0.
        val zoom = log2(scale * RouteDrawing.WORLD / u / 512.0)
        var z = floor(zoom + .35).toInt().coerceIn(least, most)
        fun range(z: Int): IntArray {
            val n = 1 shl z
            fun tx(x: Float) = floor(RouteDrawing.across(x) * n).toInt().coerceIn(0, n - 1)
            fun ty(y: Float) = floor(RouteDrawing.down(y) * n).toInt().coerceIn(0, n - 1)
            return intArrayOf(tx(seen.left), tx(seen.right), ty(seen.top), ty(seen.bottom))
        }
        var r = range(z)
        while (z > least && (r[1] - r[0] + 1) * (r[3] - r[2] + 1) > 30) r = range(--z)
        val l = Layers(zoom)
        var any = false
        for (x in r[0]..r[1]) for (y in r[2]..r[3]) if (stop()) return false else tile(z, x, y)?.let { any = true; add(it, z, x, y, l, streets) }
        if (!any) return false
        val ink = if (light) Ink(colors.water, 0xFFE3EADB.toInt(), 0xFFD0CFCA.toInt(), 0xFFDDDCD7.toInt(), colors.land, 0xFFBDBBB5.toInt(), 0xFFE4E3DE.toInt())
            else Ink(colors.water, Look.mix(colors.land, 0xFF3C6B46.toInt(), .16f), Look.mix(colors.land, -1, .17f), Look.mix(colors.land, -1, .10f), colors.land, Look.mix(colors.land, -1, .22f), Look.mix(colors.land, -1, .05f))
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeJoin = Paint.Join.ROUND; strokeCap = Paint.Cap.ROUND }
        c.save(); c.clipRect(area); c.drawColor(colors.land)
        // Beyond what the file covers, the plain map's sea goes on.
        covers?.let { val here = RectF(it); m.mapRect(here); if (!here.contains(area)) {
            c.save(); c.clipOutRect(here); p.style = Paint.Style.FILL; p.color = ink.water
            for (w in RouteDrawing.WATER) c.drawPath(Path().also { q -> w.transform(m, q) }, p)
            c.restore()
        } }
        fun fill(path: Path, color: Int) { path.transform(m); p.style = Paint.Style.FILL; p.color = color; c.drawPath(path, p) }
        fun line(path: Path, color: Int, w: Float) { if (w <= 0f) return; p.style = Paint.Style.STROKE; p.color = color; p.strokeWidth = w * u; c.drawPath(path, p) }
        if (streets && zoom > 9) fill(l.park, ink.park)
        fill(l.water, ink.water)
        l.river.transform(m); line(l.river, ink.water, wide(zoom, 9.0 to 0.0, 9.5 to 1.0, 18.0 to 12.0))
        if (streets && zoom > 15) fill(l.building, ink.building)
        // As Kav's map has them: each wider the closer it is, on a thin edge of the land's colour.
        val small = wide(zoom, 13.0 to 0.0, 18.0 to 7.0); val minor = wide(zoom, 11.0 to 0.0, 12.5 to .5, 15.0 to 2.0, 18.0 to 11.0)
        val major = wide(zoom, 6.0 to 0.0, 12.0 to 1.6, 15.0 to 3.0, 18.0 to 13.0); val highway = wide(zoom, 3.0 to 0.0, 6.0 to 1.1, 12.0 to 1.8, 15.0 to 5.0, 18.0 to 15.0)
        val roads = listOf(Triple(l.small, small, ink.street), Triple(l.minor, minor, ink.street), Triple(l.major, major, ink.road), Triple(l.highway, highway, ink.road))
        for ((path, _, _) in roads) path.transform(m)
        if (zoom > 12) for ((path, w, _) in roads) if (w > 0) line(path, ink.edge, w + 1.5f)
        for ((path, w, color) in roads) line(path, color, w)
        l.rail.transform(m); p.pathEffect = DashPathEffect(floatArrayOf(u * 3f, u * 2.5f), 0f); line(l.rail, ink.rail, 1f); p.pathEffect = null
        c.restore()
        return true
    }

    private fun add(tile: ByteArray, z: Int, tx: Int, ty: Int, l: Layers, streets: Boolean) {
        val b = Bytes(tile)
        while (b.more()) { val tag = b.varint().toInt(); if (tag == 26) layer(b.part(), z, tx, ty, l, streets) else b.skip(tag and 7) }
    }

    private fun layer(b: Bytes, z: Int, tx: Int, ty: Int, l: Layers, streets: Boolean) {
        var name = ""; var extent = 4096
        val keys = ArrayList<String>(); val values = ArrayList<Any?>(); val features = ArrayList<Bytes>()
        while (b.more()) when (val tag = b.varint().toInt()) {
            10 -> name = b.text()
            18 -> features += b.part()
            26 -> keys += b.text()
            34 -> values += value(b.part())
            40 -> extent = b.varint().toInt()
            else -> b.skip(tag and 7)
        }
        if (name !in WANTED || name == "landuse" && !streets || name == "buildings" && (!streets || l.z < 15)) return
        val n = (1 shl z).toDouble()
        fun x(v: Int) = RouteDrawing.unitX((tx + v / extent.toDouble()) / n)
        fun y(v: Int) = RouteDrawing.unitY((ty + v / extent.toDouble()) / n)
        for (f in features) {
            var kind = ""; var from = 0.0; var type = 0; var shape: Bytes? = null; var link = false
            while (f.more()) when (val tag = f.varint().toInt()) {
                18 -> { val t = f.part(); while (t.more()) { val k = keys.getOrNull(t.varint().toInt()); val v = values.getOrNull(t.varint().toInt()); when (k) { "kind" -> kind = v as? String ?: ""; "min_zoom" -> from = (v as? Number)?.toDouble() ?: 0.0; "is_link" -> link = true } } }
                24 -> type = f.varint().toInt()
                34 -> shape = f.part()
                else -> f.skip(tag and 7)
            }
            val area = type == 3
            val into = when (name) {
                "water" -> if (area) l.water else if (kind == "river") l.river else null
                "landuse" -> if (area && kind in GREEN) l.park else null
                "buildings" -> if (area) l.building else null
                // min_zoom: from how close Kav's map shows it.
                else -> if (type != 2 || from > l.z + 1) null else when (kind) {
                    "highway" -> if (link) { if (streets) l.minor else null } else l.highway
                    "major_road" -> if (streets || l.z > 8.5) l.major else null
                    "minor_road" -> if (streets) l.minor else null
                    "path", "other" -> if (streets && l.z > 14.5) l.small else null
                    "rail" -> l.rail
                    else -> null
                }
            } ?: continue
            geometry(shape ?: continue, into, area, ::x, ::y)
        }
    }

    private inline fun geometry(g: Bytes, into: Path, area: Boolean, x: (Int) -> Float, y: (Int) -> Float) {
        var cx = 0; var cy = 0
        while (g.more()) {
            val c = g.varint().toInt()
            when (c and 7) {
                1 -> repeat(c ushr 3) { cx += g.zig(); cy += g.zig(); into.moveTo(x(cx), y(cy)) }
                2 -> repeat(c ushr 3) { cx += g.zig(); cy += g.zig(); into.lineTo(x(cx), y(cy)) }
                7 -> if (area) into.close()
                else -> return
            }
        }
    }

    private fun value(b: Bytes): Any? {
        var out: Any? = null
        while (b.more()) when (val tag = b.varint().toInt()) {
            10 -> out = b.text()
            21 -> out = Float.fromBits(b.fixed(4).toInt())
            25 -> out = Double.fromBits(b.fixed(8))
            32, 40 -> out = b.varint()
            48 -> out = b.zig().toLong()
            56 -> out = b.varint() != 0L
            else -> b.skip(tag and 7)
        }
        return out
    }

    /** Protocol Buffers' own way of writing numbers and pieces. */
    private class Bytes(private val b: ByteArray, private var at: Int = 0, private val end: Int = b.size) {
        fun more() = at < end
        fun varint(): Long { var v = 0L; var s = 0; while (true) { if (at >= end || s > 63) throw IllegalStateException("cut short"); val x = b[at++].toInt(); v = v or ((x and 127).toLong() shl s); if (x >= 0) return v; s += 7 } }
        fun zig(): Int { val v = varint().toInt(); return (v ushr 1) xor -(v and 1) }
        fun fixed(n: Int): Long { if (at + n > end) throw IllegalStateException("cut short"); var v = 0L; for (i in n - 1 downTo 0) v = v shl 8 or (b[at + i].toLong() and 255); at += n; return v }
        fun part(): Bytes { val n = varint().toInt(); if (n < 0 || at + n > end) throw IllegalStateException("cut short"); return Bytes(b, at, at + n).also { at += n } }
        fun text(): String { val n = varint().toInt(); if (n < 0 || at + n > end) throw IllegalStateException("cut short"); return String(b, at, n).also { at += n } }
        fun skip(wire: Int) { when (wire) { 0 -> varint(); 1 -> fixed(8); 2 -> part(); 5 -> fixed(4); else -> throw IllegalStateException("bad wire") } }
    }

    companion object {
        private val WANTED = setOf("water", "landuse", "roads", "buildings")
        private val GREEN = setOf("national_park", "park", "cemetery", "protected_area", "nature_reserve", "forest", "golf_course", "wood", "grass", "village_green", "playground")
        private var kept: KavMap? = null
        private var from = ""
        private var bad = ""

        /** Kav's map when its file is on the phone, whole: Kav gives it its name only once all of it came and was checked. */
        private fun of(c: Context): KavMap? {
            val f = File(c.applicationContext.filesDir, "map/israel.pmtiles")
            val key = "${f.length()}|${f.lastModified()}"
            if (f.length() < 127 || key == bad) { drop(); return null }
            if (key != from) drop()
            return kept ?: RandomAccessFile(f, "r").let { r ->
                try { val h = ByteArray(8); r.readFully(h); if (String(h, 0, 7) != "PMTiles" || h[7].toInt() != 3) throw IllegalStateException("not a map"); KavMap(r).also { kept = it; from = key } }
                catch (e: Exception) { r.close(); bad = key; null }
            }
        }

        private fun drop() { runCatching { kept?.file?.close() }; kept = null; from = "" }

        fun here(c: Context) = File(c.applicationContext.filesDir, "map/israel.pmtiles").length() > 127

        /** One drawing at a time, off the main thread. Whatever goes wrong, the plain map is there instead. */
        @Synchronized fun draw(context: Context, c: Canvas, area: RectF, m: Matrix, u: Float, colors: RouteDrawing.Colors, light: Boolean, streets: Boolean, stop: () -> Boolean = { false }): Boolean =
            try { of(context)?.draw(c, area, m, u, colors, light, streets, stop) ?: false } catch (e: Exception) { bad = from; drop(); false } catch (e: OutOfMemoryError) { false }

        /** Along the Hilbert curve through every tile, as PMTiles numbers them. */
        fun id(z: Int, x: Int, y: Int): Long {
            var id = 0L
            for (i in 0 until z) id += 1L shl (2 * i)
            var tx = x.toLong(); var ty = y.toLong()
            var s = (1L shl z) / 2
            val n = (1L shl z) - 1
            while (s > 0) {
                val rx = if (tx and s > 0) 1L else 0L; val ry = if (ty and s > 0) 1L else 0L
                id += s * s * ((3 * rx) xor ry)
                if (ry == 0L) { if (rx == 1L) { tx = n - tx; ty = n - ty }; val k = tx; tx = ty; ty = k }
                s /= 2
            }
            return id
        }

        /** A width between zooms, growing as a map's do. */
        private fun wide(z: Double, vararg at: Pair<Double, Double>): Float {
            if (z <= at[0].first) return at[0].second.toFloat()
            for (i in 1 until at.size) if (z < at[i].first) {
                val (a, v) = at[i - 1]; val (b, w) = at[i]
                return (v + (w - v) * (1.6.pow(z - a) - 1) / (1.6.pow(b - a) - 1)).toFloat()
            }
            return at.last().second.toFloat()
        }
    }
}
