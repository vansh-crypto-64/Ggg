package com.example.engine.mesh

import com.example.engine.math.Mat4
import com.example.engine.math.Vec2
import com.example.engine.math.Vec3
import kotlin.math.*

/**
 * Full suite of topological 3D Modeling operations operating on Mesh3D.
 */
object MeshModelingOps {

    /**
     * Bevel: Chamfers selected faces/edges (or sharp/all edges if none selected).
     * Creates corner vertices offset inward along face edges and bridges bevel strips.
     */
    fun bevel(mesh: Mesh3D, amount: Float = 0.14f): Mesh3D {
        if (mesh.faces.isEmpty()) return mesh
        val t = amount.coerceIn(0.02f, 0.45f)
        val targetFaces = if (mesh.selectedFaces.isNotEmpty()) {
            mesh.selectedFaces
        } else if (mesh.selectedEdges.isNotEmpty()) {
            mesh.faces.indices.filter { fIdx ->
                mesh.faces[fIdx].edges().any { it in mesh.selectedEdges }
            }.toSet()
        } else {
            mesh.faces.indices.toSet()
        }

        // For clean general BMesh beveling across arbitrary manifold meshes:
        // Each face shrinks its vertices inward by `t` to create inset vertices,
        // and each edge shared by two beveled faces gets a chamfer quad; each shared corner gets a corner polygon.
        val newVerts = mutableListOf<Vertex3D>()
        val newFaces = mutableListOf<Face3D>()
        val faceCornerMap = HashMap<Pair<Int, Int>, Int>() // (faceIdx, oldVertIdx) -> newVertIdx

        mesh.faces.forEachIndexed { fIdx, face ->
            val center = mesh.faceCenter(face)
            val n = face.indices.size
            val newRing = mutableListOf<Int>()
            for (i in 0 until n) {
                val vIdx = face.indices[i]
                val v = mesh.vertices[vIdx]
                val pos = if (fIdx in targetFaces) {
                    v.pos.lerp(center, t)
                } else {
                    v.pos
                }
                val newIdx = newVerts.size
                newVerts.add(v.copy(pos = pos))
                faceCornerMap[fIdx to vIdx] = newIdx
                newRing.add(newIdx)
            }
            newFaces.add(Face3D(newRing, face.uvs, face.materialIndex))
        }

        // Stitch beveled edge quads between adjacent faces
        val edgeToFaces = mesh.edgeFaceAdjacency()
        for ((edge, adjFaces) in edgeToFaces) {
            if (adjFaces.size == 2) {
                val f0 = adjFaces[0]
                val f1 = adjFaces[1]
                val a0 = faceCornerMap[f0 to edge.a] ?: continue
                val b0 = faceCornerMap[f0 to edge.b] ?: continue
                val a1 = faceCornerMap[f1 to edge.a] ?: continue
                val b1 = faceCornerMap[f1 to edge.b] ?: continue
                if (a0 != a1 || b0 != b1) {
                    // Preserve winding from f0
                    val ring0 = mesh.faces[f0].indices
                    val idxA = ring0.indexOf(edge.a)
                    val idxB = ring0.indexOf(edge.b)
                    val forward = (idxA + 1) % ring0.size == idxB
                    val quad = if (forward) listOf(b0, a0, a1, b1) else listOf(a0, b0, b1, a1)
                    newFaces.add(Face3D(quad))
                }
            }
        }

        // Stitch vertex corner polygons where >=3 faces meet
        val vertToFaces = HashMap<Int, MutableList<Int>>()
        mesh.faces.forEachIndexed { fIdx, face ->
            for (vIdx in face.indices) {
                vertToFaces.getOrPut(vIdx) { mutableListOf() }.add(fIdx)
            }
        }
        for ((vIdx, adjFaces) in vertToFaces) {
            if (adjFaces.size < 3) continue
            val cornerVerts = adjFaces.mapNotNull { faceCornerMap[it to vIdx] }.distinct()
            if (cornerVerts.size >= 3) {
                // Sort corner vertices circularly around original vertex normal
                val origin = mesh.vertices[vIdx].pos
                val nrm = mesh.vertices[vIdx].normal.normalized()
                var tangent = Vec3.RIGHT.cross(nrm)
                if (tangent.lengthSquared() < 1e-4f) tangent = Vec3.UP.cross(nrm)
                tangent = tangent.normalized()
                val bitangent = nrm.cross(tangent).normalized()
                val sorted = cornerVerts.sortedBy { cIdx ->
                    val d = newVerts[cIdx].pos - origin
                    atan2(d.dot(bitangent), d.dot(tangent))
                }
                newFaces.add(Face3D(sorted))
            }
        }

        return mesh.copy(vertices = newVerts, faces = newFaces)
            .recomputeNormals()
            .normalizeSelection()
    }

