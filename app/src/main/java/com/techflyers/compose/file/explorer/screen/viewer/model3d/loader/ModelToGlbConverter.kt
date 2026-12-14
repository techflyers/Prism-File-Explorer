package com.techflyers.compose.file.explorer.screen.viewer.model3d.loader

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Packs arbitrary parsed triangle meshes ([ParsedMeshGroup]) into a spec-compliant glTF 2.0
 * Binary (`.glb`) [ByteBuffer] so Google Filament's `gltfio` + `UbershaderProvider` can render
 * OBJ, STL, PLY, 3MF, OFF, and procedural helpers natively without requiring `filamat-android`.
 */
object ModelToGlbConverter {

    private const val GLB_MAGIC = 0x46546C67 // "glTF"
    private const val GLB_VERSION = 2
    private const val CHUNK_JSON = 0x4E4F534A // "JSON"
    private const val CHUNK_BIN = 0x004E4942  // "BIN\0"

    private const val COMPONENT_UNSIGNED_SHORT = 5123
    private const val COMPONENT_UNSIGNED_INT = 5125
    private const val COMPONENT_FLOAT = 5126
    private const val TARGET_ARRAY_BUFFER = 34962
    private const val TARGET_ELEMENT_ARRAY_BUFFER = 34963

    fun buildGlb(groups: List<ParsedMeshGroup>): Pair<ByteBuffer, ModelStats> {
        require(groups.isNotEmpty()) { "Cannot build GLB from empty mesh list" }

        val binStream = ByteArrayOutputStream()
        val bufferViews = ArrayList<String>()
        val accessors = ArrayList<String>()
        val materials = ArrayList<String>()
        val primitives = ArrayList<String>()

        var totalVertices = 0
        var totalTriangles = 0
        var anyVertexColors = false
        val overallMin = floatArrayOf(Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY)
        val overallMax = floatArrayOf(Float.NEGATIVE_INFINITY, Float.NEGATIVE_INFINITY, Float.NEGATIVE_INFINITY)

        groups.forEachIndexed { matIdx, group ->
            val pos = group.positions
            val vertCount = pos.size / 3
            if (vertCount == 0) return@forEachIndexed

            val indices = group.indices ?: IntArray(vertCount) { it }
            val triCount = indices.size / 3
            if (triCount == 0) return@forEachIndexed

            totalVertices += vertCount
            totalTriangles += triCount

            val minBounds = floatArrayOf(Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY)
            val maxBounds = floatArrayOf(Float.NEGATIVE_INFINITY, Float.NEGATIVE_INFINITY, Float.NEGATIVE_INFINITY)
            for (v in 0 until vertCount) {
                val x = pos[v * 3]
                val y = pos[v * 3 + 1]
                val z = pos[v * 3 + 2]
                if (x < minBounds[0]) minBounds[0] = x
                if (y < minBounds[1]) minBounds[1] = y
                if (z < minBounds[2]) minBounds[2] = z
                if (x > maxBounds[0]) maxBounds[0] = x
                if (y > maxBounds[1]) maxBounds[1] = y
                if (z > maxBounds[2]) maxBounds[2] = z
            }
            for (axis in 0..2) {
                if (minBounds[axis] < overallMin[axis]) overallMin[axis] = minBounds[axis]
                if (maxBounds[axis] > overallMax[axis]) overallMax[axis] = maxBounds[axis]
            }

            val normals = group.normals?.takeIf { it.size == vertCount * 3 }
                ?: computeSmoothNormals(pos, indices)

            fun appendFloatBuffer(data: FloatArray, accessorType: String, min: FloatArray? = null, max: FloatArray? = null): Int {
                align4(binStream)
                val offset = binStream.size()
                val bb = ByteBuffer.allocate(data.size * 4).order(ByteOrder.LITTLE_ENDIAN)
                data.forEach { f ->
                    bb.putFloat(if (f.isFinite()) f else 0f)
                }
                val raw = bb.array()
                binStream.write(raw)

                val bvIndex = bufferViews.size
                bufferViews.add("""{"buffer":0,"byteOffset":$offset,"byteLength":${raw.size},"target":$TARGET_ARRAY_BUFFER}""")

                val accIdx = accessors.size
                val minJson = min?.let { ""","min":[${fmt(it[0])},${fmt(it[1])},${fmt(it[2])}]""" } ?: ""
                val maxJson = max?.let { ""","max":[${fmt(it[0])},${fmt(it[1])},${fmt(it[2])}]""" } ?: ""
                accessors.add(
                    """{"bufferView":$bvIndex,"componentType":$COMPONENT_FLOAT,"count":$vertCount,"type":"$accessorType"$minJson$maxJson}"""
                )
                return accIdx
            }

            fun appendIndexBuffer(idxData: IntArray): Int {
                align4(binStream)
                val offset = binStream.size()
                val useShort = vertCount <= 65535
                val raw = if (useShort) {
                    val bb = ByteBuffer.allocate(idxData.size * 2).order(ByteOrder.LITTLE_ENDIAN)
                    idxData.forEach { bb.putShort(it.toShort()) }
                    bb.array()
                } else {
                    val bb = ByteBuffer.allocate(idxData.size * 4).order(ByteOrder.LITTLE_ENDIAN)
                    idxData.forEach { bb.putInt(it) }
                    bb.array()
                }
                binStream.write(raw)

                val bvIndex = bufferViews.size
                bufferViews.add("""{"buffer":0,"byteOffset":$offset,"byteLength":${raw.size},"target":$TARGET_ELEMENT_ARRAY_BUFFER}""")

                val accIdx = accessors.size
                val compType = if (useShort) COMPONENT_UNSIGNED_SHORT else COMPONENT_UNSIGNED_INT
                accessors.add("""{"bufferView":$bvIndex,"componentType":$compType,"count":${idxData.size},"type":"SCALAR"}""")
                return accIdx
            }

            val posAcc = appendFloatBuffer(pos, "VEC3", minBounds, maxBounds)
            val normAcc = appendFloatBuffer(normals, "VEC3")
            val attrs = ArrayList<String>(4)
            attrs.add(""""POSITION":$posAcc""")
            attrs.add(""""NORMAL":$normAcc""")

            group.uvs?.takeIf { it.size == vertCount * 2 }?.let { uv ->
                val uvAcc = appendFloatBuffer(uv, "VEC2")
                attrs.add(""""TEXCOORD_0":$uvAcc""")
            }
            group.colorsRgba?.takeIf { it.size == vertCount * 4 }?.let { cols ->
                anyVertexColors = true
                val colAcc = appendFloatBuffer(cols, "VEC4")
                attrs.add(""""COLOR_0":$colAcc""")
            }

            val idxAcc = appendIndexBuffer(indices)
            val materialIndex = materials.size
            val rgba = group.baseColorRgba
            val doubleSidedFlag = if (group.doubleSided) ""","doubleSided":true""" else ""
            val alphaMode = if (rgba.getOrElse(3) { 1f } < 0.999f) ""","alphaMode":"BLEND"""" else ""
            materials.add(
                """{"name":"${escapeJson(group.name)}","pbrMetallicRoughness":{"baseColorFactor":[${fmt(rgba[0])},${fmt(rgba[1])},${fmt(rgba[2])},${fmt(rgba[3])}],"metallicFactor":${fmt(group.metallicFactor)},"roughnessFactor":${fmt(group.roughnessFactor)}}$alphaMode$doubleSidedFlag}"""
            )
            primitives.add(
                """{"attributes":{${attrs.joinToString(",")}},"indices":$idxAcc,"material":$materialIndex}"""
            )
        }

        require(primitives.isNotEmpty()) { "Model contains no valid triangle geometry" }
        align4(binStream)
        val binBytes = binStream.toByteArray()

        val jsonText = buildString {
            append("""{"asset":{"version":"2.0","generator":"Prism3DConverter"},""")
            append(""""scene":0,"scenes":[{"nodes":[0]}],""")
            append(""""nodes":[{"mesh":0,"name":"ModelRoot"}],""")
            append(""""meshes":[{"name":"Mesh","primitives":[${primitives.joinToString(",")}]}],""")
            append(""""materials":[${materials.joinToString(",")}],""")
            append(""""buffers":[{"byteLength":${binBytes.size}}],""")
            append(""""bufferViews":[${bufferViews.joinToString(",")}],""")
            append(""""accessors":[${accessors.joinToString(",")}]}""")
        }

        val jsonRaw = jsonText.toByteArray(Charsets.UTF_8)
        val jsonPadding = (4 - (jsonRaw.size % 4)) % 4
        val jsonChunkLen = jsonRaw.size + jsonPadding
        val binChunkLen = binBytes.size

        val totalLen = 12 + 8 + jsonChunkLen + 8 + binChunkLen
        val out = ByteBuffer.allocateDirect(totalLen).order(ByteOrder.LITTLE_ENDIAN)
        out.putInt(GLB_MAGIC)
        out.putInt(GLB_VERSION)
        out.putInt(totalLen)

        out.putInt(jsonChunkLen)
        out.putInt(CHUNK_JSON)
        out.put(jsonRaw)
        repeat(jsonPadding) { out.put(' '.code.toByte()) }

        out.putInt(binChunkLen)
        out.putInt(CHUNK_BIN)
        out.put(binBytes)
        out.flip()

        val stats = ModelStats(
            formatLabel = "GLB",
            vertexCount = totalVertices,
            triangleCount = totalTriangles,
            meshCount = primitives.size,
            hasVertexColors = anyVertexColors,
            boundsMin = overallMin,
            boundsMax = overallMax
        )
        return out to stats
    }

