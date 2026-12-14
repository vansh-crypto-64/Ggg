package com.example.engine.rendering

import android.graphics.Bitmap
import com.example.engine.math.Vec2
import com.example.engine.math.Vec3
import com.example.engine.mesh.EdgeKey
import com.example.engine.mesh.Face3D
import com.example.engine.mesh.Mesh3D
import kotlin.math.*

class TextureBuffer(
    val size: Int = 256,
    val pixels: IntArray = createDefaultTexture(size)
) {
    fun copy(): TextureBuffer = TextureBuffer(size, pixels.copyOf())

    fun paintAtUv(
        u: Float,
        v: Float,
        radiusNorm: Float,
        argbColor: Int,
        opacity: Float = 0.85f,
        eraser: Boolean = false
    ) {
        val cx = (u.coerceIn(0f, 1f) * (size - 1))
        val cy = (v.coerceIn(0f, 1f) * (size - 1))
        val radPx = (radiusNorm * size).coerceIn(1.5f, size * 0.35f)
        val rInt = ceil(radPx).toInt()

        val targetColor = if (eraser) packRgb(218, 224, 232) else argbColor
        val sr = (targetColor ushr 16) and 0xFF
        val sg = (targetColor ushr 8) and 0xFF
        val sb = targetColor and 0xFF

        val minX = max(0, floor(cx - rInt).toInt())
        val maxX = min(size - 1, ceil(cx + rInt).toInt())
        val minY = max(0, floor(cy - rInt).toInt())
        val maxY = min(size - 1, ceil(cy + rInt).toInt())

        for (y in minY..maxY) {
            val dy = y - cy
            for (x in minX..maxX) {
                val dx = x - cx
                val dist = sqrt(dx * dx + dy * dy)
                if (dist > radPx) continue
                val falloff = 1f - (dist / radPx)
                val alpha = (falloff * falloff * opacity).coerceIn(0f, 1f)
                val idx = y * size + x
                val dst = pixels[idx]
                val dr = (dst ushr 16) and 0xFF
                val dg = (dst ushr 8) and 0xFF
                val db = dst and 0xFF
                val nr = (dr + (sr - dr) * alpha).roundToInt().coerceIn(0, 255)
                val ng = (dg + (sg - dg) * alpha).roundToInt().coerceIn(0, 255)
                val nb = (db + (sb - db) * alpha).roundToInt().coerceIn(0, 255)
                pixels[idx] = packRgb(nr, ng, nb)
            }
        }
    }

    fun sampleRgb(u: Float, v: Float): Vec3 {
        val x = (u.coerceIn(0f, 0.999f) * (size - 1)).toInt()
        val y = (v.coerceIn(0f, 0.999f) * (size - 1)).toInt()
        val c = pixels[y * size + x]
        return Vec3(
            ((c ushr 16) and 0xFF) / 255f,
            ((c ushr 8) and 0xFF) / 255f,
            (c and 0xFF) / 255f
        )
    }

    fun toBitmap(): Bitmap {
        return Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888)
    }

    companion object {
        fun packRgb(r: Int, g: Int, b: Int): Int =
            (0xFF shl 24) or ((r and 0xFF) shl 16) or ((g and 0xFF) shl 8) or (b and 0xFF)

        fun createDefaultTexture(size: Int): IntArray {
            val arr = IntArray(size * size)
            for (y in 0 until size) {
                for (x in 0 until size) {
                    val checker = ((x / 16) + (y / 16)) % 2 == 0
                    val border = (x % 32 == 0 || y % 32 == 0)
                    arr[y * size + x] = when {
                        border -> packRgb(175, 186, 200)
                        checker -> packRgb(225, 230, 238)
                        else -> packRgb(205, 212, 222)
                    }
                }
            }
            return arr
        }
    }
}

object UvAndTextureEngine {

    /**
     * Marks or clears UV Seams on selected edges, or sharp dihedral edges (>45°) if none selected.
     */
    fun toggleSeamOnSelection(mesh: Mesh3D, mark: Boolean): Mesh3D {
        val targetEdges = if (mesh.selectedEdges.isNotEmpty()) {
            mesh.selectedEdges
        } else {
            detectSharpEdges(mesh, 42f)
        }
        val updatedSeams = if (mark) mesh.seams + targetEdges else mesh.seams - targetEdges
        return mesh.copy(seams = updatedSeams)
    }

    fun autoMarkSeams(mesh: Mesh3D, angleThresholdDeg: Float = 42f): Mesh3D {
        return mesh.copy(seams = detectSharpEdges(mesh, angleThresholdDeg))
    }

    private fun detectSharpEdges(mesh: Mesh3D, angleDeg: Float): Set<EdgeKey> {
        val adj = mesh.edgeFaceAdjacency()
        val cosThreshold = cos(Math.toRadians(angleDeg.toDouble())).toFloat()
        val seams = LinkedHashSet<EdgeKey>()
        for ((edge, fList) in adj) {
            if (fList.size == 1) {
                seams.add(edge)
            } else if (fList.size >= 2) {
                val n0 = mesh.faceNormal(mesh.faces[fList[0]])
                val n1 = mesh.faceNormal(mesh.faces[fList[1]])
                if (n0.dot(n1) < cosThreshold) {
                    seams.add(edge)
                }
            }
        }
        return seams
    }

