package com.example.engine.rendering

import android.graphics.Bitmap
import com.example.engine.math.Ray
import com.example.engine.math.Vec2
import com.example.engine.math.Vec3
import com.example.engine.math.intersectRayTriangle
import com.example.engine.mesh.Mesh3D
import kotlinx.coroutines.yield
import kotlin.math.*
import kotlin.random.Random

data class CyclesProgress(
    val bitmap: Bitmap,
    val currentSample: Int,
    val totalSamples: Int,
    val elapsedMs: Long,
    val raysPerSec: Long,
    val triangleCount: Int,
    val completed: Boolean
)

/**
 * Progressive CPU Path/Raytracer ("Cycles Engine"):
 * Casts primary camera rays, shadow rays, and multi-bounce specular/diffuse rays
 * against mesh triangles + ground plane using the active ShaderGraph and HDRI Environment.
 */
object CyclesRaytracer {

    private data class RayTri(
        val v0: Vec3, val v1: Vec3, val v2: Vec3,
        val n0: Vec3, val n1: Vec3, val n2: Vec3,
        val uv0: Vec2, val uv1: Vec2, val uv2: Vec2
    )

    suspend fun renderProgressive(
        mesh: Mesh3D,
        cameraEye: Vec3,
        cameraTarget: Vec3,
        shaderGraph: ShaderGraph,
        textureBuffer: TextureBuffer?,
        useTexturePaint: Boolean,
        hdriPreset: HdriPreset,
        hdriRotationDeg: Float,
        hdriStrength: Float,
        showHdriBg: Boolean,
        settings: CyclesRenderSettings,
        onProgress: (CyclesProgress) -> Unit
    ) {
        val startMs = System.currentTimeMillis()
        val w = settings.resolutionWidth.coerceIn(120, 400)
        val h = settings.resolutionHeight.coerceIn(100, 340)
        val samples = settings.samples.coerceIn(1, 32)
        val maxBounces = settings.maxBounces.coerceIn(1, 5)

        // Extract triangles + compute tight AABB for fast ray rejection
        val tris = ArrayList<RayTri>(mesh.triangleCount())
        var minB = Vec3(Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE)
        var maxB = Vec3(-Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE)

        for (face in mesh.faces) {
            val triList = face.triangles()
            val uvTriList = face.triangleUvIndices()
            for (tIdx in triList.indices) {
                val (i0, i1, i2) = triList[tIdx]
                val (u0i, u1i, u2i) = uvTriList[tIdx]
                val vx0 = mesh.vertices[i0]
                val vx1 = mesh.vertices[i1]
                val vx2 = mesh.vertices[i2]
                val uv0 = face.uvs?.getOrNull(u0i) ?: vx0.uv
                val uv1 = face.uvs?.getOrNull(u1i) ?: vx1.uv
                val uv2 = face.uvs?.getOrNull(u2i) ?: vx2.uv
                tris.add(RayTri(vx0.pos, vx1.pos, vx2.pos, vx0.normal, vx1.normal, vx2.normal, uv0, uv1, uv2))
                minB = minB.minComponents(vx0.pos).minComponents(vx1.pos).minComponents(vx2.pos)
                maxB = maxB.maxComponents(vx0.pos).maxComponents(vx1.pos).maxComponents(vx2.pos)
            }
        }
        val boxPad = Vec3(0.05f, 0.05f, 0.05f)
        minB -= boxPad
        maxB += boxPad
        val floorY = (minB.y - 0.02f).coerceAtMost(-1.05f)

        // Camera basis
        val forward = (cameraTarget - cameraEye).normalized()
        var right = forward.cross(Vec3.UP).normalized()
        if (right.lengthSquared() < 1e-4f) right = Vec3.RIGHT
        val up = right.cross(forward).normalized()
        val fovTan = tan(Math.toRadians(22.5)).toFloat()
        val aspect = w.toFloat() / h.toFloat()

        val accumR = FloatArray(w * h)
        val accumG = FloatArray(w * h)
        val accumB = FloatArray(w * h)
        val pixels = IntArray(w * h)
        val rng = Random(42)
        var totalRays = 0L

        val keyLightDir = when (hdriPreset) {
            HdriPreset.SUNSET_GOLDEN -> Vec3(0.65f, 0.35f, 0.72f).normalized()
            HdriPreset.CYBERPUNK_NEON -> Vec3(-0.7f, 0.5f, 0.6f).normalized()
            else -> Vec3(0.55f, 0.8f, 0.45f).normalized()
        }

        fun hitMesh(ray: Ray): Triple<RayTri, Float, Vec2>? {
            if (!intersectAABB(ray, minB, maxB)) return null
            var bestT = Float.MAX_VALUE
            var bestTri: RayTri? = null
            var bestU = 0f
            var bestV = 0f
            for (tri in tris) {
                val res = intersectRayTriangle(ray, tri.v0, tri.v1, tri.v2) ?: continue
                if (res.first < bestT) {
                    bestT = res.first
                    bestTri = tri
                    bestU = res.second
                    bestV = res.third
                }
            }
            return bestTri?.let { Triple(it, bestT, Vec2(bestU, bestV)) }
        }

        fun traceRay(initialRay: Ray): Vec3 {
            var ray = initialRay
            var throughput = Vec3.ONE
            var radiance = Vec3.ZERO

            for (bounce in 0..maxBounces) {
                totalRays++
                val meshHit = hitMesh(ray)
                val floorT = if (ray.dir.y < -1e-4f) (floorY - ray.origin.y) / ray.dir.y else Float.MAX_VALUE
                val hitFloor = floorT > 1e-3f && floorT < (meshHit?.second ?: Float.MAX_VALUE) && abs(ray.origin.x + ray.dir.x * floorT) < 6f && abs(ray.origin.z + ray.dir.z * floorT) < 6f

                if (meshHit == null && !hitFloor) {
                    val env = if (bounce == 0 && !showHdriBg) {
                        Vec3(0.05f, 0.06f, 0.09f)
                    } else {
                        ShaderEvaluator.sampleHdri(ray.dir, hdriPreset, hdriRotationDeg, hdriStrength)
                    }
                    radiance += throughput * env
                    break
                }

                if (hitFloor) {
                    val p = ray.origin + ray.dir * floorT
                    val n = Vec3.UP
                    val checker = ((floor(p.x * 1.4f).toInt() + floor(p.z * 1.4f).toInt()) and 1) == 0
                    val albedo = if (checker) Vec3(0.16f, 0.19f, 0.24f) else Vec3(0.11f, 0.13f, 0.17f)

                    // Soft shadow test
                    val jitter = Vec3(rng.nextFloat() - 0.5f, rng.nextFloat() - 0.5f, rng.nextFloat() - 0.5f) * 0.12f
                    val shadowDir = (keyLightDir + jitter).normalized()
                    totalRays++
                    val occluded = hitMesh(Ray(p + n * 0.004f, shadowDir)) != null
                    val ndotl = max(0f, n.dot(shadowDir))
                    val direct = if (occluded) Vec3(0.08f, 0.09f, 0.12f) else {
                        ShaderEvaluator.sampleHdri(shadowDir, hdriPreset, hdriRotationDeg, hdriStrength) * ndotl * 0.85f
                    }
                    radiance += throughput * albedo * (direct + Vec3(0.12f, 0.14f, 0.18f))

                    // Subtle glossy ground reflection
                    val refl = ray.dir.reflect(n)
                    val fresnel = 0.06f + 0.18f * (1f - max(0f, -ray.dir.dot(n))).pow(4f)
                    throughput *= (albedo * fresnel)
                    ray = Ray(p + n * 0.004f, (refl + randomUnitVec(rng) * 0.15f).normalized())
                    continue
                }

                // Mesh surface hit
                val (tri, dist, bary) = meshHit!!
                val w0 = 1f - bary.x - bary.y
                val hitPos = ray.origin + ray.dir * dist
                var n = (tri.n0 * w0 + tri.n1 * bary.x + tri.n2 * bary.y).normalized()
                if (n.dot(ray.dir) > 0f) n = -n
                val uv = tri.uv0 * w0 + tri.uv1 * bary.x + tri.uv2 * bary.y

                val surf = ShaderEvaluator.evaluate(
                    graph = shaderGraph,
                    u = uv.x,
                    v = uv.y,
                    worldPos = hitPos,
                    normal = n,
                    textureBuffer = textureBuffer,
                    useTexturePaint = useTexturePaint
                )

                radiance += throughput * surf.emission

                // Direct shadow ray to HDRI sun lobe
                val jitter = Vec3(rng.nextFloat() - 0.5f, rng.nextFloat() - 0.5f, rng.nextFloat() - 0.5f) * 0.14f
                val shadowDir = (keyLightDir + jitter).normalized()
                val ndotl = max(0f, surf.normal.dot(shadowDir))
                if (ndotl > 0f) {
                    totalRays++
                    val blocked = hitMesh(Ray(hitPos + surf.normal * 0.005f, shadowDir)) != null
                    if (!blocked) {
                        val lightCol = ShaderEvaluator.sampleHdri(shadowDir, hdriPreset, hdriRotationDeg, hdriStrength)
                        val diffuseWeight = (1f - surf.metallic)
                        radiance += throughput * surf.baseColor * lightCol * (ndotl * diffuseWeight * 0.9f)
                    }
                }

                // Fresnel & Specular/Diffuse bounce selection
                val viewDot = max(0f, -ray.dir.dot(surf.normal))
                val f0 = Vec3(0.04f, 0.04f, 0.04f).lerp(surf.baseColor, surf.metallic)
                val fresnel = f0 + (Vec3.ONE - f0) * (1f - viewDot).pow(5f)
                val specProb = ((fresnel.x + fresnel.y + fresnel.z) / 3f).coerceIn(0.1f, 0.92f)

                if (rng.nextFloat() < specProb) {
                    val refl = ray.dir.reflect(surf.normal)
                    val roughDir = (refl + randomUnitVec(rng) * (surf.roughness * surf.roughness * 0.9f)).normalized()
                    throughput *= fresnel / specProb
                    ray = Ray(hitPos + surf.normal * 0.005f, roughDir)
                } else {
                    val diffDir = (surf.normal + randomUnitVec(rng)).normalized()
                    throughput *= (surf.baseColor * (1f - surf.metallic)) / (1f - specProb)
                    ray = Ray(hitPos + surf.normal * 0.005f, diffDir)
                }

                if (throughput.x < 0.01f && throughput.y < 0.01f && throughput.z < 0.01f) break
            }
            return radiance
        }

        for (s in 1..samples) {
            for (y in 0 until h) {
                for (x in 0 until w) {
                    val jx = rng.nextFloat() - 0.5f
                    val jy = rng.nextFloat() - 0.5f
                    val ndcX = ((x + 0.5f + jx) / w) * 2f - 1f
                    val ndcY = 1f - ((y + 0.5f + jy) / h) * 2f
                    val rayDir = (forward + right * (ndcX * aspect * fovTan) + up * (ndcY * fovTan)).normalized()
                    val col = traceRay(Ray(cameraEye, rayDir))
                    val idx = y * w + x
                    accumR[idx] += col.x
                    accumG[idx] += col.y
                    accumB[idx] += col.z
                }
                if (y % 25 == 0) yield()
            }

            // Tone map + optional lightweight box-denoise filter
            val invS = settings.exposure / s.toFloat()
            for (i in pixels.indices) {
                var r = accumR[i] * invS
                var g = accumG[i] * invS
                var b = accumB[i] * invS
                // ACES Filmic approximation
                r = acesFilm(r)
                g = acesFilm(g)
                b = acesFilm(b)
                // Gamma 2.2
                val ir = (r.pow(1f / 2.2f) * 255f).roundToInt().coerceIn(0, 255)
                val ig = (g.pow(1f / 2.2f) * 255f).roundToInt().coerceIn(0, 255)
                val ib = (b.pow(1f / 2.2f) * 255f).roundToInt().coerceIn(0, 255)
                pixels[i] = (0xFF shl 24) or (ir shl 16) or (ig shl 8) or ib
            }

            val finalPixels = if (settings.denoise && s == samples) denoise3x3(pixels, w, h) else pixels
            val bmp = Bitmap.createBitmap(finalPixels, w, h, Bitmap.Config.ARGB_8888)
            val elapsed = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
            onProgress(
                CyclesProgress(
                    bitmap = bmp,
                    currentSample = s,
                    totalSamples = samples,
                    elapsedMs = elapsed,
                    raysPerSec = (totalRays * 1000L) / elapsed,
                    triangleCount = tris.size,
                    completed = s == samples
                )
            )
            yield()
        }
    }

