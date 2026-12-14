package com.example.engine.rigging

import com.example.engine.math.Mat4
import com.example.engine.math.Quaternion
import com.example.engine.math.Vec3
import com.example.engine.mesh.Mesh3D
import kotlin.math.*

object RiggingEngine {

    /**
     * Auto-Rigging: Fits a hierarchical skeleton to the mesh's bounding box
     * and computes inverse-distance linear blend skinning (LBS) weights per vertex.
     */
    fun autoRigMesh(mesh: Mesh3D): Pair<Mesh3D, Armature> {
        val (minB, maxB) = mesh.bounds()
        val center = (minB + maxB) * 0.5f
        val size = (maxB - minB)
        val h = size.y.coerceAtLeast(1.2f)
        val w = size.x.coerceAtLeast(0.8f)

        val pelvisY = minB.y + h * 0.45f
        val chestY = minB.y + h * 0.70f
        val neckY = minB.y + h * 0.84f
        val headTopY = maxB.y
        val shoulderX = w * 0.24f
        val armOutX = w * 0.48f
        val hipX = w * 0.13f
        val kneeY = minB.y + h * 0.22f
        val footY = minB.y

        val bones = listOf(
            Bone("spine_base", "Pelvis", null, Vec3(center.x, pelvisY, center.z), Vec3(center.x, chestY - h * 0.08f, center.z)),
            Bone("spine_chest", "Chest", "spine_base", Vec3(center.x, chestY - h * 0.08f, center.z), Vec3(center.x, neckY, center.z)),
            Bone("head", "Head", "spine_chest", Vec3(center.x, neckY, center.z), Vec3(center.x, headTopY, center.z)),
            // Left Arm
            Bone("upper_arm_l", "UpperArm.L", "spine_chest", Vec3(center.x - shoulderX, chestY, center.z), Vec3(center.x - (shoulderX + armOutX) * 0.5f, chestY, center.z)),
            Bone("forearm_l", "Forearm.L", "upper_arm_l", Vec3(center.x - (shoulderX + armOutX) * 0.5f, chestY, center.z), Vec3(center.x - armOutX, chestY, center.z)),
            // Right Arm
            Bone("upper_arm_r", "UpperArm.R", "spine_chest", Vec3(center.x + shoulderX, chestY, center.z), Vec3(center.x + (shoulderX + armOutX) * 0.5f, chestY, center.z)),
            Bone("forearm_r", "Forearm.R", "upper_arm_r", Vec3(center.x + (shoulderX + armOutX) * 0.5f, chestY, center.z), Vec3(center.x + armOutX, chestY, center.z)),
            // Left Leg
            Bone("thigh_l", "Thigh.L", "spine_base", Vec3(center.x - hipX, pelvisY, center.z), Vec3(center.x - hipX, kneeY, center.z)),
            Bone("shin_l", "Shin.L", "thigh_l", Vec3(center.x - hipX, kneeY, center.z), Vec3(center.x - hipX, footY, center.z)),
            // Right Leg
            Bone("thigh_r", "Thigh.R", "spine_base", Vec3(center.x + hipX, pelvisY, center.z), Vec3(center.x + hipX, kneeY, center.z)),
            Bone("shin_r", "Shin.R", "thigh_r", Vec3(center.x + hipX, kneeY, center.z), Vec3(center.x + hipX, footY, center.z))
        )

        val ikChains = listOf(
            IkChain("ik_arm_r", "Right Hand IK", "forearm_r", 2, bones.first { it.id == "forearm_r" }.restTail, enabled = true),
            IkChain("ik_arm_l", "Left Hand IK", "forearm_l", 2, bones.first { it.id == "forearm_l" }.restTail, enabled = false),
            IkChain("ik_leg_r", "Right Foot IK", "shin_r", 2, bones.first { it.id == "shin_r" }.restTail, enabled = false)
        )

        // Compute automatic geodesic/segment distance skinning weights
        val weightedVerts = mesh.vertices.map { v ->
            val rawWeights = bones.map { b ->
                val d = distancePointToSegment(v.pos, b.restHead, b.restTail)
                val wVal = 1f / (d * d * d + 0.015f)
                b.id to wVal
            }.sortedByDescending { it.second }.take(3)
            val total = rawWeights.sumOf { it.second.toDouble() }.toFloat().coerceAtLeast(1e-5f)
            val normMap = rawWeights.associate { it.first to (it.second / total) }
            v.copy(boneWeights = normMap)
        }

        val armature = Armature(
            bones = bones,
            ikChains = ikChains,
            selectedBoneId = "upper_arm_r",
            activeIkChainId = "ik_arm_r",
            controlMode = RigControlMode.FK
        )
        return mesh.copy(vertices = weightedVerts) to armature
    }

