package com.example.engine.mesh

import com.example.engine.math.Vec2
import com.example.engine.math.Vec3
import kotlin.math.max
import kotlin.math.min

data class EdgeKey(val a: Int, val b: Int) {
    companion object {
        fun of(i0: Int, i1: Int): EdgeKey = if (i0 <= i1) EdgeKey(i0, i1) else EdgeKey(i1, i0)
    }
}

enum class SelectionMode {
    OBJECT,
    VERTEX,
    EDGE,
    FACE
}

enum class ViewportShading {
    SOLID,
    WIREFRAME,
    MATCAP,
    TEXTURED
}

enum class Axis {
    X, Y, Z
}

enum class BooleanOp {
    UNION,
    DIFFERENCE,
    INTERSECT
}

enum class MeshPrimitiveType {
    CUBE,
    UV_SPHERE,
    ICOSPHERE,
    CYLINDER,
    CONE,
    TORUS,
    PLANE,
    SCULPT_BUST,
    HUMANOID
}

data class Vertex3D(
    val pos: Vec3,
    val normal: Vec3 = Vec3.UP,
    val uv: Vec2 = Vec2.ZERO,
    val boneWeights: Map<String, Float> = emptyMap()
)

data class Face3D(
    val indices: List<Int>,
    val uvs: List<Vec2>? = null,
    val materialIndex: Int = 0
) {
    fun edges(): List<EdgeKey> = indices.indices.map { i ->
        EdgeKey.of(indices[i], indices[(i + 1) % indices.size])
    }

    fun triangles(): List<Triple<Int, Int, Int>> {
        if (indices.size < 3) return emptyList()
        if (indices.size == 3) return listOf(Triple(indices[0], indices[1], indices[2]))
        val list = ArrayList<Triple<Int, Int, Int>>(indices.size - 2)
        for (i in 1 until indices.size - 1) {
            list.add(Triple(indices[0], indices[i], indices[i + 1]))
        }
        return list
    }

    fun triangleUvIndices(): List<Triple<Int, Int, Int>> {
        if (indices.size < 3) return emptyList()
        if (indices.size == 3) return listOf(Triple(0, 1, 2))
        val list = ArrayList<Triple<Int, Int, Int>>(indices.size - 2)
        for (i in 1 until indices.size - 1) {
            list.add(Triple(0, i, i + 1))
        }
        return list
    }
}

data class ShapeKey(
    val id: String,
    val name: String,
    val weight: Float = 0f,
    val deltas: Map<Int, Vec3> = emptyMap()
)

