package com.example.engine.rigging

import com.example.engine.math.Vec3

enum class RigControlMode(val label: String) {
    FK("FK (Forward)"),
    IK("IK (Inverse)")
}

enum class BoneConstraintType(val label: String) {
    COPY_ROTATION("Copy Rotation"),
    TRACK_TO("Track To Target"),
    LIMIT_ROTATION("Limit Rotation")
}

data class BoneConstraint(
    val id: String,
    val type: BoneConstraintType,
    val targetBoneId: String = "",
    val influence: Float = 1f,
    val minDeg: Float = -60f,
    val maxDeg: Float = 60f
)

data class Bone(
    val id: String,
    val name: String,
    val parentId: String? = null,
    val restHead: Vec3,
    val restTail: Vec3,
    val localRotDeg: Vec3 = Vec3.ZERO,
    val constraints: List<BoneConstraint> = emptyList()
) {
    fun length(): Float = restHead.distanceTo(restTail).coerceAtLeast(0.05f)
}

data class IkChain(
    val id: String,
    val name: String,
    val tipBoneId: String,
    val chainLength: Int = 2,
    val targetPos: Vec3 = Vec3(0.8f, 0.9f, 0.3f),
    val enabled: Boolean = true
)

data class Armature(
    val bones: List<Bone> = emptyList(),
    val ikChains: List<IkChain> = emptyList(),
    val selectedBoneId: String? = null,
    val activeIkChainId: String? = null,
    val controlMode: RigControlMode = RigControlMode.FK
)

enum class CurveInterpolation(val label: String) {
    BEZIER("Bezier"),
    LINEAR("Linear"),
    STEP("Step")
}

data class Keyframe(
    val frame: Int,
    val value: Float,
    val interpolation: CurveInterpolation = CurveInterpolation.BEZIER,
    val handleLeftWeight: Float = 0.35f,
    val handleRightWeight: Float = 0.35f
)

data class AnimationTrack(
    val id: String,
    val label: String,
    val targetId: String, // boneId or "ik:<chainId>" or "shape:<shapeKeyId>"
    val channel: String,  // "rotX", "rotY", "rotZ", "ikX", "ikY", "ikZ", "weight"
    val colorHex: Long,
    val keyframes: List<Keyframe> = emptyList()
)

data class EvaluatedBonePose(
    val bone: Bone,
    val worldHead: Vec3,
    val worldTail: Vec3
)

data class MotionPathSample(
    val frame: Int,
    val position: Vec3,
    val isKeyframe: Boolean
)