    private fun acesFilm(x: Float): Float {
        val a = 2.51f
        val b = 0.03f
        val c = 2.43f
        val d = 0.59f
        val e = 0.14f
        return ((x * (a * x + b)) / (x * (c * x + d) + e)).coerceIn(0f, 1f)
    }

    private fun denoise3x3(src: IntArray, w: Int, h: Int): IntArray {
        val out = src.copyOf()
        for (y in 1 until h - 1) {
            for (x in 1 until w - 1) {
                val center = src[y * w + x]
                val cr = (center ushr 16) and 0xFF
                val cg = (center ushr 8) and 0xFF
                val cb = center and 0xFF
                var sr = cr * 2f
                var sg = cg * 2f
                var sb = cb * 2f
                var wSum = 2f
                for (dy in -1..1) {
                    for (dx in -1..1) {
                        if (dx == 0 && dy == 0) continue
                        val nbr = src[(y + dy) * w + (x + dx)]
                        val nr = (nbr ushr 16) and 0xFF
                        val ng = (nbr ushr 8) and 0xFF
                        val nb = nbr and 0xFF
                        val diff = abs(nr - cr) + abs(ng - cg) + abs(nb - cb)
                        if (diff < 110) {
                            val weight = 1f - diff / 120f
                            sr += nr * weight
                            sg += ng * weight
                            sb += nb * weight
                            wSum += weight
                        }
                    }
                }
                val fr = (sr / wSum).roundToInt().coerceIn(0, 255)
                val fg = (sg / wSum).roundToInt().coerceIn(0, 255)
                val fb = (sb / wSum).roundToInt().coerceIn(0, 255)
                out[y * w + x] = (0xFF shl 24) or (fr shl 16) or (fg shl 8) or fb
            }
        }
        return out
    }