data class Mesh3D(
    val name: String = "Mesh",
    val vertices: List<Vertex3D>,
    val faces: List<Face3D>,
    val edgeCreases: Map<EdgeKey, Float> = emptyMap(),
    val seams: Set<EdgeKey> = emptySet(),
    val selectedVertices: Set<Int> = emptySet(),
    val selectedEdges: Set<EdgeKey> = emptySet(),
    val selectedFaces: Set<Int> = emptySet(),
    val shapeKeys: List<ShapeKey> = emptyList()
) {
    fun triangleCount(): Int = faces.sumOf { max(0, it.indices.size - 2) }

    fun allEdges(): Set<EdgeKey> {
        val set = LinkedHashSet<EdgeKey>()
        for (face in faces) {
            for (edge in face.edges()) {
                set.add(edge)
            }
        }
        return set
    }

    fun edgeFaceAdjacency(): Map<EdgeKey, List<Int>> {
        val map = LinkedHashMap<EdgeKey, MutableList<Int>>()
        faces.forEachIndexed { fIdx, face ->
            for (edge in face.edges()) {
                map.getOrPut(edge) { mutableListOf() }.add(fIdx)
            }
        }
        return map
    }

    fun boundaryEdges(): List<EdgeKey> {
        return edgeFaceAdjacency().filterValues { it.size == 1 }.keys.toList()
    }

    fun boundaryLoops(): List<List<Int>> {
        val bEdges = boundaryEdges()
        if (bEdges.isEmpty()) return emptyList()
        val adj = HashMap<Int, MutableList<Int>>()
        for (e in bEdges) {
            adj.getOrPut(e.a) { mutableListOf() }.add(e.b)
            adj.getOrPut(e.b) { mutableListOf() }.add(e.a)
        }
        val visitedEdges = HashSet<EdgeKey>()
        val loops = mutableListOf<List<Int>>()
        for (e in bEdges) {
            if (e in visitedEdges) continue
            val loop = mutableListOf<Int>()
            var curr = e.a
            var next = e.b
            loop.add(curr)
            visitedEdges.add(e)
            var guard = 0
            while (next != loop.first() && guard < bEdges.size + 4) {
                guard++
                loop.add(next)
                val neighbors = adj[next].orEmpty()
                val candidate = neighbors.firstOrNull { n ->
                    n != curr && EdgeKey.of(next, n) !in visitedEdges
                } ?: neighbors.firstOrNull { n ->
                    EdgeKey.of(next, n) !in visitedEdges
                } ?: break
                visitedEdges.add(EdgeKey.of(next, candidate))
                curr = next
                next = candidate
            }
            if (loop.size >= 3) loops.add(loop)
        }
        return loops
    }

    fun faceNormal(face: Face3D): Vec3 {
        if (face.indices.size < 3) return Vec3.UP
        val p0 = vertices[face.indices[0]].pos
        val p1 = vertices[face.indices[1]].pos
        val p2 = vertices[face.indices[2]].pos
        return (p1 - p0).cross(p2 - p0).normalized()
    }

    fun faceCenter(face: Face3D): Vec3 {
        if (face.indices.isEmpty()) return Vec3.ZERO
        var acc = Vec3.ZERO
        for (idx in face.indices) acc += vertices[idx].pos
        return acc / face.indices.size.toFloat()
    }

    fun bounds(): Pair<Vec3, Vec3> {
        if (vertices.isEmpty()) return Vec3(-1f, -1f, -1f) to Vec3(1f, 1f, 1f)
        var minV = vertices[0].pos
        var maxV = vertices[0].pos
        for (v in vertices) {
            minV = minV.minComponents(v.pos)
            maxV = maxV.maxComponents(v.pos)
        }
        return minV to maxV
    }

    fun center(): Vec3 {
        val (mn, mx) = bounds()
        return (mn + mx) * 0.5f
    }

    fun recomputeNormals(): Mesh3D {
        if (vertices.isEmpty()) return this
        val accum = Array(vertices.size) { Vec3.ZERO }
        for (face in faces) {
            if (face.indices.size < 3) continue
            val p0 = vertices[face.indices[0]].pos
            val p1 = vertices[face.indices[1]].pos
            val p2 = vertices[face.indices[2]].pos
            val cross = (p1 - p0).cross(p2 - p0)
            for (idx in face.indices) {
                if (idx in accum.indices) accum[idx] += cross
            }
        }
        val newVerts = vertices.mapIndexed { idx, v ->
            val n = if (accum[idx].lengthSquared() > 1e-8f) accum[idx].normalized() else Vec3.UP
            v.copy(normal = n)
        }
        return copy(vertices = newVerts)
    }

    fun normalizeSelection(): Mesh3D {
        val validVerts = selectedVertices.filter { it in vertices.indices }.toSet()
        val edges = allEdges()
        val validEdges = selectedEdges.filter { it in edges }.toSet()
        val validFaces = selectedFaces.filter { it in faces.indices }.toSet()
        val validCreases = edgeCreases.filterKeys { it in edges }
        val validSeams = seams.filter { it in edges }.toSet()
        return copy(
            selectedVertices = validVerts,
            selectedEdges = validEdges,
            selectedFaces = validFaces,
            edgeCreases = validCreases,
            seams = validSeams
        )
    }
}
