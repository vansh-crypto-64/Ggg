package com.example.engine.sculpt

import com.example.engine.math.Vec3
import com.example.engine.math.smoothstep
import com.example.engine.mesh.EdgeKey
import com.example.engine.mesh.Face3D
import com.example.engine.mesh.Mesh3D
import com.example.engine.mesh.MeshModelingOps
import com.example.engine.mesh.Vertex3D
import kotlin.math.max
import kotlin.math.min

enum class SculptBrush(val label: String) {
    GRAB("Grab / Move"),
    SMOOTH("Smooth"),
    CLAY_STRIPS("Clay Strips"),
    CREASE("Crease"),
    INFLATE("Inflate / Deflate")
}

object SculptEngine {

    /**
     * Applies a sculpting brush stroke at [hitPoint] (with optional [strokeDelta] for Grab)
     * and optional X/Y/Z symmetry mirroring.
     */
    fun applyBrush(
        mesh: Mesh3D,
        brush: SculptBrush,
        hitPoint: Vec3,
        hitNormal: Vec3,
        strokeDelta: Vec3,
        radius: Float,
        strength: Float,
        invert: Boolean,
        symmetryX: Boolean,
        symmetryY: Boolean = false,
        symmetryZ: Boolean = false
    ): Mesh3D {
        if (mesh.vertices.isEmpty()) return mesh
        val r = radius.coerceIn(0.1f, 3.0f)
        val s = strength.coerceIn(0.02f, 1.0f)
        val dirSign = if (invert) -1f else 1f

        val centers = mutableListOf(hitPoint to strokeDelta)
        if (symmetryX) {
            centers.add(Vec3(-hitPoint.x, hitPoint.y, hitPoint.z) to Vec3(-strokeDelta.x, strokeDelta.y, strokeDelta.z))
        }
        if (symmetryY) {
            centers.add(Vec3(hitPoint.x, -hitPoint.y, hitPoint.z) to Vec3(strokeDelta.x, -strokeDelta.y, strokeDelta.z))
        }
        if (symmetryZ) {
            centers.add(Vec3(hitPoint.x, hitPoint.y, -hitPoint.z) to Vec3(strokeDelta.x, strokeDelta.y, -strokeDelta.z))
        }

        // Build adjacency once if Smooth brush is selected
        val neighbors: Array<MutableList<Int>>? = if (brush == SculptBrush.SMOOTH) {
            Array<MutableList<Int>>(mesh.vertices.size) { mutableListOf() }.also { adj ->
                for (face in mesh.faces) {
                    val count = face.indices.size
                    for (i in 0 until count) {
                        val a = face.indices[i]
                        val b = face.indices[(i + 1) % count]
                        if (b !in adj[a]) adj[a].add(b)
                        if (a !in adj[b]) adj[b].add(a)
                    }
                }
            }
        } else null

        val newPositions = mesh.vertices.map { it.pos }.toMutableList()

        for (i in mesh.vertices.indices) {
            val v = mesh.vertices[i]
            var totalOffset = Vec3.ZERO

            for ((centerPt, symDelta) in centers) {
                val dist = v.pos.distanceTo(centerPt)
                if (dist >= r) continue
                val falloff = 1f - smoothstep(0f, r, dist)

                when (brush) {
                    SculptBrush.GRAB -> {
                        totalOffset += symDelta * falloff * (0.65f + s * 0.55f)
                    }
                    SculptBrush.SMOOTH -> {
                        val nbrs = neighbors?.get(i).orEmpty()
                        if (nbrs.isNotEmpty()) {
                            var avg = Vec3.ZERO
                            for (nIdx in nbrs) avg += mesh.vertices[nIdx].pos
                            avg /= nbrs.size.toFloat()
                            totalOffset += (avg - v.pos) * (falloff * s * 0.65f)
                        }
                    }
                    SculptBrush.CLAY_STRIPS -> {
                        // Builds layered clay plateau flattened toward hit plane + normal offset
                        val planeProj = centerPt + hitNormal * (0.08f * s * dirSign)
                        val distToPlane = (v.pos - planeProj).dot(hitNormal)
                        val flatten = -hitNormal * (distToPlane * 0.35f)
                        val build = hitNormal * (0.09f * s * dirSign)
                        totalOffset += (flatten + build) * falloff
                    }
                    SculptBrush.CREASE -> {
                        // Pinches vertices inward toward stroke center and creases along normal
                        val toCenter = (centerPt - v.pos)
                        val tangentPull = (toCenter - hitNormal * toCenter.dot(hitNormal)) * (0.28f * s)
                        val depthPush = hitNormal * (-0.11f * s * dirSign * falloff)
                        totalOffset += tangentPull * falloff + depthPush
                    }
                    SculptBrush.INFLATE -> {
                        totalOffset += v.normal * (0.12f * s * dirSign * falloff)
                    }
                }
            }

            newPositions[i] = v.pos + totalOffset
        }

        val updated = mesh.copy(
            vertices = mesh.vertices.mapIndexed { idx, v -> v.copy(pos = newPositions[idx]) }
        )
        return updated.recomputeNormals()
    }