    /**
     * Generates a lightweight architectural studio floor grid GLB at `Y = -0.002` centered at origin
     * using thin double-sided quads compatible with `UbershaderProvider` (zero `filamat` needed).
     */
    fun createStudioGridGlb(
        extent: Float = 3.0f,
        step: Float = 0.5f,
        lineHalfWidth: Float = 0.006f,
        colorRgba: FloatArray = floatArrayOf(0.45f, 0.50f, 0.58f, 0.35f)
    ): ByteBuffer {
        val posList = ArrayList<Float>()
        val idxList = ArrayList<Int>()
        val y = -0.002f

        fun addQuad(x0: Float, z0: Float, x1: Float, z1: Float, x2: Float, z2: Float, x3: Float, z3: Float) {
            val base = posList.size / 3
            posList.addAll(listOf(x0, y, z0, x1, y, z1, x2, y, z2, x3, y, z3))
            idxList.addAll(listOf(base, base + 1, base + 2, base, base + 2, base + 3))
        }

        val count = (extent / step).toInt()
        for (i in -count..count) {
            val coord = i * step
            val hw = if (i == 0) lineHalfWidth * 1.8f else lineHalfWidth
            // Line along Z at x = coord
            addQuad(
                coord - hw, -extent,
                coord + hw, -extent,
                coord + hw, extent,
                coord - hw, extent
            )
            // Line along X at z = coord
            addQuad(
                -extent, coord - hw,
                extent, coord - hw,
                extent, coord + hw,
                -extent, coord + hw
            )
        }

        val positions = posList.toFloatArray()
        val normals = FloatArray(positions.size) { idx -> if (idx % 3 == 1) 1f else 0f }
        val group = ParsedMeshGroup(
            name = "StudioGrid",
            positions = positions,
            normals = normals,
            indices = idxList.toIntArray(),
            baseColorRgba = colorRgba,
            metallicFactor = 0f,
            roughnessFactor = 0.9f,
            doubleSided = true
        )
        return buildGlb(listOf(group)).first
    }

