package com.example

import android.graphics.Color
import com.example.engine.math.Vec3
import com.example.engine.mesh.Axis
import com.example.engine.mesh.BooleanOp
import com.example.engine.mesh.MeshModelingOps
import com.example.engine.mesh.MeshPrimitiveType
import com.example.engine.mesh.MeshPrimitives
import com.example.engine.mesh.ShapeKey
import com.example.engine.rendering.HdriPreset
import com.example.engine.rendering.ShaderEvaluator
import com.example.engine.rendering.ShaderGraph
import com.example.engine.rendering.TextureBuffer
import com.example.engine.rendering.UvAndTextureEngine
import com.example.engine.rigging.AnimationTrack
import com.example.engine.rigging.BoneConstraint
import com.example.engine.rigging.BoneConstraintType
import com.example.engine.rigging.CurveInterpolation
import com.example.engine.rigging.Keyframe
import com.example.engine.rigging.RigControlMode
import com.example.engine.rigging.RiggingEngine
import com.example.engine.sculpt.SculptBrush
import com.example.engine.sculpt.SculptEngine
import org.junit.Assert.*
import org.junit.Test

class Prism3DEngineTest {

    @Test
    fun modelingToolsProduceValidTopology() {
        val cube = MeshPrimitives.cube()
        assertEquals(8, cube.vertices.size)
        assertEquals(6, cube.faces.size)

        val beveled = MeshModelingOps.bevel(cube, 0.15f)
        assertTrue(beveled.faces.size > cube.faces.size)

        val inset = MeshModelingOps.insetFaces(cube, 0.25f)
        assertTrue(inset.faces.size > cube.faces.size)

        val openCyl = MeshPrimitives.cylinder(openCap = true)
        assertTrue(openCyl.boundaryLoops().size >= 2)
        val filled = MeshModelingOps.fillBoundary(openCyl, gridFill = true)
        assertTrue(filled.boundaryLoops().isEmpty())

        val bridged = MeshModelingOps.bridgeEdgeLoops(openCyl, cuts = 2)
        assertTrue(bridged.faces.size > openCyl.faces.size)

        val mirrored = MeshModelingOps.applyMirror(cube, Axis.X, mergeCenter = true)
        assertTrue(mirrored.vertices.size >= cube.vertices.size)

        val solidified = MeshModelingOps.solidify(MeshPrimitives.gridPlane(), 0.12f)
        assertTrue(solidified.faces.size > MeshPrimitives.gridPlane().faces.size)

        val arrayed = MeshModelingOps.applyArray(cube, count = 3)
        assertEquals(cube.faces.size * 3, arrayed.faces.size)

        val creased = MeshModelingOps.setEdgeCrease(cube, 0.9f)
        assertTrue(creased.edgeCreases.isNotEmpty())

        val welded = MeshModelingOps.mergeVerticesByDistance(mirrored, 0.05f)
        assertTrue(welded.vertices.isNotEmpty())

        val boolDiff = MeshModelingOps.booleanOperation(
            cube, MeshPrimitiveType.UV_SPHERE, Vec3(0.4f, 0.4f, 0.4f), 0.7f, BooleanOp.DIFFERENCE, gridRes = 12
        )
        assertTrue(boolDiff.faces.isNotEmpty())
    }

    @Test
    fun sculptAndRetopologyToolsWork() {
        val sphere = MeshPrimitives.icosphere(subdivisions = 2)
        val basePos = sphere.vertices.first().pos
        val sculpted = SculptEngine.applyBrush(
            mesh = sphere,
            brush = SculptBrush.INFLATE,
            hitPoint = basePos,
            hitNormal = basePos.normalized(),
            strokeDelta = Vec3.ZERO,
            radius = 0.8f,
            strength = 0.6f,
            invert = false,
            symmetryX = true
        )
        assertNotEquals(basePos, sculpted.vertices.first().pos)

        val remeshed = SculptEngine.voxelRemesh(sphere, voxelResolution = 12)
        assertTrue(remeshed.faces.isNotEmpty())

        val decimated = SculptEngine.decimateMesh(sphere, targetRatio = 0.5f)
        assertTrue(decimated.faces.size < sphere.faces.size)
    }

    @Test
    fun riggingAndAnimationEngineWorks() {
        val hero = MeshPrimitives.humanoidBase()
        val (riggedMesh, armature) = RiggingEngine.autoRigMesh(hero)
        assertTrue(armature.bones.isNotEmpty())
        assertTrue(riggedMesh.vertices.all { it.boneWeights.isNotEmpty() })

        // Test IK mode + Bone Constraint
        val constrainedBones = armature.bones.mapIndexed { idx, b ->
            if (idx == 1) b.copy(constraints = listOf(BoneConstraint("c1", BoneConstraintType.LIMIT_ROTATION, minDeg = -30f, maxDeg = 30f)))
            else b
        }
        val ikArm = armature.copy(bones = constrainedBones, controlMode = RigControlMode.IK)
        val (poses, mats) = RiggingEngine.evaluateRig(ikArm)
        assertEquals(armature.bones.size, poses.size)
        assertEquals(armature.bones.size, mats.size)

        // Shape Key + Animation Track
        val skMesh = riggedMesh.copy(
            shapeKeys = listOf(ShapeKey("sk1", "Bulge", 0.5f, mapOf(0 to Vec3(0f, 0.2f, 0f))))
        )
        val deformed = RiggingEngine.deformMesh(skMesh, ikArm, mats)
        assertEquals(skMesh.vertices.size, deformed.vertices.size)

        val track = AnimationTrack(
            id = "t1", label = "RotZ", targetId = "upper_arm_r", channel = "rotZ", colorHex = 0xFF38BDF8,
            keyframes = listOf(Keyframe(1, 0f, CurveInterpolation.BEZIER), Keyframe(30, 45f, CurveInterpolation.BEZIER))
        )
        val midVal = RiggingEngine.sampleTrack(track, 15f)
        assertNotNull(midVal)
        assertTrue(midVal!! in 5f..40f)

        val path = RiggingEngine.computeMotionPath(skMesh, armature, listOf(track), 1, 30, step = 5)
        assertTrue(path.size >= 5)
    }

    @Test
    fun uvShaderAndHdriWork() {
        val cube = MeshPrimitives.cube()
        val seamed = UvAndTextureEngine.autoMarkSeams(cube)
        assertTrue(seamed.seams.isNotEmpty())

        val unwrapped = UvAndTextureEngine.unwrapWithSeams(seamed)
        assertTrue(unwrapped.faces.all { it.uvs != null })

        val smartUv = UvAndTextureEngine.smartUvProject(cube)
        assertTrue(smartUv.faces.all { it.uvs != null })

        val tex = TextureBuffer(64)
        tex.paintAtUv(0.5f, 0.5f, 0.2f, 0xFFFF0000.toInt(), 1.0f, false)
        val sample = tex.sampleRgb(0.5f, 0.5f)
        assertTrue(sample.x > 0.8f)

        val graph = ShaderGraph.defaultGraph()
        val surf = ShaderEvaluator.evaluate(graph, 0.5f, 0.5f, Vec3(0.2f, 0.3f, 0.4f), Vec3.UP, tex, true)
        assertTrue(surf.roughness in 0f..1f)

        val env = ShaderEvaluator.sampleHdri(Vec3.UP, HdriPreset.CYBERPUNK_NEON, 45f, 1.2f)
        assertTrue(env.length() > 0f)
    }
}