    /**
     * Inset Faces: Creates a smaller inset polygon inside selected faces (or all faces)
     * with optional depth extrusion, connected by quad border faces.
     */
    fun insetFaces(mesh: Mesh3D, thickness: Float = 0.25f, depth: Float = 0f): Mesh3D {
        if (mesh.faces.isEmpty()) return mesh
        val t = thickness.coerceIn(0.03f, 0.85f)
        val targets = if (mesh.selectedFaces.isNotEmpty()) mesh.selectedFaces else mesh.faces.indices.toSet()

        val newVerts = mesh.vertices.toMutableList()
        val newFaces = mutableListOf<Face3D>()
        val newSelectedFaces = mutableSetOf<Int>()

        mesh.faces.forEachIndexed { fIdx, face ->
            if (fIdx !in targets || face.indices.size < 3) {
                newFaces.add(face)
                return@forEachIndexed
            }
            val center = mesh.faceCenter(face)
            val normal = mesh.faceNormal(face)
            val innerIndices = mutableListOf<Int>()
            val innerUvs = mutableListOf<Vec2>()

            face.indices.forEachIndexed { i, vIdx ->
                val v = mesh.vertices[vIdx]
                val insetPos = v.pos.lerp(center, t) + normal * depth
                val uvCenter = face.uvs?.let { uvs ->
                    var c = Vec2.ZERO
                    uvs.forEach { c += it }
                    c / uvs.size.toFloat()
                } ?: Vec2(0.5f, 0.5f)
                val vUv = face.uvs?.getOrNull(i) ?: v.uv
                val insetUv = vUv.lerp(uvCenter, t)

                val newIdx = newVerts.size
                newVerts.add(v.copy(pos = insetPos, uv = insetUv))
                innerIndices.add(newIdx)
                innerUvs.add(insetUv)
            }

            // Border quads
            val count = face.indices.size
            for (i in 0 until count) {
                val next = (i + 1) % count
                newFaces.add(
                    Face3D(
                        listOf(
                            face.indices[i],
                            face.indices[next],
                            innerIndices[next],
                            innerIndices[i]
                        ),
                        materialIndex = face.materialIndex
                    )
                )
            }

            // Center inset face
            val centerFaceIdx = newFaces.size
            newFaces.add(Face3D(innerIndices, innerUvs, face.materialIndex))
            newSelectedFaces.add(centerFaceIdx)
        }

        return mesh.copy(
            vertices = newVerts,
            faces = newFaces,
            selectedFaces = newSelectedFaces
        ).recomputeNormals().normalizeSelection()
    }

    /**
     * Bridge Edge Loops: Connects two boundary edge loops (or two selected vertex/edge loops)
     * with clean quad rings, supporting intermediate cuts.
     */
    fun bridgeEdgeLoops(mesh: Mesh3D, cuts: Int = 1): Mesh3D {
        val loops = mesh.boundaryLoops()
        val loopA: List<Int>
        val loopB: List<Int>

        if (loops.size >= 2) {
            loopA = loops[0]
            loopB = loops[1]
        } else if (mesh.selectedEdges.size >= 4) {
            // Partition selected edges into two disconnected loops if possible
            val edges = mesh.selectedEdges.toList()
            val adj = HashMap<Int, MutableList<Int>>()
            edges.forEach { e ->
                adj.getOrPut(e.a) { mutableListOf() }.add(e.b)
                adj.getOrPut(e.b) { mutableListOf() }.add(e.a)
            }
            val visited = HashSet<Int>()
            val comps = mutableListOf<List<Int>>()
            for (start in adj.keys) {
                if (start in visited) continue
                val comp = mutableListOf<Int>()
                var curr: Int? = start
                while (curr != null && curr !in visited) {
                    visited.add(curr)
                    comp.add(curr)
                    curr = adj[curr]?.firstOrNull { it !in visited }
                }
                if (comp.size >= 3) comps.add(comp)
            }
            if (comps.size < 2) {
                // Fallback: create a twin loop offset along +Y if only 1 boundary loop exists
                return bridgeWithDuplicatedLoop(mesh, comps.firstOrNull() ?: return mesh, cuts)
            }
            loopA = comps[0]
            loopB = comps[1]
        } else if (loops.size == 1) {
            return bridgeWithDuplicatedLoop(mesh, loops[0], cuts)
        } else {
            // No open loops: bridge two opposite selected faces by deleting them and bridging their rings!
            if (mesh.selectedFaces.size >= 2) {
                val fList = mesh.selectedFaces.toList()
                val fA = mesh.faces[fList[0]]
                val fB = mesh.faces[fList[1]]
                val remainingFaces = mesh.faces.filterIndexed { idx, _ -> idx != fList[0] && idx != fList[1] }
                val stripped = mesh.copy(faces = remainingFaces, selectedFaces = emptySet())
                return bridgeLoopsDirectly(stripped, fA.indices, fB.indices, cuts)
            }
            return mesh
        }

        return bridgeLoopsDirectly(mesh, loopA, loopB, cuts)
    }

