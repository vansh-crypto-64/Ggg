package com.example.ui

import android.graphics.Color as AndroidColor
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.engine.rendering.HdriPreset
import com.example.engine.rendering.ShaderNodeType
import com.example.ui.theme.*

@Composable
fun ShaderAndRenderWorkspace(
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
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            RenderSubTab.entries.forEach { sub ->
                StudioChip(
                    label = sub.label,
                    selected = state.renderSubTab == sub,
                    accent = VioletNode,
                    onClick = { vm.selectRenderSubTab(sub) }
                )
            }
            Spacer(Modifier.weight(1f))
            Button(
                onClick = { vm.startCyclesRender() },
                colors = ButtonDefaults.buttonColors(containerColor = AmberGlow, contentColor = StudioVoid),
                contentPadding = PaddingValues(horizontal = 12.dp),
                modifier = Modifier.height(34.dp).testTag("cycles_quick_render")
            ) {
                Icon(Icons.Rounded.Camera, contentDescription = null, modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(4.dp))
                Text("Raytrace", style = MaterialTheme.typography.labelLarge)
            }
        }

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            when (state.renderSubTab) {
                RenderSubTab.NODES -> NodeShaderEditorView(state, vm)
                RenderSubTab.HDRI -> HdriEnvironmentView(state, vm)
                RenderSubTab.CYCLES -> CyclesSettingsView(state, vm)
            }
        }
    }
}

