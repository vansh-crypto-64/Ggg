package com.example.engine.math

import kotlin.math.*

data class Vec2(val x: Float = 0f, val y: Float = 0f) {
    operator fun plus(o: Vec2) = Vec2(x + o.x, y + o.y)
    operator fun minus(o: Vec2) = Vec2(x - o.x, y - o.y)
    operator fun times(s: Float) = Vec2(x * s, y * s)
    operator fun div(s: Float) = Vec2(x / s, y / s)
    fun dot(o: Vec2) = x * o.x + y * o.y
    fun lengthSquared() = x * x + y * y
    fun length() = sqrt(lengthSquared())
    fun distanceTo(o: Vec2) = (this - o).length()
    fun normalized(): Vec2 {
        val len = length()
        return if (len > 1e-6f) this / len else ZERO
    }
    fun lerp(o: Vec2, t: Float) = Vec2(x + (o.x - x) * t, y + (o.y - y) * t)

    companion object {
        val ZERO = Vec2(0f, 0f)
        val ONE = Vec2(1f, 1f)
    }
}

data class Vec3(val x: Float = 0f, val y: Float = 0f, val z: Float = 0f) {
    operator fun plus(o: Vec3) = Vec3(x + o.x, y + o.y, z + o.z)
    operator fun minus(o: Vec3) = Vec3(x - o.x, y - o.y, z - o.z)
    operator fun unaryMinus() = Vec3(-x, -y, -z)
    operator fun times(s: Float) = Vec3(x * s, y * s, z * s)
    operator fun times(o: Vec3) = Vec3(x * o.x, y * o.y, z * o.z)
    operator fun div(s: Float) = Vec3(x / s, y / s, z / s)

    fun dot(o: Vec3) = x * o.x + y * o.y + z * o.z
    fun cross(o: Vec3) = Vec3(
        y * o.z - z * o.y,
        z * o.x - x * o.z,
        x * o.y - y * o.x
    )

    fun lengthSquared() = x * x + y * y + z * z
    fun length() = sqrt(lengthSquared())
    fun distanceTo(o: Vec3) = (this - o).length()

    fun normalized(): Vec3 {
        val len = length()
        return if (len > 1e-6f) this / len else UP
    }

    fun lerp(o: Vec3, t: Float) = Vec3(
        x + (o.x - x) * t,
        y + (o.y - y) * t,
        z + (o.z - z) * t
    )

    fun reflect(n: Vec3): Vec3 = this - n * (2f * this.dot(n))

    fun clamp(minVal: Float, maxVal: Float) = Vec3(
        x.coerceIn(minVal, maxVal),
        y.coerceIn(minVal, maxVal),
        z.coerceIn(minVal, maxVal)
    )

    fun minComponents(o: Vec3) = Vec3(min(x, o.x), min(y, o.y), min(z, o.z))
    fun maxComponents(o: Vec3) = Vec3(max(x, o.x), max(y, o.y), max(z, o.z))

    companion object {
        val ZERO = Vec3(0f, 0f, 0f)
        val ONE = Vec3(1f, 1f, 1f)
        val UP = Vec3(0f, 1f, 0f)
        val RIGHT = Vec3(1f, 0f, 0f)
        val FORWARD = Vec3(0f, 0f, 1f)
    }
}

data class Quaternion(val x: Float = 0f, val y: Float = 0f, val z: Float = 0f, val w: Float = 1f) {
    fun normalized(): Quaternion {
        val len = sqrt(x * x + y * y + z * z + w * w)
        return if (len > 1e-6f) Quaternion(x / len, y / len, z / len, w / len) else IDENTITY
    }

    operator fun times(o: Quaternion): Quaternion = Quaternion(
        w * o.x + x * o.w + y * o.z - z * o.y,
        w * o.y - x * o.z + y * o.w + z * o.x,
        w * o.z + x * o.y - y * o.x + z * o.w,
        w * o.w - x * o.x - y * o.y - z * o.z
    )

    fun rotate(v: Vec3): Vec3 {
        val qv = Vec3(x, y, z)
        val t = qv.cross(v) * 2f
        return v + t * w + qv.cross(t)
    }