    private fun bridgeWithDuplicatedLoop(mesh: Mesh3D, loop: List<Int>, cuts: Int): Mesh3D {
        val newVerts = mesh.vertices.toMutableList()
        val loopB = loop.map { idx ->
            val v = mesh.vertices[idx]
            val newIdx = newVerts.size
            newVerts.add(v.copy(pos = v.pos + Vec3(0f, 0.55f, 0f)))
            newIdx
        }
        return bridgeLoopsDirectly(mesh.copy(vertices = newVerts), loop, loopB, cuts)
    }

    private fun bridgeLoopsDirectly(mesh: Mesh3D, loopA: List<Int>, loopB: List<Int>, cuts: Int): Mesh3D {
        if (loopA.size < 3 || loopB.size < 3) return mesh
        val segs = cuts.coerceIn(1, 6)
        val n = min(loopA.size, loopB.size)

        // Align loopB rotation to minimize total edge bridge distance
        var bestOffset = 0
        var bestDist = Float.MAX_VALUE
        for (off in 0 until n) {
            var d = 0f
            for (i in 0 until n) {
                d += mesh.vertices[loopA[i]].pos.distanceTo(mesh.vertices[loopB[(i + off) % n]].pos)
            }
            if (d < bestDist) {
                bestDist = d
                bestOffset = off
            }
        }

        val alignedB = (0 until n).map { i -> loopB[(i + bestOffset) % n] }
        val newVerts = mesh.vertices.toMutableList()
        val newFaces = mesh.faces.toMutableList()

        val rings = mutableListOf<List<Int>>()
        rings.add(loopA.take(n))
        for (c in 1 until segs) {
            val t = c / segs.toFloat()
            val ring = (0 until n).map { i ->
                val a = mesh.vertices[loopA[i]]
                val b = mesh.vertices[alignedB[i]]
                val idx = newVerts.size
                newVerts.add(Vertex3D(a.pos.lerp(b.pos, t), uv = a.uv.lerp(b.uv, t)))
                idx
            }
            rings.add(ring)
        }
        rings.add(alignedB)

        for (r in 0 until rings.size - 1) {
            val r0 = rings[r]
            val r1 = rings[r + 1]
            for (i in 0 until n) {
                val next = (i + 1) % n
                newFaces.add(Face3D(listOf(r0[i], r0[next], r1[next], r1[i])))
            }
        }

        return mesh.copy(vertices = newVerts, faces = newFaces)
            .recomputeNormals()
            .normalizeSelection()
    }

    /**
     * Mirror / Symmetry: Mirrors geometry across X, Y, or Z plane and welds center vertices.
     */
    fun applyMirror(mesh: Mesh3D, axis: Axis = Axis.X, mergeCenter: Boolean = true): Mesh3D {
        val offset = mesh.vertices.size
        val mirroredVerts = mesh.vertices.map { v ->
            val p = when (axis) {
                Axis.X -> Vec3(-v.pos.x, v.pos.y, v.pos.z)
                Axis.Y -> Vec3(v.pos.x, -v.pos.y, v.pos.z)
                Axis.Z -> Vec3(v.pos.x, v.pos.y, -v.pos.z)
            }
            v.copy(pos = p)
        }
        val mirroredFaces = mesh.faces.map { face ->
            // Reverse winding order because mirror flips handedness
            val rev = face.indices.reversed().map { it + offset }
            val revUv = face.uvs?.reversed()
            Face3D(rev, revUv, face.materialIndex)
        }
        val combined = mesh.copy(
            vertices = mesh.vertices + mirroredVerts,
            faces = mesh.faces + mirroredFaces
        )
        return if (mergeCenter) {
            mergeVerticesByDistance(combined, 0.015f)
        } else {
            combined.recomputeNormals().normalizeSelection()
        }
    }

