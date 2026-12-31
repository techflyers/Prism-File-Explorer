package com.techflyers.compose.file.explorer.screen.viewer.model3d.loader

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.w3c.dom.Element
import java.io.BufferedInputStream
import java.io.ByteArrayInputStream
import java.io.DataInputStream
import java.io.EOFException
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.ZipInputStream
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.math.pow

/**
 * Pure-Kotlin 3D mesh loaders covering GLB/glTF, OBJ (+MTL), STL (binary & ASCII),
 * PLY (ASCII & binary LE/BE), 3MF (OPC XML), and OFF.
 */
object ModelParsers {

    private val json = Json { ignoreUnknownKeys = true }

    internal fun readFileToDirectBuffer(file: File): ByteBuffer {
        val size = file.length()
        require(size in 0..Int.MAX_VALUE.toLong()) { "3D model file is too large to map into memory (${size} bytes)" }
        val buf = ByteBuffer.allocateDirect(size.toInt())
        FileInputStream(file).channel.use { ch ->
            while (buf.hasRemaining()) {
                if (ch.read(buf) == -1) break
            }
        }
        buf.flip()
        return buf
    }

    private fun readExternalGltfResources(gltfJsonText: String, baseDir: File?): Map<String, ByteBuffer> {
        if (baseDir == null) return emptyMap()
        return runCatching {
            val root = json.parseToJsonElement(gltfJsonText).jsonObject
            val out = LinkedHashMap<String, ByteBuffer>()
            val canonicalBase = baseDir.canonicalFile
            fun loadUri(uri: String) {
                if (uri.isBlank() || uri.startsWith("data:") || uri in out) return
                val decoded = runCatching { java.net.URLDecoder.decode(uri, "UTF-8") }.getOrDefault(uri)
                val target = File(baseDir, decoded).canonicalFile
                if (target.path.startsWith(canonicalBase.path + File.separator) && target.isFile) {
                    out[uri] = readFileToDirectBuffer(target)
                }
            }
            root["buffers"]?.jsonArray?.forEach { el ->
                el.jsonObject["uri"]?.jsonPrimitive?.content?.let(::loadUri)
            }
            root["images"]?.jsonArray?.forEach { el ->
                el.jsonObject["uri"]?.jsonPrimitive?.content?.let(::loadUri)
            }
            out
        }.getOrDefault(emptyMap())
    }

    fun loadModel(file: File): LoadedModelPayload {
        val ext = file.extension.lowercase()
        return when (ext) {
            "glb" -> {
                val buf = readFileToDirectBuffer(file)
                val stats = inspectGlbBuffer(buf)
                buf.position(0)
                LoadedModelPayload("GLB", true, buf, file.parentFile, stats)
            }

            "gltf" -> {
                val buf = readFileToDirectBuffer(file)
                val copy = ByteArray(buf.remaining())
                buf.get(copy)
                buf.position(0)
                val jsonText = copy.toString(Charsets.UTF_8)
                val stats = inspectGltfJson(jsonText)
                val externalResources = readExternalGltfResources(jsonText, file.parentFile)
                LoadedModelPayload("glTF", true, buf, file.parentFile, stats, externalResources)
            }

            "obj" -> {
                val groups = parseObj(file.readText(), file.parentFile)
                val (buf, baseStats) = ModelToGlbConverter.buildGlb(groups)
                LoadedModelPayload("OBJ", false, buf, file.parentFile, baseStats.copy(formatLabel = "Wavefront OBJ"))
            }

            "stl" -> {
                val bytes = file.readBytes()
                val groups = parseStl(bytes)
                val (buf, baseStats) = ModelToGlbConverter.buildGlb(groups)
                LoadedModelPayload("STL", false, buf, file.parentFile, baseStats.copy(formatLabel = "STL"))
            }

            "ply" -> {
                val bytes = file.readBytes()
                val groups = parsePly(bytes)
                val (buf, baseStats) = ModelToGlbConverter.buildGlb(groups)
                LoadedModelPayload("PLY", false, buf, file.parentFile, baseStats.copy(formatLabel = "PLY"))
            }

            "3mf" -> {
                val groups = FileInputStream(file).use { parse3mf(it) }
                val (buf, baseStats) = ModelToGlbConverter.buildGlb(groups)
                LoadedModelPayload("3MF", false, buf, file.parentFile, baseStats.copy(formatLabel = "3MF"))
            }

            "off" -> {
                val groups = parseOff(file.readText())
                val (buf, baseStats) = ModelToGlbConverter.buildGlb(groups)
                LoadedModelPayload("OFF", false, buf, file.parentFile, baseStats.copy(formatLabel = "OFF"))
            }

            else -> error("Unsupported 3D format: .$ext")
        }
    }

