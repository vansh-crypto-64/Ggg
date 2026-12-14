package com.example.engine.mesh

import com.example.engine.math.Vec2
import com.example.engine.math.Vec3
import kotlin.math.*

object MeshPrimitives {

    fun create(type: MeshPrimitiveType): Mesh3D = when (type) {
        MeshPrimitiveType.CUBE -> cube()
        MeshPrimitiveType.UV_SPHERE -> uvSphere()
        MeshPrimitiveType.ICOSPHERE -> icosphere(subdivisions = 2)
        MeshPrimitiveType.CYLINDER -> cylinder()
        MeshPrimitiveType.CONE -> cone()
        MeshPrimitiveType.TORUS -> torus()
        MeshPrimitiveType.PLANE -> gridPlane()
        MeshPrimitiveType.SCULPT_BUST -> sculptBust()
        MeshPrimitiveType.HUMANOID -> humanoidBase()
    }

    fun cube(size: Float = 1.6f): Mesh3D {
        val h = size * 0.5f
        val verts = listOf(
            Vertex3D(Vec3(-h, -h, h), uv = Vec2(0f, 1f)),   // 0
            Vertex3D(Vec3(h, -h, h), uv = Vec2(1f, 1f)),    // 1
            Vertex3D(Vec3(h, h, h), uv = Vec2(1f, 0f)),     // 2
            Vertex3D(Vec3(-h, h, h), uv = Vec2(0f, 0f)),    // 3
            Vertex3D(Vec3(-h, -h, -h), uv = Vec2(1f, 1f)),  // 4
            Vertex3D(Vec3(h, -h, -h), uv = Vec2(0f, 1f)),   // 5
            Vertex3D(Vec3(h, h, -h), uv = Vec2(0f, 0f)),    // 6
            Vertex3D(Vec3(-h, h, -h), uv = Vec2(1f, 0f))    // 7
        )
        val faces = listOf(
            Face3D(listOf(0, 1, 2, 3), listOf(Vec2(0.25f, 0.5f), Vec2(0.5f, 0.5f), Vec2(0.5f, 0.25f), Vec2(0.25f, 0.25f))), // Front
            Face3D(listOf(5, 4, 7, 6), listOf(Vec2(0.75f, 0.5f), Vec2(1f, 0.5f), Vec2(1f, 0.25f), Vec2(0.75f, 0.25f))),   // Back
            Face3D(listOf(4, 0, 3, 7), listOf(Vec2(0f, 0.5f), Vec2(0.25f, 0.5f), Vec2(0.25f, 0.25f), Vec2(0f, 0.25f))),   // Left
            Face3D(listOf(1, 5, 6, 2), listOf(Vec2(0.5f, 0.5f), Vec2(0.75f, 0.5f), Vec2(0.75f, 0.25f), Vec2(0.5f, 0.25f))), // Right
            Face3D(listOf(3, 2, 6, 7), listOf(Vec2(0.25f, 0.25f), Vec2(0.5f, 0.25f), Vec2(0.5f, 0f), Vec2(0.25f, 0f))),   // Top
            Face3D(listOf(4, 5, 1, 0), listOf(Vec2(0.25f, 0.75f), Vec2(0.5f, 0.75f), Vec2(0.5f, 0.5f), Vec2(0.25f, 0.5f))) // Bottom
        )
        return Mesh3D(name = "Cube", vertices = verts, faces = faces).recomputeNormals()
    }

    fun gridPlane(size: Float = 2.4f, segments: Int = 4): Mesh3D {
        val half = size * 0.5f
        val verts = mutableListOf<Vertex3D>()
        for (z in 0..segments) {
            for (x in 0..segments) {
                val u = x / segments.toFloat()
                val v = z / segments.toFloat()
                verts.add(Vertex3D(Vec3(-half + u * size, 0f, -half + v * size), Vec3.UP, Vec2(u, v)))
            }
        }
        val faces = mutableListOf<Face3D>()
        val stride = segments + 1
        for (z in 0 until segments) {
            for (x in 0 until segments) {
                val i0 = z * stride + x
                val i1 = i0 + 1
                val i2 = i0 + stride + 1
                val i3 = i0 + stride
                faces.add(
                    Face3D(
                        listOf(i0, i3, i2, i1),
                        listOf(verts[i0].uv, verts[i3].uv, verts[i2].uv, verts[i1].uv)
                    )
                )
            }
        }
        return Mesh3D(name = "Plane", vertices = verts, faces = faces).recomputeNormals()
    }