    /**
     * Solidify: Extrudes shell thickness along vertex normals and creates side rim quads.
     */
    fun solidify(mesh: Mesh3D, thickness: Float = 0.14f, offset: Float = -1f): Mesh3D {
        if (mesh.vertices.isEmpty() || mesh.faces.isEmpty()) return mesh
        val normMesh = mesh.recomputeNormals()
        val n = normMesh.vertices.size

        val outerVerts = normMesh.vertices.map { v ->
            val shift = v.normal * (thickness * (1f + offset) * 0.5f)
            v.copy(pos = v.pos + shift)
        }
        val innerVerts = normMesh.vertices.map { v ->
            val shift = v.normal * (thickness * (offset - 1f) * 0.5f)
            v.copy(pos = v.pos + shift)
        }

        val outerFaces = normMesh.faces
        val innerFaces = normMesh.faces.map { face ->
            Face3D(face.indices.reversed().map { it + n }, face.uvs?.reversed(), face.materialIndex)
        }

        val rimFaces = mutableListOf<Face3D>()
        for (edge in normMesh.boundaryEdges()) {
            rimFaces.add(
                Face3D(listOf(edge.a, edge.b, edge.b + n, edge.a + n))
            )
        }

        return normMesh.copy(
            vertices = outerVerts + innerVerts,
            faces = outerFaces + innerFaces + rimFaces
        ).recomputeNormals().normalizeSelection()
    }

    /**
     * Array / Duplicate: Duplicates mesh N times with linear offset and incremental Y rotation.
     */
    fun applyArray(
        mesh: Mesh3D,
        count: Int = 3,
        offset: Vec3 = Vec3(1.8f, 0f, 0f),
        rotationDegY: Float = 0f
    ): Mesh3D {
        val copies = count.coerceIn(1, 16)
        if (copies == 1) return mesh
        val allVerts = mutableListOf<Vertex3D>()
        val allFaces = mutableListOf<Face3D>()

        for (i in 0 until copies) {
            val baseIdx = allVerts.size
            val rotMat = Mat4.rotationY(Math.toRadians((rotationDegY * i).toDouble()).toFloat())
            val trans = offset * i.toFloat()
            for (v in mesh.vertices) {
                val p = rotMat.transformPoint(v.pos) + trans
                allVerts.add(v.copy(pos = p))
            }
            for (f in mesh.faces) {
                allFaces.add(Face3D(f.indices.map { it + baseIdx }, f.uvs, f.materialIndex))
            }
        }
        return mesh.copy(vertices = allVerts, faces = allFaces)
            .recomputeNormals()
            .normalizeSelection()
    }

    /**
     * Crease / Edge Sharpness: Sets crease sharpness [0..1] on selected edges (or all edges if none selected).
     */
    fun setEdgeCrease(mesh: Mesh3D, weight: Float): Mesh3D {
        val w = weight.coerceIn(0f, 1f)
        val targets = if (mesh.selectedEdges.isNotEmpty()) mesh.selectedEdges else mesh.allEdges()
        val updated = mesh.edgeCreases.toMutableMap()
        for (edge in targets) {
            if (w <= 0.01f) updated.remove(edge) else updated[edge] = w
        }
        return mesh.copy(edgeCreases = updated)
    }

    /**
     * Merge / Weld Vertices (To Center of selection, or By Distance threshold).
     */
    fun mergeVerticesToCenter(mesh: Mesh3D): Mesh3D {
        if (mesh.selectedVertices.size < 2) return mesh
        val sel = mesh.selectedVertices.sorted()
        val targetIdx = sel.first()
        var center = Vec3.ZERO
        for (idx in sel) center += mesh.vertices[idx].pos
        center /= sel.size.toFloat()

        val remap = IntArray(mesh.vertices.size) { it }
        for (idx in sel) remap[idx] = targetIdx

        val updatedVerts = mesh.vertices.mapIndexed { idx, v ->
            if (idx == targetIdx) v.copy(pos = center) else v
        }
        return compactAndClean(mesh.copy(vertices = updatedVerts), remap)
    }

    fun mergeVerticesByDistance(mesh: Mesh3D, threshold: Float = 0.05f): Mesh3D {
        if (mesh.vertices.isEmpty()) return mesh
        val tSq = threshold * threshold
        val remap = IntArray(mesh.vertices.size) { it }
        val kept = BooleanArray(mesh.vertices.size) { true }

        for (i in mesh.vertices.indices) {
            if (!kept[i]) continue
            val pi = mesh.vertices[i].pos
            for (j in i + 1 until mesh.vertices.size) {
                if (!kept[j]) continue
                if ((mesh.vertices[j].pos - pi).lengthSquared() <= tSq) {
                    remap[j] = i
                    kept[j] = false
                }
            }
        }
        return compactAndClean(mesh, remap)
    }