    fun inspectQuickMetadata(file: File): ModelStats? {
        if (!file.isFile || file.length() <= 0L) return null
        return runCatching {
            when (val ext = file.extension.lowercase()) {
                "glb" -> inspectGlbHeaderFromFile(file)
                "gltf" -> if (file.length() < 12 * 1024 * 1024) inspectGltfJson(file.readText()) else ModelStats("glTF", 0, 0, 0, false)
                "stl" -> {
                    val header = ByteArray(minOf(file.length(), 4096L).toInt())
                    FileInputStream(file).use { it.read(header) }
                    val headerText = header.toString(Charsets.UTF_8)
                    val looksAscii = headerText.trimStart().startsWith("solid") &&
                        "facet normal" in headerText
                    if (!looksAscii && file.length() >= 84L) {
                        val tris = ByteBuffer.wrap(header, 80, 4).order(ByteOrder.LITTLE_ENDIAN).int
                        ModelStats("STL (Binary)", tris * 3, tris, 1, false)
                    } else if (file.length() <= 8 * 1024 * 1024) {
                        loadModel(file).stats
                    } else {
                        ModelStats("STL (ASCII)", 0, 0, 1, false)
                    }
                }
                "obj", "ply", "3mf", "off" -> {
                    if (file.length() <= 10 * 1024 * 1024) {
                        loadModel(file).stats
                    } else {
                        ModelStats(ext.uppercase(), 0, 0, 1, false)
                    }
                }
                else -> null
            }
        }.getOrNull()
    }

    private fun inspectGlbHeaderFromFile(file: File): ModelStats {
        val len = file.length()
        if (len < 20L) return ModelStats("GLB", 0, 0, 0, false)
        FileInputStream(file).use { fis ->
            val header = ByteArray(20)
            var readTotal = 0
            while (readTotal < header.size) {
                val r = fis.read(header, readTotal, header.size - readTotal)
                if (r <= 0) return ModelStats("GLB", 0, 0, 0, false)
                readTotal += r
            }
            val bb = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
            val magic = bb.int
            val version = bb.int
            bb.int // total length
            if (magic != 0x46546C67 || version != 2) return ModelStats("GLB", 0, 0, 0, false)
            val chunkLen = bb.int
            val chunkType = bb.int
            if (chunkType != 0x4E4F534A || chunkLen <= 0 || 20L + chunkLen > len || chunkLen > 32 * 1024 * 1024) {
                return ModelStats("GLB", 0, 0, 0, false)
            }
            val jsonBytes = ByteArray(chunkLen)
            readTotal = 0
            while (readTotal < chunkLen) {
                val r = fis.read(jsonBytes, readTotal, chunkLen - readTotal)
                if (r <= 0) return ModelStats("GLB", 0, 0, 0, false)
                readTotal += r
            }
            return inspectGltfJson(String(jsonBytes, Charsets.UTF_8), formatLabel = "GLB (glTF 2.0)")
        }
    }

    internal fun inspectGlbBuffer(buffer: ByteBuffer): ModelStats {
        val slice = buffer.duplicate().order(ByteOrder.LITTLE_ENDIAN)
        if (slice.remaining() < 20) return ModelStats("GLB", 0, 0, 0, false)
        val magic = slice.int
        val version = slice.int
        slice.int // total length
        if (magic != 0x46546C67 || version != 2) return ModelStats("GLB", 0, 0, 0, false)
        val chunkLen = slice.int
        val chunkType = slice.int
        if (chunkType != 0x4E4F534A || chunkLen <= 0 || chunkLen > slice.remaining()) {
            return ModelStats("GLB", 0, 0, 0, false)
        }
        val jsonBytes = ByteArray(chunkLen)
        slice.get(jsonBytes)
        return inspectGltfJson(String(jsonBytes, Charsets.UTF_8), formatLabel = "GLB (glTF 2.0)")
    }