    fun toMat4(): Mat4 {
        val n = normalized()
        val xx = n.x * n.x
        val yy = n.y * n.y
        val zz = n.z * n.z
        val xy = n.x * n.y
        val xz = n.x * n.z
        val yz = n.y * n.z
        val wx = n.w * n.x
        val wy = n.w * n.y
        val wz = n.w * n.z
        return Mat4(
            floatArrayOf(
                1f - 2f * (yy + zz), 2f * (xy - wz), 2f * (xz + wy), 0f,
                2f * (xy + wz), 1f - 2f * (xx + zz), 2f * (yz - wx), 0f,
                2f * (xz - wy), 2f * (yz + wx), 1f - 2f * (xx + yy), 0f,
                0f, 0f, 0f, 1f
            )
        )
    }

    companion object {
        val IDENTITY = Quaternion(0f, 0f, 0f, 1f)

        fun fromAxisAngle(axis: Vec3, angleRad: Float): Quaternion {
            val n = axis.normalized()
            val half = angleRad * 0.5f
            val s = sin(half)
            return Quaternion(n.x * s, n.y * s, n.z * s, cos(half)).normalized()
        }

        fun fromEulerDeg(rx: Float, ry: Float, rz: Float): Quaternion {
            val qx = fromAxisAngle(Vec3.RIGHT, Math.toRadians(rx.toDouble()).toFloat())
            val qy = fromAxisAngle(Vec3.UP, Math.toRadians(ry.toDouble()).toFloat())
            val qz = fromAxisAngle(Vec3.FORWARD, Math.toRadians(rz.toDouble()).toFloat())
            return (qy * qx * qz).normalized()
        }

        fun fromToRotation(from: Vec3, to: Vec3): Quaternion {
            val f = from.normalized()
            val t = to.normalized()
            val dot = f.dot(t).coerceIn(-1f, 1f)
            if (dot > 0.9999f) return IDENTITY
            if (dot < -0.9999f) {
                var ortho = Vec3.RIGHT.cross(f)
                if (ortho.lengthSquared() < 1e-4f) ortho = Vec3.UP.cross(f)
                return fromAxisAngle(ortho.normalized(), PI.toFloat())
            }
            val axis = f.cross(t)
            val angle = acos(dot)
            return fromAxisAngle(axis, angle)
        }

        fun slerp(a: Quaternion, b: Quaternion, t: Float): Quaternion {
            var q1 = a.normalized()
            var q2 = b.normalized()
            var dot = q1.x * q2.x + q1.y * q2.y + q1.z * q2.z + q1.w * q2.w
            if (dot < 0f) {
                q2 = Quaternion(-q2.x, -q2.y, -q2.z, -q2.w)
                dot = -dot
            }
            if (dot > 0.9995f) {
                return Quaternion(
                    q1.x + (q2.x - q1.x) * t,
                    q1.y + (q2.y - q1.y) * t,
                    q1.z + (q2.z - q1.z) * t,
                    q1.w + (q2.w - q1.w) * t
                ).normalized()
            }
            val theta0 = acos(dot.coerceIn(-1f, 1f))
            val theta = theta0 * t
            val sinTheta = sin(theta)
            val sinTheta0 = sin(theta0)
            val s0 = cos(theta) - dot * sinTheta / sinTheta0
            val s1 = sinTheta / sinTheta0
            return Quaternion(
                s0 * q1.x + s1 * q2.x,
                s0 * q1.y + s1 * q2.y,
                s0 * q1.z + s1 * q2.z,
                s0 * q1.w + s1 * q2.w
            ).normalized()
        }
    }
}

/** Row-major 4x4 transformation matrix. */
class Mat4(val m: FloatArray = FloatArray(16)) {

    operator fun times(o: Mat4): Mat4 {
        val out = FloatArray(16)
        for (r in 0..3) {
            for (c in 0..3) {
                out[r * 4 + c] =
                    m[r * 4 + 0] * o.m[0 * 4 + c] +
                    m[r * 4 + 1] * o.m[1 * 4 + c] +
                    m[r * 4 + 2] * o.m[2 * 4 + c] +
                    m[r * 4 + 3] * o.m[3 * 4 + c]
            }
        }
        return Mat4(out)
    }