@Composable
private fun NodeShaderEditorView(state: StudioUiState, vm: StudioViewModel) {
    val graph = state.shaderGraph
    val selectedNode = graph.nodes.firstOrNull { it.id == graph.selectedNodeId }
    val textMeasurer = rememberTextMeasurer()
    val titleStyle = MaterialTheme.typography.labelSmall.copy(color = TextPrimary)

    Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // Add procedural / shader nodes bar
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            listOf(
                ShaderNodeType.PROCEDURAL_NOISE,
                ShaderNodeType.CHECKER_TEXTURE,
                ShaderNodeType.VORONOI,
                ShaderNodeType.TEXTURE_IMAGE,
                ShaderNodeType.COLOR_RAMP,
                ShaderNodeType.BUMP_MAP
            ).forEach { nt ->
                OutlinedButton(
                    onClick = { vm.addShaderNode(nt) },
                    contentPadding = PaddingValues(horizontal = 10.dp),
                    modifier = Modifier.height(30.dp)
                ) {
                    Text("+ ${nt.title}", style = MaterialTheme.typography.labelSmall)
                }
            }
        }

        // Interactive Draggable Node Canvas
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(StudioVoid)
                .border(1.dp, StudioBorder, RoundedCornerShape(12.dp))
        ) {
            var draggedNodeId by remember { mutableStateOf<String?>(null) }
            val nodeW = 152f
            val nodeH = 74f

            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(graph.nodes) {
                        detectTapGestures { tap ->
                            val hit = graph.nodes.lastOrNull { n ->
                                tap.x in n.posX..(n.posX + nodeW) && tap.y in n.posY..(n.posY + nodeH)
                            }
                            if (hit != null) vm.selectShaderNode(hit.id)
                        }
                    }
                    .pointerInput(graph.nodes) {
                        detectDragGestures(
                            onDragStart = { start ->
                                val hit = graph.nodes.lastOrNull { n ->
                                    start.x in n.posX..(n.posX + nodeW) && start.y in n.posY..(n.posY + nodeH)
                                }
                                draggedNodeId = hit?.id
                                if (hit != null) vm.selectShaderNode(hit.id)
                            },
                            onDrag = { change, dragAmount ->
                                val id = draggedNodeId ?: return@detectDragGestures
                                change.consume()
                                vm.moveShaderNode(id, dragAmount.x, dragAmount.y)
                            },
                            onDragEnd = { draggedNodeId = null }
                        )
                    }
            ) {
                // Draw grid dots
                val step = 40f
                var gx = step
                while (gx < size.width) {
                    var gy = step
                    while (gy < size.height) {
                        drawCircle(StudioBorder.copy(alpha = 0.45f), radius = 1.5f, center = Offset(gx, gy))
                        gy += step
                    }
                    gx += step
                }

                val nodeMap = graph.nodes.associateBy { it.id }

                // Draw Bezier noodles
                graph.links.forEach { link ->
                    val from = nodeMap[link.fromNodeId] ?: return@forEach
                    val to = nodeMap[link.toNodeId] ?: return@forEach
                    val p0 = Offset(from.posX + nodeW, from.posY + nodeH * 0.55f)
                    val p1 = Offset(to.posX, to.posY + nodeH * 0.55f)
                    val dx = kotlin.math.abs(p1.x - p0.x) * 0.5f + 30f
                    val path = Path().apply {
                        moveTo(p0.x, p0.y)
                        cubicTo(p0.x + dx, p0.y, p1.x - dx, p1.y, p1.x, p1.y)
                    }
                    drawPath(path, Color(from.type.accentHex).copy(alpha = 0.85f), style = Stroke(width = 3f))
                }

                // Draw Nodes
                graph.nodes.forEach { node ->
                    val isSel = node.id == graph.selectedNodeId
                    val tl = Offset(node.posX, node.posY)
                    drawRoundRect(
                        color = StudioSurfaceElevated,
                        topLeft = tl,
                        size = Size(nodeW, nodeH),
                        cornerRadius = CornerRadius(14f, 14f)
                    )
                    // Header accent bar
                    drawRoundRect(
                        color = Color(node.type.accentHex).copy(alpha = 0.85f),
                        topLeft = tl,
                        size = Size(nodeW, 24f),
                        cornerRadius = CornerRadius(14f, 14f)
                    )
                    drawRoundRect(
                        color = if (isSel) Color.White else StudioBorder,
                        topLeft = tl,
                        size = Size(nodeW, nodeH),
                        cornerRadius = CornerRadius(14f, 14f),
                        style = Stroke(width = if (isSel) 2.5f else 1.2f)
                    )
                    drawText(
                        textMeasurer = textMeasurer,
                        text = node.type.title,
                        topLeft = Offset(tl.x + 8f, tl.y + 5f),
                        style = titleStyle
                    )
                    // Input & output sockets
                    drawCircle(AmberGlow, radius = 5f, center = Offset(tl.x, tl.y + nodeH * 0.55f))
                    drawCircle(CyanElectric, radius = 5f, center = Offset(tl.x + nodeW, tl.y + nodeH * 0.55f))
                }
            }
        }

        // Selected Node Live Parameter Inspector
        if (selectedNode != null) {
            Surface(
                color = StudioSurfaceElevated,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth().border(1.dp, StudioBorder, RoundedCornerShape(12.dp))
            ) {
                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text(selectedNode.type.title, style = MaterialTheme.typography.titleSmall, color = Color(selectedNode.type.accentHex))
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(
                                AndroidColor.rgb(56, 189, 248),
                                AndroidColor.rgb(245, 158, 11),
                                AndroidColor.rgb(168, 85, 247),
                                AndroidColor.rgb(244, 63, 94),
                                AndroidColor.rgb(226, 232, 240)
                            ).forEach { col ->
                                Box(
                                    modifier = Modifier
                                        .size(20.dp)
                                        .clip(CircleShape)
                                        .background(Color(col))
                                        .border(1.5f.dp, if (selectedNode.colorA == col) Color.White else StudioBorder, CircleShape)
                                        .clickable { vm.updateSelectedShaderNode { it.copy(colorA = col) } }
                                )
                            }
                        }
                    }
                    when (selectedNode.type) {
                        ShaderNodeType.PRINCIPLED_BSDF -> {
                            ParamSlider("Metallic", selectedNode.metallic, 0f..1f) { v -> vm.updateSelectedShaderNode { it.copy(metallic = v) } }
                            ParamSlider("Roughness", selectedNode.roughness, 0.05f..1f) { v -> vm.updateSelectedShaderNode { it.copy(roughness = v) } }
                            ParamSlider("Emission", selectedNode.emissionStrength, 0f..2.5f) { v -> vm.updateSelectedShaderNode { it.copy(emissionStrength = v) } }
                        }
                        ShaderNodeType.BUMP_MAP -> {
                            ParamSlider("Bump Strength", selectedNode.bumpStrength, 0f..0.8f) { v -> vm.updateSelectedShaderNode { it.copy(bumpStrength = v) } }
                        }
                        ShaderNodeType.PROCEDURAL_NOISE, ShaderNodeType.CHECKER_TEXTURE, ShaderNodeType.VORONOI -> {
                            ParamSlider("Scale", selectedNode.scale, 1f..12f) { v -> vm.updateSelectedShaderNode { it.copy(scale = v) } }
                        }
                        else -> {
                            ParamSlider("Mix Factor", selectedNode.factor, 0f..1f) { v -> vm.updateSelectedShaderNode { it.copy(factor = v) } }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HdriEnvironmentView(state: StudioUiState, vm: StudioViewModel) {
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        SectionHeader("HDRI Environment Lighting Presets")
        HdriPreset.entries.forEach { preset ->
            val selected = state.hdriPreset == preset
            Surface(
                color = if (selected) StudioSurfaceHighest else StudioSurfaceElevated,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .border(1.dp, if (selected) CyanElectric else StudioBorder, RoundedCornerShape(14.dp))
                    .clickable { vm.setHdriPreset(preset) }
            ) {
                Row(
                    modifier = Modifier.padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(
                                Brush.verticalGradient(
                                    listOf(Color(preset.skyColorHex), Color(preset.horizonColorHex), Color(preset.groundColorHex))
                                )
                            )
                            .border(1.dp, StudioBorder, RoundedCornerShape(10.dp))
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(preset.title, style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                        Text(preset.subtitle, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                    }
                    if (selected) {
                        Icon(Icons.Rounded.CheckCircle, contentDescription = "Active HDRI", tint = CyanElectric)
                    }
                }
            }
        }

        Surface(
            color = StudioSurfaceElevated,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth().border(1.dp, StudioBorder, RoundedCornerShape(14.dp))
        ) {
            Column(modifier = Modifier.padding(10.dp)) {
                ParamSlider("HDRI Rotation°", state.hdriRotationDeg, 0f..360f) { vm.setHdriRotation(it) }
                ParamSlider("Env Strength", state.hdriStrength, 0.2f..2.5f) { vm.setHdriStrength(it) }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Show HDRI Backdrop", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                    Switch(checked = state.showHdriBg, onCheckedChange = { vm.toggleHdriBg() })
                }
            }
        }
    }
}

@Composable
private fun CyclesSettingsView(state: StudioUiState, vm: StudioViewModel) {
    val cs = state.cyclesSettings
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Surface(
            color = StudioSurfaceElevated,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth().border(1.dp, StudioBorder, RoundedCornerShape(14.dp))
        ) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Cycles Path / Raytracing Settings", style = MaterialTheme.typography.titleSmall, color = AmberGlow)
                ParamSlider("Samples (${cs.samples})", cs.samples.toFloat(), 2f..24f) { v ->
                    vm.updateCyclesSettings { it.copy(samples = v.toInt().coerceIn(2, 24)) }
                }
                ParamSlider("Max Bounces (${cs.maxBounces})", cs.maxBounces.toFloat(), 1f..4f) { v ->
                    vm.updateCyclesSettings { it.copy(maxBounces = v.toInt().coerceIn(1, 4)) }
                }
                ParamSlider("Exposure", cs.exposure, 0.5f..2.2f) { v ->
                    vm.updateCyclesSettings { it.copy(exposure = v) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Res:", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
                    listOf(
                        Triple("Fast", 160, 130),
                        Triple("Balanced", 240, 200),
                        Triple("Crisp", 320, 260)
                    ).forEach { (lbl, rw, rh) ->
                        StudioChip(
                            label = lbl,
                            selected = cs.resolutionWidth == rw,
                            onClick = { vm.updateCyclesSettings { it.copy(resolutionWidth = rw, resolutionHeight = rh) } }
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    StudioChip(
                        label = if (cs.denoise) "Denoise ON" else "Denoise OFF",
                        selected = cs.denoise,
                        accent = EmeraldAxis,
                        onClick = { vm.updateCyclesSettings { it.copy(denoise = !it.denoise) } }
                    )
                }
                Button(
                    onClick = { vm.startCyclesRender() },
                    colors = ButtonDefaults.buttonColors(containerColor = AmberGlow, contentColor = StudioVoid),
                    modifier = Modifier.fillMaxWidth().testTag("cycles_start_render")
                ) {
                    Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Start Cycles Raytrace Render", style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

@Composable
fun CyclesRenderDialog(
    state: StudioUiState,
    vm: StudioViewModel
) {
    if (!state.showCyclesOverlay) return
    val prog = state.cyclesProgress

    Dialog(
        onDismissRequest = { vm.closeCyclesOverlay() },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            color = StudioSurface,
            shape = RoundedCornerShape(20.dp),
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .border(1.dp, StudioBorder, RoundedCornerShape(20.dp))
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text("Cycles Raytracer", style = MaterialTheme.typography.titleMedium, color = AmberGlow)
                        Text(
                            text = if (prog != null) {
                                "Sample ${prog.currentSample}/${prog.totalSamples} • ${prog.triangleCount} tris • ${prog.raysPerSec} rays/s"
                            } else "Initializing BVH & Rays...",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary
                        )
                    }
                    IconButton(onClick = { vm.closeCyclesOverlay() }) {
                        Icon(Icons.Rounded.Close, contentDescription = "Close Cycles Renderer", tint = TextPrimary)
                    }
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(280.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(StudioVoid)
                        .border(1.dp, StudioBorder, RoundedCornerShape(14.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    if (prog != null) {
                        Image(
                            bitmap = prog.bitmap.asImageBitmap(),
                            contentDescription = "Cycles Raytraced Output",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        CircularProgressIndicator(color = AmberGlow)
                    }
                }

                if (prog != null && !prog.completed) {
                    LinearProgressIndicator(
                        progress = { prog.currentSample / prog.totalSamples.toFloat() },
                        color = AmberGlow,
                        trackColor = StudioSurfaceHighest,
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(4.dp))
                    )
                }

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (state.isRenderingCycles) {
                        OutlinedButton(onClick = { vm.cancelCyclesRender() }, modifier = Modifier.weight(1f)) {
                            Text("Stop Render")
                        }
                    } else {
                        Button(
                            onClick = { vm.startCyclesRender() },
                            colors = ButtonDefaults.buttonColors(containerColor = AmberGlow, contentColor = StudioVoid),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Re-Render")
                        }
                    }
                    FilledTonalButton(onClick = { vm.closeCyclesOverlay() }, modifier = Modifier.weight(1f)) {
                        Text("Back to Viewport")
                    }
                }
            }
        }
    }
}