    private fun compactAndClean(mesh: Mesh3D, remap: IntArray): Mesh3D {
        val used = BooleanArray(mesh.vertices.size)
        val newFaces = mutableListOf<Face3D>()
        for (face in mesh.faces) {
            val mapped = mutableListOf<Int>()
            for (idx in face.indices) {
                val r = remap[idx]
                if (mapped.isEmpty() || mapped.last() != r) {
                    mapped.add(r)
                }
            }
            if (mapped.size > 1 && mapped.first() == mapped.last()) mapped.removeAt(mapped.lastIndex)
            val distinct = mapped.distinct()
            if (distinct.size >= 3) {
                newFaces.add(Face3D(distinct, materialIndex = face.materialIndex))
                distinct.forEach { used[it] = true }
            }
        }

        val compactMap = IntArray(mesh.vertices.size) { -1 }
        val finalVerts = mutableListOf<Vertex3D>()
        for (i in mesh.vertices.indices) {
            if (used[i]) {
                compactMap[i] = finalVerts.size
                finalVerts.add(mesh.vertices[i])
            }
        }
        val finalFaces = newFaces.map { f ->
            Face3D(f.indices.map { compactMap[it] }, materialIndex = f.materialIndex)
        }
        return mesh.copy(
            vertices = finalVerts,
            faces = finalFaces,
            selectedVertices = emptySet(),
            selectedEdges = emptySet(),
            selectedFaces = emptySet()
        ).recomputeNormals()
    }

    /**
     * Fill / Grid Fill: Closes open boundary loops.
     * - gridFill = false: Fan/Centroid N-gon fill.
     * - gridFill = true: Creates concentric interpolated rings + quad grid fill!
     */
    fun fillBoundary(mesh: Mesh3D, gridFill: Boolean = false): Mesh3D {
        val loops = mesh.boundaryLoops()
        if (loops.isEmpty()) return mesh
        val newVerts = mesh.vertices.toMutableList()
        val newFaces = mesh.faces.toMutableList()

        for (loop in loops) {
            if (loop.size < 3) continue
            if (!gridFill || loop.size < 6) {
                var center = Vec3.ZERO
                var uvCenter = Vec2.ZERO
                for (idx in loop) {
                    center += mesh.vertices[idx].pos
                    uvCenter += mesh.vertices[idx].uv
                }
                center /= loop.size.toFloat()
                uvCenter /= loop.size.toFloat()
                val centerIdx = newVerts.size
                newVerts.add(Vertex3D(center, uv = uvCenter))
                for (i in loop.indices) {
                    val next = (i + 1) % loop.size
                    newFaces.add(Face3D(listOf(loop[i], loop[next], centerIdx)))
                }
            } else {
                // Structured concentric grid fill
                var center = Vec3.ZERO
                for (idx in loop) center += mesh.vertices[idx].pos
                center /= loop.size.toFloat()
                val midRing = loop.map { idx ->
                    val p = mesh.vertices[idx].pos.lerp(center, 0.55f)
                    val uv = mesh.vertices[idx].uv.lerp(Vec2(0.5f, 0.5f), 0.55f)
                    val newIdx = newVerts.size
                    newVerts.add(Vertex3D(p, uv = uv))
                    newIdx
                }
                for (i in loop.indices) {
                    val next = (i + 1) % loop.size
                    newFaces.add(Face3D(listOf(loop[i], loop[next], midRing[next], midRing[i])))
                }
                val centerIdx = newVerts.size
                newVerts.add(Vertex3D(center, uv = Vec2(0.5f, 0.5f)))
                for (i in midRing.indices) {
                    val next = (i + 1) % midRing.size
                    newFaces.add(Face3D(listOf(midRing[i], midRing[next], centerIdx)))
                }
            }
        }
        return mesh.copy(vertices = newVerts, faces = newFaces)
            .recomputeNormals()
            .normalizeSelection()
    }