    fun transformPoint(v: Vec3): Vec3 {
        val x = m[0] * v.x + m[1] * v.y + m[2] * v.z + m[3]
        val y = m[4] * v.x + m[5] * v.y + m[6] * v.z + m[7]
        val z = m[8] * v.x + m[9] * v.y + m[10] * v.z + m[11]
        val w = m[12] * v.x + m[13] * v.y + m[14] * v.z + m[15]
        return if (abs(w) > 1e-6f && w != 1f) Vec3(x / w, y / w, z / w) else Vec3(x, y, z)
    }

    fun transformDir(v: Vec3): Vec3 = Vec3(
        m[0] * v.x + m[1] * v.y + m[2] * v.z,
        m[4] * v.x + m[5] * v.y + m[6] * v.z,
        m[8] * v.x + m[9] * v.y + m[10] * v.z
    )

    fun translation(): Vec3 = Vec3(m[3], m[7], m[11])

    companion object {
        fun identity() = Mat4(
            floatArrayOf(
                1f, 0f, 0f, 0f,
                0f, 1f, 0f, 0f,
                0f, 0f, 1f, 0f,
                0f, 0f, 0f, 1f
            )
        )

        fun translation(v: Vec3) = Mat4(
            floatArrayOf(
                1f, 0f, 0f, v.x,
                0f, 1f, 0f, v.y,
                0f, 0f, 1f, v.z,
                0f, 0f, 0f, 1f
            )
        )

        fun scale(s: Vec3) = Mat4(
            floatArrayOf(
                s.x, 0f, 0f, 0f,
                0f, s.y, 0f, 0f,
                0f, 0f, s.z, 0f,
                0f, 0f, 0f, 1f
            )
        )

        fun rotationX(rad: Float): Mat4 {
            val c = cos(rad)
            val s = sin(rad)
            return Mat4(
                floatArrayOf(
                    1f, 0f, 0f, 0f,
                    0f, c, -s, 0f,
                    0f, s, c, 0f,
                    0f, 0f, 0f, 1f
                )
            )
        }

        fun rotationY(rad: Float): Mat4 {
            val c = cos(rad)
            val s = sin(rad)
            return Mat4(
                floatArrayOf(
                    c, 0f, s, 0f,
                    0f, 1f, 0f, 0f,
                    -s, 0f, c, 0f,
                    0f, 0f, 0f, 1f
                )
            )
        }

        fun rotationZ(rad: Float): Mat4 {
            val c = cos(rad)
            val s = sin(rad)
            return Mat4(
                floatArrayOf(
                    c, -s, 0f, 0f,
                    s, c, 0f, 0f,
                    0f, 0f, 1f, 0f,
                    0f, 0f, 0f, 1f
                )
            )
        }

        fun lookAt(eye: Vec3, target: Vec3, up: Vec3 = Vec3.UP): Mat4 {
            val f = (target - eye).normalized()
            var r = f.cross(up).normalized()
            if (r.lengthSquared() < 1e-5f) r = Vec3.RIGHT
            val u = r.cross(f).normalized()
            return Mat4(
                floatArrayOf(
                    r.x, r.y, r.z, -r.dot(eye),
                    u.x, u.y, u.z, -u.dot(eye),
                    -f.x, -f.y, -f.z, f.dot(eye),
                    0f, 0f, 0f, 1f
                )
            )
        }
    }
}

data class Ray(val origin: Vec3, val dir: Vec3)

data class RayHit(
    val distance: Float,
    val point: Vec3,
    val normal: Vec3,
    val faceIndex: Int,
    val baryU: Float,
    val baryV: Float
)

/**
 * Möller–Trumbore ray-triangle intersection.
 * Returns Triple(t, u, v) if hit in front of ray origin.
 */
fun intersectRayTriangle(
    ray: Ray,
    v0: Vec3,
    v1: Vec3,
    v2: Vec3
): Triple<Float, Float, Float>? {
    val eps = 1e-6f
    val edge1 = v1 - v0
    val edge2 = v2 - v0
    val h = ray.dir.cross(edge2)
    val a = edge1.dot(h)
    if (a > -eps && a < eps) return null
    val f = 1f / a
    val s = ray.origin - v0
    val u = f * s.dot(h)
    if (u < 0f || u > 1f) return null
    val q = s.cross(edge1)
    val v = f * ray.dir.dot(q)
    if (v < 0f || u + v > 1f) return null
    val t = f * edge2.dot(q)
    return if (t > eps) Triple(t, u, v) else null
}