    private fun distancePointToSegment(p: Vec3, a: Vec3, b: Vec3): Float {
        val ab = b - a
        val lenSq = ab.lengthSquared()
        if (lenSq < 1e-6f) return p.distanceTo(a)
        val t = ((p - a).dot(ab) / lenSq).coerceIn(0f, 1f)
        return p.distanceTo(a + ab * t)
    }

    /**
     * Evaluates Forward Kinematics, Bone Constraints (Copy Rotation, Track To, Limit Rotation),
     * and Inverse Kinematics (FABRIK) to produce world-space bone poses and transform matrices.
     */
    fun evaluateRig(armature: Armature): Pair<List<EvaluatedBonePose>, Map<String, Mat4>> {
        if (armature.bones.isEmpty()) return emptyList<EvaluatedBonePose>() to emptyMap()
        val boneMap = armature.bones.associateBy { it.id }

        // 1. Apply Bone Constraints to local rotations (Copy Rotation & Limit Rotation)
        val effectiveLocalRots = HashMap<String, Vec3>()
        for (bone in armature.bones) {
            var rot = bone.localRotDeg
            for (c in bone.constraints) {
                when (c.type) {
                    BoneConstraintType.COPY_ROTATION -> {
                        val src = boneMap[c.targetBoneId]
                        if (src != null) {
                            rot = rot.lerp(src.localRotDeg, c.influence.coerceIn(0f, 1f))
                        }
                    }
                    BoneConstraintType.LIMIT_ROTATION -> {
                        val inf = c.influence.coerceIn(0f, 1f)
                        val clamped = Vec3(
                            rot.x.coerceIn(c.minDeg, c.maxDeg),
                            rot.y.coerceIn(c.minDeg, c.maxDeg),
                            rot.z.coerceIn(c.minDeg, c.maxDeg)
                        )
                        rot = rot.lerp(clamped, inf)
                    }
                    BoneConstraintType.TRACK_TO -> Unit // handled in world space below
                }
            }
            effectiveLocalRots[bone.id] = rot
        }

        // 2. Forward Kinematics pass
        val worldHeadMap = HashMap<String, Vec3>()
        val worldTailMap = HashMap<String, Vec3>()
        val worldRotMap = HashMap<String, Quaternion>()
        val skinMatMap = HashMap<String, Mat4>()

        fun computeFk(bone: Bone) {
            if (bone.id in worldHeadMap) return
            val parent = bone.parentId?.let { boneMap[it] }
            if (parent != null) computeFk(parent)

            val localEuler = effectiveLocalRots[bone.id] ?: bone.localRotDeg
            val localQ = Quaternion.fromEulerDeg(localEuler.x, localEuler.y, localEuler.z)

            val headPos: Vec3
            val worldQ: Quaternion
            if (parent != null) {
                val parentQ = worldRotMap[parent.id] ?: Quaternion.IDENTITY
                val parentHead = worldHeadMap[parent.id] ?: parent.restHead
                val restOffset = bone.restHead - parent.restHead
                headPos = parentHead + parentQ.rotate(restOffset)
                worldQ = (parentQ * localQ).normalized()
            } else {
                headPos = bone.restHead
                worldQ = localQ
            }

            // Apply Track To constraint in world space if present
            var finalQ = worldQ
            for (c in bone.constraints) {
                if (c.type == BoneConstraintType.TRACK_TO) {
                    val targetBone = boneMap[c.targetBoneId]
                    if (targetBone != null) {
                        if (targetBone.id !in worldHeadMap && targetBone.id != bone.id) {
                            // avoid cycle
                            val tPos = worldHeadMap[targetBone.id] ?: targetBone.restHead
                            val restDir = (bone.restTail - bone.restHead).normalized()
                            val currentDir = finalQ.rotate(restDir)
                            val desiredDir = (tPos - headPos).normalized()
                            val trackQ = Quaternion.fromToRotation(currentDir, desiredDir)
                            finalQ = Quaternion.slerp(finalQ, (trackQ * finalQ).normalized(), c.influence.coerceIn(0f, 1f))
                        } else {
                            val tPos = worldHeadMap[targetBone.id] ?: targetBone.restHead
                            val restDir = (bone.restTail - bone.restHead).normalized()
                            val currentDir = finalQ.rotate(restDir)
                            val desiredDir = (tPos - headPos).normalized()
                            val trackQ = Quaternion.fromToRotation(currentDir, desiredDir)
                            finalQ = Quaternion.slerp(finalQ, (trackQ * finalQ).normalized(), c.influence.coerceIn(0f, 1f))
                        }
                    }
                }
            }

            val tailPos = headPos + finalQ.rotate(bone.restTail - bone.restHead)
            worldHeadMap[bone.id] = headPos
            worldTailMap[bone.id] = tailPos
            worldRotMap[bone.id] = finalQ
        }

        for (b in armature.bones) computeFk(b)

        // 3. Inverse Kinematics FABRIK pass for active enabled IK chains
        if (armature.controlMode == RigControlMode.IK) {
            for (chain in armature.ikChains) {
                if (!chain.enabled) continue
                val chainBones = mutableListOf<Bone>()
                var curr: Bone? = boneMap[chain.tipBoneId]
                repeat(chain.chainLength.coerceIn(1, 5)) {
                    if (curr != null) {
                        chainBones.add(curr!!)
                        curr = curr!!.parentId?.let { boneMap[it] }
                    }
                }
                if (chainBones.isEmpty()) continue
                chainBones.reverse() // root -> tip

                val jointPositions = MutableList(chainBones.size + 1) { idx ->
                    if (idx < chainBones.size) worldHeadMap[chainBones[idx].id]!!
                    else worldTailMap[chainBones.last().id]!!
                }
                val lengths = chainBones.map { it.length() }
                val rootAnchor = jointPositions[0]

                repeat(8) {
                    // Backward pass (from tip to root)
                    jointPositions[jointPositions.lastIndex] = chain.targetPos
                    for (i in chainBones.lastIndex downTo 0) {
                        val dir = (jointPositions[i] - jointPositions[i + 1]).normalized()
                        jointPositions[i] = jointPositions[i + 1] + dir * lengths[i]
                    }
                    // Forward pass (anchor root back)
                    jointPositions[0] = rootAnchor
                    for (i in 0 until chainBones.size) {
                        val dir = (jointPositions[i + 1] - jointPositions[i]).normalized()
                        jointPositions[i + 1] = jointPositions[i] + dir * lengths[i]
                    }
                }

                // Write solved joint positions & orientations back
                for (i in chainBones.indices) {
                    val b = chainBones[i]
                    val newH = jointPositions[i]
                    val newT = jointPositions[i + 1]
                    worldHeadMap[b.id] = newH
                    worldTailMap[b.id] = newT
                    val restDir = (b.restTail - b.restHead).normalized()
                    val newDir = (newT - newH).normalized()
                    worldRotMap[b.id] = Quaternion.fromToRotation(restDir, newDir)
                }
            }
        }

        // 4. Build skinning matrices: T(worldHead) * R(worldRot) * T(-restHead)
        for (b in armature.bones) {
            val wh = worldHeadMap[b.id] ?: b.restHead
            val wq = worldRotMap[b.id] ?: Quaternion.IDENTITY
            val mat = Mat4.translation(wh) * wq.toMat4() * Mat4.translation(-b.restHead)
            skinMatMap[b.id] = mat
        }

        val poses = armature.bones.map { b ->
            EvaluatedBonePose(
                bone = b,
                worldHead = worldHeadMap[b.id] ?: b.restHead,
                worldTail = worldTailMap[b.id] ?: b.restTail
            )
        }
        return poses to skinMatMap
    }

