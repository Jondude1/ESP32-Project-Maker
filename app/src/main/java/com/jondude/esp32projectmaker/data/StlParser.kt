package com.jondude.esp32projectmaker.data

import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Parsed STL: [triangles] is flat xyz per vertex (9 floats per triangle); [normals] is 3 floats per triangle. */
class StlMesh(
    val triangleCount: Int,
    val minMm: FloatArray,
    val maxMm: FloatArray,
    val triangles: FloatArray,
    val normals: FloatArray = FloatArray(triangleCount * 3)
)

class StlParseException(message: String) : Exception(message)

/** Reads ASCII and binary STL. Units are taken as millimetres (the STL convention for 3D printing). */
object StlParser {
    const val MAX_TRIANGLES = 2_000_000

    fun parse(bytes: ByteArray): StlMesh {
        if (bytes.size < 15) throw StlParseException("That file is too small to be an STL model.")
        // A binary STL's size is exactly 84 + 50 × count; trust that over the "solid" prefix (some binary files start with "solid").
        if (bytes.size >= 84) {
            val count = ByteBuffer.wrap(bytes, 80, 4).order(ByteOrder.LITTLE_ENDIAN).int.toLong() and 0xFFFFFFFFL
            if (84L + 50L * count == bytes.size.toLong()) return parseBinary(bytes, count)
        }
        val head = String(bytes, 0, minOf(bytes.size, 256), Charsets.US_ASCII).trimStart().lowercase()
        if (head.startsWith("solid")) return parseAscii(String(bytes, Charsets.US_ASCII))
        throw StlParseException("That file is not a valid STL model (neither binary nor ASCII STL).")
    }

    private fun parseBinary(bytes: ByteArray, count: Long): StlMesh {
        if (count == 0L) throw StlParseException("That STL contains no triangles.")
        if (count > MAX_TRIANGLES) throw StlParseException("That STL has $count triangles; the limit is $MAX_TRIANGLES.")
        val n = count.toInt()
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val tri = FloatArray(n * 9)
        val nor = FloatArray(n * 3)
        for (i in 0 until n) {
            val o = 84 + i * 50
            for (k in 0 until 3) nor[i * 3 + k] = buf.getFloat(o + k * 4)
            for (k in 0 until 9) tri[i * 9 + k] = buf.getFloat(o + 12 + k * 4)
        }
        return finish(n, tri, nor)
    }

    private fun parseAscii(text: String): StlMesh {
        val verts = ArrayList<Float>()
        val normalsIn = ArrayList<Float>()
        var inFacet = false
        var vInFacet = 0
        for (raw in text.lineSequence()) {
            val t = raw.trim()
            if (t.isEmpty()) continue
            val parts = t.split(Regex("\\s+"))
            when (parts[0].lowercase()) {
                "facet" -> {
                    if (parts.size < 5) throw StlParseException("Malformed STL facet line: '$t'")
                    inFacet = true; vInFacet = 0
                    for (k in 2..4) normalsIn.add(num(parts[k]))
                }
                "vertex" -> {
                    if (!inFacet || parts.size < 4) throw StlParseException("Malformed STL vertex line: '$t'")
                    for (k in 1..3) verts.add(num(parts[k]))
                    vInFacet++
                }
                "endfacet" -> {
                    if (vInFacet != 3) throw StlParseException("An STL facet must have exactly 3 vertices (found $vInFacet).")
                    inFacet = false
                    if (verts.size / 9 > MAX_TRIANGLES) throw StlParseException("That STL has more than $MAX_TRIANGLES triangles.")
                }
            }
        }
        val n = verts.size / 9
        if (n == 0) throw StlParseException("That STL contains no triangles.")
        return finish(n, verts.toFloatArray(), normalsIn.toFloatArray())
    }

    private fun num(s: String): Float {
        val f = s.toFloatOrNull() ?: throw StlParseException("Bad number in STL: '$s'")
        if (f.isNaN() || f.isInfinite()) throw StlParseException("Bad number in STL: '$s'")
        return f
    }

    /** Bounds, plus a computed normal wherever the file's normal is zero/missing. */
    private fun finish(n: Int, tri: FloatArray, nor: FloatArray): StlMesh {
        val mn = floatArrayOf(Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE)
        val mx = floatArrayOf(-Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE)
        for (v in 0 until n * 3) for (k in 0 until 3) {
            val c = tri[v * 3 + k]
            if (c.isNaN() || c.isInfinite()) throw StlParseException("STL contains a non-finite coordinate.")
            if (c < mn[k]) mn[k] = c
            if (c > mx[k]) mx[k] = c
        }
        for (i in 0 until n) {
            val o = i * 9
            val ux = tri[o + 3] - tri[o]; val uy = tri[o + 4] - tri[o + 1]; val uz = tri[o + 5] - tri[o + 2]
            val vx = tri[o + 6] - tri[o]; val vy = tri[o + 7] - tri[o + 1]; val vz = tri[o + 8] - tri[o + 2]
            var nx = uy * vz - uz * vy; var ny = uz * vx - ux * vz; var nz = ux * vy - uy * vx
            val len = kotlin.math.sqrt(nx * nx + ny * ny + nz * nz)
            if (len > 0f) { nx /= len; ny /= len; nz /= len }
            val fileLen = nor[i * 3] * nor[i * 3] + nor[i * 3 + 1] * nor[i * 3 + 1] + nor[i * 3 + 2] * nor[i * 3 + 2]
            if (fileLen < 1e-6f || fileLen.isNaN()) { nor[i * 3] = nx; nor[i * 3 + 1] = ny; nor[i * 3 + 2] = nz }
        }
        return StlMesh(n, mn, mx, tri, nor)
    }
}