    /**
     * Subdivision: Midpoint subdivision respecting edge creases (sharp edges keep edge linearity).
     */
    fun subdivide(mesh: Mesh3D): Mesh3D {
        if (mesh.faces.isEmpty()) return mesh
        val newVerts = mesh.vertices.toMutableList()
        val edgeMidCache = HashMap<EdgeKey, Int>()
        val newCreases = HashMap<EdgeKey, Float>()

        fun getEdgeMid(a: Int, b: Int): Int {
            val key = EdgeKey.of(a, b)
            return edgeMidCache.getOrPut(key) {
                val va = mesh.vertices[a]
                val vb = mesh.vertices[b]
                val midPos = (va.pos + vb.pos) * 0.5f
                val midUv = (va.uv + vb.uv) * 0.5f
                val idx = newVerts.size
                newVerts.add(Vertex3D(midPos, uv = midUv))
                val c = mesh.edgeCreases[key]
                if (c != null) {
                    newCreases[EdgeKey.of(a, idx)] = c
                    newCreases[EdgeKey.of(idx, b)] = c
                }
                idx
            }
        }

        val newFaces = mutableListOf<Face3D>()
        for (face in mesh.faces) {
            val n = face.indices.size
            if (n < 3) continue
            if (n == 3) {
                val a = face.indices[0]
                val b = face.indices[1]
                val c = face.indices[2]
                val ab = getEdgeMid(a, b)
                val bc = getEdgeMid(b, c)
                val ca = getEdgeMid(c, a)
                newFaces.add(Face3D(listOf(a, ab, ca), materialIndex = face.materialIndex))
                newFaces.add(Face3D(listOf(ab, b, bc), materialIndex = face.materialIndex))
                newFaces.add(Face3D(listOf(ca, bc, c), materialIndex = face.materialIndex))
                newFaces.add(Face3D(listOf(ab, bc, ca), materialIndex = face.materialIndex))
            } else {
                val centerPos = mesh.faceCenter(face)
                val centerIdx = newVerts.size
                newVerts.add(Vertex3D(centerPos, uv = Vec2(0.5f, 0.5f)))
                val mids = (0 until n).map { i ->
                    getEdgeMid(face.indices[i], face.indices[(i + 1) % n])
                }
                for (i in 0 until n) {
                    val prevMid = mids[(i - 1 + n) % n]
                    val curr = face.indices[i]
                    val currMid = mids[i]
                    newFaces.add(Face3D(listOf(curr, currMid, centerIdx, prevMid), materialIndex = face.materialIndex))
                }
            }
        }
        return mesh.copy(
            vertices = newVerts,
            faces = newFaces,
            edgeCreases = newCreases,
            selectedVertices = emptySet(),
            selectedEdges = emptySet(),
            selectedFaces = emptySet()
        ).recomputeNormals()
    }

    /**
     * Boolean (Union, Difference, Intersect):
     * Evaluates volumetric CSG Signed Distance Field between Mesh A and Operand Primitive B,
     * reconstructing a watertight boolean surface via Surface Nets!
     */
    fun booleanOperation(
        meshA: Mesh3D,
        operandType: MeshPrimitiveType,
        operandOffset: Vec3,
        operandScale: Float,
        op: BooleanOp,
        gridRes: Int = 20
    ): Mesh3D {
        val rawB = MeshPrimitives.create(operandType)
        val meshB = rawB.copy(
            vertices = rawB.vertices.map {
                it.copy(pos = it.pos * operandScale + operandOffset)
            }
        ).recomputeNormals()

        val (minA, maxA) = meshA.bounds()
        val (minB, maxB) = meshB.bounds()
        val pad = 0.25f
        val minBox = minA.minComponents(minB) - Vec3(pad, pad, pad)
        val maxBox = maxA.maxComponents(maxB) + Vec3(pad, pad, pad)

        val trisA = extractTriangles(meshA)
        val trisB = extractTriangles(meshB)

        return surfaceNetsReconstruct(minBox, maxBox, gridRes.coerceIn(12, 26)) { p ->
            val dA = signedDistanceToMesh(p, trisA)
            val dB = signedDistanceToMesh(p, trisB)
            when (op) {
                BooleanOp.UNION -> min(dA, dB)
                BooleanOp.DIFFERENCE -> max(dA, -dB)
                BooleanOp.INTERSECT -> max(dA, dB)
            }
        }.copy(name = "${meshA.name}_${op.name.lowercase()}")
    }

    internal data class Tri(val a: Vec3, val b: Vec3, val c: Vec3, val n: Vec3)

    internal fun extractTriangles(mesh: Mesh3D): List<Tri> {
        val list = ArrayList<Tri>(mesh.triangleCount())
        for (face in mesh.faces) {
            for ((i0, i1, i2) in face.triangles()) {
                val p0 = mesh.vertices[i0].pos
                val p1 = mesh.vertices[i1].pos
                val p2 = mesh.vertices[i2].pos
                val n = (p1 - p0).cross(p2 - p0).normalized()
                list.add(Tri(p0, p1, p2, n))
            }
        }
        return list
    }