    /**
     * Smart UV Project: Clusters faces by dominant projection direction (6-axis or angle limit)
     * and packs UV islands cleanly into [0..1] space without overlapping.
     */
    fun smartUvProject(mesh: Mesh3D): Mesh3D {
        if (mesh.faces.isEmpty()) return mesh
        val islands = Array(6) { mutableListOf<Int>() }
        mesh.faces.forEachIndexed { fIdx, face ->
            val n = mesh.faceNormal(face)
            val ax = abs(n.x)
            val ay = abs(n.y)
            val az = abs(n.z)
            val bucket = when {
                ax >= ay && ax >= az -> if (n.x >= 0f) 0 else 1
                ay >= ax && ay >= az -> if (n.y >= 0f) 2 else 3
                else -> if (n.z >= 0f) 4 else 5
            }
            islands[bucket].add(fIdx)
        }
        val nonEmpty = islands.filter { it.isNotEmpty() }
        return projectAndPackIslands(mesh, nonEmpty)
    }

    /**
     * UV Unwrap using Marked Seams: Flood-fills connected face charts stopping at seam edges,
     * unfolds each chart onto its average tangent plane, and packs islands into [0..1].
     */
    fun unwrapWithSeams(mesh: Mesh3D): Mesh3D {
        if (mesh.faces.isEmpty()) return mesh
        val seams = if (mesh.seams.isNotEmpty()) mesh.seams else detectSharpEdges(mesh, 48f)
        val edgeToFaces = mesh.edgeFaceAdjacency()

        val visited = BooleanArray(mesh.faces.size)
        val islands = mutableListOf<List<Int>>()

        for (start in mesh.faces.indices) {
            if (visited[start]) continue
            val island = mutableListOf<Int>()
            val queue = ArrayDeque<Int>()
            queue.add(start)
            visited[start] = true

            while (queue.isNotEmpty()) {
                val curr = queue.removeFirst()
                island.add(curr)
                for (edge in mesh.faces[curr].edges()) {
                    if (edge in seams) continue
                    for (nbr in edgeToFaces[edge].orEmpty()) {
                        if (!visited[nbr]) {
                            visited[nbr] = true
                            queue.add(nbr)
                        }
                    }
                }
            }
            islands.add(island)
        }

        return projectAndPackIslands(mesh.copy(seams = seams), islands)
    }

    private fun projectAndPackIslands(mesh: Mesh3D, islands: List<List<Int>>): Mesh3D {
        if (islands.isEmpty()) return mesh
        val cols = ceil(sqrt(islands.size.toFloat())).toInt().coerceAtLeast(1)
        val rows = ceil(islands.size / cols.toFloat()).toInt().coerceAtLeast(1)
        val cellW = 1f / cols
        val cellH = 1f / rows
        val pad = 0.08f

        val faceUvsMap = HashMap<Int, List<Vec2>>()
        val vertLatestUv = Array(mesh.vertices.size) { Vec2(0.5f, 0.5f) }

        islands.forEachIndexed { islandIdx, faceIndices ->
            var avgNormal = Vec3.ZERO
            for (fIdx in faceIndices) avgNormal += mesh.faceNormal(mesh.faces[fIdx])
            avgNormal = avgNormal.normalized()

            var tangent = Vec3.UP.cross(avgNormal)
            if (tangent.lengthSquared() < 1e-4f) tangent = Vec3.RIGHT.cross(avgNormal)
            tangent = tangent.normalized()
            val bitangent = avgNormal.cross(tangent).normalized()

            // Project all vertices of this island
            var minU = Float.MAX_VALUE
            var maxU = -Float.MAX_VALUE
            var minV = Float.MAX_VALUE
            var maxV = -Float.MAX_VALUE

            val rawFaceUvs = HashMap<Int, List<Vec2>>()
            for (fIdx in faceIndices) {
                val uvs = mesh.faces[fIdx].indices.map { vIdx ->
                    val p = mesh.vertices[vIdx].pos
                    val u = p.dot(tangent)
                    val v = p.dot(bitangent)
                    if (u < minU) minU = u
                    if (u > maxU) maxU = u
                    if (v < minV) minV = v
                    if (v > maxV) maxV = v
                    Vec2(u, v)
                }
                rawFaceUvs[fIdx] = uvs
            }

            val spanU = (maxU - minU).coerceAtLeast(1e-4f)
            val spanV = (maxV - minV).coerceAtLeast(1e-4f)
            val maxSpan = max(spanU, spanV)

            val col = islandIdx % cols
            val row = islandIdx / cols
            val baseX = col * cellW + cellW * pad
            val baseY = row * cellH + cellH * pad
            val innerW = cellW * (1f - 2f * pad)
            val innerH = cellH * (1f - 2f * pad)

            for (fIdx in faceIndices) {
                val normUvs = rawFaceUvs[fIdx]!!.mapIndexed { i, raw ->
                    val nu = baseX + ((raw.x - minU) / maxSpan) * innerW
                    val nv = baseY + ((raw.y - minV) / maxSpan) * innerH
                    val uv = Vec2(nu.coerceIn(0f, 1f), nv.coerceIn(0f, 1f))
                    vertLatestUv[mesh.faces[fIdx].indices[i]] = uv
                    uv
                }
                faceUvsMap[fIdx] = normUvs
            }
        }

        val newFaces = mesh.faces.mapIndexed { fIdx, f ->
            Face3D(f.indices, faceUvsMap[fIdx] ?: f.uvs, f.materialIndex)
        }
        val newVerts = mesh.vertices.mapIndexed { idx, v ->
            v.copy(uv = vertLatestUv[idx])
        }
        return mesh.copy(vertices = newVerts, faces = newFaces)
    }
}