    internal fun computeSmoothNormals(positions: FloatArray, indices: IntArray): FloatArray {
        val normals = FloatArray(positions.size)
        var i = 0
        while (i + 2 < indices.size) {
            val ia = indices[i] * 3
            val ib = indices[i + 1] * 3
            val ic = indices[i + 2] * 3
            i += 3
            if (ia + 2 >= positions.size || ib + 2 >= positions.size || ic + 2 >= positions.size) continue

            val ax = positions[ia]; val ay = positions[ia + 1]; val az = positions[ia + 2]
            val bx = positions[ib]; val by = positions[ib + 1]; val bz = positions[ib + 2]
            val cx = positions[ic]; val cy = positions[ic + 1]; val cz = positions[ic + 2]

            val ux = bx - ax; val uy = by - ay; val uz = bz - az
            val vx = cx - ax; val vy = cy - ay; val vz = cz - az

            val nx = uy * vz - uz * vy
            val ny = uz * vx - ux * vz
            val nz = ux * vy - uy * vx

            normals[ia] += nx; normals[ia + 1] += ny; normals[ia + 2] += nz
            normals[ib] += nx; normals[ib + 1] += ny; normals[ib + 2] += nz
            normals[ic] += nx; normals[ic + 1] += ny; normals[ic + 2] += nz
        }

        var v = 0
        while (v + 2 < normals.size) {
            val nx = normals[v]
            val ny = normals[v + 1]
            val nz = normals[v + 2]
            val len = sqrt(nx * nx + ny * ny + nz * nz)
            if (len > 1e-7f) {
                normals[v] = nx / len
                normals[v + 1] = ny / len
                normals[v + 2] = nz / len
            } else {
                normals[v + 1] = 1f
            }
            v += 3
        }
        return normals
    }

    private fun align4(out: ByteArrayOutputStream) {
        val rem = out.size() % 4
        if (rem != 0) repeat(4 - rem) { out.write(0) }
    }

    private fun fmt(v: Float): String {
        val clean = if (v.isFinite()) (if (abs(v) < 1e-12f) 0f else v) else 0f
        return clean.toString()
    }

    private fun escapeJson(s: String): String =
        s.replace("\\", "\\\\").replace("\"", "\\\"")
}