    fun uvSphere(radius: Float = 1.0f, rings: Int = 12, segments: Int = 18): Mesh3D {
        val verts = mutableListOf<Vertex3D>()
        val faces = mutableListOf<Face3D>()
        verts.add(Vertex3D(Vec3(0f, radius, 0f), Vec3.UP, Vec2(0.5f, 0f))) // 0 top
        for (r in 1 until rings) {
            val phi = PI.toFloat() * r / rings
            val y = cos(phi) * radius
            val ringR = sin(phi) * radius
            for (s in 0 until segments) {
                val theta = (2f * PI.toFloat() * s) / segments
                val x = cos(theta) * ringR
                val z = sin(theta) * ringR
                val u = s / segments.toFloat()
                val v = r / rings.toFloat()
                verts.add(Vertex3D(Vec3(x, y, z), Vec3(x, y, z).normalized(), Vec2(u, v)))
            }
        }
        val bottomIdx = verts.size
        verts.add(Vertex3D(Vec3(0f, -radius, 0f), -Vec3.UP, Vec2(0.5f, 1f)))

        // Top cap
        for (s in 0 until segments) {
            val next = (s + 1) % segments
            faces.add(Face3D(listOf(0, 1 + next, 1 + s)))
        }
        // Middle quads
        for (r in 0 until rings - 2) {
            val row0 = 1 + r * segments
            val row1 = 1 + (r + 1) * segments
            for (s in 0 until segments) {
                val next = (s + 1) % segments
                val a = row0 + s
                val b = row0 + next
                val c = row1 + next
                val d = row1 + s
                faces.add(Face3D(listOf(a, b, c, d)))
            }
        }
        // Bottom cap
        val lastRow = 1 + (rings - 2) * segments
        for (s in 0 until segments) {
            val next = (s + 1) % segments
            faces.add(Face3D(listOf(bottomIdx, lastRow + s, lastRow + next)))
        }
        return Mesh3D(name = "UV Sphere", vertices = verts, faces = faces).recomputeNormals()
    }

    fun icosphere(radius: Float = 1.0f, subdivisions: Int = 2): Mesh3D {
        val t = (1f + sqrt(5f)) / 2f
        val basePts = mutableListOf(
            Vec3(-1f, t, 0f), Vec3(1f, t, 0f), Vec3(-1f, -t, 0f), Vec3(1f, -t, 0f),
            Vec3(0f, -1f, t), Vec3(0f, 1f, t), Vec3(0f, -1f, -t), Vec3(0f, 1f, -t),
            Vec3(t, 0f, -1f), Vec3(t, 0f, 1f), Vec3(-t, 0f, -1f), Vec3(-t, 0f, 1f)
        ).map { it.normalized() * radius }.toMutableList()

        var tris = listOf(
            Triple(0, 11, 5), Triple(0, 5, 1), Triple(0, 1, 7), Triple(0, 7, 10), Triple(0, 10, 11),
            Triple(1, 5, 9), Triple(5, 11, 4), Triple(11, 10, 2), Triple(10, 7, 6), Triple(7, 1, 8),
            Triple(3, 9, 4), Triple(3, 4, 2), Triple(3, 2, 6), Triple(3, 6, 8), Triple(3, 8, 9),
            Triple(4, 9, 5), Triple(2, 4, 11), Triple(6, 2, 10), Triple(8, 6, 7), Triple(9, 8, 1)
        )

        repeat(subdivisions.coerceIn(0, 3)) {
            val midCache = HashMap<EdgeKey, Int>()
            fun getMid(i0: Int, i1: Int): Int {
                val key = EdgeKey.of(i0, i1)
                return midCache.getOrPut(key) {
                    val mid = ((basePts[i0] + basePts[i1]) * 0.5f).normalized() * radius
                    basePts.add(mid)
                    basePts.size - 1
                }
            }
            val nextTris = mutableListOf<Triple<Int, Int, Int>>()
            for ((a, b, c) in tris) {
                val ab = getMid(a, b)
                val bc = getMid(b, c)
                val ca = getMid(c, a)
                nextTris.add(Triple(a, ab, ca))
                nextTris.add(Triple(b, bc, ab))
                nextTris.add(Triple(c, ca, bc))
                nextTris.add(Triple(ab, bc, ca))
            }
            tris = nextTris
        }

        val verts = basePts.map { p ->
            val n = p.normalized()
            val u = 0.5f + atan2(n.z, n.x) / (2f * PI.toFloat())
            val v = 0.5f - asin(n.y.coerceIn(-1f, 1f)) / PI.toFloat()
            Vertex3D(p, n, Vec2(u, v))
        }
        val faces = tris.map { (a, b, c) -> Face3D(listOf(a, b, c)) }
        return Mesh3D(name = "Icosphere", vertices = verts, faces = faces).recomputeNormals()
    }