    internal fun inspectGlbBytes(bytes: ByteArray): ModelStats = inspectGlbBuffer(ByteBuffer.wrap(bytes))

    internal fun inspectGltfJson(jsonText: String, formatLabel: String = "glTF 2.0"): ModelStats {
        return runCatching {
            val root = json.parseToJsonElement(jsonText).jsonObject
            val meshes = root["meshes"]?.jsonArray ?: return@runCatching ModelStats(formatLabel, 0, 0, 0, false)
            val accessors = root["accessors"]?.jsonArray
            var verts = 0
            var tris = 0
            var primCount = 0
            var hasColors = false
            meshes.forEach { m ->
                m.jsonObject["primitives"]?.jsonArray?.forEach { p ->
                    primCount++
                    val po = p.jsonObject
                    val attrs = po["attributes"]?.jsonObject
                    if (attrs?.containsKey("COLOR_0") == true) hasColors = true
                    val posIdx = attrs?.get("POSITION")?.jsonPrimitive?.int
                    val idxIdx = po["indices"]?.jsonPrimitive?.int
                    val vCount = posIdx?.let { accessors?.getOrNull(it)?.jsonObject?.get("count")?.jsonPrimitive?.int } ?: 0
                    val iCount = idxIdx?.let { accessors?.getOrNull(it)?.jsonObject?.get("count")?.jsonPrimitive?.int }
                    verts += vCount
                    tris += (iCount ?: vCount) / 3
                }
            }
            ModelStats(formatLabel, verts, tris, primCount, hasColors)
        }.getOrDefault(ModelStats(formatLabel, 0, 0, 0, false))
    }

