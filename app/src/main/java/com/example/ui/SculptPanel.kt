package com.example.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.engine.mesh.MeshPrimitiveType
import com.example.engine.sculpt.SculptBrush
import com.example.ui.theme.*

@Composable
fun SculptPanel(
    state: StudioUiState,
    vm: StudioViewModel,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            SectionHeader("Sculpt Brushes (Drag directly on mesh)")
            TextButton(
                onClick = { vm.loadPrimitive(MeshPrimitiveType.SCULPT_BUST) },
                contentPadding = PaddingValues(horizontal = 8.dp)
            ) {
                Text("Load Sculpt Bust", style = MaterialTheme.typography.labelMedium, color = AmberGlow)
            }
        }

        // 5 Sculpt Brushes
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            SculptBrush.entries.forEach { brush ->
                val active = state.activeBrush == brush && !state.sculptOrbitMode
                val icon = when (brush) {
                    SculptBrush.GRAB -> Icons.Rounded.OpenWith
                    SculptBrush.SMOOTH -> Icons.Rounded.BlurOn
                    SculptBrush.CLAY_STRIPS -> Icons.Rounded.Layers
                    SculptBrush.CREASE -> Icons.Rounded.Create
                    SculptBrush.INFLATE -> Icons.Rounded.BubbleChart
                }
                Surface(
                    color = if (active) AmberGlow.copy(alpha = 0.2f) else StudioSurfaceElevated,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .border(1.dp, if (active) AmberGlow else StudioBorder, RoundedCornerShape(12.dp))
                        .clickable { vm.selectBrush(brush) }
                        .testTag("sculpt_brush_${brush.name.lowercase()}")
                ) {
                    Column(
                        modifier = Modifier.padding(vertical = 8.dp, horizontal = 4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = icon,
                            contentDescription = brush.label,
                            tint = if (active) AmberGlow else TextSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = brush.label.substringBefore(" /"),
                            style = MaterialTheme.typography.labelSmall,
                            color = if (active) TextPrimary else TextSecondary,
                            maxLines = 1
                        )
                    }
                }
            }
        }

        // Brush Parameters & Symmetry
        Surface(
            color = StudioSurfaceElevated,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth().border(1.dp, StudioBorder, RoundedCornerShape(14.dp))
        ) {
            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                ParamSlider("Brush Radius", state.brushRadius, 0.15f..1.8f) { vm.setBrushRadius(it) }
                ParamSlider("Brush Strength", state.brushStrength, 0.05f..1.0f) { vm.setBrushStrength(it) }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    StudioChip(
                        label = if (state.brushInvert) "Direction: - Deflate" else "Direction: + Add",
                        selected = state.brushInvert,
                        accent = CoralSeam,
                        onClick = { vm.toggleBrushInvert() }
                    )
                    Spacer(Modifier.weight(1f))
                    Text("Sym:", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
                    StudioChip("X", state.symX, CyanElectric) { vm.toggleSymX() }
                    StudioChip("Y", state.symY, EmeraldAxis) { vm.toggleSymY() }
                    StudioChip("Z", state.symZ, AxisBlue) { vm.toggleSymZ() }
                }
            }
        }

        // Retopology: Voxel Remesh & Decimate
        SectionHeader("Retopology Tools")
        Surface(
            color = StudioSurfaceElevated,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth().border(1.dp, StudioBorder, RoundedCornerShape(14.dp))
        ) {
            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            "Voxel Remesh (${state.voxelResolution}³)",
                            style = MaterialTheme.typography.titleSmall,
                            color = TextPrimary
                        )
                        Slider(
                            value = state.voxelResolution.toFloat(),
                            onValueChange = { vm.setVoxelResolution(it.toInt().coerceIn(10, 26)) },
                            valueRange = 10f..26f
                        )
                    }
                    Button(
                        onClick = { vm.applyVoxelRemesh() },
                        modifier = Modifier.testTag("tool_voxel_remesh")
                    ) {
                        Text("Voxel Remesh", style = MaterialTheme.typography.labelLarge)
                    }
                }

                HorizontalDivider(color = StudioBorder)

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            "Decimate Reducer (${(state.decimateRatio * 100).toInt()}%)",
                            style = MaterialTheme.typography.titleSmall,
                            color = TextPrimary
                        )
                        Slider(
                            value = state.decimateRatio,
                            onValueChange = { vm.setDecimateRatio(it) },
                            valueRange = 0.2f..0.9f
                        )
                    }
                    FilledTonalButton(
                        onClick = { vm.applyDecimate() },
                        modifier = Modifier.testTag("tool_decimate")
                    ) {
                        Text("Decimate", style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }
    }
}
