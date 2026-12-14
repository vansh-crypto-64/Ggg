package com.example.engine.rendering

import com.example.engine.math.Vec3
import com.example.engine.math.fbm3D
import com.example.engine.math.voronoi3D
import kotlin.math.*

enum class ShaderNodeType(val title: String, val accentHex: Long) {
    TEXTURE_IMAGE("UV Texture Map", 0xFFF59E0B),
    PROCEDURAL_NOISE("Noise Texture", 0xFF38BDF8),
    CHECKER_TEXTURE("Checker Texture", 0xFF22C55E),
    VORONOI("Voronoi Texture", 0xFF06B6D4),
    COLOR_RAMP("ColorRamp", 0xFFA855F7),
    MIX_RGB("Mix Color", 0xFFEC4899),
    BUMP_MAP("Bump / Normal", 0xFF6366F1),
    PRINCIPLED_BSDF("Principled BSDF", 0xFF10B981),
    MATERIAL_OUTPUT("Material Output", 0xFFEF4444)
}

data class ShaderNode(
    val id: String,
    val type: ShaderNodeType,
    val posX: Float,
    val posY: Float,
    val scale: Float = 4f,
    val factor: Float = 0.5f,
    val metallic: Float = 0.25f,
    val roughness: Float = 0.35f,
    val emissionStrength: Float = 0f,
    val bumpStrength: Float = 0.25f,
    val colorA: Int = 0xFF38BDF8.toInt(),
    val colorB: Int = 0xFF0F172A.toInt(),
    val enabled: Boolean = true
)

data class ShaderLink(
    val id: String,
    val fromNodeId: String,
    val fromSocket: String,
    val toNodeId: String,
    val toSocket: String
)

data class ShaderGraph(
    val nodes: List<ShaderNode>,
    val links: List<ShaderLink>,
    val selectedNodeId: String? = null
) {
    companion object {
        fun defaultGraph(): ShaderGraph {
            val nodes = listOf(
                ShaderNode(
                    id = "node_noise",
                    type = ShaderNodeType.PROCEDURAL_NOISE,
                    posX = 40f,
                    posY = 60f,
                    scale = 3.5f,
                    colorA = 0xFF38BDF8.toInt(),
                    colorB = 0xFF1E3A8A.toInt()
                ),
                ShaderNode(
                    id = "node_ramp",
                    type = ShaderNodeType.COLOR_RAMP,
                    posX = 40f,
                    posY = 230f,
                    factor = 0.45f,
                    colorA = 0xFFF59E0B.toInt(),
                    colorB = 0xFF38BDF8.toInt()
                ),
                ShaderNode(
                    id = "node_mix",
                    type = ShaderNodeType.MIX_RGB,
                    posX = 240f,
                    posY = 120f,
                    factor = 0.4f,
                    colorA = 0xFFE2E8F0.toInt(),
                    colorB = 0xFF38BDF8.toInt()
                ),
                ShaderNode(
                    id = "node_bump",
                    type = ShaderNodeType.BUMP_MAP,
                    posX = 240f,
                    posY = 290f,
                    bumpStrength = 0.18f
                ),
                ShaderNode(
                    id = "node_bsdf",
                    type = ShaderNodeType.PRINCIPLED_BSDF,
                    posX = 450f,
                    posY = 130f,
                    metallic = 0.35f,
                    roughness = 0.28f,
                    emissionStrength = 0f,
                    colorA = 0xFF7DD3FC.toInt(),
                    colorB = 0xFFFFFFFF.toInt()
                ),
                ShaderNode(
                    id = "node_output",
                    type = ShaderNodeType.MATERIAL_OUTPUT,
                    posX = 660f,
                    posY = 160f
                )
            )
            val links = listOf(
                ShaderLink("l1", "node_noise", "Fac", "node_ramp", "Fac"),
                ShaderLink("l2", "node_ramp", "Color", "node_mix", "B"),
                ShaderLink("l3", "node_noise", "Fac", "node_bump", "Height"),
                ShaderLink("l4", "node_mix", "Color", "node_bsdf", "Base Color"),
                ShaderLink("l5", "node_bump", "Normal", "node_bsdf", "Normal"),
                ShaderLink("l6", "node_bsdf", "BSDF", "node_output", "Surface")
            )
            return ShaderGraph(nodes, links, selectedNodeId = "node_bsdf")
        }
    }
}

data class EvaluatedSurface(
    val baseColor: Vec3,
    val metallic: Float,
    val roughness: Float,
    val emission: Vec3,
    val normal: Vec3
)