    internal fun parseObj(text: String, baseDir: File? = null): List<ParsedMeshGroup> {
        val rawPositions = ArrayList<Float>()
        val rawNormals = ArrayList<Float>()
        val rawUvs = ArrayList<Float>()
        val materials = HashMap<String, ObjMaterial>()

        data class MeshAccum(
            val name: String,
            val material: ObjMaterial,
            val pos: ArrayList<Float> = ArrayList(),
            val norm: ArrayList<Float> = ArrayList(),
            val uv: ArrayList<Float> = ArrayList(),
            val idx: ArrayList<Int> = ArrayList(),
            val cache: HashMap<String, Int> = HashMap(),
            var hasNormals: Boolean = false,
            var hasUvs: Boolean = false
        )

        var currentMatName = "default"
        val buckets = LinkedHashMap<String, MeshAccum>()

        fun bucketFor(name: String): MeshAccum = buckets.getOrPut(name) {
            MeshAccum(name, materials[name] ?: ObjMaterial(name))
        }

        text.lineSequence().forEach { rawLine ->
            val line = rawLine.substringBefore('#').trim()
            if (line.isEmpty()) return@forEach
            val parts = line.split(Regex("\\s+"))
            when (parts[0]) {
                "mtllib" -> {
                    val mtlName = line.removePrefix("mtllib").trim()
                    if (baseDir != null && mtlName.isNotEmpty()) {
                        val mtlFile = File(baseDir, mtlName)
                        if (mtlFile.isFile) parseMtl(mtlFile.readText(), materials)
                    }
                }
                "usemtl" -> {
                    currentMatName = parts.getOrNull(1) ?: "default"
                }
                "v" -> if (parts.size >= 4) {
                    rawPositions.add(parts[1].toFloatOrNull() ?: 0f)
                    rawPositions.add(parts[2].toFloatOrNull() ?: 0f)
                    rawPositions.add(parts[3].toFloatOrNull() ?: 0f)
                }
                "vn" -> if (parts.size >= 4) {
                    rawNormals.add(parts[1].toFloatOrNull() ?: 0f)
                    rawNormals.add(parts[2].toFloatOrNull() ?: 0f)
                    rawNormals.add(parts[3].toFloatOrNull() ?: 0f)
                }
                "vt" -> if (parts.size >= 3) {
                    rawUvs.add(parts[1].toFloatOrNull() ?: 0f)
                    rawUvs.add(1f - (parts[2].toFloatOrNull() ?: 0f))
                }
                "f" -> if (parts.size >= 4) {
                    val bucket = bucketFor(currentMatName)
                    val vCount = rawPositions.size / 3
                    val tCount = rawUvs.size / 2
                    val nCount = rawNormals.size / 3
                    val faceVerts = ArrayList<Int>(parts.size - 1)
                    for (pIdx in 1 until parts.size) {
                        val tok = parts[pIdx]
                        val mapped = bucket.cache.getOrPut(tok) {
                            val comps = tok.split('/')
                            val vi = resolveObjIndex(comps.getOrNull(0)?.toIntOrNull() ?: 0, vCount)
                            val ti = resolveObjIndex(comps.getOrNull(1)?.toIntOrNull() ?: 0, tCount)
                            val ni = resolveObjIndex(comps.getOrNull(2)?.toIntOrNull() ?: 0, nCount)
                            val newIdx = bucket.pos.size / 3
                            if (vi in 0 until vCount) {
                                bucket.pos.add(rawPositions[vi * 3])
                                bucket.pos.add(rawPositions[vi * 3 + 1])
                                bucket.pos.add(rawPositions[vi * 3 + 2])
                            } else {
                                bucket.pos.add(0f); bucket.pos.add(0f); bucket.pos.add(0f)
                            }
                            if (ti in 0 until tCount) {
                                bucket.hasUvs = true
                                bucket.uv.add(rawUvs[ti * 2])
                                bucket.uv.add(rawUvs[ti * 2 + 1])
                            } else {
                                bucket.uv.add(0f); bucket.uv.add(0f)
                            }
                            if (ni in 0 until nCount) {
                                bucket.hasNormals = true
                                bucket.norm.add(rawNormals[ni * 3])
                                bucket.norm.add(rawNormals[ni * 3 + 1])
                                bucket.norm.add(rawNormals[ni * 3 + 2])
                            } else {
                                bucket.norm.add(0f); bucket.norm.add(1f); bucket.norm.add(0f)
                            }
                            newIdx
                        }
                        faceVerts.add(mapped)
                    }
                    // Fan-triangulate polygons
                    for (k in 1 until faceVerts.size - 1) {
                        bucket.idx.add(faceVerts[0])
                        bucket.idx.add(faceVerts[k])
                        bucket.idx.add(faceVerts[k + 1])
                    }
                }
            }
        }

        return buckets.values.filter { it.idx.isNotEmpty() }.map { b ->
            ParsedMeshGroup(
                name = b.name,
                positions = b.pos.toFloatArray(),
                normals = if (b.hasNormals && b.norm.size == b.pos.size) b.norm.toFloatArray() else null,
                uvs = if (b.hasUvs) b.uv.toFloatArray() else null,
                indices = b.idx.toIntArray(),
                baseColorRgba = floatArrayOf(b.material.r, b.material.g, b.material.b, b.material.alpha),
                roughnessFactor = b.material.roughness
            )
        }
    }

    private data class ObjMaterial(
        val name: String,
        var r: Float = 0.84f,
        var g: Float = 0.86f,
        var b: Float = 0.90f,
        var alpha: Float = 1.0f,
        var roughness: Float = 0.52f
    )

    private fun parseMtl(mtlText: String, out: MutableMap<String, ObjMaterial>) {
        var cur: ObjMaterial? = null
        mtlText.lineSequence().forEach { raw ->
            val line = raw.substringBefore('#').trim()
            if (line.isEmpty()) return@forEach
            val parts = line.split(Regex("\\s+"))
            when (parts[0]) {
                "newmtl" -> {
                    val name = parts.getOrNull(1) ?: return@forEach
                    cur = out.getOrPut(name) { ObjMaterial(name) }
                }
                "Kd" -> if (parts.size >= 4) {
                    cur?.apply {
                        r = (parts[1].toFloatOrNull() ?: 0.8f).coerceIn(0f, 1f)
                        g = (parts[2].toFloatOrNull() ?: 0.8f).coerceIn(0f, 1f)
                        b = (parts[3].toFloatOrNull() ?: 0.8f).coerceIn(0f, 1f)
                    }
                }
                "d" -> parts.getOrNull(1)?.toFloatOrNull()?.let { cur?.alpha = it.coerceIn(0f, 1f) }
                "Tr" -> parts.getOrNull(1)?.toFloatOrNull()?.let { cur?.alpha = (1f - it).coerceIn(0f, 1f) }
                "Ns" -> parts.getOrNull(1)?.toFloatOrNull()?.let { ns ->
                    cur?.roughness = (1f - (ns / 1000f).coerceIn(0f, 1f).pow(0.4f)).coerceIn(0.12f, 0.95f)
                }
            }
        }
    }