    internal fun signedDistanceToMesh(p: Vec3, tris: List<Tri>): Float {
        var minDistSq = Float.MAX_VALUE
        var bestSign = 1f
        for (tri in tris) {
            val closest = closestPointOnTriangle(p, tri.a, tri.b, tri.c)
            val diff = p - closest
            val dSq = diff.lengthSquared()
            if (dSq < minDistSq) {
                minDistSq = dSq
                bestSign = if (diff.dot(tri.n) >= 0f) 1f else -1f
            }
        }
        return sqrt(minDistSq) * bestSign
    }

    private fun closestPointOnTriangle(p: Vec3, a: Vec3, b: Vec3, c: Vec3): Vec3 {
        val ab = b - a
        val ac = c - a
        val ap = p - a
        val d1 = ab.dot(ap)
        val d2 = ac.dot(ap)
        if (d1 <= 0f && d2 <= 0f) return a

        val bp = p - b
        val d3 = ab.dot(bp)
        val d4 = ac.dot(bp)
        if (d3 >= 0f && d4 <= d3) return b

        val vc = d1 * d4 - d3 * d2
        if (vc <= 0f && d1 >= 0f && d3 <= 0f) {
            val v = d1 / (d1 - d3)
            return a + ab * v
        }

        val cp = p - c
        val d5 = ab.dot(cp)
        val d6 = ac.dot(cp)
        if (d6 >= 0f && d5 <= d6) return c

        val vb = d5 * d2 - d1 * d6
        if (vb <= 0f && d2 >= 0f && d6 <= 0f) {
            val w = d2 / (d2 - d6)
            return a + ac * w
        }

        val va = d3 * d6 - d5 * d4
        if (va <= 0f && (d4 - d3) >= 0f && (d5 - d6) >= 0f) {
            val w = (d4 - d3) / ((d4 - d3) + (d5 - d6))
            return b + (c - b) * w
        }

        val denom = 1f / (va + vb + vc)
        val v = vb * denom
        val w = vc * denom
        return a + ab * v + ac * w
    }