    /**
     * Applies Shape Keys (Blend Shapes) + Linear Blend Skinning (LBS) to deform the mesh.
     */
    fun deformMesh(
        baseMesh: Mesh3D,
        armature: Armature,
        skinMatrices: Map<String, Mat4>
    ): Mesh3D {
        val hasActiveShapeKeys = baseMesh.shapeKeys.any { abs(it.weight) > 1e-4f }
        val hasBones = armature.bones.isNotEmpty() && skinMatrices.isNotEmpty()
        if (!hasActiveShapeKeys && !hasBones) return baseMesh

        val deformedVerts = baseMesh.vertices.mapIndexed { idx, v ->
            var p = v.pos
            // 1. Shape Keys / Blend Shapes
            if (hasActiveShapeKeys) {
                for (sk in baseMesh.shapeKeys) {
                    if (abs(sk.weight) > 1e-4f) {
                        val delta = sk.deltas[idx]
                        if (delta != null) p += delta * sk.weight
                    }
                }
            }
            // 2. Linear Blend Skinning
            if (hasBones && v.boneWeights.isNotEmpty()) {
                var skinned = Vec3.ZERO
                var weightSum = 0f
                for ((bId, w) in v.boneWeights) {
                    val mat = skinMatrices[bId] ?: continue
                    skinned += mat.transformPoint(p) * w
                    weightSum += w
                }
                if (weightSum > 1e-4f) {
                    p = skinned / weightSum
                }
            }
            v.copy(pos = p)
        }
        return baseMesh.copy(vertices = deformedVerts).recomputeNormals()
    }