    private fun randomUnitVec(rng: Random): Vec3 {
        val z = rng.nextFloat() * 2f - 1f
        val a = rng.nextFloat() * 2f * PI.toFloat()
        val r = sqrt((1f - z * z).coerceAtLeast(0f))
        return Vec3(r * cos(a), r * sin(a), z)
    }

    private fun intersectAABB(ray: Ray, minB: Vec3, maxB: Vec3): Boolean {
        var tmin = Float.NEGATIVE_INFINITY
        var tmax = Float.POSITIVE_INFINITY

        fun slab(o: Float, d: Float, mn: Float, mx: Float): Boolean {
            if (abs(d) < 1e-6f) return o >= mn && o <= mx
            var t1 = (mn - o) / d
            var t2 = (mx - o) / d
            if (t1 > t2) {
                val tmp = t1; t1 = t2; t2 = tmp
            }
            tmin = max(tmin, t1)
            tmax = min(tmax, t2)
            return tmin <= tmax
        }

        if (!slab(ray.origin.x, ray.dir.x, minB.x, maxB.x)) return false
        if (!slab(ray.origin.y, ray.dir.y, minB.y, maxB.y)) return false
        if (!slab(ray.origin.z, ray.dir.z, minB.z, maxB.z)) return false
        return tmax > 0f
    }
}