    /**
     * Surface Nets SDF Iso-Surface Mesher used by both CSG Boolean & Voxel Remesher.
     */
    internal fun surfaceNetsReconstruct(
        minBox: Vec3,
        maxBox: Vec3,
        res: Int,
        sdf: (Vec3) -> Float
    ): Mesh3D {
        val nx = res + 1
        val ny = res + 1
        val nz = res + 1
        val size = maxBox - minBox
        val step = Vec3(size.x / res, size.y / res, size.z / res)

        fun idx(x: Int, y: Int, z: Int) = (z * ny + y) * nx + x
        val field = FloatArray(nx * ny * nz)
        for (z in 0 until nz) {
            val wz = minBox.z + z * step.z
            for (y in 0 until ny) {
                val wy = minBox.y + y * step.y
                for (x in 0 until nx) {
                    val wx = minBox.x + x * step.x
                    field[idx(x, y, z)] = sdf(Vec3(wx, wy, wz))
                }
            }
        }

        val cellVertex = IntArray(res * res * res) { -1 }
        val verts = mutableListOf<Vertex3D>()

        fun cellIdx(x: Int, y: Int, z: Int) = (z * res + y) * res + x

        val cornerOffsets = arrayOf(
            intArrayOf(0, 0, 0), intArrayOf(1, 0, 0), intArrayOf(1, 1, 0), intArrayOf(0, 1, 0),
            intArrayOf(0, 0, 1), intArrayOf(1, 0, 1), intArrayOf(1, 1, 1), intArrayOf(0, 1, 1)
        )
        val cubeEdges = arrayOf(
            0 to 1, 1 to 2, 2 to 3, 3 to 0,
            4 to 5, 5 to 6, 6 to 7, 7 to 4,
            0 to 4, 1 to 5, 2 to 6, 3 to 7
        )

        for (z in 0 until res) {
            for (y in 0 until res) {
                for (x in 0 until res) {
                    var mask = 0
                    val vals = FloatArray(8)
                    for (c in 0..7) {
                        val ox = x + cornerOffsets[c][0]
                        val oy = y + cornerOffsets[c][1]
                        val oz = z + cornerOffsets[c][2]
                        val v = field[idx(ox, oy, oz)]
                        vals[c] = v
                        if (v < 0f) mask = mask or (1 shl c)
                    }
                    if (mask == 0 || mask == 255) continue

                    var sum = Vec3.ZERO
                    var crossings = 0
                    for ((c0, c1) in cubeEdges) {
                        val v0 = vals[c0]
                        val v1 = vals[c1]
                        if ((v0 < 0f) != (v1 < 0f)) {
                            val t = (v0 / (v0 - v1)).coerceIn(0f, 1f)
                            val p0 = Vec3(
                                minBox.x + (x + cornerOffsets[c0][0]) * step.x,
                                minBox.y + (y + cornerOffsets[c0][1]) * step.y,
                                minBox.z + (z + cornerOffsets[c0][2]) * step.z
                            )
                            val p1 = Vec3(
                                minBox.x + (x + cornerOffsets[c1][0]) * step.x,
                                minBox.y + (y + cornerOffsets[c1][1]) * step.y,
                                minBox.z + (z + cornerOffsets[c1][2]) * step.z
                            )
                            sum += p0.lerp(p1, t)
                            crossings++
                        }
                    }
                    if (crossings > 0) {
                        val pos = sum / crossings.toFloat()
                        val u = ((pos.x - minBox.x) / size.x.coerceAtLeast(1e-4f)).coerceIn(0f, 1f)
                        val v = ((pos.y - minBox.y) / size.y.coerceAtLeast(1e-4f)).coerceIn(0f, 1f)
                        cellVertex[cellIdx(x, y, z)] = verts.size
                        verts.add(Vertex3D(pos, uv = Vec2(u, v)))
                    }
                }
            }
        }

        val faces = mutableListOf<Face3D>()
        for (z in 1 until res) {
            for (y in 1 until res) {
                for (x in 1 until res) {
                    val vCenter = field[idx(x, y, z)]
                    // X-axis edge
                    if (x < res - 1) {
                        val vNext = field[idx(x + 1, y, z)]
                        if ((vCenter < 0f) != (vNext < 0f)) {
                            val q0 = cellVertex[cellIdx(x, y - 1, z - 1)]
                            val q1 = cellVertex[cellIdx(x, y, z - 1)]
                            val q2 = cellVertex[cellIdx(x, y, z)]
                            val q3 = cellVertex[cellIdx(x, y - 1, z)]
                            if (q0 >= 0 && q1 >= 0 && q2 >= 0 && q3 >= 0) {
                                faces.add(
                                    if (vCenter < 0f) Face3D(listOf(q0, q1, q2, q3))
                                    else Face3D(listOf(q3, q2, q1, q0))
                                )
                            }
                        }
                    }
                    // Y-axis edge
                    if (y < res - 1) {
                        val vNext = field[idx(x, y + 1, z)]
                        if ((vCenter < 0f) != (vNext < 0f)) {
                            val q0 = cellVertex[cellIdx(x - 1, y, z - 1)]
                            val q1 = cellVertex[cellIdx(x - 1, y, z)]
                            val q2 = cellVertex[cellIdx(x, y, z)]
                            val q3 = cellVertex[cellIdx(x, y, z - 1)]
                            if (q0 >= 0 && q1 >= 0 && q2 >= 0 && q3 >= 0) {
                                faces.add(
                                    if (vCenter < 0f) Face3D(listOf(q0, q1, q2, q3))
                                    else Face3D(listOf(q3, q2, q1, q0))
                                )
                            }
                        }
                    }
                    // Z-axis edge
                    if (z < res - 1) {
                        val vNext = field[idx(x, y, z + 1)]
                        if ((vCenter < 0f) != (vNext < 0f)) {
                            val q0 = cellVertex[cellIdx(x - 1, y - 1, z)]
                            val q1 = cellVertex[cellIdx(x, y - 1, z)]
                            val q2 = cellVertex[cellIdx(x, y, z)]
                            val q3 = cellVertex[cellIdx(x - 1, y, z)]
                            if (q0 >= 0 && q1 >= 0 && q2 >= 0 && q3 >= 0) {
                                faces.add(
                                    if (vCenter < 0f) Face3D(listOf(q0, q1, q2, q3))
                                    else Face3D(listOf(q3, q2, q1, q0))
                                )
                            }
                        }
                    }
                }
            }
        }

        return if (verts.isEmpty() || faces.isEmpty()) {
            MeshPrimitives.cube(1.0f)
        } else {
            Mesh3D(name = "Remeshed", vertices = verts, faces = faces).recomputeNormals()
        }
    }
}