    private fun resolveObjIndex(raw: Int, count: Int): Int =
        when {
            raw > 0 -> raw - 1
            raw < 0 -> count + raw
            else -> -1
        }

    internal fun parseStl(bytes: ByteArray): List<ParsedMeshGroup> {
        require(bytes.size >= 15) { "Invalid STL file" }
        val headText = String(bytes, 0, minOf(bytes.size, 4096), Charsets.UTF_8)
        val isBinarySizeMatch = bytes.size >= 84 &&
            (ByteBuffer.wrap(bytes, 80, 4).order(ByteOrder.LITTLE_ENDIAN).int.toLong() * 50L + 84L == bytes.size.toLong())
        val isAscii = !isBinarySizeMatch && headText.trimStart().startsWith("solid") && "facet normal" in headText

        return if (isAscii) parseAsciiStl(bytes.toString(Charsets.UTF_8)) else parseBinaryStl(bytes)
    }

    private fun parseBinaryStl(bytes: ByteArray): List<ParsedMeshGroup> {
        val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        bb.position(80)
        val triCount = bb.int.coerceAtLeast(0)
        val maxPossible = ((bytes.size - 84) / 50).coerceAtLeast(0)
        val safeTris = minOf(triCount, maxPossible)
        val positions = FloatArray(safeTris * 9)
        val normals = FloatArray(safeTris * 9)

        for (t in 0 until safeTris) {
            val nx = bb.float; val ny = bb.float; val nz = bb.float
            val base = t * 9
            for (v in 0 until 3) {
                positions[base + v * 3] = bb.float
                positions[base + v * 3 + 1] = bb.float
                positions[base + v * 3 + 2] = bb.float
                normals[base + v * 3] = nx
                normals[base + v * 3 + 1] = ny
                normals[base + v * 3 + 2] = nz
            }
            bb.short // attribute byte count
        }

        val indices = IntArray(safeTris * 3) { it }
        // Recompute normals cleanly if binary header stored all-zero facet normals.
        val hasAnyNormal = normals.any { it != 0f }
        return listOf(
            ParsedMeshGroup(
                name = "STLMesh",
                positions = positions,
                normals = if (hasAnyNormal) normals else null,
                indices = indices
            )
        )
    }

    private fun parseAsciiStl(text: String): List<ParsedMeshGroup> {
        val pos = ArrayList<Float>()
        val norm = ArrayList<Float>()
        var nx = 0f; var ny = 1f; var nz = 0f
        text.lineSequence().forEach { raw ->
            val parts = raw.trim().split(Regex("\\s+"))
            when {
                parts.size >= 5 && parts[0] == "facet" && parts[1] == "normal" -> {
                    nx = parts[2].toFloatOrNull() ?: 0f
                    ny = parts[3].toFloatOrNull() ?: 1f
                    nz = parts[4].toFloatOrNull() ?: 0f
                }
                parts.size >= 4 && parts[0] == "vertex" -> {
                    pos.add(parts[1].toFloatOrNull() ?: 0f)
                    pos.add(parts[2].toFloatOrNull() ?: 0f)
                    pos.add(parts[3].toFloatOrNull() ?: 0f)
                    norm.add(nx); norm.add(ny); norm.add(nz)
                }
            }
        }
        val vertCount = (pos.size / 3 / 3) * 3
        val indices = IntArray(vertCount) { it }
        return listOf(
            ParsedMeshGroup(
                name = "STLMesh",
                positions = pos.subList(0, vertCount * 3).toFloatArray(),
                normals = norm.subList(0, vertCount * 3).toFloatArray(),
                indices = indices
            )
        )
    }