    fun cylinder(radius: Float = 0.8f, height: Float = 1.8f, segments: Int = 16, openCap: Boolean = false): Mesh3D {
        val h = height * 0.5f
        val verts = mutableListOf<Vertex3D>()
        val faces = mutableListOf<Face3D>()
        for (s in 0 until segments) {
            val a = (2f * PI.toFloat() * s) / segments
            val x = cos(a) * radius
            val z = sin(a) * radius
            val u = s / segments.toFloat()
            verts.add(Vertex3D(Vec3(x, h, z), uv = Vec2(u, 0f)))
            verts.add(Vertex3D(Vec3(x, -h, z), uv = Vec2(u, 1f)))
        }
        for (s in 0 until segments) {
            val next = (s + 1) % segments
            val t0 = s * 2
            val b0 = s * 2 + 1
            val t1 = next * 2
            val b1 = next * 2 + 1
            faces.add(Face3D(listOf(t0, t1, b1, b0)))
        }
        if (!openCap) {
            val topCenter = verts.size
            verts.add(Vertex3D(Vec3(0f, h, 0f), Vec3.UP, Vec2(0.5f, 0.5f)))
            val botCenter = verts.size
            verts.add(Vertex3D(Vec3(0f, -h, 0f), -Vec3.UP, Vec2(0.5f, 0.5f)))
            for (s in 0 until segments) {
                val next = (s + 1) % segments
                faces.add(Face3D(listOf(topCenter, next * 2, s * 2)))
                faces.add(Face3D(listOf(botCenter, s * 2 + 1, next * 2 + 1)))
            }
        }
        return Mesh3D(name = "Cylinder", vertices = verts, faces = faces).recomputeNormals()
    }

    fun cone(radius: Float = 0.9f, height: Float = 1.8f, segments: Int = 16): Mesh3D {
        val h = height * 0.5f
        val verts = mutableListOf<Vertex3D>()
        val faces = mutableListOf<Face3D>()
        val apexIdx = 0
        verts.add(Vertex3D(Vec3(0f, h, 0f), Vec3.UP, Vec2(0.5f, 0f)))
        for (s in 0 until segments) {
            val a = (2f * PI.toFloat() * s) / segments
            verts.add(Vertex3D(Vec3(cos(a) * radius, -h, sin(a) * radius), uv = Vec2(s / segments.toFloat(), 1f)))
        }
        val baseCenter = verts.size
        verts.add(Vertex3D(Vec3(0f, -h, 0f), -Vec3.UP, Vec2(0.5f, 0.5f)))
        for (s in 0 until segments) {
            val next = (s + 1) % segments
            faces.add(Face3D(listOf(apexIdx, 1 + next, 1 + s)))
            faces.add(Face3D(listOf(baseCenter, 1 + s, 1 + next)))
        }
        return Mesh3D(name = "Cone", vertices = verts, faces = faces).recomputeNormals()
    }

    fun torus(majorR: Float = 0.9f, minorR: Float = 0.34f, majorSegs: Int = 18, minorSegs: Int = 10): Mesh3D {
        val verts = mutableListOf<Vertex3D>()
        val faces = mutableListOf<Face3D>()
        for (i in 0 until majorSegs) {
            val u = i / majorSegs.toFloat()
            val theta = 2f * PI.toFloat() * u
            val ct = cos(theta)
            val st = sin(theta)
            for (j in 0 until minorSegs) {
                val v = j / minorSegs.toFloat()
                val phi = 2f * PI.toFloat() * v
                val cp = cos(phi)
                val sp = sin(phi)
                val x = (majorR + minorR * cp) * ct
                val y = minorR * sp
                val z = (majorR + minorR * cp) * st
                verts.add(Vertex3D(Vec3(x, y, z), uv = Vec2(u, v)))
            }
        }
        for (i in 0 until majorSegs) {
            val nextI = (i + 1) % majorSegs
            for (j in 0 until minorSegs) {
                val nextJ = (j + 1) % minorSegs
                val a = i * minorSegs + j
                val b = nextI * minorSegs + j
                val c = nextI * minorSegs + nextJ
                val d = i * minorSegs + nextJ
                faces.add(Face3D(listOf(a, b, c, d)))
            }
        }
        return Mesh3D(name = "Torus", vertices = verts, faces = faces).recomputeNormals()
    }

