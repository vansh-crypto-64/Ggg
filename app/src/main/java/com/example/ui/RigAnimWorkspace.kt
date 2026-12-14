package com.example.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.example.engine.math.Vec3
import com.example.engine.mesh.MeshPrimitiveType
import com.example.engine.rigging.BoneConstraintType
import com.example.engine.rigging.RigControlMode
import com.example.engine.rigging.RiggingEngine
import com.example.ui.theme.*
import kotlin.math.roundToInt

@Composable
fun RigAnimWorkspace(
    state: StudioUiState,
    vm: StudioViewModel,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Sub-Tab Selector + Playback Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            RigSubTab.entries.forEach { sub ->
                StudioChip(
                    label = sub.label,
                    selected = state.rigSubTab == sub,
                    accent = CyanElectric,
                    onClick = { vm.selectRigSubTab(sub) }
                )
            }
            StudioChip(
                label = if (state.showMotionPath) "Motion Path: ON" else "Motion Path: OFF",
                selected = state.showMotionPath,
                accent = AmberGlow,
                onClick = { vm.toggleMotionPath() }
            )
        }

        // Persistent Compact Transport Bar (Play, Frame, Keyframe)
        Surface(
            color = StudioSurfaceElevated,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth().border(1.dp, StudioBorder, RoundedCornerShape(12.dp))
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                IconButton(
                    onClick = { vm.togglePlayback() },
                    modifier = Modifier.size(36.dp).testTag("anim_play_pause")
                ) {
                    Icon(
                        imageVector = if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = "Play/Pause Animation",
                        tint = if (state.isPlaying) AmberGlow else EmeraldAxis
                    )
                }
                Text(
                    text = "F${state.currentFrame}/${state.totalFrames}",
                    style = MaterialTheme.typography.labelSmall,
                    color = CyanElectric
                )
                Slider(
                    value = state.currentFrame.toFloat(),
                    onValueChange = { vm.setCurrentFrame(it.roundToInt()) },
                    valueRange = 1f..state.totalFrames.toFloat(),
                    modifier = Modifier.weight(1f)
                )
                FilledTonalButton(
                    onClick = { vm.insertKeyframeForSelection() },
                    contentPadding = PaddingValues(horizontal = 10.dp),
                    modifier = Modifier.height(32.dp).testTag("anim_insert_keyframe")
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Key", style = MaterialTheme.typography.labelLarge)
                }
            }
        }

        // Sub-Tab Content
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            when (state.rigSubTab) {
                RigSubTab.RIG_CONSTRAINTS -> RigAndConstraintsView(state, vm)
                RigSubTab.SHAPE_KEYS -> ShapeKeysView(state, vm)
                RigSubTab.DOPE_SHEET -> DopeSheetView(state, vm)
                RigSubTab.GRAPH_EDITOR -> GraphEditorView(state, vm)
            }
        }
    }
}