    internal fun parsePly(bytes: ByteArray): List<ParsedMeshGroup> {
        // Locate end_header\n
        val marker = "end_header"
        var headerEndByte = -1
        val scanLimit = minOf(bytes.size, 64 * 1024)
        val headPreview = String(bytes, 0, scanLimit, Charsets.ISO_8859_1)
        val mIdx = headPreview.indexOf(marker)
        require(mIdx >= 0) { "Invalid PLY header" }
        var nl = mIdx + marker.length
        if (nl < bytes.size && bytes[nl] == '\r'.code.toByte()) nl++
        if (nl < bytes.size && bytes[nl] == '\n'.code.toByte()) nl++
        headerEndByte = nl

        val headerLines = headPreview.substring(0, mIdx).lines()
        var format = "ascii"
        var vertexCount = 0
        var faceCount = 0
        var currentElem = ""

        data class Prop(val name: String, val type: String, val isList: Boolean = false, val countType: String = "", val itemType: String = "")
        val vertexProps = ArrayList<Prop>()
        val faceProps = ArrayList<Prop>()

        for (rawLine in headerLines) {
            val parts = rawLine.trim().split(Regex("\\s+"))
            when (parts.firstOrNull()) {
                "format" -> format = parts.getOrNull(1) ?: "ascii"
                "element" -> {
                    currentElem = parts.getOrNull(1) ?: ""
                    val cnt = parts.getOrNull(2)?.toIntOrNull() ?: 0
                    if (currentElem == "vertex") vertexCount = cnt else if (currentElem == "face") faceCount = cnt
                }
                "property" -> {
                    val list = if (parts.getOrNull(1) == "list" && parts.size >= 5) {
                        Prop(parts[4], "list", true, parts[2], parts[3])
                    } else if (parts.size >= 3) {
                        Prop(parts[2], parts[1])
                    } else null
                    if (list != null) {
                        if (currentElem == "vertex") vertexProps.add(list) else if (currentElem == "face") faceProps.add(list)
                    }
                }
            }
        }

        val positions = FloatArray(vertexCount * 3)
        var hasColors = vertexProps.any { it.name in setOf("red", "green", "blue", "r", "g", "b") }
        var hasNormals = vertexProps.any { it.name == "nx" } && vertexProps.any { it.name == "ny" } && vertexProps.any { it.name == "nz" }
        val colors = if (hasColors) FloatArray(vertexCount * 4) { idx -> if (idx % 4 == 3) 1f else 1f } else null
        val normals = if (hasNormals) FloatArray(vertexCount * 3) else null
        val indices = ArrayList<Int>(faceCount * 3)

        if (format == "ascii") {
            val bodyLines = String(bytes, headerEndByte, bytes.size - headerEndByte, Charsets.UTF_8)
                .lineSequence()
                .map { it.trim() }
                .filter { it.isNotEmpty() && !it.startsWith("comment") }
                .iterator()

            for (v in 0 until vertexCount) {
                if (!bodyLines.hasNext()) break
                val cols = bodyLines.next().split(Regex("\\s+"))
                vertexProps.forEachIndexed { pi, prop ->
                    val rawVal = cols.getOrNull(pi)?.toFloatOrNull() ?: 0f
                    assignPlyVertexProp(prop.name, prop.type, rawVal, v, positions, normals, colors)
                }
            }
            for (f in 0 until faceCount) {
                if (!bodyLines.hasNext()) break
                val cols = bodyLines.next().split(Regex("\\s+"))
                val n = cols.firstOrNull()?.toIntOrNull() ?: continue
                if (n >= 3 && cols.size > n) {
                    val v0 = cols[1].toIntOrNull() ?: 0
                    for (k in 1 until n - 1) {
                        indices.add(v0)
                        indices.add(cols[1 + k].toIntOrNull() ?: 0)
                        indices.add(cols[2 + k].toIntOrNull() ?: 0)
                    }
                }
            }
        } else {
            val bigEndian = format.contains("big_endian")
            val dis = DataInputStream(BufferedInputStream(ByteArrayInputStream(bytes, headerEndByte, bytes.size - headerEndByte)))
            for (v in 0 until vertexCount) {
                for (prop in vertexProps) {
                    val fVal = readPlyScalar(dis, prop.type, bigEndian)
                    assignPlyVertexProp(prop.name, prop.type, fVal, v, positions, normals, colors)
                }
            }
            for (f in 0 until faceCount) {
                for (prop in faceProps) {
                    if (prop.isList) {
                        val cnt = readPlyScalar(dis, prop.countType, bigEndian).toInt()
                        if (cnt <= 0) continue
                        val listIndices = IntArray(cnt) { readPlyScalar(dis, prop.itemType, bigEndian).toInt() }
                        if (prop.name == "vertex_indices" || prop.name == "vertex_index") {
                            for (k in 1 until cnt - 1) {
                                indices.add(listIndices[0])
                                indices.add(listIndices[k])
                                indices.add(listIndices[k + 1])
                            }
                        }
                    } else {
                        readPlyScalar(dis, prop.type, bigEndian)
                    }
                }
            }
        }

        // Handle point-cloud PLY cleanly (synthesizes degenerate/small triangles only if no faces -> guard cleanly)
        require(indices.isNotEmpty()) { "PLY contains no triangle faces" }
        return listOf(
            ParsedMeshGroup(
                name = "PLYMesh",
                positions = positions,
                normals = normals,
                colorsRgba = colors,
                indices = indices.toIntArray()
            )
        )
    }