    /**
     * Evaluates an AnimationTrack at fractional [frame] using Linear, Step, or Cubic Bezier interpolation.
     */
    fun sampleTrack(track: AnimationTrack, frame: Float): Float? {
        val keys = track.keyframes.sortedBy { it.frame }
        if (keys.isEmpty()) return null
        if (frame <= keys.first().frame) return keys.first().value
        if (frame >= keys.last().frame) return keys.last().value

        for (i in 0 until keys.size - 1) {
            val k0 = keys[i]
            val k1 = keys[i + 1]
            if (frame >= k0.frame && frame <= k1.frame) {
                val span = (k1.frame - k0.frame).coerceAtLeast(1).toFloat()
                val t = ((frame - k0.frame) / span).coerceIn(0f, 1f)
                return when (k0.interpolation) {
                    CurveInterpolation.STEP -> k0.value
                    CurveInterpolation.LINEAR -> k0.value + (k1.value - k0.value) * t
                    CurveInterpolation.BEZIER -> {
                        // Cubic Bezier ease-in-out controlled by handle weights
                        val p0 = k0.value
                        val p1 = k0.value
                        val p2 = k1.value
                        val p3 = k1.value
                        val u = 1f - t
                        val w1 = k0.handleRightWeight.coerceIn(0.05f, 0.95f)
                        val w2 = k1.handleLeftWeight.coerceIn(0.05f, 0.95f)
                        val shapedT = cubicBezier1D(t, w1, 1f - w2)
                        p0 + (p3 - p0) * shapedT
                    }
                }
            }
        }
        return keys.last().value
    }

    private fun cubicBezier1D(t: Float, x1: Float, x2: Float): Float {
        // Approximate monotonic Hermite/Bezier S-curve for smooth keyframe easing
        val u = 1f - t
        return 3f * u * u * t * (0.25f * x1) + 3f * u * t * t * (1f - 0.25f * (1f - x2)) + t * t * t
    }

    /**
     * Applies all AnimationTracks at [frame] onto an Armature and Mesh ShapeKeys.
     */
    fun applyAnimationAtFrame(
        mesh: Mesh3D,
        armature: Armature,
        tracks: List<AnimationTrack>,
        frame: Float
    ): Pair<Mesh3D, Armature> {
        if (tracks.isEmpty()) return mesh to armature

        val updatedBones = armature.bones.map { bone ->
            var rx = bone.localRotDeg.x
            var ry = bone.localRotDeg.y
            var rz = bone.localRotDeg.z
            tracks.filter { it.targetId == bone.id }.forEach { tr ->
                val v = sampleTrack(tr, frame) ?: return@forEach
                when (tr.channel) {
                    "rotX" -> rx = v
                    "rotY" -> ry = v
                    "rotZ" -> rz = v
                }
            }
            bone.copy(localRotDeg = Vec3(rx, ry, rz))
        }

        val updatedIk = armature.ikChains.map { chain ->
            var tx = chain.targetPos.x
            var ty = chain.targetPos.y
            var tz = chain.targetPos.z
            tracks.filter { it.targetId == "ik:${chain.id}" }.forEach { tr ->
                val v = sampleTrack(tr, frame) ?: return@forEach
                when (tr.channel) {
                    "ikX" -> tx = v
                    "ikY" -> ty = v
                    "ikZ" -> tz = v
                }
            }
            chain.copy(targetPos = Vec3(tx, ty, tz))
        }

        val updatedShapeKeys = mesh.shapeKeys.map { sk ->
            val tr = tracks.firstOrNull { it.targetId == "shape:${sk.id}" }
            val v = tr?.let { sampleTrack(it, frame) }
            if (v != null) sk.copy(weight = v.coerceIn(0f, 1f)) else sk
        }

        return mesh.copy(shapeKeys = updatedShapeKeys) to armature.copy(bones = updatedBones, ikChains = updatedIk)
    }

    /**
     * Computes 3D Motion Path / Trajectory samples across [startFrame..endFrame]
     * for the selected bone tail (or active IK target).
     */
    fun computeMotionPath(
        mesh: Mesh3D,
        armature: Armature,
        tracks: List<AnimationTrack>,
        startFrame: Int,
        endFrame: Int,
        step: Int = 2
    ): List<MotionPathSample> {
        val trackBoneId = armature.selectedBoneId ?: armature.bones.lastOrNull()?.id ?: return emptyList()
        val keyFramesSet = tracks.filter {
            it.targetId == trackBoneId || it.targetId.startsWith("ik:")
        }.flatMap { it.keyframes.map { k -> k.frame } }.toSet()

        val samples = mutableListOf<MotionPathSample>()
        var f = startFrame
        while (f <= endFrame) {
            val (_, animArm) = applyAnimationAtFrame(mesh, armature, tracks, f.toFloat())
            val (poses, _) = evaluateRig(animArm)
            val pos = poses.firstOrNull { it.bone.id == trackBoneId }?.worldTail
            if (pos != null) {
                samples.add(MotionPathSample(f, pos, f in keyFramesSet))
            }
            f += step.coerceAtLeast(1)
        }
        return samples
    }
}
