package com.example.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.GridOn
import androidx.compose.material.icons.rounded.PanTool
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.example.engine.math.Mat4
import com.example.engine.math.Vec2
import com.example.engine.math.Vec3
import com.example.engine.mesh.EdgeKey
import com.example.engine.mesh.MeshPrimitives
import com.example.engine.mesh.SelectionMode
import com.example.engine.mesh.ViewportShading
import com.example.engine.rendering.ShaderEvaluator
import com.example.engine.rendering.TextureBuffer
import com.example.engine.rigging.RigControlMode
import com.example.ui.theme.*
import kotlin.math.*

private data class ProjectedTri(
    val p0: Offset,
    val p1: Offset,
    val p2: Offset,
    val depth: Float,
    val color: Color,
    val isSelected: Boolean,
    val faceIdx: Int
)

@Composable
fun Viewport3D(
    state: StudioUiState,
    textureBuffer: TextureBuffer,
    onOrbit: (Float, Float) -> Unit,
    onPan: (Float, Float) -> Unit,
    onZoom: (Float) -> Unit,
    onTap: (Vec2, Float, Float) -> Unit,
    onDragStart: (Vec2, Float, Float) -> Unit,
    onDragStep: (Vec2, Vec2, Float, Float) -> Unit,
    onSetShading: (ViewportShading) -> Unit,
    onToggleWire: () -> Unit,
    onToggleSculptOrbit: () -> Unit,
    onCameraPreset: (Float, Float) -> Unit,
    modifier: Modifier = Modifier
) {
    var viewportSize by remember { mutableStateOf(IntSize(1, 1)) }
    // Touch-readiness reference to trigger redraw when texture changes
    val texVer = state.textureVersion

    Box(
        modifier = modifier
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        Color(state.hdriPreset.skyColorHex).copy(alpha = if (state.showHdriBg) 0.42f else 0.14f),
                        StudioVoid,
                        Color(state.hdriPreset.groundColorHex).copy(alpha = if (state.showHdriBg) 0.35f else 0.12f)
                    )
                )
            )
            .onSizeChanged { viewportSize = it }
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .testTag("viewport_3d_canvas")
                .pointerInput(
                    state.activeTab,
                    state.sculptOrbitMode,
                    state.uvSubTab,
                    state.paint3DEnabled,
                    state.armature.controlMode,
                    state.armature.activeIkChainId
                ) {
                    detectTapGestures { offset ->
                        onTap(
                            Vec2(offset.x, offset.y),
                            viewportSize.width.toFloat(),
                            viewportSize.height.toFloat()
                        )
                    }
                }
                .pointerInput(
                    state.activeTab,
                    state.sculptOrbitMode,
                    state.uvSubTab,
                    state.paint3DEnabled,
                    state.armature.controlMode,
                    state.armature.activeIkChainId
                ) {
                    awaitPointerEventScope {
                        var wasMultiTouch = false
                        var prevCentroid = Offset.Zero
                        var prevSpan = 0f
                        var isDraggingSingle = false

                        while (true) {
                            val event = awaitPointerEvent()
                            val pressed = event.changes.filter { it.pressed }
                            if (pressed.isEmpty()) {
                                wasMultiTouch = false
                                isDraggingSingle = false
                                continue
                            }

                            if (pressed.size >= 2) {
                                isDraggingSingle = false
                                val p0 = pressed[0].position
                                val p1 = pressed[1].position
                                val centroid = (p0 + p1) * 0.5f
                                val span = (p0 - p1).getDistance().coerceAtLeast(10f)
                                if (wasMultiTouch) {
                                    val panDelta = centroid - prevCentroid
                                    onPan(panDelta.x, panDelta.y)
                                    val zoomFactor = span / prevSpan.coerceAtLeast(10f)
                                    if (abs(zoomFactor - 1f) > 0.005f) {
                                        onZoom(zoomFactor)
                                    }
                                }
                                wasMultiTouch = true
                                prevCentroid = centroid
                                prevSpan = span
                                pressed.forEach { it.consume() }
                            } else {
                                if (wasMultiTouch) {
                                    wasMultiTouch = false
                                    continue
                                }
                                val ch = pressed.first()
                                val pos = ch.position
                                val prev = ch.previousPosition
                                val delta = pos - prev
                                if (event.type == PointerEventType.Press || !isDraggingSingle) {
                                    isDraggingSingle = true
                                    onDragStart(
                                        Vec2(pos.x, pos.y),
                                        viewportSize.width.toFloat(),
                                        viewportSize.height.toFloat()
                                    )
                                } else if (delta.getDistance() > 0.3f) {
                                    onDragStep(
                                        Vec2(pos.x, pos.y),
                                        Vec2(delta.x, delta.y),
                                        viewportSize.width.toFloat(),
                                        viewportSize.height.toFloat()
                                    )
                                    ch.consume()
                                }
                            }
                        }
                    }
                }
        ) {
            // Read texVer so Canvas redraws on texture paint
            if (texVer < 0) return@Canvas

            val w = size.width
            val h = size.height
            if (w <= 2f || h <= 2f) return@Canvas

            val eye = state.camera.eye()
            val forward = (state.camera.target - eye).normalized()
            var right = forward.cross(Vec3.UP).normalized()
            if (right.lengthSquared() < 1e-4f) right = Vec3.RIGHT
            val up = right.cross(forward).normalized()
            val viewMat = Mat4.lookAt(eye, state.camera.target, up)
            val fovTan = tan(Math.toRadians(22.5)).toFloat()
            val aspect = w / h

            fun project(p: Vec3): Pair<Offset, Float>? {
                val vp = viewMat.transformPoint(p)
                val depth = -vp.z
                if (depth <= 0.1f) return null
                val ndcX = vp.x / (depth * fovTan * aspect)
                val ndcY = vp.y / (depth * fovTan)
                return Offset((ndcX * 0.5f + 0.5f) * w, (0.5f - ndcY * 0.5f) * h) to depth
            }

            // 1. Draw Floor Grid & XYZ Origin Axes
            drawGridFloor(::project)

            // 2. Project & Rasterize Deformed Mesh
            val mesh = state.deformedMesh
            val projectedVerts = Array<Pair<Offset, Float>?>(mesh.vertices.size) { idx ->
                project(mesh.vertices[idx].pos)
            }

            val keyLight = when (state.hdriPreset) {
                com.example.engine.rendering.HdriPreset.SUNSET_GOLDEN -> Vec3(0.65f, 0.35f, 0.72f).normalized()
                com.example.engine.rendering.HdriPreset.CYBERPUNK_NEON -> Vec3(-0.7f, 0.5f, 0.6f).normalized()
                else -> Vec3(0.55f, 0.8f, 0.45f).normalized()
            }
            val hdriTint = Color(state.hdriPreset.sunColorHex)
            val triList = ArrayList<ProjectedTri>(mesh.triangleCount())

            mesh.faces.forEachIndexed { fIdx, face ->
                val isFaceSelected = fIdx in mesh.selectedFaces
                val faceTris = face.triangles()
                val uvTris = face.triangleUvIndices()
                for (ti in faceTris.indices) {
                    val (i0, i1, i2) = faceTris[ti]
                    val (u0i, u1i, u2i) = uvTris[ti]
                    val p0 = projectedVerts[i0] ?: continue
                    val p1 = projectedVerts[i1] ?: continue
                    val p2 = projectedVerts[i2] ?: continue

                    // Screen-space winding check for backface culling
                    val cross2D = (p1.first.x - p0.first.x) * (p2.first.y - p0.first.y) -
                        (p1.first.y - p0.first.y) * (p2.first.x - p0.first.x)
                    if (cross2D > 0f) continue // back-facing in screen Y-down coords

                    val v0 = mesh.vertices[i0]
                    val v1 = mesh.vertices[i1]
                    val v2 = mesh.vertices[i2]
                    val normal = (v1.pos - v0.pos).cross(v2.pos - v0.pos).normalized()
                    val centerPos = (v0.pos + v1.pos + v2.pos) / 3f
                    val viewDir = (eye - centerPos).normalized()

                    val ndotl = max(0f, normal.dot(keyLight))
                    val halfVec = (keyLight + viewDir).normalized()
                    val spec = max(0f, normal.dot(halfVec)).pow(24f)

                    val baseRgb = when {
                        state.viewportShading == ViewportShading.MATCAP || state.activeTab == StudioTab.SCULPT -> {
                            // Rich clay ZBrush-style terracotta/cool-gray matcap
                            val matCapN = normal.dot(viewDir).coerceIn(0f, 1f)
                            val rim = (1f - matCapN).pow(2.5f) * 0.25f
                            Vec3(0.68f, 0.42f, 0.34f) * (0.35f + 0.65f * ndotl) + Vec3(0.95f, 0.78f, 0.7f) * (spec * 0.45f + rim)
                        }
                        state.viewportShading == ViewportShading.TEXTURED -> {
                            val uv0 = face.uvs?.getOrNull(u0i) ?: v0.uv
                            val uv1 = face.uvs?.getOrNull(u1i) ?: v1.uv
                            val uv2 = face.uvs?.getOrNull(u2i) ?: v2.uv
                            val midUv = (uv0 + uv1 + uv2) / 3f
                            val texCol = textureBuffer.sampleRgb(midUv.x, midUv.y)
                            texCol * (0.38f + 0.62f * ndotl) + Vec3(0.9f, 0.95f, 1f) * (spec * 0.25f)
                        }
                        else -> {
                            val surf = ShaderEvaluator.evaluate(
                                graph = state.shaderGraph,
                                u = (v0.uv.x + v1.uv.x + v2.uv.x) / 3f,
                                v = (v0.uv.y + v1.uv.y + v2.uv.y) / 3f,
                                worldPos = centerPos,
                                normal = normal,
                                textureBuffer = textureBuffer,
                                useTexturePaint = false
                            )
                            val tintVec = Vec3(hdriTint.red, hdriTint.green, hdriTint.blue)
                            surf.baseColor * (0.32f + 0.68f * ndotl * state.hdriStrength.coerceIn(0.4f, 1.8f)) +
                                tintVec * (spec * (0.5f - surf.roughness * 0.35f).coerceAtLeast(0.05f)) +
                                surf.emission
                        }
                    }

                    val r = baseRgb.x.coerceIn(0f, 1f)
                    val g = baseRgb.y.coerceIn(0f, 1f)
                    val b = baseRgb.z.coerceIn(0f, 1f)
                    val finalCol = if (isFaceSelected) {
                        Color(
                            red = (r * 0.55f + 0.45f).coerceIn(0f, 1f),
                            green = (g * 0.55f + 0.28f).coerceIn(0f, 1f),
                            blue = (b * 0.45f).coerceIn(0f, 1f)
                        )
                    } else Color(r, g, b)

                    val avgDepth = (p0.second + p1.second + p2.second) / 3f
                    triList.add(ProjectedTri(p0.first, p1.first, p2.first, avgDepth, finalCol, isFaceSelected, fIdx))
                }
            }

            triList.sortByDescending { it.depth }

            val drawSolid = state.viewportShading != ViewportShading.WIREFRAME
            if (drawSolid) {
                for (tri in triList) {
                    val path = Path().apply {
                        moveTo(tri.p0.x, tri.p0.y)
                        lineTo(tri.p1.x, tri.p1.y)
                        lineTo(tri.p2.x, tri.p2.y)
                        close()
                    }
                    drawPath(path, tri.color, style = Fill)
                    if (tri.isSelected) {
                        drawPath(path, AmberGlow.copy(alpha = 0.5f), style = Stroke(width = 1.5f))
                    }
                }
            }

            // 3. Draw Wireframe, Creases, Seams, and Selected Edges/Vertices
            if (state.showWireOverlay || state.viewportShading == ViewportShading.WIREFRAME ||
                state.activeTab == StudioTab.MODEL || state.activeTab == StudioTab.UV_PAINT
            ) {
                val drawnEdges = HashSet<EdgeKey>()
                for (face in mesh.faces) {
                    for (edge in face.edges()) {
                        if (!drawnEdges.add(edge)) continue
                        val s0 = projectedVerts[edge.a]?.first ?: continue
                        val s1 = projectedVerts[edge.b]?.first ?: continue
                        val isSelEdge = edge in mesh.selectedEdges
                        val isSeam = edge in mesh.seams
                        val crease = mesh.edgeCreases[edge] ?: 0f

                        when {
                            isSelEdge -> drawLine(CyanElectric, s0, s1, strokeWidth = 4.2f, cap = StrokeCap.Round)
                            isSeam && state.activeTab == StudioTab.UV_PAINT ->
                                drawLine(CoralSeam, s0, s1, strokeWidth = 3.8f, cap = StrokeCap.Round)
                            crease > 0.1f ->
                                drawLine(VioletNode, s0, s1, strokeWidth = 2.6f + crease * 2f, cap = StrokeCap.Round)
                            else -> drawLine(
                                if (state.viewportShading == ViewportShading.WIREFRAME) CyanElectric.copy(alpha = 0.72f)
                                else Color.Black.copy(alpha = 0.35f),
                                s0, s1,
                                strokeWidth = if (state.viewportShading == ViewportShading.WIREFRAME) 2f else 1.15f
                            )
                        }
                    }
                }
            }

            if (state.activeTab == StudioTab.MODEL && state.selectionMode == SelectionMode.VERTEX) {
                projectedVerts.forEachIndexed { idx, pair ->
                    val pt = pair?.first ?: return@forEachIndexed
                    val selected = idx in mesh.selectedVertices
                    drawCircle(
                        color = if (selected) AmberGlow else CyanElectric.copy(alpha = 0.7f),
                        radius = if (selected) 7f else 3.8f,
                        center = pt
                    )
                }
            }

            // 4. Boolean Operand Wireframe Cage Preview
            if (state.showBooleanGizmo && state.activeTab == StudioTab.MODEL) {
                val opMesh = MeshPrimitives.create(state.booleanOperandType)
                for (face in opMesh.faces) {
                    for (edge in face.edges()) {
                        val pA = opMesh.vertices[edge.a].pos * state.booleanScale + state.booleanOffset
                        val pB = opMesh.vertices[edge.b].pos * state.booleanScale + state.booleanOffset
                        val s0 = project(pA)?.first ?: continue
                        val s1 = project(pB)?.first ?: continue
                        drawLine(AmberGlow.copy(alpha = 0.85f), s0, s1, strokeWidth = 2.2f)
                    }
                }
            }

            // 5. 3D Motion Path Trajectory Overlay
            if (state.showMotionPath && state.motionPathSamples.size >= 2) {
                var prevScreen: Offset? = null
                for (sample in state.motionPathSamples) {
                    val sp = project(sample.position)?.first
                    if (sp != null && prevScreen != null) {
                        drawLine(AmberGlow.copy(alpha = 0.8f), prevScreen, sp, strokeWidth = 2.5f)
                    }
                    if (sp != null) {
                        drawCircle(
                            color = if (sample.isKeyframe) AmberGlow else CyanElectric,
                            radius = if (sample.isKeyframe) 5.5f else 2.8f,
                            center = sp
                        )
                    }
                    prevScreen = sp
                }
            }

            // 6. Rigging Armature & IK Targets Overlay
            if (state.evaluatedBones.isNotEmpty() &&
                (state.activeTab == StudioTab.RIG_ANIM || state.activeTab == StudioTab.MODEL)
            ) {
                for (pose in state.evaluatedBones) {
                    val sHead = project(pose.worldHead)?.first ?: continue
                    val sTail = project(pose.worldTail)?.first ?: continue
                    val isSel = pose.bone.id == state.armature.selectedBoneId
                    val hasConstraint = pose.bone.constraints.isNotEmpty()
                    val boneColor = when {
                        isSel -> CyanElectric
                        hasConstraint -> EmeraldAxis
                        else -> AmberGlow
                    }
                    // Tapered octahedral bone outline
                    val dir = sTail - sHead
                    val len = dir.getDistance().coerceAtLeast(1f)
                    val perp = Offset(-dir.y / len, dir.x / len) * (len * 0.11f).coerceIn(5f, 14f)
                    val mid = sHead + dir * 0.25f
                    val bonePath = Path().apply {
                        moveTo(sHead.x, sHead.y)
                        lineTo(mid.x + perp.x, mid.y + perp.y)
                        lineTo(sTail.x, sTail.y)
                        lineTo(mid.x - perp.x, mid.y - perp.y)
                        close()
                    }
                    drawPath(bonePath, boneColor.copy(alpha = if (isSel) 0.42f else 0.22f), style = Fill)
                    drawPath(bonePath, boneColor, style = Stroke(width = if (isSel) 3.2f else 2f))
                    drawCircle(boneColor, radius = if (isSel) 7f else 5f, center = sHead)
                    drawCircle(Color.White, radius = 2.5f, center = sTail)
                }

                // Draw active IK target handle
                if (state.armature.controlMode == RigControlMode.IK) {
                    state.armature.ikChains.filter { it.enabled }.forEach { chain ->
                        val sp = project(chain.targetPos)?.first ?: return@forEach
                        val r = 14f
                        val diamond = Path().apply {
                            moveTo(sp.x, sp.y - r)
                            lineTo(sp.x + r, sp.y)
                            lineTo(sp.x, sp.y + r)
                            lineTo(sp.x - r, sp.y)
                            close()
                        }
                        drawPath(diamond, CoralSeam.copy(alpha = 0.35f), style = Fill)
                        drawPath(diamond, CoralSeam, style = Stroke(width = 3f))
                    }
                }
            }

            // 7. Top-Right XYZ Orientation Axis Gizmo
            drawAxisGizmo(Offset(w - 56f, 56f), right, up, forward)
        }

        // Top-Left Telemetry & Shading Mode Pills
        Column(
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Surface(
                color = StudioSurface.copy(alpha = 0.85f),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.border(1.dp, StudioBorder, RoundedCornerShape(10.dp))
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = state.deformedMesh.name,
                        style = MaterialTheme.typography.labelLarge,
                        color = CyanElectric
                    )
                    Text(
                        text = "V:${state.deformedMesh.vertices.size}  F:${state.deformedMesh.faces.size}  T:${state.deformedMesh.triangleCount()}",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary
                    )
                    if (state.armature.bones.isNotEmpty()) {
                        Text(
                            text = "B:${state.armature.bones.size}",
                            style = MaterialTheme.typography.labelSmall,
                            color = AmberGlow
                        )
                    }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                ViewportShading.entries.forEach { mode ->
                    val active = state.viewportShading == mode
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (active) CyanMuted else StudioSurface.copy(alpha = 0.82f))
                            .border(1.dp, if (active) CyanElectric else StudioBorder, RoundedCornerShape(8.dp))
                            .clickable { onSetShading(mode) }
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = mode.name.lowercase().replaceFirstChar { it.uppercase() },
                            style = MaterialTheme.typography.labelSmall,
                            color = if (active) TextPrimary else TextSecondary
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (state.showWireOverlay) VioletMuted else StudioSurface.copy(alpha = 0.82f))
                        .border(1.dp, if (state.showWireOverlay) VioletNode else StudioBorder, RoundedCornerShape(8.dp))
                        .clickable { onToggleWire() }
                        .padding(horizontal = 6.dp, vertical = 4.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.GridOn,
                        contentDescription = "Toggle Wireframe Overlay",
                        tint = if (state.showWireOverlay) TextPrimary else TextSecondary,
                        modifier = Modifier.size(14.dp)
                    )
                }
            }
        }

        // Bottom-Right Quick Camera Presets + Sculpt Orbit Toggle
        Row(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(10.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (state.activeTab == StudioTab.SCULPT) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (state.sculptOrbitMode) AmberMuted else StudioSurface.copy(alpha = 0.86f))
                        .border(1.dp, if (state.sculptOrbitMode) AmberGlow else StudioBorder, RoundedCornerShape(8.dp))
                        .clickable { onToggleSculptOrbit() }
                        .padding(horizontal = 8.dp, vertical = 5.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Icon(
                            imageVector = Icons.Rounded.PanTool,
                            contentDescription = "Orbit vs Sculpt Mode",
                            tint = if (state.sculptOrbitMode) AmberGlow else TextSecondary,
                            modifier = Modifier.size(13.dp)
                        )
                        Text(
                            text = if (state.sculptOrbitMode) "Orbit" else "Brush",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextPrimary
                        )
                    }
                }
            }
            listOf(
                Triple("Front", 0f, 0f),
                Triple("Side", 90f, 0f),
                Triple("Top", 0f, 82f),
            ).forEach { (label, yaw, pitch) ->
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(StudioSurface.copy(alpha = 0.82f))
                        .border(1.dp, StudioBorder, RoundedCornerShape(8.dp))
                        .clickable { onCameraPreset(yaw, pitch) }
                        .padding(horizontal = 8.dp, vertical = 5.dp)
                ) {
                    Text(label, style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                }
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(StudioSurface.copy(alpha = 0.82f))
                    .border(1.dp, StudioBorder, RoundedCornerShape(8.dp))
                    .clickable { onCameraPreset(36f, 24f) }
                    .padding(5.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Refresh,
                    contentDescription = "Reset Camera",
                    tint = CyanElectric,
                    modifier = Modifier.size(14.dp)
                )
            }
        }
    }
}