    private fun assignPlyVertexProp(
        name: String,
        type: String,
        rawVal: Float,
        v: Int,
        positions: FloatArray,
        normals: FloatArray?,
        colors: FloatArray?
    ) {
        val colorNorm = if (type in setOf("uchar", "uint8")) (rawVal / 255f).coerceIn(0f, 1f) else rawVal.coerceIn(0f, 1f)
        when (name) {
            "x" -> positions[v * 3] = rawVal
            "y" -> positions[v * 3 + 1] = rawVal
            "z" -> positions[v * 3 + 2] = rawVal
            "nx" -> normals?.set(v * 3, rawVal)
            "ny" -> normals?.set(v * 3 + 1, rawVal)
            "nz" -> normals?.set(v * 3 + 2, rawVal)
            "red", "r" -> colors?.set(v * 4, colorNorm)
            "green", "g" -> colors?.set(v * 4 + 1, colorNorm)
            "blue", "b" -> colors?.set(v * 4 + 2, colorNorm)
            "alpha", "a" -> colors?.set(v * 4 + 3, colorNorm)
        }
    }

    private fun readPlyScalar(dis: DataInputStream, type: String, bigEndian: Boolean): Float {
        return when (type) {
            "char", "int8" -> dis.readByte().toFloat()
            "uchar", "uint8" -> dis.readUnsignedByte().toFloat()
            "short", "int16" -> (if (bigEndian) dis.readShort() else java.lang.Short.reverseBytes(dis.readShort())).toFloat()
            "ushort", "uint16" -> {
                val s = if (bigEndian) dis.readShort() else java.lang.Short.reverseBytes(dis.readShort())
                (s.toInt() and 0xFFFF).toFloat()
            }
            "int", "int32" -> (if (bigEndian) dis.readInt() else Integer.reverseBytes(dis.readInt())).toFloat()
            "uint", "uint32" -> {
                val i = if (bigEndian) dis.readInt() else Integer.reverseBytes(dis.readInt())
                (i.toLong() and 0xFFFFFFFFL).toFloat()
            }
            "float", "float32" -> {
                val bits = if (bigEndian) dis.readInt() else Integer.reverseBytes(dis.readInt())
                java.lang.Float.intBitsToFloat(bits)
            }
            "double", "float64" -> {
                val bits = if (bigEndian) dis.readLong() else java.lang.Long.reverseBytes(dis.readLong())
                java.lang.Double.longBitsToDouble(bits).toFloat()
            }
            else -> throw EOFException("Unsupported PLY type: $type")
        }
    }