    /** Organic stylized bust ideal for Sculpting brushes (Grab, Clay Strips, Crease, Smooth, Inflate). */
    fun sculptBust(): Mesh3D {
        val base = icosphere(radius = 1.0f, subdivisions = 2)
        val sculpted = base.vertices.map { v ->
            var p = v.pos
            // Cranium stretch + jaw taper
            if (p.y > 0f) {
                p = Vec3(p.x * 0.88f, p.y * 1.12f, p.z * 0.95f)
            } else {
                val jawTaper = (1f + p.y * 0.35f).coerceAtLeast(0.55f)
                p = Vec3(p.x * jawTaper * 0.85f, p.y * 1.15f, p.z * jawTaper * 0.9f)
            }
            // Subtle brow & nose bridge ridge on +Z
            if (p.z > 0.45f && p.y in -0.25f..0.25f && abs(p.x) < 0.22f) {
                p += Vec3(0f, 0f, 0.14f * (1f - abs(p.x) / 0.22f))
            }
            // Subtle eye sockets
            if (p.z > 0.4f && p.y in 0.08f..0.38f && abs(p.x) in 0.18f..0.48f) {
                p -= Vec3(0f, 0f, 0.08f)
            }
            v.copy(pos = p)
        }
        return base.copy(name = "Sculpt Bust", vertices = sculpted).recomputeNormals()
    }

    /** Low-poly articulated humanoid character ready for Auto-Rigging, IK/FK & Animation. */
    fun humanoidBase(): Mesh3D {
        val verts = mutableListOf<Vertex3D>()
        val faces = mutableListOf<Face3D>()

        fun addBox(cx: Float, cy: Float, cz: Float, sx: Float, sy: Float, sz: Float) {
            val baseIdx = verts.size
            val hx = sx * 0.5f
            val hy = sy * 0.5f
            val hz = sz * 0.5f
            val pts = listOf(
                Vec3(cx - hx, cy - hy, cz + hz),
                Vec3(cx + hx, cy - hy, cz + hz),
                Vec3(cx + hx, cy + hy, cz + hz),
                Vec3(cx - hx, cy + hy, cz + hz),
                Vec3(cx - hx, cy - hy, cz - hz),
                Vec3(cx + hx, cy - hy, cz - hz),
                Vec3(cx + hx, cy + hy, cz - hz),
                Vec3(cx - hx, cy + hy, cz - hz)
            )
            pts.forEachIndexed { idx, p ->
                verts.add(Vertex3D(p, uv = Vec2((idx % 2).toFloat(), ((idx / 2) % 2).toFloat())))
            }
            val boxFaces = listOf(
                listOf(0, 1, 2, 3), listOf(5, 4, 7, 6),
                listOf(4, 0, 3, 7), listOf(1, 5, 6, 2),
                listOf(3, 2, 6, 7), listOf(4, 5, 1, 0)
            )
            for (bf in boxFaces) {
                faces.add(Face3D(bf.map { baseIdx + it }))
            }
        }

        // Head & Neck
        addBox(0f, 1.38f, 0f, 0.44f, 0.48f, 0.44f)
        addBox(0f, 1.08f, 0f, 0.22f, 0.16f, 0.22f)
        // Torso & Pelvis
        addBox(0f, 0.68f, 0f, 0.72f, 0.66f, 0.36f)
        addBox(0f, 0.22f, 0f, 0.58f, 0.28f, 0.32f)
        // Arms (Upper + Lower L/R)
        addBox(-0.56f, 0.80f, 0f, 0.34f, 0.22f, 0.22f)
        addBox(-0.92f, 0.80f, 0f, 0.34f, 0.18f, 0.18f)
        addBox(0.56f, 0.80f, 0f, 0.34f, 0.22f, 0.22f)
        addBox(0.92f, 0.80f, 0f, 0.34f, 0.18f, 0.18f)
        // Legs (Thigh + Shin + Foot L/R)
        addBox(-0.19f, -0.22f, 0f, 0.24f, 0.52f, 0.24f)
        addBox(-0.19f, -0.78f, 0f, 0.20f, 0.52f, 0.20f)
        addBox(-0.19f, -1.10f, 0.08f, 0.22f, 0.14f, 0.36f)
        addBox(0.19f, -0.22f, 0f, 0.24f, 0.52f, 0.24f)
        addBox(0.19f, -0.78f, 0f, 0.20f, 0.52f, 0.20f)
        addBox(0.19f, -1.10f, 0.08f, 0.22f, 0.14f, 0.36f)

        return Mesh3D(name = "Humanoid", vertices = verts, faces = faces).recomputeNormals()
    }
}
