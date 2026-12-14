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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.example.ui.theme.*

@Composable
fun UvPaintWorkspace(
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
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            UvSubTab.entries.forEach { sub ->
                StudioChip(
                    label = sub.label,
                    selected = state.uvSubTab == sub,
                    accent = if (sub == UvSubTab.UV_UNWRAP) CoralSeam else AmberGlow,
                    onClick = { vm.selectUvSubTab(sub) }
                )
            }
        }

        if (state.uvSubTab == UvSubTab.UV_UNWRAP) {
            UvUnwrapSection(state, vm, Modifier.weight(1f))
        } else {
            TexturePaintSection(state, vm, Modifier.weight(1f))
        }
    }
}

@Composable
private fun UvUnwrapSection(
    state: StudioUiState,
    vm: StudioViewModel,
    modifier: Modifier
) {
    Column(
        modifier = modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Button(
                onClick = { vm.unwrapWithSeams() },
                contentPadding = PaddingValues(horizontal = 12.dp),
                modifier = Modifier.height(34.dp).testTag("uv_unwrap_seams")
            ) {
                Text("UV Unwrap", style = MaterialTheme.typography.labelLarge)
            }
            FilledTonalButton(
                onClick = { vm.smartUvProject() },
                contentPadding = PaddingValues(horizontal = 12.dp),
                modifier = Modifier.height(34.dp).testTag("uv_smart_project")
            ) {
                Text("Smart UV Project", style = MaterialTheme.typography.labelLarge)
            }
            OutlinedButton(
                onClick = { vm.autoMarkSeams() },
                contentPadding = PaddingValues(horizontal = 10.dp),
                modifier = Modifier.height(34.dp).testTag("uv_auto_seams")
            ) {
                Text("Auto Seams", style = MaterialTheme.typography.labelLarge)
            }
            OutlinedButton(
                onClick = { vm.markSeam(false) },
                contentPadding = PaddingValues(horizontal = 10.dp),
                modifier = Modifier.height(34.dp)
            ) {
                Text("Clear Seams", style = MaterialTheme.typography.labelLarge)
            }
        }

        Text(
            "Tap edges on the 3D mesh above to toggle red Seam cuts (${state.baseMesh.seams.size} seams active).",
            style = MaterialTheme.typography.bodySmall,
            color = TextSecondary
        )

        // 2D UV Map Visualizer
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(StudioVoid)
                .border(1.dp, StudioBorder, RoundedCornerShape(12.dp))
        ) {
            Canvas(modifier = Modifier.fillMaxSize().padding(10.dp)) {
                val w = size.width
                val h = size.height
                val square = kotlin.math.min(w, h)
                val offX = (w - square) * 0.5f
                val offY = (h - square) * 0.5f

                // UV Grid 0..1
                for (i in 0..4) {
                    val t = i / 4f
                    drawLine(StudioBorder.copy(alpha = 0.5f), Offset(offX + t * square, offY), Offset(offX + t * square, offY + square))
                    drawLine(StudioBorder.copy(alpha = 0.5f), Offset(offX, offY + t * square), Offset(offX + square, offY + t * square))
                }

                val mesh = state.deformedMesh
                for (face in mesh.faces) {
                    val n = face.indices.size
                    if (n < 3) continue
                    for (i in 0 until n) {
                        val next = (i + 1) % n
                        val uv0 = face.uvs?.getOrNull(i) ?: mesh.vertices[face.indices[i]].uv
                        val uv1 = face.uvs?.getOrNull(next) ?: mesh.vertices[face.indices[next]].uv
                        val p0 = Offset(offX + uv0.x * square, offY + uv0.y * square)
                        val p1 = Offset(offX + uv1.x * square, offY + uv1.y * square)
                        val isSeam = com.example.engine.mesh.EdgeKey.of(face.indices[i], face.indices[next]) in mesh.seams
                        drawLine(
                            color = if (isSeam) CoralSeam else CyanElectric.copy(alpha = 0.8f),
                            start = p0,
                            end = p1,
                            strokeWidth = if (isSeam) 2.4f else 1.3f
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TexturePaintSection(
    state: StudioUiState,
    vm: StudioViewModel,
    modifier: Modifier
) {
    val palette = listOf(
        AndroidColor.rgb(56, 189, 248),
        AndroidColor.rgb(245, 158, 11),
        AndroidColor.rgb(251, 113, 133),
        AndroidColor.rgb(34, 197, 94),
        AndroidColor.rgb(168, 85, 247),
        AndroidColor.rgb(248, 250, 252),
        AndroidColor.rgb(30, 41, 59)
    )
    val bitmap = remember(state.textureVersion) { vm.textureBuffer.toBitmap().asImageBitmap() }
    var canvasSize by remember { mutableStateOf(IntSize(1, 1)) }

    Row(
        modifier = modifier.fillMaxSize(),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Left: 2D Interactive Paint Texture Canvas
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .clip(RoundedCornerShape(12.dp))
                .background(StudioVoid)
                .border(1.dp, StudioBorder, RoundedCornerShape(12.dp))
                .onSizeChanged { canvasSize = it }
                .pointerInput(Unit) {
                    detectTapGestures { offset ->
                        val u = (offset.x / canvasSize.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                        val v = (offset.y / canvasSize.height.coerceAtLeast(1)).coerceIn(0f, 1f)
                        vm.paintAtUv2D(u, v)
                    }
                }
                .pointerInput(Unit) {
                    detectDragGestures { change, _ ->
                        val u = (change.position.x / canvasSize.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                        val v = (change.position.y / canvasSize.height.coerceAtLeast(1)).coerceIn(0f, 1f)
                        vm.paintAtUv2D(u, v)
                    }
                }
        ) {
            Image(
                bitmap = bitmap,
                contentDescription = "Painted UV Texture Canvas",
                contentScale = ContentScale.FillBounds,
                modifier = Modifier.fillMaxSize()
            )
            Text(
                text = "Paint on 2D UV or 3D Mesh",
                style = MaterialTheme.typography.labelSmall,
                color = StudioVoid,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(6.dp)
                    .background(Color.White.copy(alpha = 0.72f), RoundedCornerShape(6.dp))
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            )
        }

        // Right: Brush Controls & Color Swatches
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                palette.forEach { c ->
                    val sel = state.paintColor == c && !state.paintEraser
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .background(Color(c))
                            .border(2.dp, if (sel) Color.White else StudioBorder, CircleShape)
                            .clickable { vm.setPaintColor(c) }
                    )
                }
            }
            StudioChip(
                label = if (state.paintEraser) "Eraser Active" else "Eraser",
                selected = state.paintEraser,
                accent = CoralSeam,
                onClick = { vm.togglePaintEraser() }
            )
            ParamSlider("Brush Size", state.paintRadius, 0.02f..0.22f) { vm.setPaintRadius(it) }
            ParamSlider("Opacity", state.paintOpacity, 0.1f..1f) { vm.setPaintOpacity(it) }
        }
    }
}
