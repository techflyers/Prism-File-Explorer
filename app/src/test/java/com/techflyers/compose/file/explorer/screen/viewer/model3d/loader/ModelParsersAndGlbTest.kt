package com.techflyers.compose.file.explorer.screen.viewer.model3d.loader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ModelParsersAndGlbTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun assertValidGlb(buf: ByteBuffer) {
        val copy = buf.duplicate().order(ByteOrder.LITTLE_ENDIAN)
        assertTrue(copy.remaining() >= 28)
        assertEquals(0x46546C67, copy.int) // glTF magic
        assertEquals(2, copy.int)          // version 2
        val totalLen = copy.int
        assertEquals(copy.capacity(), totalLen)
        val jsonLen = copy.int
        assertEquals(0x4E4F534A, copy.int) // JSON chunk
        assertTrue(jsonLen > 0)
    }

    @Test
    fun parsesObjWithMtlAndBuildsValidGlb() {
        val dir = tempFolder.newFolder("obj_model")
        File(dir, "cube.mtl").writeText(
            """
            newmtl Steel
            Kd 0.6 0.7 0.8
            Ns 400
            """.trimIndent()
        )
        val objFile = File(dir, "quad.obj").apply {
            writeText(
                """
                mtllib cube.mtl
                v 0 0 0
                v 1 0 0
                v 1 1 0
                v 0 1 0
                usemtl Steel
                f 1 2 3 4
                """.trimIndent()
            )
        }
        val payload = ModelParsers.loadModel(objFile)
        assertEquals("Wavefront OBJ", payload.stats.formatLabel)
        assertEquals(4, payload.stats.vertexCount)
        assertEquals(2, payload.stats.triangleCount) // quad split into 2 tris
        assertValidGlb(payload.buffer)
    }

    @Test
    fun parsesBinaryStlEvenWhenHeaderStartsWithSolid() {
        // 80-byte header starting with "solid ", 1 triangle (84 + 50 = 134 bytes)
        val bb = ByteBuffer.allocate(134).order(ByteOrder.LITTLE_ENDIAN)
        val header = "solid binary_quirk".toByteArray()
        bb.put(header)
        bb.position(80)
        bb.putInt(1)
        bb.putFloat(0f); bb.putFloat(0f); bb.putFloat(1f)
        bb.putFloat(0f); bb.putFloat(0f); bb.putFloat(0f)
        bb.putFloat(1f); bb.putFloat(0f); bb.putFloat(0f)
        bb.putFloat(0f); bb.putFloat(1f); bb.putFloat(0f)
        bb.putShort(0)

        val groups = ModelParsers.parseStl(bb.array())
        val (glb, stats) = ModelToGlbConverter.buildGlb(groups)
        assertEquals(3, stats.vertexCount)
        assertEquals(1, stats.triangleCount)
        assertValidGlb(glb)
    }

    @Test
    fun parsesAsciiPlyWithColorsAndOffAnd3mf() {
        val ply = """
            ply
            format ascii 1.0
            element vertex 3
            property float x
            property float y
            property float z
            property uchar red
            property uchar green
            property uchar blue
            element face 1
            property list uchar int vertex_indices
            end_header
            0 0 0 255 0 0
            1 0 0 0 255 0
            0 1 0 0 0 255
            3 0 1 2
        """.trimIndent().toByteArray()
        val (plyGlb, plyStats) = ModelToGlbConverter.buildGlb(ModelParsers.parsePly(ply))
        assertTrue(plyStats.hasVertexColors)
        assertEquals(1, plyStats.triangleCount)
        assertValidGlb(plyGlb)

        val off = """
            COFF
            3 1 0
            0 0 0 255 0 0
            1 0 0 0 255 0
            0 1 0 0 0 255
            3 0 1 2 1.0 0.5 0.0
        """.trimIndent()
        val (offGlb, offStats) = ModelToGlbConverter.buildGlb(ModelParsers.parseOff(off))
        assertEquals(3, offStats.vertexCount)
        assertEquals(1, offStats.triangleCount)
        assertValidGlb(offGlb)

        val modelXml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <model unit="millimeter">
              <resources>
                <object id="1" type="model">
                  <mesh>
                    <vertices>
                      <vertex x="0" y="0" z="0"/>
                      <vertex x="10" y="0" z="0"/>
                      <vertex x="0" y="10" z="0"/>
                    </vertices>
                    <triangles>
                      <triangle v1="0" v2="1" v3="2"/>
                    </triangles>
                  </mesh>
                </object>
              </resources>
            </model>
        """.trimIndent().toByteArray()
        val mfOut = ByteArrayOutputStream()
        ZipOutputStream(mfOut).use { zos ->
            zos.putNextEntry(ZipEntry("3D/3dmodel.model"))
            zos.write(modelXml)
            zos.closeEntry()
        }
        val (mfGlb, mfStats) = ModelToGlbConverter.buildGlb(ModelParsers.parse3mf(ByteArrayInputStream(mfOut.toByteArray())))
        assertEquals(3, mfStats.vertexCount)
        assertEquals(1, mfStats.triangleCount)
        assertValidGlb(mfGlb)
    }

    @Test
    fun buildsValidStudioGridGlb() {
        val gridBuf = ModelToGlbConverter.createStudioGridGlb()
        assertValidGlb(gridBuf)
    }
}