enum class HdriPreset(
    val title: String,
    val subtitle: String,
    val skyColorHex: Long,
    val horizonColorHex: Long,
    val groundColorHex: Long,
    val sunColorHex: Long
) {
    STUDIO_SOFTBOX(
        "Studio Softbox",
        "Neutral 3-point photography rig",
        0xFF334155,
        0xFF94A3B8,
        0xFF1E293B,
        0xFFFFF7ED
    ),
    SUNSET_GOLDEN(
        "Sunset Golden",
        "Warm low-angle sun & violet sky",
        0xFF312E81,
        0xFFF97316,
        0xFF1E1B4B,
        0xFFFBBF24
    ),
    CYBERPUNK_NEON(
        "Cyberpunk Neon",
        "Cyan & magenta dual rim lighting",
        0xFF0F172A,
        0xFF06B6D4,
        0xFF3B0764,
        0xFFEC4899
    ),
    OVERCAST_DAY(
        "Overcast Sky",
        "Soft diffused outdoor daylight",
        0xFF94A3B8,
        0xFFE2E8F0,
        0xFF475569,
        0xFFFFFFFF
    ),
    DARK_RIM(
        "Obsidian Rim",
        "High-contrast silhouette showcase",
        0xFF090D16,
        0xFF1E293B,
        0xFF05070B,
        0xFF38BDF8
    )
}

data class CyclesRenderSettings(
    val samples: Int = 8,
    val maxBounces: Int = 3,
    val resolutionWidth: Int = 240,
    val resolutionHeight: Int = 200,
    val exposure: Float = 1.15f,
    val denoise: Boolean = true
)

object ShaderEvaluator {

    private fun intToVec3(c: Int): Vec3 = Vec3(
        ((c ushr 16) and 0xFF) / 255f,
        ((c ushr 8) and 0xFF) / 255f,
        (c and 0xFF) / 255f
    )

    fun evaluate(
        graph: ShaderGraph,
        u: Float,
        v: Float,
        worldPos: Vec3,
        normal: Vec3,
        textureBuffer: TextureBuffer?,
        useTexturePaint: Boolean
    ): EvaluatedSurface {
        val nodeMap = graph.nodes.associateBy { it.id }

        fun evalScalar(nodeId: String): Float {
            val node = nodeMap[nodeId] ?: return 0.5f
            if (!node.enabled) return 0.5f
            return when (node.type) {
                ShaderNodeType.PROCEDURAL_NOISE -> fbm3D(worldPos * node.scale, octaves = 3)
                ShaderNodeType.CHECKER_TEXTURE -> {
                    val cx = floor(u * node.scale * 2f).toInt()
                    val cy = floor(v * node.scale * 2f).toInt()
                    if ((cx + cy) and 1 == 0) 1f else 0f
                }
                ShaderNodeType.VORONOI -> voronoi3D(worldPos * node.scale)
                else -> node.factor
            }
        }

        fun evalColor(nodeId: String): Vec3 {
            val node = nodeMap[nodeId] ?: return Vec3(0.75f, 0.8f, 0.88f)
            if (!node.enabled) return intToVec3(node.colorA)

            val incomingFacLink = graph.links.firstOrNull { it.toNodeId == nodeId && it.toSocket == "Fac" }
            val incomingALink = graph.links.firstOrNull { it.toNodeId == nodeId && (it.toSocket == "A" || it.toSocket == "Base Color") }
            val incomingBLink = graph.links.firstOrNull { it.toNodeId == nodeId && it.toSocket == "B" }

            return when (node.type) {
                ShaderNodeType.TEXTURE_IMAGE -> textureBuffer?.sampleRgb(u, v) ?: intToVec3(node.colorA)
                ShaderNodeType.PROCEDURAL_NOISE -> {
                    val f = fbm3D(worldPos * node.scale, octaves = 3)
                    intToVec3(node.colorA).lerp(intToVec3(node.colorB), f)
                }
                ShaderNodeType.CHECKER_TEXTURE -> {
                    val cx = floor(u * node.scale * 2f).toInt()
                    val cy = floor(v * node.scale * 2f).toInt()
                    if ((cx + cy) and 1 == 0) intToVec3(node.colorA) else intToVec3(node.colorB)
                }
                ShaderNodeType.VORONOI -> {
                    val d = voronoi3D(worldPos * node.scale)
                    intToVec3(node.colorA).lerp(intToVec3(node.colorB), d)
                }
                ShaderNodeType.COLOR_RAMP -> {
                    val f = incomingFacLink?.let { evalScalar(it.fromNodeId) } ?: node.factor
                    val t = ((f - 0.2f) / 0.6f).coerceIn(0f, 1f)
                    intToVec3(node.colorA).lerp(intToVec3(node.colorB), t)
                }
                ShaderNodeType.MIX_RGB -> {
                    val colA = incomingALink?.let { evalColor(it.fromNodeId) } ?: intToVec3(node.colorA)
                    val colB = incomingBLink?.let { evalColor(it.fromNodeId) } ?: intToVec3(node.colorB)
                    colA.lerp(colB, node.factor.coerceIn(0f, 1f))
                }
                else -> intToVec3(node.colorA)
            }
        }

        val bsdf = graph.nodes.firstOrNull { it.type == ShaderNodeType.PRINCIPLED_BSDF }
        var baseColor = if (bsdf != null) {
            val baseLink = graph.links.firstOrNull { it.toNodeId == bsdf.id && it.toSocket == "Base Color" }
            if (baseLink != null) evalColor(baseLink.fromNodeId) else intToVec3(bsdf.colorA)
        } else {
            Vec3(0.75f, 0.8f, 0.9f)
        }

        // If UV Texture Painting is active or Texture Image node is enabled, blend painted texture!
        if (useTexturePaint && textureBuffer != null) {
            val painted = textureBuffer.sampleRgb(u, v)
            baseColor = baseColor.lerp(painted, 0.85f)
        } else {
            val texNode = graph.nodes.firstOrNull { it.type == ShaderNodeType.TEXTURE_IMAGE && it.enabled }
            if (texNode != null && textureBuffer != null) {
                baseColor = textureBuffer.sampleRgb(u, v)
            }
        }

        var perturbedNormal = normal.normalized()
        if (bsdf != null) {
            val bumpLink = graph.links.firstOrNull { it.toNodeId == bsdf.id && it.toSocket == "Normal" }
            val bumpNode = bumpLink?.let { nodeMap[it.fromNodeId] }
            if (bumpNode != null && bumpNode.enabled && bumpNode.bumpStrength > 0.005f) {
                val h0 = fbm3D(worldPos * 4f, 2)
                val hx = fbm3D((worldPos + Vec3(0.03f, 0f, 0f)) * 4f, 2)
                val hz = fbm3D((worldPos + Vec3(0f, 0f, 0.03f)) * 4f, 2)
                val grad = Vec3(hx - h0, 0f, hz - h0) * (bumpNode.bumpStrength * 8f)
                perturbedNormal = (perturbedNormal - grad).normalized()
            }
        }

        val metallic = bsdf?.metallic?.coerceIn(0f, 1f) ?: 0.2f
        val roughness = bsdf?.roughness?.coerceIn(0.04f, 1f) ?: 0.35f
        val emission = if (bsdf != null && bsdf.emissionStrength > 0.01f) {
            intToVec3(bsdf.colorB) * bsdf.emissionStrength
        } else Vec3.ZERO

        return EvaluatedSurface(
            baseColor = baseColor,
            metallic = metallic,
            roughness = roughness,
            emission = emission,
            normal = perturbedNormal
        )
    }