@Composable
private fun RigAndConstraintsView(state: StudioUiState, vm: StudioViewModel) {
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Auto-Rigging + Humanoid Preset + FK/IK Toggle
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Button(
                onClick = { vm.autoRig() },
                modifier = Modifier.weight(1f).testTag("rig_auto_rig")
            ) {
                Icon(Icons.Rounded.AccessibilityNew, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Auto-Rig Mesh", style = MaterialTheme.typography.labelLarge)
            }
            OutlinedButton(
                onClick = {
                    vm.loadPrimitive(MeshPrimitiveType.HUMANOID)
                    vm.autoRig()
                },
                modifier = Modifier.testTag("rig_load_humanoid")
            ) {
                Text("Humanoid + Rig", style = MaterialTheme.typography.labelLarge)
            }
        }

        if (state.armature.bones.isEmpty()) {
            Surface(
                color = StudioSurfaceElevated,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth().border(1.dp, StudioBorder, RoundedCornerShape(14.dp))
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(Icons.Rounded.AutoFixHigh, contentDescription = null, tint = AmberGlow, modifier = Modifier.size(28.dp))
                    Text("No Armature Attached", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                    Text(
                        "Tap Auto-Rig Mesh to automatically generate a hierarchical skeleton with Linear Blend Skinning weights and IK chains.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                }
            }
            return
        }

        // FK / IK Mode Switch
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Mode:", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
            RigControlMode.entries.forEach { mode ->
                StudioChip(
                    label = mode.label,
                    selected = state.armature.controlMode == mode,
                    accent = if (mode == RigControlMode.IK) CoralSeam else CyanElectric,
                    onClick = { vm.setRigControlMode(mode) }
                )
            }
        }

        if (state.armature.controlMode == RigControlMode.IK) {
            // IK Chain Selector & Target Coordinates
            SectionHeader("Inverse Kinematics Chains (Drag diamond in viewport)")
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                state.armature.ikChains.forEach { chain ->
                    StudioChip(
                        label = chain.name,
                        selected = chain.id == state.armature.activeIkChainId,
                        accent = CoralSeam,
                        onClick = { vm.selectIkChain(chain.id) }
                    )
                }
            }
            val activeChain = state.armature.ikChains.firstOrNull { it.id == state.armature.activeIkChainId }
            if (activeChain != null) {
                Surface(
                    color = StudioSurfaceElevated,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth().border(1.dp, StudioBorder, RoundedCornerShape(12.dp))
                ) {
                    Column(modifier = Modifier.padding(10.dp)) {
                        ParamSlider("IK Target X", activeChain.targetPos.x, -2f..2f) {
                            vm.setIkTarget(activeChain.id, Vec3(it, activeChain.targetPos.y, activeChain.targetPos.z))
                        }
                        ParamSlider("IK Target Y", activeChain.targetPos.y, -2f..2.5f) {
                            vm.setIkTarget(activeChain.id, Vec3(activeChain.targetPos.x, it, activeChain.targetPos.z))
                        }
                        ParamSlider("IK Target Z", activeChain.targetPos.z, -2f..2f) {
                            vm.setIkTarget(activeChain.id, Vec3(activeChain.targetPos.x, activeChain.targetPos.y, it))
                        }
                    }
                }
            }
        } else {
            // FK Bone List & Euler Rotation + Bone Constraints
            SectionHeader("Bones & Forward Kinematics")
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                state.armature.bones.forEach { bone ->
                    StudioChip(
                        label = bone.name,
                        selected = bone.id == state.armature.selectedBoneId,
                        accent = CyanElectric,
                        onClick = { vm.selectBone(bone.id) }
                    )
                }
            }

            val selBone = state.armature.bones.firstOrNull { it.id == state.armature.selectedBoneId }
            if (selBone != null) {
                Surface(
                    color = StudioSurfaceElevated,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth().border(1.dp, StudioBorder, RoundedCornerShape(12.dp))
                ) {
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Bone: ${selBone.name}", style = MaterialTheme.typography.titleSmall, color = CyanElectric)
                        ParamSlider("Rot X°", selBone.localRotDeg.x, -120f..120f) {
                            vm.rotateSelectedBone(Vec3(it, selBone.localRotDeg.y, selBone.localRotDeg.z))
                        }
                        ParamSlider("Rot Y°", selBone.localRotDeg.y, -120f..120f) {
                            vm.rotateSelectedBone(Vec3(selBone.localRotDeg.x, it, selBone.localRotDeg.z))
                        }
                        ParamSlider("Rot Z°", selBone.localRotDeg.z, -120f..120f) {
                            vm.rotateSelectedBone(Vec3(selBone.localRotDeg.x, selBone.localRotDeg.y, it))
                        }

                        HorizontalDivider(color = StudioBorder)
                        Text("Bone Constraints", style = MaterialTheme.typography.labelMedium, color = EmeraldAxis)
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            BoneConstraintType.entries.forEach { ct ->
                                OutlinedButton(
                                    onClick = { vm.addConstraintToSelectedBone(ct) },
                                    contentPadding = PaddingValues(horizontal = 10.dp),
                                    modifier = Modifier.height(32.dp)
                                ) {
                                    Text("+ ${ct.label}", style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                        selBone.constraints.forEach { c ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    "${c.type.label} (${(c.influence * 100).toInt()}%)",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextPrimary
                                )
                                IconButton(
                                    onClick = { vm.removeBoneConstraint(selBone.id, c.id) },
                                    modifier = Modifier.size(28.dp)
                                ) {
                                    Icon(Icons.Rounded.Close, contentDescription = "Remove Constraint", tint = CoralSeam, modifier = Modifier.size(16.dp))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ShapeKeysView(state: StudioUiState, vm: StudioViewModel) {
    var newName by remember { mutableStateOf("Smile / Taper") }
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = newName,
                onValueChange = { newName = it },
                label = { Text("Shape Key Name") },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
            Button(
                onClick = { if (newName.isNotBlank()) vm.addCustomShapeKey(newName.trim()) },
                modifier = Modifier.testTag("shapekey_add")
            ) {
                Text("+ Add")
            }
        }

        state.baseMesh.shapeKeys.forEach { sk ->
            Surface(
                color = StudioSurfaceElevated,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth().border(1.dp, StudioBorder, RoundedCornerShape(12.dp))
            ) {
                Column(modifier = Modifier.padding(10.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(sk.name, style = MaterialTheme.typography.titleSmall, color = VioletNode)
                        Text("${(sk.weight * 100).toInt()}%", style = MaterialTheme.typography.labelSmall, color = CyanElectric)
                    }
                    Slider(
                        value = sk.weight,
                        onValueChange = { vm.setShapeKeyWeight(sk.id, it) },
                        valueRange = 0f..1f
                    )
                }
            }
        }
    }
}

@Composable
private fun DopeSheetView(state: StudioUiState, vm: StudioViewModel) {
    if (state.tracks.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("No Keyframe Tracks Yet", style = MaterialTheme.typography.titleSmall, color = TextSecondary)
                Text("Select a bone or shape key and tap + Key, or tap Auto-Rig Mesh.", style = MaterialTheme.typography.bodySmall, color = TextMuted)
            }
        }
        return
    }

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        // Frame ruler
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 110.dp, end = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            listOf(1, 15, 30, 45, 60).forEach { f ->
                Text("F$f", style = MaterialTheme.typography.labelSmall, color = TextMuted)
            }
        }

        state.tracks.forEach { track ->
            val selected = track.id == state.selectedTrackId
            Surface(
                color = if (selected) StudioSurfaceHighest else StudioSurfaceElevated,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, if (selected) Color(track.colorHex) else StudioBorder, RoundedCornerShape(10.dp))
                    .clickable { vm.selectAnimationTrack(track.id) }
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = track.label,
                        style = MaterialTheme.typography.labelMedium,
                        color = TextPrimary,
                        maxLines = 1,
                        modifier = Modifier.width(102.dp)
                    )
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(26.dp)
                            .background(StudioVoid, RoundedCornerShape(6.dp))
                            .pointerInput(track.id) {
                                detectTapGestures { offset ->
                                    val f = ((offset.x / size.width.coerceAtLeast(1)) * (state.totalFrames - 1) + 1)
                                        .roundToInt()
                                        .coerceIn(1, state.totalFrames)
                                    vm.setCurrentFrame(f)
                                }
                            }
                    ) {
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val playX = ((state.currentFrame - 1) / (state.totalFrames - 1).coerceAtLeast(1).toFloat()) * size.width
                            drawLine(CyanElectric.copy(alpha = 0.7f), Offset(playX, 0f), Offset(playX, size.height), strokeWidth = 2f)

                            track.keyframes.forEach { k ->
                                val kx = ((k.frame - 1) / (state.totalFrames - 1).coerceAtLeast(1).toFloat()) * size.width
                                val cy = size.height * 0.5f
                                val r = 7f
                                val diamond = Path().apply {
                                    moveTo(kx, cy - r); lineTo(kx + r, cy); lineTo(kx, cy + r); lineTo(kx - r, cy); close()
                                }
                                drawPath(diamond, Color(track.colorHex))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun GraphEditorView(state: StudioUiState, vm: StudioViewModel) {
    val activeTrack = state.tracks.firstOrNull { it.id == state.selectedTrackId } ?: state.tracks.firstOrNull()
    if (activeTrack == null) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("Insert keyframes or Auto-Rig to edit F-Curves.", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
        }
        return
    }

    var canvasSize by remember { mutableStateOf(IntSize(1, 1)) }
    var draggingFrame by remember { mutableStateOf<Int?>(null) }

    Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            state.tracks.forEach { tr ->
                StudioChip(
                    label = tr.label,
                    selected = tr.id == activeTrack.id,
                    accent = Color(tr.colorHex),
                    onClick = { vm.selectAnimationTrack(tr.id) }
                )
            }
            val interp = activeTrack.keyframes.firstOrNull()?.interpolation?.label ?: "Bezier"
            OutlinedButton(
                onClick = { vm.cycleTrackInterpolation(activeTrack.id) },
                contentPadding = PaddingValues(horizontal = 10.dp),
                modifier = Modifier.height(30.dp)
            ) {
                Text("Curve: $interp", style = MaterialTheme.typography.labelSmall)
            }
        }

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(StudioVoid)
                .border(1.dp, StudioBorder, RoundedCornerShape(12.dp))
                .onSizeChanged { canvasSize = it }
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(activeTrack.id, activeTrack.keyframes) {
                        detectDragGestures(
                            onDragStart = { start ->
                                val w = canvasSize.width.toFloat().coerceAtLeast(1f)
                                val h = canvasSize.height.toFloat().coerceAtLeast(1f)
                                val isShape = activeTrack.channel == "weight"
                                val minVal = if (isShape) 0f else -90f
                                val maxVal = if (isShape) 1f else 90f
                                draggingFrame = activeTrack.keyframes.minByOrNull { k ->
                                    val kx = ((k.frame - 1) / (state.totalFrames - 1).toFloat()) * w
                                    val ky = h - ((k.value - minVal) / (maxVal - minVal)) * h
                                    Offset(kx, ky).minus(start).getDistance()
                                }?.frame
                            },
                            onDrag = { change, _ ->
                                val df = draggingFrame ?: return@detectDragGestures
                                val h = canvasSize.height.toFloat().coerceAtLeast(1f)
                                val isShape = activeTrack.channel == "weight"
                                val minVal = if (isShape) 0f else -90f
                                val maxVal = if (isShape) 1f else 90f
                                val normY = (1f - (change.position.y / h)).coerceIn(0f, 1f)
                                val newVal = minVal + normY * (maxVal - minVal)
                                vm.updateKeyframeValue(activeTrack.id, df, newVal)
                            },
                            onDragEnd = { draggingFrame = null }
                        )
                    }
            ) {
                val w = size.width
                val h = size.height
                val isShape = activeTrack.channel == "weight"
                val minVal = if (isShape) 0f else -90f
                val maxVal = if (isShape) 1f else 90f

                // Grid lines
                for (i in 1..3) {
                    val y = h * (i / 4f)
                    drawLine(StudioBorder.copy(alpha = 0.45f), Offset(0f, y), Offset(w, y), strokeWidth = 1f)
                }
                val zeroY = h - ((0f - minVal) / (maxVal - minVal)) * h
                drawLine(TextMuted.copy(alpha = 0.5f), Offset(0f, zeroY), Offset(w, zeroY), strokeWidth = 1.5f)

                // Playhead
                val playX = ((state.currentFrame - 1) / (state.totalFrames - 1).toFloat()) * w
                drawLine(CyanElectric.copy(alpha = 0.6f), Offset(playX, 0f), Offset(playX, h), strokeWidth = 2f)

                // Sample continuous curve across all frames
                val curvePath = Path()
                for (px in 0..80) {
                    val f = 1f + (px / 80f) * (state.totalFrames - 1)
                    val sampled = RiggingEngine.sampleTrack(activeTrack, f) ?: 0f
                    val x = (px / 80f) * w
                    val y = h - ((sampled - minVal) / (maxVal - minVal)).coerceIn(0f, 1f) * h
                    if (px == 0) curvePath.moveTo(x, y) else curvePath.lineTo(x, y)
                }
                drawPath(curvePath, Color(activeTrack.colorHex), style = Stroke(width = 3.5f, cap = StrokeCap.Round))

                // Keyframe handles
                activeTrack.keyframes.forEach { k ->
                    val kx = ((k.frame - 1) / (state.totalFrames - 1).toFloat()) * w
                    val ky = h - ((k.value - minVal) / (maxVal - minVal)).coerceIn(0f, 1f) * h
                    drawCircle(StudioVoid, radius = 8f, center = Offset(kx, ky))
                    drawCircle(AmberGlow, radius = 6f, center = Offset(kx, ky))
                }
            }
        }
    }
}
