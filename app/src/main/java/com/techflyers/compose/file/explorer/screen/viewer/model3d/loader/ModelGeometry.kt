package com.techflyers.compose.file.explorer.screen.viewer.model3d.loader

import java.io.File
import java.nio.ByteBuffer

data class ParsedMeshGroup(
    val name: String,
    val positions: FloatArray,
    val normals: FloatArray? = null,
    val uvs: FloatArray? = null,
    val colorsRgba: FloatArray? = null,
    val indices: IntArray? = null,
    val baseColorRgba: FloatArray = floatArrayOf(0.84f, 0.86f, 0.90f, 1.0f),
    val metallicFactor: Float = 0.08f,
    val roughnessFactor: Float = 0.52f,
    val doubleSided: Boolean = true
)

data class ModelStats(
    val formatLabel: String,
    val vertexCount: Int,
    val triangleCount: Int,
    val meshCount: Int,
    val hasVertexColors: Boolean,
    val boundsMin: FloatArray = floatArrayOf(0f, 0f, 0f),
    val boundsMax: FloatArray = floatArrayOf(0f, 0f, 0f)
)

data class LoadedModelPayload(
    val formatLabel: String,
    val isDirectGltfAsset: Boolean,
    val buffer: ByteBuffer,
    val baseDirectory: File?,
    val stats: ModelStats,
    val externalResources: Map<String, ByteBuffer> = emptyMap()
)