    fun sampleHdri(
        dir: Vec3,
        preset: HdriPreset,
        rotationDeg: Float,
        strength: Float
    ): Vec3 {
        val d = dir.normalized()
        val rad = Math.toRadians(rotationDeg.toDouble()).toFloat()
        val rx = d.x * cos(rad) - d.z * sin(rad)
        val rz = d.x * sin(rad) + d.z * cos(rad)
        val rotDir = Vec3(rx, d.y, rz)

        val sky = hexToVec3(preset.skyColorHex)
        val horizon = hexToVec3(preset.horizonColorHex)
        val ground = hexToVec3(preset.groundColorHex)
        val sun = hexToVec3(preset.sunColorHex)

        val env = if (rotDir.y >= 0f) {
            horizon.lerp(sky, (rotDir.y).pow(0.6f))
        } else {
            horizon.lerp(ground, (-rotDir.y).pow(0.45f))
        }

        // Primary key directional lobe in HDRI
        val keyDir = when (preset) {
            HdriPreset.SUNSET_GOLDEN -> Vec3(0.65f, 0.22f, 0.72f).normalized()
            HdriPreset.CYBERPUNK_NEON -> Vec3(-0.75f, 0.35f, 0.55f).normalized()
            HdriPreset.DARK_RIM -> Vec3(-0.55f, 0.45f, -0.7f).normalized()
            else -> Vec3(0.5f, 0.75f, 0.45f).normalized()
        }
        val sunDot = max(0f, rotDir.dot(keyDir))
        val sunLobe = sun * (sunDot.pow(16f) * 2.4f + sunDot.pow(3f) * 0.35f)

        // Secondary fill/rim lobe for Cyberpunk/Studio
        val fillDir = Vec3(-keyDir.x, 0.3f, -keyDir.z).normalized()
        val fillDot = max(0f, rotDir.dot(fillDir))
        val fillLobe = if (preset == HdriPreset.CYBERPUNK_NEON) {
            Vec3(0.15f, 0.85f, 1.0f) * fillDot.pow(8f) * 1.6f
        } else {
            horizon * fillDot.pow(4f) * 0.4f
        }

        return (env + sunLobe + fillLobe) * strength.coerceIn(0.1f, 3f)
    }

    private fun hexToVec3(hex: Long): Vec3 {
        val r = ((hex shr 16) and 0xFF) / 255f
        val g = ((hex shr 8) and 0xFF) / 255f
        val b = (hex and 0xFF) / 255f
        return Vec3(r, g, b)
    }
}
