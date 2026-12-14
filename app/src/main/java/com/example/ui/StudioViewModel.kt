package com.example.ui

import android.app.Application
import android.graphics.Color as AndroidColor
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.AppDatabase
import com.example.data.SceneEntity
import com.example.data.SceneRepository
import com.example.data.SceneSerializer
import com.example.data.SceneSnapshot
import com.example.engine.math.Mat4
import com.example.engine.math.Ray
import com.example.engine.math.Vec2
import com.example.engine.math.Vec3
import com.example.engine.math.closestDistancePointToSegment2D
import com.example.engine.math.intersectRayTriangle
import com.example.engine.math.pointInTriangle2D
import com.example.engine.mesh.Axis
import com.example.engine.mesh.BooleanOp
import com.example.engine.mesh.EdgeKey
import com.example.engine.mesh.Mesh3D
import com.example.engine.mesh.MeshModelingOps
import com.example.engine.mesh.MeshPrimitiveType
import com.example.engine.mesh.SelectionMode
import com.example.engine.mesh.ShapeKey
import com.example.engine.mesh.ViewportShading
import com.example.engine.rendering.CyclesProgress
import com.example.engine.rendering.CyclesRaytracer
import com.example.engine.rendering.CyclesRenderSettings
import com.example.engine.rendering.HdriPreset
import com.example.engine.rendering.ShaderGraph
import com.example.engine.rendering.ShaderLink
import com.example.engine.rendering.ShaderNode
import com.example.engine.rendering.ShaderNodeType
import com.example.engine.rendering.TextureBuffer
import com.example.engine.rendering.UvAndTextureEngine
import com.example.engine.rigging.AnimationTrack
import com.example.engine.rigging.Armature
import com.example.engine.rigging.BoneConstraint
import com.example.engine.rigging.BoneConstraintType
import com.example.engine.rigging.CurveInterpolation
import com.example.engine.rigging.EvaluatedBonePose
import com.example.engine.rigging.Keyframe
import com.example.engine.rigging.MotionPathSample
import com.example.engine.rigging.RigControlMode
import com.example.engine.rigging.RiggingEngine
import com.example.engine.sculpt.SculptBrush
import com.example.engine.sculpt.SculptEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.math.*

enum class StudioTab(val label: String) {
    MODEL("Model"),
    SCULPT("Sculpt"),
    RIG_ANIM("Rig & Anim"),
    UV_PAINT("UV & Paint"),
    SHADER_RENDER("Shader & Render")
}

enum class RigSubTab(val label: String) {
    RIG_CONSTRAINTS("Rig & IK/FK"),
    SHAPE_KEYS("Shape Keys"),
    DOPE_SHEET("Dope Sheet"),
    GRAPH_EDITOR("Graph Curves")
}

enum class UvSubTab(val label: String) {
    UV_UNWRAP("UV & Seams"),
    TEXTURE_PAINT("Texture Paint")
}

enum class RenderSubTab(val label: String) {
    NODES("Node Editor"),
    HDRI("HDRI Light"),
    CYCLES("Cycles Raytrace")
}

data class CameraState(
    val yawDeg: Float = 36f,
    val pitchDeg: Float = 24f,
    val distance: Float = 4.6f,
    val target: Vec3 = Vec3.ZERO
) {
    fun eye(): Vec3 {
        val yawRad = Math.toRadians(yawDeg.toDouble()).toFloat()
        val pitchRad = Math.toRadians(pitchDeg.toDouble()).toFloat()
        val cosP = cos(pitchRad)
        return target + Vec3(
            distance * cosP * sin(yawRad),
            distance * sin(pitchRad),
            distance * cosP * cos(yawRad)
        )
    }
}

data class StudioUiState(
    val projectId: Long? = null,
    val projectTitle: String = "Prism Mech Scene",
    val activeTab: StudioTab = StudioTab.MODEL,
    val rigSubTab: RigSubTab = RigSubTab.RIG_CONSTRAINTS,
    val uvSubTab: UvSubTab = UvSubTab.UV_UNWRAP,
    val renderSubTab: RenderSubTab = RenderSubTab.NODES,

    val camera: CameraState = CameraState(),
    val baseMesh: Mesh3D = com.example.engine.mesh.MeshPrimitives.cube(),
    val deformedMesh: Mesh3D = com.example.engine.mesh.MeshPrimitives.cube(),
    val armature: Armature = Armature(),
    val evaluatedBones: List<EvaluatedBonePose> = emptyList(),
    val tracks: List<AnimationTrack> = emptyList(),

    // Viewport & Modeling
    val selectionMode: SelectionMode = SelectionMode.FACE,
    val viewportShading: ViewportShading = ViewportShading.SOLID,
    val showWireOverlay: Boolean = true,
    val bevelAmount: Float = 0.14f,
    val insetThickness: Float = 0.25f,
    val solidifyThickness: Float = 0.14f,
    val arrayCount: Int = 3,
    val arrayOffsetX: Float = 1.85f,
    val creaseWeight: Float = 0.85f,
    val mergeDistance: Float = 0.06f,
    val mirrorAxis: Axis = Axis.X,

    // Boolean CSG Operand
    val showBooleanGizmo: Boolean = false,
    val booleanOp: BooleanOp = BooleanOp.DIFFERENCE,
    val booleanOperandType: MeshPrimitiveType = MeshPrimitiveType.UV_SPHERE,
    val booleanOffset: Vec3 = Vec3(0.45f, 0.35f, 0.45f),
    val booleanScale: Float = 0.72f,

    // Sculpting & Retopology
    val activeBrush: SculptBrush = SculptBrush.CLAY_STRIPS,
    val brushRadius: Float = 0.55f,
    val brushStrength: Float = 0.48f,
    val brushInvert: Boolean = false,
    val symX: Boolean = true,
    val symY: Boolean = false,
    val symZ: Boolean = false,
    val sculptOrbitMode: Boolean = false,
    val voxelResolution: Int = 18,
    val decimateRatio: Float = 0.55f,

    // Animation
    val currentFrame: Int = 1,
    val totalFrames: Int = 60,
    val isPlaying: Boolean = false,
    val showMotionPath: Boolean = true,
    val motionPathSamples: List<MotionPathSample> = emptyList(),
    val selectedTrackId: String? = null,

    // UV & Texture Painting
    val textureVersion: Int = 0,
    val paintColor: Int = AndroidColor.rgb(56, 189, 248),
    val paintRadius: Float = 0.07f,
    val paintOpacity: Float = 0.85f,
    val paintEraser: Boolean = false,
    val paint3DEnabled: Boolean = true,

    // Shader & HDRI & Cycles
    val shaderGraph: ShaderGraph = ShaderGraph.defaultGraph(),
    val hdriPreset: HdriPreset = HdriPreset.STUDIO_SOFTBOX,
    val hdriRotationDeg: Float = 30f,
    val hdriStrength: Float = 1.15f,
    val showHdriBg: Boolean = true,
    val cyclesSettings: CyclesRenderSettings = CyclesRenderSettings(),
    val cyclesProgress: CyclesProgress? = null,
    val isRenderingCycles: Boolean = false,
    val showCyclesOverlay: Boolean = false,

    // Undo / Redo & UI
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val statusMessage: String? = null,
    val showProjectsSheet: Boolean = false
)

class StudioViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = SceneRepository(AppDatabase.getInstance(application).sceneDao())
    val savedScenes: StateFlow<List<SceneEntity>> = repository.savedScenes
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _uiState = MutableStateFlow(StudioUiState())
    val uiState: StateFlow<StudioUiState> = _uiState.asStateFlow()

    val textureBuffer = TextureBuffer(256)

    private data class UndoSnapshot(
        val mesh: Mesh3D,
        val armature: Armature,
        val tracks: List<AnimationTrack>
    )

    private val undoStack = ArrayDeque<UndoSnapshot>()
    private val redoStack = ArrayDeque<UndoSnapshot>()

    private var playJob: Job? = null
    private var cyclesJob: Job? = null
    private var activeGrabHitPoint: Vec3? = null
    private var activeGrabHitNormal: Vec3? = null

    init {
        // Seed initial Cube with clean UV seams and a default Shape Key so user can test immediately
        val initialCube = com.example.engine.mesh.MeshPrimitives.cube()
            .let { UvAndTextureEngine.autoMarkSeams(it) }
            .let { addProceduralShapeKey(it, "Bulge / Expand", 0f) }
        _uiState.update { it.copy(baseMesh = initialCube, deformedMesh = initialCube) }
        recomputeEvaluatedScene()
    }

    private fun pushUndo() {
        val st = _uiState.value
        undoStack.addLast(UndoSnapshot(st.baseMesh, st.armature, st.tracks))
        if (undoStack.size > 30) undoStack.removeFirst()
        redoStack.clear()
        _uiState.update { it.copy(canUndo = undoStack.isNotEmpty(), canRedo = false) }
    }

    fun undo() {
        if (undoStack.isEmpty()) return
        val current = _uiState.value
        redoStack.addLast(UndoSnapshot(current.baseMesh, current.armature, current.tracks))
        val prev = undoStack.removeLast()
        _uiState.update {
            it.copy(
                baseMesh = prev.mesh,
                armature = prev.armature,
                tracks = prev.tracks,
                canUndo = undoStack.isNotEmpty(),
                canRedo = redoStack.isNotEmpty(),
                statusMessage = "Undo"
            )
        }
        recomputeEvaluatedScene()
    }

    fun redo() {
        if (redoStack.isEmpty()) return
        val current = _uiState.value
        undoStack.addLast(UndoSnapshot(current.baseMesh, current.armature, current.tracks))
        val next = redoStack.removeLast()
        _uiState.update {
            it.copy(
                baseMesh = next.mesh,
                armature = next.armature,
                tracks = next.tracks,
                canUndo = undoStack.isNotEmpty(),
                canRedo = redoStack.isNotEmpty(),
                statusMessage = "Redo"
            )
        }
        recomputeEvaluatedScene()
    }

    fun dismissStatus() {
        _uiState.update { it.copy(statusMessage = null) }
    }

    private fun notifyStatus(msg: String) {
        _uiState.update { it.copy(statusMessage = msg) }
    }

    // --- Navigation & View Controls ---

    fun selectTab(tab: StudioTab) {
        _uiState.update {
            val autoOrbit = tab != StudioTab.SCULPT
            it.copy(
                activeTab = tab,
                sculptOrbitMode = if (autoOrbit) false else it.sculptOrbitMode,
                viewportShading = if (tab == StudioTab.UV_PAINT) ViewportShading.TEXTURED else it.viewportShading
            )
        }
    }

    fun selectRigSubTab(sub: RigSubTab) = _uiState.update { it.copy(rigSubTab = sub) }
    fun selectUvSubTab(sub: UvSubTab) = _uiState.update { it.copy(uvSubTab = sub) }
    fun selectRenderSubTab(sub: RenderSubTab) = _uiState.update { it.copy(renderSubTab = sub) }

    fun setSelectionMode(mode: SelectionMode) = _uiState.update { it.copy(selectionMode = mode) }
    fun setViewportShading(shading: ViewportShading) = _uiState.update { it.copy(viewportShading = shading) }
    fun toggleWireOverlay() = _uiState.update { it.copy(showWireOverlay = !it.showWireOverlay) }
    fun toggleSculptOrbitMode() = _uiState.update { it.copy(sculptOrbitMode = !it.sculptOrbitMode) }

    fun orbitCamera(dx: Float, dy: Float) {
        _uiState.update { st ->
            val newYaw = (st.camera.yawDeg - dx * 0.42f) % 360f
            val newPitch = (st.camera.pitchDeg + dy * 0.42f).coerceIn(-85f, 85f)
            st.copy(camera = st.camera.copy(yawDeg = newYaw, pitchDeg = newPitch))
        }
    }

    fun panCamera(dx: Float, dy: Float) {
        _uiState.update { st ->
            val eye = st.camera.eye()
            val forward = (st.camera.target - eye).normalized()
            var right = forward.cross(Vec3.UP).normalized()
            if (right.lengthSquared() < 1e-4f) right = Vec3.RIGHT
            val up = right.cross(forward).normalized()
            val scale = st.camera.distance * 0.002f
            val shift = (-right * dx + up * dy) * scale
            st.copy(camera = st.camera.copy(target = st.camera.target + shift))
        }
    }

    fun zoomCamera(factor: Float) {
        _uiState.update { st ->
            val nextDist = (st.camera.distance / factor.coerceIn(0.6f, 1.5f)).coerceIn(1.6f, 16f)
            st.copy(camera = st.camera.copy(distance = nextDist))
        }
    }

    fun setCameraPreset(yaw: Float, pitch: Float, dist: Float = 4.6f) {
        _uiState.update { it.copy(camera = CameraState(yaw, pitch, dist, Vec3.ZERO)) }
    }

    // --- 3D Viewport Projection & Raycast Helpers ---

    private fun screenToRay(tap: Vec2, w: Float, h: Float): Ray {
        val cam = _uiState.value.camera
        val eye = cam.eye()
        val forward = (cam.target - eye).normalized()
        var right = forward.cross(Vec3.UP).normalized()
        if (right.lengthSquared() < 1e-4f) right = Vec3.RIGHT
        val up = right.cross(forward).normalized()
        val fovTan = tan(Math.toRadians(22.5)).toFloat()
        val aspect = w / h.coerceAtLeast(1f)
        val ndcX = (tap.x / w) * 2f - 1f
        val ndcY = 1f - (tap.y / h) * 2f
        val dir = (forward + right * (ndcX * aspect * fovTan) + up * (ndcY * fovTan)).normalized()
        return Ray(eye, dir)
    }

    private fun projectPoint(p: Vec3, w: Float, h: Float): Vec2? {
        val cam = _uiState.value.camera
        val eye = cam.eye()
        val forward = (cam.target - eye).normalized()
        var right = forward.cross(Vec3.UP).normalized()
        if (right.lengthSquared() < 1e-4f) right = Vec3.RIGHT
        val up = right.cross(forward).normalized()
        val viewMat = Mat4.lookAt(eye, cam.target, up)
        val vp = viewMat.transformPoint(p)
        val depth = -vp.z
        if (depth <= 0.1f) return null
        val fovTan = tan(Math.toRadians(22.5)).toFloat()
        val aspect = w / h.coerceAtLeast(1f)
        val ndcX = vp.x / (depth * fovTan * aspect)
        val ndcY = vp.y / (depth * fovTan)
        return Vec2((ndcX * 0.5f + 0.5f) * w, (0.5f - ndcY * 0.5f) * h)
    }

    private data class MeshRayHit(
        val point: Vec3,
        val normal: Vec3,
        val faceIdx: Int,
        val uv: Vec2
    )

    private fun raycastDeformedMesh(tap: Vec2, w: Float, h: Float): MeshRayHit? {
        val ray = screenToRay(tap, w, h)
        val mesh = _uiState.value.deformedMesh
        var bestT = Float.MAX_VALUE
        var bestHit: MeshRayHit? = null
        mesh.faces.forEachIndexed { fIdx, face ->
            val tris = face.triangles()
            val uvTris = face.triangleUvIndices()
            for (ti in tris.indices) {
                val (i0, i1, i2) = tris[ti]
                val (u0i, u1i, u2i) = uvTris[ti]
                val v0 = mesh.vertices[i0]
                val v1 = mesh.vertices[i1]
                val v2 = mesh.vertices[i2]
                val hit = intersectRayTriangle(ray, v0.pos, v1.pos, v2.pos) ?: continue
                if (hit.first < bestT) {
                    bestT = hit.first
                    val bU = hit.second
                    val bV = hit.third
                    val bW = 1f - bU - bV
                    val pt = ray.origin + ray.dir * bestT
                    val n = (v0.normal * bW + v1.normal * bU + v2.normal * bV).normalized()
                    val uv0 = face.uvs?.getOrNull(u0i) ?: v0.uv
                    val uv1 = face.uvs?.getOrNull(u1i) ?: v1.uv
                    val uv2 = face.uvs?.getOrNull(u2i) ?: v2.uv
                    val uv = uv0 * bW + uv1 * bU + uv2 * bV
                    bestHit = MeshRayHit(pt, n, fIdx, uv)
                }
            }
        }
        return bestHit
    }

    fun onViewportTap(tap: Vec2, w: Float, h: Float) {
        val st = _uiState.value
        when (st.activeTab) {
            StudioTab.MODEL -> handleModelSelectionTap(tap, w, h)
            StudioTab.UV_PAINT -> {
                if (st.uvSubTab == UvSubTab.UV_UNWRAP) {
                    handleEdgeTapForSeam(tap, w, h)
                } else {
                    val hit = raycastDeformedMesh(tap, w, h) ?: return
                    textureBuffer.paintAtUv(hit.uv.x, hit.uv.y, st.paintRadius, st.paintColor, st.paintOpacity, st.paintEraser)
                    _uiState.update { it.copy(textureVersion = it.textureVersion + 1) }
                }
            }
            StudioTab.RIG_ANIM -> {
                // Select nearest bone joint
                var bestBoneId: String? = null
                var bestDist = 48f
                for (pose in st.evaluatedBones) {
                    val sHead = projectPoint(pose.worldHead, w, h) ?: continue
                    val sTail = projectPoint(pose.worldTail, w, h) ?: continue
                    val d = closestDistancePointToSegment2D(tap, sHead, sTail)
                    if (d < bestDist) {
                        bestDist = d
                        bestBoneId = pose.bone.id
                    }
                }
                if (bestBoneId != null) {
                    selectBone(bestBoneId)
                }
            }
            StudioTab.SCULPT -> {
                val hit = raycastDeformedMesh(tap, w, h) ?: return
                pushUndo()
                val updated = SculptEngine.applyBrush(
                    mesh = st.baseMesh,
                    brush = st.activeBrush,
                    hitPoint = hit.point,
                    hitNormal = hit.normal,
                    strokeDelta = Vec3.ZERO,
                    radius = st.brushRadius,
                    strength = st.brushStrength,
                    invert = st.brushInvert,
                    symmetryX = st.symX,
                    symmetryY = st.symY,
                    symmetryZ = st.symZ
                )
                _uiState.update { it.copy(baseMesh = updated) }
                recomputeEvaluatedScene()
            }
            else -> Unit
        }
    }

    private fun handleModelSelectionTap(tap: Vec2, w: Float, h: Float) {
        val st = _uiState.value
        val mesh = st.baseMesh
        when (st.selectionMode) {
            SelectionMode.VERTEX -> {
                var bestIdx = -1
                var bestDist = 42f
                mesh.vertices.forEachIndexed { idx, v ->
                    val sp = projectPoint(v.pos, w, h) ?: return@forEachIndexed
                    val d = tap.distanceTo(sp)
                    if (d < bestDist) {
                        bestDist = d
                        bestIdx = idx
                    }
                }
                if (bestIdx >= 0) {
                    val next = if (bestIdx in mesh.selectedVertices) mesh.selectedVertices - bestIdx else mesh.selectedVertices + bestIdx
                    _uiState.update { it.copy(baseMesh = mesh.copy(selectedVertices = next)) }
                    recomputeEvaluatedScene()
                }
            }
            SelectionMode.EDGE -> {
                var bestEdge: EdgeKey? = null
                var bestDist = 36f
                for (edge in mesh.allEdges()) {
                    val p0 = projectPoint(mesh.vertices[edge.a].pos, w, h) ?: continue
                    val p1 = projectPoint(mesh.vertices[edge.b].pos, w, h) ?: continue
                    val d = closestDistancePointToSegment2D(tap, p0, p1)
                    if (d < bestDist) {
                        bestDist = d
                        bestEdge = edge
                    }
                }
                if (bestEdge != null) {
                    val next = if (bestEdge in mesh.selectedEdges) mesh.selectedEdges - bestEdge else mesh.selectedEdges + bestEdge
                    _uiState.update { it.copy(baseMesh = mesh.copy(selectedEdges = next)) }
                    recomputeEvaluatedScene()
                }
            }
            SelectionMode.FACE -> {
                val hit = raycastDeformedMesh(tap, w, h) ?: return
                val next = if (hit.faceIdx in mesh.selectedFaces) mesh.selectedFaces - hit.faceIdx else mesh.selectedFaces + hit.faceIdx
                _uiState.update { it.copy(baseMesh = mesh.copy(selectedFaces = next)) }
                recomputeEvaluatedScene()
            }
            SelectionMode.OBJECT -> Unit
        }
    }

    private fun handleEdgeTapForSeam(tap: Vec2, w: Float, h: Float) {
        val mesh = _uiState.value.baseMesh
        var bestEdge: EdgeKey? = null
        var bestDist = 38f
        for (edge in mesh.allEdges()) {
            val p0 = projectPoint(mesh.vertices[edge.a].pos, w, h) ?: continue
            val p1 = projectPoint(mesh.vertices[edge.b].pos, w, h) ?: continue
            val d = closestDistancePointToSegment2D(tap, p0, p1)
            if (d < bestDist) {
                bestDist = d
                bestEdge = edge
            }
        }
        if (bestEdge != null) {
            pushUndo()
            val nextSeams = if (bestEdge in mesh.seams) mesh.seams - bestEdge else mesh.seams + bestEdge
            _uiState.update {
                it.copy(
                    baseMesh = mesh.copy(seams = nextSeams),
                    statusMessage = if (bestEdge in nextSeams) "Seam marked" else "Seam cleared"
                )
            }
            recomputeEvaluatedScene()
        }
    }

    fun onViewportDragStart(pos: Vec2, w: Float, h: Float) {
        val st = _uiState.value
        if (st.activeTab == StudioTab.SCULPT && !st.sculptOrbitMode) {
            val hit = raycastDeformedMesh(pos, w, h)
            if (hit != null) {
                pushUndo()
                activeGrabHitPoint = hit.point
                activeGrabHitNormal = hit.normal
            } else {
                activeGrabHitPoint = null
            }
        }
    }

    fun onViewportDragStep(pos: Vec2, delta: Vec2, w: Float, h: Float) {
        val st = _uiState.value
        when {
            st.activeTab == StudioTab.SCULPT && !st.sculptOrbitMode -> {
                val hit = if (st.activeBrush == SculptBrush.GRAB) null else raycastDeformedMesh(pos, w, h)
                val targetPt = hit?.point ?: activeGrabHitPoint
                val targetNrm = hit?.normal ?: activeGrabHitNormal
                if (targetPt == null || targetNrm == null) {
                    orbitCamera(delta.x, delta.y)
                    return
                }
                val eye = st.camera.eye()
                val forward = (st.camera.target - eye).normalized()
                var right = forward.cross(Vec3.UP).normalized()
                if (right.lengthSquared() < 1e-4f) right = Vec3.RIGHT
                val up = right.cross(forward).normalized()
                val moveScale = st.camera.distance * 0.0022f
                val worldDelta = (right * delta.x - up * delta.y) * moveScale

                val updated = SculptEngine.applyBrush(
                    mesh = st.baseMesh,
                    brush = st.activeBrush,
                    hitPoint = targetPt,
                    hitNormal = targetNrm,
                    strokeDelta = worldDelta,
                    radius = st.brushRadius,
                    strength = st.brushStrength,
                    invert = st.brushInvert,
                    symmetryX = st.symX,
                    symmetryY = st.symY,
                    symmetryZ = st.symZ
                )
                if (st.activeBrush == SculptBrush.GRAB) {
                    activeGrabHitPoint = targetPt + worldDelta
                }
                _uiState.update { it.copy(baseMesh = updated) }
                recomputeEvaluatedScene()
            }
            st.activeTab == StudioTab.UV_PAINT && st.uvSubTab == UvSubTab.TEXTURE_PAINT && st.paint3DEnabled -> {
                val hit = raycastDeformedMesh(pos, w, h)
                if (hit != null) {
                    textureBuffer.paintAtUv(hit.uv.x, hit.uv.y, st.paintRadius, st.paintColor, st.paintOpacity, st.paintEraser)
                    _uiState.update { it.copy(textureVersion = it.textureVersion + 1) }
                } else {
                    orbitCamera(delta.x, delta.y)
                }
            }
            st.activeTab == StudioTab.RIG_ANIM && st.armature.controlMode == RigControlMode.IK && st.armature.activeIkChainId != null -> {
                // Drag IK target in camera plane if touching near IK target; otherwise orbit
                val activeIk = st.armature.ikChains.firstOrNull { it.id == st.armature.activeIkChainId }
                val ikScreen = activeIk?.let { projectPoint(it.targetPos, w, h) }
                if (ikScreen != null && pos.distanceTo(ikScreen) < 110f) {
                    val eye = st.camera.eye()
                    val forward = (st.camera.target - eye).normalized()
                    var right = forward.cross(Vec3.UP).normalized()
                    if (right.lengthSquared() < 1e-4f) right = Vec3.RIGHT
                    val up = right.cross(forward).normalized()
                    val scale = st.camera.distance * 0.0022f
                    val shift = (right * delta.x - up * delta.y) * scale
                    setIkTarget(activeIk.id, activeIk.targetPos + shift)
                } else {
                    orbitCamera(delta.x, delta.y)
                }
            }
            else -> orbitCamera(delta.x, delta.y)
        }
    }

    // --- Modeling Operations ---

    fun loadPrimitive(type: MeshPrimitiveType) {
        pushUndo()
        var mesh = com.example.engine.mesh.MeshPrimitives.create(type)
        mesh = UvAndTextureEngine.autoMarkSeams(mesh)
        mesh = addProceduralShapeKey(mesh, "Inflate Morph", 0f)
        _uiState.update {
            it.copy(
                baseMesh = mesh,
                armature = Armature(),
                tracks = emptyList(),
                statusMessage = "Created ${mesh.name}"
            )
        }
        recomputeEvaluatedScene()
    }

    private fun addProceduralShapeKey(mesh: Mesh3D, name: String, weight: Float): Mesh3D {
        val deltas = mesh.vertices.indices.associateWith { idx ->
            mesh.vertices[idx].normal * 0.24f
        }
        return mesh.copy(
            shapeKeys = mesh.shapeKeys + ShapeKey("sk_${System.nanoTime()}", name, weight, deltas)
        )
    }

    fun selectAll() {
        val m = _uiState.value.baseMesh
        val updated = when (_uiState.value.selectionMode) {
            SelectionMode.VERTEX -> m.copy(selectedVertices = m.vertices.indices.toSet())
            SelectionMode.EDGE -> m.copy(selectedEdges = m.allEdges())
            SelectionMode.FACE -> m.copy(selectedFaces = m.faces.indices.toSet())
            SelectionMode.OBJECT -> m
        }
        _uiState.update { it.copy(baseMesh = updated) }
        recomputeEvaluatedScene()
    }

    fun clearSelection() {
        val m = _uiState.value.baseMesh
        _uiState.update {
            it.copy(baseMesh = m.copy(selectedVertices = emptySet(), selectedEdges = emptySet(), selectedFaces = emptySet()))
        }
        recomputeEvaluatedScene()
    }

    fun setBevelAmount(v: Float) = _uiState.update { it.copy(bevelAmount = v) }
    fun setInsetThickness(v: Float) = _uiState.update { it.copy(insetThickness = v) }
    fun setSolidifyThickness(v: Float) = _uiState.update { it.copy(solidifyThickness = v) }
    fun setArrayCount(c: Int) = _uiState.update { it.copy(arrayCount = c) }
    fun setArrayOffsetX(v: Float) = _uiState.update { it.copy(arrayOffsetX = v) }
    fun setCreaseWeight(v: Float) = _uiState.update { it.copy(creaseWeight = v) }
    fun setMergeDistance(v: Float) = _uiState.update { it.copy(mergeDistance = v) }
    fun setMirrorAxis(axis: Axis) = _uiState.update { it.copy(mirrorAxis = axis) }

    fun applyBevel() = applyMeshOp("Bevel applied") {
        MeshModelingOps.bevel(it, _uiState.value.bevelAmount)
    }

    fun applyInsetFaces() = applyMeshOp("Faces inset") {
        MeshModelingOps.insetFaces(it, _uiState.value.insetThickness, depth = 0.04f)
    }

    fun applyBridgeEdgeLoops() = applyMeshOp("Edge loops bridged") {
        MeshModelingOps.bridgeEdgeLoops(it, cuts = 2)
    }

    fun applyMirror() = applyMeshOp("Mirrored on ${_uiState.value.mirrorAxis.name}") {
        MeshModelingOps.applyMirror(it, _uiState.value.mirrorAxis, mergeCenter = true)
    }

    fun toggleBooleanGizmo() = _uiState.update { it.copy(showBooleanGizmo = !it.showBooleanGizmo) }
    fun setBooleanOp(op: BooleanOp) = _uiState.update { it.copy(booleanOp = op, showBooleanGizmo = true) }
    fun setBooleanOperand(type: MeshPrimitiveType) = _uiState.update { it.copy(booleanOperandType = type, showBooleanGizmo = true) }
    fun setBooleanOffset(offset: Vec3) = _uiState.update { it.copy(booleanOffset = offset) }

    fun applyBoolean() {
        val st = _uiState.value
        pushUndo()
        viewModelScope.launch(Dispatchers.Default) {
            val result = MeshModelingOps.booleanOperation(
                meshA = st.baseMesh,
                operandType = st.booleanOperandType,
                operandOffset = st.booleanOffset,
                operandScale = st.booleanScale,
                op = st.booleanOp,
                gridRes = 18
            )
            _uiState.update {
                it.copy(
                    baseMesh = result,
                    showBooleanGizmo = false,
                    statusMessage = "Boolean ${st.booleanOp.name} complete (${result.triangleCount()} tris)"
                )
            }
            recomputeEvaluatedScene()
        }
    }

    fun applySolidify() = applyMeshOp("Solidify modifier applied") {
        MeshModelingOps.solidify(it, _uiState.value.solidifyThickness)
    }

    fun applyArray() = applyMeshOp("Array (${_uiState.value.arrayCount}x) applied") {
        MeshModelingOps.applyArray(it, _uiState.value.arrayCount, Vec3(_uiState.value.arrayOffsetX, 0f, 0f))
    }

    fun duplicateSelectionOffset() = applyMeshOp("Duplicated mesh") {
        MeshModelingOps.applyArray(it, 2, Vec3(1.55f, 0f, 0f))
    }

    fun applyCrease() = applyMeshOp("Crease sharpness set (${String.format("%.2f", _uiState.value.creaseWeight)})") {
        MeshModelingOps.setEdgeCrease(it, _uiState.value.creaseWeight)
    }

    fun applyMergeToCenter() = applyMeshOp("Merged selected vertices to center") {
        if (it.selectedVertices.size >= 2) MeshModelingOps.mergeVerticesToCenter(it)
        else MeshModelingOps.mergeVerticesByDistance(it, 0.25f)
    }

    fun applyWeldByDistance() = applyMeshOp("Welded vertices within ${String.format("%.2f", _uiState.value.mergeDistance)}") {
        MeshModelingOps.mergeVerticesByDistance(it, _uiState.value.mergeDistance)
    }

    fun applyFill(gridFill: Boolean) = applyMeshOp(if (gridFill) "Grid Fill applied" else "Boundary filled") {
        MeshModelingOps.fillBoundary(it, gridFill = gridFill)
    }

    fun applySubdivide() = applyMeshOp("Subdivided mesh") {
        MeshModelingOps.subdivide(it)
    }

    private fun applyMeshOp(message: String, op: (Mesh3D) -> Mesh3D) {
        val st = _uiState.value
        pushUndo()
        val updated = op(st.baseMesh)
        _uiState.update { it.copy(baseMesh = updated, statusMessage = message) }
        recomputeEvaluatedScene()
    }

    // --- Sculpt & Retopology ---

    fun selectBrush(brush: SculptBrush) = _uiState.update { it.copy(activeBrush = brush, sculptOrbitMode = false) }
    fun setBrushRadius(r: Float) = _uiState.update { it.copy(brushRadius = r) }
    fun setBrushStrength(s: Float) = _uiState.update { it.copy(brushStrength = s) }
    fun toggleBrushInvert() = _uiState.update { it.copy(brushInvert = !it.brushInvert) }
    fun toggleSymX() = _uiState.update { it.copy(symX = !it.symX) }
    fun toggleSymY() = _uiState.update { it.copy(symY = !it.symY) }
    fun toggleSymZ() = _uiState.update { it.copy(symZ = !it.symZ) }
    fun setVoxelResolution(res: Int) = _uiState.update { it.copy(voxelResolution = res) }
    fun setDecimateRatio(ratio: Float) = _uiState.update { it.copy(decimateRatio = ratio) }

    fun applyVoxelRemesh() {
        val st = _uiState.value
        pushUndo()
        viewModelScope.launch(Dispatchers.Default) {
            val remeshed = SculptEngine.voxelRemesh(st.baseMesh, st.voxelResolution)
            _uiState.update {
                it.copy(
                    baseMesh = remeshed,
                    statusMessage = "Voxel Remesh complete (${remeshed.triangleCount()} tris)"
                )
            }
            recomputeEvaluatedScene()
        }
    }

    fun applyDecimate() {
        val st = _uiState.value
        pushUndo()
        viewModelScope.launch(Dispatchers.Default) {
            val decimated = SculptEngine.decimateMesh(st.baseMesh, st.decimateRatio)
            _uiState.update {
                it.copy(
                    baseMesh = decimated,
                    statusMessage = "Decimated to ${decimated.triangleCount()} tris"
                )
            }
            recomputeEvaluatedScene()
        }
    }

    // --- Rigging & Animation ---

    fun autoRig() {
        val st = _uiState.value
        pushUndo()
        val (riggedMesh, armature) = RiggingEngine.autoRigMesh(st.baseMesh)
        // Seed a helpful starter keyframe animation so Dope Sheet, Graph Editor, and Motion Path are immediately rich
        val defaultTracks = createStarterRigTracks(armature)
        _uiState.update {
            it.copy(
                baseMesh = riggedMesh,
                armature = armature,
                tracks = defaultTracks,
                selectedTrackId = defaultTracks.firstOrNull()?.id,
                statusMessage = "Auto-Rigged with ${armature.bones.size} bones & LBS weights"
            )
        }
        recomputeEvaluatedScene()
    }

    private fun createStarterRigTracks(armature: Armature): List<AnimationTrack> {
        val armBone = armature.bones.firstOrNull { it.id == "upper_arm_r" }
        val headBone = armature.bones.firstOrNull { it.id == "head" }
        val tracks = mutableListOf<AnimationTrack>()
        if (armBone != null) {
            tracks.add(
                AnimationTrack(
                    id = "tr_arm_r_z",
                    label = "${armBone.name} Rot Z",
                    targetId = armBone.id,
                    channel = "rotZ",
                    colorHex = 0xFF38BDF8,
                    keyframes = listOf(
                        Keyframe(1, 0f, CurveInterpolation.BEZIER),
                        Keyframe(20, 48f, CurveInterpolation.BEZIER),
                        Keyframe(40, -25f, CurveInterpolation.BEZIER),
                        Keyframe(60, 0f, CurveInterpolation.BEZIER)
                    )
                )
            )
        }
        if (headBone != null) {
            tracks.add(
                AnimationTrack(
                    id = "tr_head_y",
                    label = "${headBone.name} Rot Y",
                    targetId = headBone.id,
                    channel = "rotY",
                    colorHex = 0xFFF59E0B,
                    keyframes = listOf(
                        Keyframe(1, -18f, CurveInterpolation.BEZIER),
                        Keyframe(30, 22f, CurveInterpolation.BEZIER),
                        Keyframe(60, -18f, CurveInterpolation.BEZIER)
                    )
                )
            )
        }
        return tracks
    }

    fun setRigControlMode(mode: RigControlMode) {
        _uiState.update { it.copy(armature = it.armature.copy(controlMode = mode)) }
        recomputeEvaluatedScene()
    }

    fun selectBone(boneId: String) {
        _uiState.update { it.copy(armature = it.armature.copy(selectedBoneId = boneId)) }
        recomputeEvaluatedScene()
    }

    fun rotateSelectedBone(eulerDeg: Vec3) {
        val st = _uiState.value
        val selId = st.armature.selectedBoneId ?: return
        val updatedBones = st.armature.bones.map { b ->
            if (b.id == selId) b.copy(localRotDeg = eulerDeg) else b
        }
        _uiState.update { it.copy(armature = st.armature.copy(bones = updatedBones)) }
        recomputeEvaluatedScene()
    }

    fun addConstraintToSelectedBone(type: BoneConstraintType) {
        val st = _uiState.value
        val selId = st.armature.selectedBoneId ?: return
        val targetBone = st.armature.bones.firstOrNull { it.id != selId }?.id ?: selId
        pushUndo()
        val constraint = BoneConstraint(
            id = "c_${System.nanoTime()}",
            type = type,
            targetBoneId = targetBone,
            influence = 0.75f,
            minDeg = -45f,
            maxDeg = 45f
        )
        val updatedBones = st.armature.bones.map { b ->
            if (b.id == selId) b.copy(constraints = b.constraints + constraint) else b
        }
        _uiState.update {
            it.copy(
                armature = st.armature.copy(bones = updatedBones),
                statusMessage = "Added ${type.label} constraint"
            )
        }
        recomputeEvaluatedScene()
    }

    fun removeBoneConstraint(boneId: String, constraintId: String) {
        pushUndo()
        val st = _uiState.value
        val updatedBones = st.armature.bones.map { b ->
            if (b.id == boneId) b.copy(constraints = b.constraints.filterNot { it.id == constraintId }) else b
        }
        _uiState.update { it.copy(armature = st.armature.copy(bones = updatedBones)) }
        recomputeEvaluatedScene()
    }

    fun selectIkChain(chainId: String) {
        _uiState.update { st ->
            val chains = st.armature.ikChains.map { it.copy(enabled = it.id == chainId) }
            st.copy(armature = st.armature.copy(ikChains = chains, activeIkChainId = chainId, controlMode = RigControlMode.IK))
        }
        recomputeEvaluatedScene()
    }

    fun setIkTarget(chainId: String, target: Vec3) {
        _uiState.update { st ->
            val chains = st.armature.ikChains.map {
                if (it.id == chainId) it.copy(targetPos = target, enabled = true) else it
            }
            st.copy(armature = st.armature.copy(ikChains = chains, activeIkChainId = chainId))
        }
        recomputeEvaluatedScene()
    }

    fun addCustomShapeKey(name: String) {
        pushUndo()
        val st = _uiState.value
        val updatedMesh = addProceduralShapeKey(st.baseMesh, name, 0.35f)
        _uiState.update { it.copy(baseMesh = updatedMesh, statusMessage = "Added Shape Key: $name") }
        recomputeEvaluatedScene()
    }

    fun setShapeKeyWeight(id: String, weight: Float) {
        val st = _uiState.value
        val updatedKeys = st.baseMesh.shapeKeys.map { sk ->
            if (sk.id == id) sk.copy(weight = weight.coerceIn(0f, 1f)) else sk
        }
        _uiState.update { it.copy(baseMesh = st.baseMesh.copy(shapeKeys = updatedKeys)) }
        recomputeEvaluatedScene()
    }

    fun setCurrentFrame(frame: Int) {
        val st = _uiState.value
        val clamped = frame.coerceIn(1, st.totalFrames)
        val (animMesh, animArm) = RiggingEngine.applyAnimationAtFrame(st.baseMesh, st.armature, st.tracks, clamped.toFloat())
        _uiState.update {
            it.copy(currentFrame = clamped, baseMesh = animMesh, armature = animArm)
        }
        recomputeEvaluatedScene()
    }

    fun togglePlayback() {
        val nowPlaying = !_uiState.value.isPlaying
        _uiState.update { it.copy(isPlaying = nowPlaying) }
        playJob?.cancel()
        if (nowPlaying) {
            playJob = viewModelScope.launch {
                while (_uiState.value.isPlaying) {
                    val st = _uiState.value
                    val next = if (st.currentFrame >= st.totalFrames) 1 else st.currentFrame + 1
                    setCurrentFrame(next)
                    delay(42L)
                }
            }
        }
    }

    fun insertKeyframeForSelection() {
        val st = _uiState.value
        pushUndo()
        val frame = st.currentFrame
        val selBone = st.armature.bones.firstOrNull { it.id == st.armature.selectedBoneId }

        val updatedTracks = st.tracks.toMutableList()
        if (selBone != null) {
            val trId = "tr_${selBone.id}_rotZ"
            val existingIdx = updatedTracks.indexOfFirst { it.id == trId }
            val newKey = Keyframe(frame, selBone.localRotDeg.z, CurveInterpolation.BEZIER)
            if (existingIdx >= 0) {
                val tr = updatedTracks[existingIdx]
                val keys = (tr.keyframes.filterNot { it.frame == frame } + newKey).sortedBy { it.frame }
                updatedTracks[existingIdx] = tr.copy(keyframes = keys)
            } else {
                updatedTracks.add(
                    AnimationTrack(trId, "${selBone.name} Rot Z", selBone.id, "rotZ", 0xFF38BDF8, listOf(newKey))
                )
            }
            _uiState.update {
                it.copy(tracks = updatedTracks, selectedTrackId = trId, statusMessage = "Inserted keyframe at F$frame")
            }
        } else if (st.baseMesh.shapeKeys.isNotEmpty()) {
            val sk = st.baseMesh.shapeKeys.first()
            val trId = "tr_shape_${sk.id}"
            val existingIdx = updatedTracks.indexOfFirst { it.id == trId }
            val newKey = Keyframe(frame, sk.weight, CurveInterpolation.BEZIER)
            if (existingIdx >= 0) {
                val tr = updatedTracks[existingIdx]
                val keys = (tr.keyframes.filterNot { it.frame == frame } + newKey).sortedBy { it.frame }
                updatedTracks[existingIdx] = tr.copy(keyframes = keys)
            } else {
                updatedTracks.add(
                    AnimationTrack(trId, "Shape: ${sk.name}", "shape:${sk.id}", "weight", 0xFFA855F7, listOf(newKey))
                )
            }
            _uiState.update {
                it.copy(tracks = updatedTracks, selectedTrackId = trId, statusMessage = "Keyframed Shape Key at F$frame")
            }
        }
        recomputeEvaluatedScene()
    }

    fun selectAnimationTrack(trackId: String) = _uiState.update { it.copy(selectedTrackId = trackId) }

    fun updateKeyframeValue(trackId: String, frame: Int, newValue: Float) {
        val updated = _uiState.value.tracks.map { tr ->
            if (tr.id != trackId) tr else tr.copy(
                keyframes = tr.keyframes.map { k ->
                    if (k.frame == frame) k.copy(value = newValue) else k
                }
            )
        }
        _uiState.update { it.copy(tracks = updated) }
        setCurrentFrame(_uiState.value.currentFrame)
    }

    fun cycleTrackInterpolation(trackId: String) {
        val order = CurveInterpolation.entries
        val updated = _uiState.value.tracks.map { tr ->
            if (tr.id != trackId) tr else {
                val cur = tr.keyframes.firstOrNull()?.interpolation ?: CurveInterpolation.BEZIER
                val next = order[(order.indexOf(cur) + 1) % order.size]
                tr.copy(keyframes = tr.keyframes.map { it.copy(interpolation = next) })
            }
        }
        _uiState.update { it.copy(tracks = updated) }
        recomputeEvaluatedScene()
    }

    fun toggleMotionPath() {
        _uiState.update { it.copy(showMotionPath = !it.showMotionPath) }
        recomputeEvaluatedScene()
    }

    // --- UV, Seam Marking & Texture Painting ---

    fun markSeam(mark: Boolean) = applyMeshOp(if (mark) "Seam marked" else "Seam cleared") {
        UvAndTextureEngine.toggleSeamOnSelection(it, mark)
    }

    fun autoMarkSeams() = applyMeshOp("Auto-marked sharp edge seams") {
        UvAndTextureEngine.autoMarkSeams(it)
    }

    fun smartUvProject() = applyMeshOp("Smart UV Project completed") {
        UvAndTextureEngine.smartUvProject(it)
    }

    fun unwrapWithSeams() = applyMeshOp("Unwrapped UV islands along seams") {
        UvAndTextureEngine.unwrapWithSeams(it)
    }

    fun setPaintColor(colorInt: Int) = _uiState.update { it.copy(paintColor = colorInt, paintEraser = false) }
    fun setPaintRadius(r: Float) = _uiState.update { it.copy(paintRadius = r) }
    fun setPaintOpacity(o: Float) = _uiState.update { it.copy(paintOpacity = o) }
    fun togglePaintEraser() = _uiState.update { it.copy(paintEraser = !it.paintEraser) }

    fun paintAtUv2D(u: Float, v: Float) {
        val st = _uiState.value
        textureBuffer.paintAtUv(u, v, st.paintRadius, st.paintColor, st.paintOpacity, st.paintEraser)
        _uiState.update { it.copy(textureVersion = it.textureVersion + 1) }
    }

    // --- Node / Shader Editor, HDRI & Cycles Raytracing ---

    fun selectShaderNode(nodeId: String) {
        _uiState.update { it.copy(shaderGraph = it.shaderGraph.copy(selectedNodeId = nodeId)) }
    }

    fun moveShaderNode(nodeId: String, dx: Float, dy: Float) {
        _uiState.update { st ->
            val nodes = st.shaderGraph.nodes.map { n ->
                if (n.id == nodeId) n.copy(posX = (n.posX + dx).coerceIn(10f, 900f), posY = (n.posY + dy).coerceIn(10f, 520f))
                else n
            }
            st.copy(shaderGraph = st.shaderGraph.copy(nodes = nodes))
        }
    }

    fun updateSelectedShaderNode(transform: (ShaderNode) -> ShaderNode) {
        _uiState.update { st ->
            val selId = st.shaderGraph.selectedNodeId ?: return@update st
            val nodes = st.shaderGraph.nodes.map { if (it.id == selId) transform(it) else it }
            st.copy(shaderGraph = st.shaderGraph.copy(nodes = nodes))
        }
    }

    fun addShaderNode(type: ShaderNodeType) {
        val st = _uiState.value
        val newId = "node_${System.nanoTime()}"
        val newNode = ShaderNode(
            id = newId,
            type = type,
            posX = 120f + (st.shaderGraph.nodes.size % 4) * 45f,
            posY = 80f + (st.shaderGraph.nodes.size % 3) * 75f
        )
        // Auto-wire to Mix or BSDF for instant visual effect
        val bsdf = st.shaderGraph.nodes.firstOrNull { it.type == ShaderNodeType.PRINCIPLED_BSDF }
        val newLinks = st.shaderGraph.links.toMutableList()
        if (bsdf != null && type in listOf(ShaderNodeType.CHECKER_TEXTURE, ShaderNodeType.VORONOI, ShaderNodeType.PROCEDURAL_NOISE, ShaderNodeType.TEXTURE_IMAGE)) {
            newLinks.removeAll { it.toNodeId == bsdf.id && it.toSocket == "Base Color" }
            newLinks.add(ShaderLink("lnk_${System.nanoTime()}", newId, "Color", bsdf.id, "Base Color"))
        }
        _uiState.update {
            it.copy(
                shaderGraph = it.shaderGraph.copy(
                    nodes = it.shaderGraph.nodes + newNode,
                    links = newLinks,
                    selectedNodeId = newId
                ),
                statusMessage = "Added ${type.title} node"
            )
        }
    }

    fun setHdriPreset(preset: HdriPreset) = _uiState.update { it.copy(hdriPreset = preset) }
    fun setHdriRotation(deg: Float) = _uiState.update { it.copy(hdriRotationDeg = deg) }
    fun setHdriStrength(str: Float) = _uiState.update { it.copy(hdriStrength = str) }
    fun toggleHdriBg() = _uiState.update { it.copy(showHdriBg = !it.showHdriBg) }

    fun updateCyclesSettings(transform: (CyclesRenderSettings) -> CyclesRenderSettings) {
        _uiState.update { it.copy(cyclesSettings = transform(it.cyclesSettings)) }
    }

    fun startCyclesRender() {
        cyclesJob?.cancel()
        val st = _uiState.value
        _uiState.update { it.copy(isRenderingCycles = true, showCyclesOverlay = true, cyclesProgress = null) }
        cyclesJob = viewModelScope.launch(Dispatchers.Default) {
            CyclesRaytracer.renderProgressive(
                mesh = st.deformedMesh,
                cameraEye = st.camera.eye(),
                cameraTarget = st.camera.target,
                shaderGraph = st.shaderGraph,
                textureBuffer = textureBuffer,
                useTexturePaint = st.viewportShading == ViewportShading.TEXTURED || st.activeTab == StudioTab.UV_PAINT,
                hdriPreset = st.hdriPreset,
                hdriRotationDeg = st.hdriRotationDeg,
                hdriStrength = st.hdriStrength,
                showHdriBg = st.showHdriBg,
                settings = st.cyclesSettings
            ) { progress ->
                _uiState.update {
                    it.copy(
                        cyclesProgress = progress,
                        isRenderingCycles = !progress.completed
                    )
                }
            }
        }
    }

    fun cancelCyclesRender() {
        cyclesJob?.cancel()
        _uiState.update { it.copy(isRenderingCycles = false) }
    }

    fun closeCyclesOverlay() {
        cyclesJob?.cancel()
        _uiState.update { it.copy(isRenderingCycles = false, showCyclesOverlay = false) }
    }

    // --- Local Room Persistence ---

    fun setProjectsSheetOpen(open: Boolean) = _uiState.update { it.copy(showProjectsSheet = open) }
    fun setProjectTitle(title: String) = _uiState.update { it.copy(projectTitle = title) }

    fun saveCurrentProject() {
        val st = _uiState.value
        val snap = SceneSnapshot(
            mesh = st.baseMesh,
            armature = st.armature,
            tracks = st.tracks,
            shaderGraph = st.shaderGraph,
            hdriPreset = st.hdriPreset,
            hdriRotationDeg = st.hdriRotationDeg,
            hdriStrength = st.hdriStrength
        )
        viewModelScope.launch {
            val savedId = repository.saveScene(st.projectId, st.projectTitle.ifBlank { "Untitled 3D" }, snap)
            _uiState.update { it.copy(projectId = savedId, statusMessage = "Project saved locally") }
        }
    }

    fun loadProject(entity: SceneEntity) {
        viewModelScope.launch(Dispatchers.Default) {
            val snap = SceneSerializer.decode(entity.payloadJson)
            undoStack.clear()
            redoStack.clear()
            _uiState.update {
                it.copy(
                    projectId = entity.id,
                    projectTitle = entity.title,
                    baseMesh = snap.mesh,
                    armature = snap.armature,
                    tracks = snap.tracks,
                    shaderGraph = snap.shaderGraph,
                    hdriPreset = snap.hdriPreset,
                    hdriRotationDeg = snap.hdriRotationDeg,
                    hdriStrength = snap.hdriStrength,
                    canUndo = false,
                    canRedo = false,
                    showProjectsSheet = false,
                    statusMessage = "Loaded ${entity.title}"
                )
            }
            recomputeEvaluatedScene()
        }
    }

    fun deleteProject(id: Long) {
        viewModelScope.launch {
            repository.deleteScene(id)
            _uiState.update { st ->
                if (st.projectId == id) st.copy(projectId = null) else st
            }
        }
    }

    // --- Scene Evaluation ---

    private fun recomputeEvaluatedScene() {
        val st = _uiState.value
        val (poses, skinMats) = RiggingEngine.evaluateRig(st.armature)
        val deformed = RiggingEngine.deformMesh(st.baseMesh, st.armature, skinMats)
        val path = if (st.showMotionPath && st.armature.bones.isNotEmpty() && st.tracks.isNotEmpty()) {
            RiggingEngine.computeMotionPath(st.baseMesh, st.armature, st.tracks, 1, st.totalFrames, step = 3)
        } else emptyList()

        _uiState.update {
            it.copy(
                evaluatedBones = poses,
                deformedMesh = deformed,
                motionPathSamples = path
            )
        }
    }
}