    internal fun parseOff(text: String): List<ParsedMeshGroup> {
        val lines = text.lineSequence()
            .map { it.substringBefore('#').trim() }
            .filter { it.isNotEmpty() }
            .iterator()
        require(lines.hasNext()) { "Empty OFF file" }
        val header = lines.next()
        val hasColors = header.contains('C')
        val countsParts = lines.next().split(Regex("\\s+"))
        val vertCount = countsParts[0].toInt()
        val faceCount = countsParts[1].toInt()

        val positions = FloatArray(vertCount * 3)
        val colors = if (hasColors) FloatArray(vertCount * 4) { if (it % 4 == 3) 1f else 0.85f } else null
        for (v in 0 until vertCount) {
            if (!lines.hasNext()) break
            val cols = lines.next().split(Regex("\\s+"))
            positions[v * 3] = cols.getOrNull(0)?.toFloatOrNull() ?: 0f
            positions[v * 3 + 1] = cols.getOrNull(1)?.toFloatOrNull() ?: 0f
            positions[v * 3 + 2] = cols.getOrNull(2)?.toFloatOrNull() ?: 0f
            if (hasColors && cols.size >= 6) {
                val r = cols[3].toFloatOrNull() ?: 1f
                val g = cols[4].toFloatOrNull() ?: 1f
                val b = cols[5].toFloatOrNull() ?: 1f
                val norm = if (r > 1f || g > 1f || b > 1f) 1f / 255f else 1f
                colors!![v * 4] = (r * norm).coerceIn(0f, 1f)
                colors[v * 4 + 1] = (g * norm).coerceIn(0f, 1f)
                colors[v * 4 + 2] = (b * norm).coerceIn(0f, 1f)
            }
        }

        val indices = ArrayList<Int>(faceCount * 3)
        for (f in 0 until faceCount) {
            if (!lines.hasNext()) break
            val cols = lines.next().split(Regex("\\s+"))
            val n = cols.firstOrNull()?.toIntOrNull() ?: continue
            if (n >= 3 && cols.size > n) {
                val v0 = cols[1].toIntOrNull() ?: 0
                for (k in 1 until n - 1) {
                    indices.add(v0)
                    indices.add(cols[1 + k].toIntOrNull() ?: 0)
                    indices.add(cols[2 + k].toIntOrNull() ?: 0)
                }
            }
        }

        return listOf(
            ParsedMeshGroup(
                name = "OFFMesh",
                positions = positions,
                colorsRgba = colors,
                indices = indices.toIntArray()
            )
        )
    }

    internal fun parse3mf(inputStream: InputStream): List<ParsedMeshGroup> {
        val groups = ArrayList<ParsedMeshGroup>()
        ZipInputStream(BufferedInputStream(inputStream)).use { zis ->
            while (true) {
                val entry = zis.nextEntry ?: break
                if (entry.name.endsWith(".model", ignoreCase = true)) {
                    groups.addAll(parse3mfModelXml(zis.readBytes()))
                }
                zis.closeEntry()
            }
        }
        require(groups.isNotEmpty()) { "No 3D mesh objects found in 3MF archive" }
        return groups
    }

    private fun parse3mfModelXml(xmlBytes: ByteArray): List<ParsedMeshGroup> {
        val groups = ArrayList<ParsedMeshGroup>()
        val doc = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = false
        }.newDocumentBuilder().parse(ByteArrayInputStream(xmlBytes))

        val meshNodes = doc.getElementsByTagName("mesh")
        for (m in 0 until meshNodes.length) {
            val meshEl = meshNodes.item(m) as? Element ?: continue
            val vertexNodes = meshEl.getElementsByTagName("vertex")
            val triNodes = meshEl.getElementsByTagName("triangle")
            if (vertexNodes.length == 0 || triNodes.length == 0) continue

            val verts = FloatArray(vertexNodes.length * 3)
            for (v in 0 until vertexNodes.length) {
                val vEl = vertexNodes.item(v) as? Element ?: continue
                verts[v * 3] = vEl.getAttribute("x").toFloatOrNull() ?: 0f
                verts[v * 3 + 1] = vEl.getAttribute("y").toFloatOrNull() ?: 0f
                verts[v * 3 + 2] = vEl.getAttribute("z").toFloatOrNull() ?: 0f
            }

            val tris = IntArray(triNodes.length * 3)
            for (t in 0 until triNodes.length) {
                val tEl = triNodes.item(t) as? Element ?: continue
                tris[t * 3] = tEl.getAttribute("v1").toIntOrNull() ?: 0
                tris[t * 3 + 1] = tEl.getAttribute("v2").toIntOrNull() ?: 0
                tris[t * 3 + 2] = tEl.getAttribute("v3").toIntOrNull() ?: 0
            }

            groups.add(
                ParsedMeshGroup(
                    name = "3MFObject_${m + 1}",
                    positions = verts,
                    indices = tris
                )
            )
        }
        return groups
    }
}