private fun DrawScope.drawGridFloor(project: (Vec3) -> Pair<Offset, Float>?) {
    val gridY = -1.18f
    val extent = 4
    for (i in -extent..extent) {
        val f = i.toFloat()
        val pX0 = project(Vec3(-extent.toFloat(), gridY, f))?.first
        val pX1 = project(Vec3(extent.toFloat(), gridY, f))?.first
        if (pX0 != null && pX1 != null) {
            drawLine(
                color = if (i == 0) AxisRed.copy(alpha = 0.65f) else StudioBorder.copy(alpha = 0.45f),
                start = pX0,
                end = pX1,
                strokeWidth = if (i == 0) 2.2f else 1f
            )
        }
        val pZ0 = project(Vec3(f, gridY, -extent.toFloat()))?.first
        val pZ1 = project(Vec3(f, gridY, extent.toFloat()))?.first
        if (pZ0 != null && pZ1 != null) {
            drawLine(
                color = if (i == 0) AxisBlue.copy(alpha = 0.65f) else StudioBorder.copy(alpha = 0.45f),
                start = pZ0,
                end = pZ1,
                strokeWidth = if (i == 0) 2.2f else 1f
            )
        }
    }
}

private fun DrawScope.drawAxisGizmo(center: Offset, right: Vec3, up: Vec3, forward: Vec3) {
    drawCircle(StudioSurface.copy(alpha = 0.72f), radius = 26f, center = center)
    drawCircle(StudioBorder, radius = 26f, center = center, style = Stroke(1.5f))

    fun axisEnd(axis: Vec3): Offset {
        val sx = axis.dot(right)
        val sy = -axis.dot(up)
        return center + Offset(sx * 19f, sy * 19f)
    }

    drawLine(AxisRed, center, axisEnd(Vec3.RIGHT), strokeWidth = 3f, cap = StrokeCap.Round)
    drawLine(EmeraldAxis, center, axisEnd(Vec3.UP), strokeWidth = 3f, cap = StrokeCap.Round)
    drawLine(AxisBlue, center, axisEnd(Vec3.FORWARD), strokeWidth = 3f, cap = StrokeCap.Round)
}