    /**
     * Voxel Remesh: Evaluates a uniform SDF grid at [voxelResolution] and reconstructs
     * clean uniform topology via Surface Nets.
     */
    fun voxelRemesh(mesh: Mesh3D, voxelResolution: Int = 18): Mesh3D {
        if (mesh.faces.isEmpty()) return mesh
        val (minB, maxB) = mesh.bounds()
        val pad = 0.22f
        val tris = MeshModelingOps.extractTriangles(mesh)
        return MeshModelingOps.surfaceNetsReconstruct(
            minBox = minB - Vec3(pad, pad, pad),
            maxBox = maxB + Vec3(pad, pad, pad),
            res = voxelResolution.coerceIn(10, 26)
        ) { p ->
            MeshModelingOps.signedDistanceToMesh(p, tris)
        }.copy(name = "${mesh.name} Remeshed")
    }

    /**
     * Decimate (Polygon Reducer): Iteratively collapses shortest edges while preserving
     * silhouette until target face ratio [targetRatio] is reached.
     */
    fun decimateMesh(mesh: Mesh3D, targetRatio: Float = 0.5f): Mesh3D {
        if (mesh.faces.size <= 6) return mesh
        val ratio = targetRatio.coerceIn(0.15f, 0.95f)
        val targetFaces = max(4, (mesh.faces.size * ratio).toInt())

        // Convert to mutable triangle list first for robust edge collapse
        val positions = mesh.vertices.map { it.pos }.toMutableList()
        val uvs = mesh.vertices.map { it.uv }.toMutableList()
        val tris = mutableListOf<IntArray>()
        for (face in mesh.faces) {
            for ((a, b, c) in face.triangles()) {
                tris.add(intArrayOf(a, b, c))
            }
        }

        val collapsedTo = IntArray(positions.size) { it }
        fun findRoot(v: Int): Int {
            var x = v
            while (collapsedTo[x] != x) {
                collapsedTo[x] = collapsedTo[collapsedTo[x]]
                x = collapsedTo[x]
            }
            return x
        }

        var currentCount = tris.size
        var safety = 0
        while (currentCount > targetFaces && safety < 1500) {
            safety++
            // Find shortest valid active edge
            var bestA = -1
            var bestB = -1
            var bestLenSq = Float.MAX_VALUE

            for (tri in tris) {
                val a = findRoot(tri[0])
                val b = findRoot(tri[1])
                val c = findRoot(tri[2])
                if (a == b || b == c || c == a) continue
                val pairs = arrayOf(a to b, b to c, c to a)
                for ((u, v) in pairs) {
                    val dSq = (positions[u] - positions[v]).lengthSquared()
                    if (dSq < bestLenSq) {
                        bestLenSq = dSq
                        bestA = min(u, v)
                        bestB = max(u, v)
                    }
                }
            }
            if (bestA < 0 || bestB < 0) break

            // Collapse bestB into bestA at midpoint
            positions[bestA] = (positions[bestA] + positions[bestB]) * 0.5f
            uvs[bestA] = (uvs[bestA] + uvs[bestB]) * 0.5f
            collapsedTo[bestB] = bestA

            var active = 0
            for (tri in tris) {
                tri[0] = findRoot(tri[0])
                tri[1] = findRoot(tri[1])
                tri[2] = findRoot(tri[2])
                if (tri[0] != tri[1] && tri[1] != tri[2] && tri[2] != tri[0]) {
                    active++
                }
            }
            if (active == currentCount) break
            currentCount = active
        }

        // Compact surviving vertices & triangles
        val used = BooleanArray(positions.size)
        val surviving = mutableListOf<IntArray>()
        for (tri in tris) {
            if (tri[0] != tri[1] && tri[1] != tri[2] && tri[2] != tri[0]) {
                surviving.add(tri)
                used[tri[0]] = true
                used[tri[1]] = true
                used[tri[2]] = true
            }
        }
        val remap = IntArray(positions.size) { -1 }
        val finalVerts = mutableListOf<Vertex3D>()
        for (i in positions.indices) {
            if (used[i]) {
                remap[i] = finalVerts.size
                finalVerts.add(Vertex3D(positions[i], uv = uvs[i]))
            }
        }
        val finalFaces = surviving.map { t ->
            Face3D(listOf(remap[t[0]], remap[t[1]], remap[t[2]]))
        }
        return if (finalFaces.isEmpty()) mesh else Mesh3D(
            name = "${mesh.name} Decimated",
            vertices = finalVerts,
            faces = finalFaces
        ).recomputeNormals()
    }
}