fun closestDistancePointToSegment2D(p: Vec2, a: Vec2, b: Vec2): Float {
    val ab = b - a
    val lenSq = ab.lengthSquared()
    if (lenSq < 1e-6f) return p.distanceTo(a)
    val t = ((p - a).dot(ab) / lenSq).coerceIn(0f, 1f)
    val proj = a + ab * t
    return p.distanceTo(proj)
}

fun pointInTriangle2D(p: Vec2, a: Vec2, b: Vec2, c: Vec2): Boolean {
    fun sign(p1: Vec2, p2: Vec2, p3: Vec2): Float =
        (p1.x - p3.x) * (p2.y - p3.y) - (p2.x - p3.x) * (p1.y - p3.y)
    val d1 = sign(p, a, b)
    val d2 = sign(p, b, c)
    val d3 = sign(p, c, a)
    val hasNeg = (d1 < 0f) || (d2 < 0f) || (d3 < 0f)
    val hasPos = (d1 > 0f) || (d2 > 0f) || (d3 > 0f)
    return !(hasNeg && hasPos)
}

fun smoothstep(edge0: Float, edge1: Float, x: Float): Float {
    val t = ((x - edge0) / (edge1 - edge0).coerceAtLeast(1e-5f)).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

fun hash3D(x: Int, y: Int, z: Int): Float {
    var n = x * 374761393 + y * 668265263 + z * 2147483647
    n = (n xor (n shr 13)) * 1274126177
    return ((n xor (n shr 16)) and 0x7fffffff) / 2147483647f
}

fun valueNoise3D(p: Vec3): Float {
    val ix = floor(p.x).toInt()
    val iy = floor(p.y).toInt()
    val iz = floor(p.z).toInt()
    val fx = p.x - ix
    val fy = p.y - iy
    val fz = p.z - iz
    val ux = fx * fx * (3f - 2f * fx)
    val uy = fy * fy * (3f - 2f * fy)
    val uz = fz * fz * (3f - 2f * fz)

    fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t
    val n000 = hash3D(ix, iy, iz)
    val n100 = hash3D(ix + 1, iy, iz)
    val n010 = hash3D(ix, iy + 1, iz)
    val n110 = hash3D(ix + 1, iy + 1, iz)
    val n001 = hash3D(ix, iy, iz + 1)
    val n101 = hash3D(ix + 1, iy, iz + 1)
    val n011 = hash3D(ix, iy + 1, iz + 1)
    val n111 = hash3D(ix + 1, iy + 1, iz + 1)

    val nx00 = lerp(n000, n100, ux)
    val nx10 = lerp(n010, n110, ux)
    val nx01 = lerp(n001, n101, ux)
    val nx11 = lerp(n011, n111, ux)
    val nxy0 = lerp(nx00, nx10, uy)
    val nxy1 = lerp(nx01, nx11, uy)
    return lerp(nxy0, nxy1, uz)
}

fun fbm3D(p: Vec3, octaves: Int = 3): Float {
    var value = 0f
    var amp = 0.5f
    var freq = 1f
    for (i in 0 until octaves) {
        value += amp * valueNoise3D(p * freq)
        freq *= 2.02f
        amp *= 0.5f
    }
    return value.coerceIn(0f, 1f)
}

fun voronoi3D(p: Vec3): Float {
    val ix = floor(p.x).toInt()
    val iy = floor(p.y).toInt()
    val iz = floor(p.z).toInt()
    var minDist = 10f
    for (dz in -1..1) {
        for (dy in -1..1) {
            for (dx in -1..1) {
                val cx = ix + dx
                val cy = iy + dy
                val cz = iz + dz
                val jitter = Vec3(
                    hash3D(cx, cy, cz),
                    hash3D(cx + 17, cy + 31, cz + 47),
                    hash3D(cx + 73, cy + 19, cz + 91)
                )
                val cellPoint = Vec3(cx.toFloat(), cy.toFloat(), cz.toFloat()) + jitter
                val d = p.distanceTo(cellPoint)
                if (d < minDist) minDist = d
            }
        }
    }
    return minDist.coerceIn(0f, 1f)
}
