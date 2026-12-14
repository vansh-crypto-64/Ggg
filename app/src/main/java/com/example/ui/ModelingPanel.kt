package com.example.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.engine.math.Vec3
import com.example.engine.mesh.Axis
import com.example.engine.mesh.BooleanOp
import com.example.engine.mesh.MeshPrimitiveType
import com.example.engine.mesh.SelectionMode
import com.example.ui.theme.*

@Composable
fun ModelingPanel(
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
        // 1. Add Primitive & Selection Mode Bar
        SectionHeader("Primitives & Selection")
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            listOf(
                MeshPrimitiveType.CUBE to "Cube",
                MeshPrimitiveType.UV_SPHERE to "Sphere",
                MeshPrimitiveType.ICOSPHERE to "Ico",
                MeshPrimitiveType.CYLINDER to "Cylinder",
                MeshPrimitiveType.CONE to "Cone",
                MeshPrimitiveType.TORUS to "Torus",
                MeshPrimitiveType.PLANE to "Plane",
                MeshPrimitiveType.SCULPT_BUST to "Bust",
                MeshPrimitiveType.HUMANOID to "Humanoid"
            ).forEach { (type, label) ->
                StudioChip(
                    label = label,
                    selected = state.baseMesh.name.equals(label, ignoreCase = true),
                    onClick = { vm.loadPrimitive(type) }
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            SelectionMode.entries.forEach { mode ->
                StudioChip(
                    label = mode.name.lowercase().replaceFirstChar { it.uppercase() },
                    selected = state.selectionMode == mode,
                    accent = AmberGlow,
                    onClick = { vm.setSelectionMode(mode) }
                )
            }
            Spacer(Modifier.weight(1f))
            TextButton(onClick = { vm.selectAll() }, contentPadding = PaddingValues(horizontal = 8.dp)) {
                Text("All", style = MaterialTheme.typography.labelMedium, color = CyanElectric)
            }
            TextButton(onClick = { vm.clearSelection() }, contentPadding = PaddingValues(horizontal = 8.dp)) {
                Text("Clear", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
            }
        }

        // 2. Core Topology Modeling Tools Grid
        SectionHeader("Topology & Edge Tools")
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            ToolActionCard(
                title = "Bevel",
                subtitle = String.format("%.2f", state.bevelAmount),
                icon = Icons.Rounded.RoundedCorner,
                modifier = Modifier.weight(1f).testTag("tool_bevel"),
                onClick = { vm.applyBevel() }
            )
            ToolActionCard(
                title = "Inset Faces",
                subtitle = String.format("%.2f", state.insetThickness),
                icon = Icons.Rounded.CenterFocusStrong,
                modifier = Modifier.weight(1f).testTag("tool_inset"),
                onClick = { vm.applyInsetFaces() }
            )
            ToolActionCard(
                title = "Bridge Loops",
                subtitle = "2 cuts",
                icon = Icons.Rounded.CompareArrows,
                modifier = Modifier.weight(1f).testTag("tool_bridge"),
                onClick = { vm.applyBridgeEdgeLoops() }
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            ToolActionCard(
                title = "Solidify",
                subtitle = String.format("%.2f", state.solidifyThickness),
                icon = Icons.Rounded.Layers,
                modifier = Modifier.weight(1f).testTag("tool_solidify"),
                onClick = { vm.applySolidify() }
            )
            ToolActionCard(
                title = "Crease Edge",
                subtitle = String.format("%.0f%%", state.creaseWeight * 100),
                icon = Icons.Rounded.AutoAwesome,
                accent = VioletNode,
                modifier = Modifier.weight(1f).testTag("tool_crease"),
                onClick = { vm.applyCrease() }
            )
            ToolActionCard(
                title = "Subdivide",
                subtitle = "Catmull",
                icon = Icons.Rounded.Grid4x4,
                modifier = Modifier.weight(1f).testTag("tool_subdivide"),
                onClick = { vm.applySubdivide() }
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            ToolActionCard(
                title = "Merge Center",
                subtitle = "${state.baseMesh.selectedVertices.size} sel",
                icon = Icons.Rounded.MergeType,
                modifier = Modifier.weight(1f).testTag("tool_merge"),
                onClick = { vm.applyMergeToCenter() }
            )
            ToolActionCard(
                title = "Weld Dist",
                subtitle = String.format("%.2f", state.mergeDistance),
                icon = Icons.Rounded.Compress,
                modifier = Modifier.weight(1f).testTag("tool_weld"),
                onClick = { vm.applyWeldByDistance() }
            )
            ToolActionCard(
                title = "Fill Loop",
                subtitle = "N-gon",
                icon = Icons.Rounded.CheckBoxOutlineBlank,
                modifier = Modifier.weight(1f).testTag("tool_fill"),
                onClick = { vm.applyFill(gridFill = false) }
            )
            ToolActionCard(
                title = "Grid Fill",
                subtitle = "Quads",
                icon = Icons.Rounded.Window,
                modifier = Modifier.weight(1f).testTag("tool_grid_fill"),
                onClick = { vm.applyFill(gridFill = true) }
            )
        }

        // 3. Modifiers: Mirror, Array / Duplicate, Boolean CSG
        SectionHeader("Modifiers & CSG Boolean")
        Surface(
            color = StudioSurfaceElevated,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth().border(1.dp, StudioBorder, RoundedCornerShape(14.dp))
        ) {
            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                // Mirror & Array
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Mirror:", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
                    Axis.entries.forEach { ax ->
                        StudioChip(
                            label = ax.name,
                            selected = state.mirrorAxis == ax,
                            onClick = { vm.setMirrorAxis(ax) }
                        )
                    }
                    Button(
                        onClick = { vm.applyMirror() },
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                        modifier = Modifier.height(34.dp).testTag("tool_mirror")
                    ) {
                        Text("Mirror", style = MaterialTheme.typography.labelLarge)
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Array (${state.arrayCount}x):", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
                    Slider(
                        value = state.arrayCount.toFloat(),
                        onValueChange = { vm.setArrayCount(it.toInt().coerceIn(2, 8)) },
                        valueRange = 2f..8f,
                        modifier = Modifier.weight(1f)
                    )
                    FilledTonalButton(
                        onClick = { vm.applyArray() },
                        contentPadding = PaddingValues(horizontal = 10.dp),
                        modifier = Modifier.height(34.dp).testTag("tool_array")
                    ) {
                        Text("Array", style = MaterialTheme.typography.labelLarge)
                    }
                    OutlinedButton(
                        onClick = { vm.duplicateSelectionOffset() },
                        contentPadding = PaddingValues(horizontal = 10.dp),
                        modifier = Modifier.height(34.dp).testTag("tool_duplicate")
                    ) {
                        Text("Dup", style = MaterialTheme.typography.labelLarge)
                    }
                }

                HorizontalDivider(color = StudioBorder)

                // Boolean Union / Difference / Intersect
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Boolean:", style = MaterialTheme.typography.labelMedium, color = AmberGlow)
                    BooleanOp.entries.forEach { op ->
                        StudioChip(
                            label = op.name.lowercase().replaceFirstChar { it.uppercase() },
                            selected = state.booleanOp == op && state.showBooleanGizmo,
                            accent = AmberGlow,
                            onClick = { vm.setBooleanOp(op) }
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    listOf(
                        MeshPrimitiveType.UV_SPHERE to "Sphere",
                        MeshPrimitiveType.CUBE to "Box",
                        MeshPrimitiveType.CYLINDER to "Cyl"
                    ).forEach { (type, lbl) ->
                        StudioChip(
                            label = lbl,
                            selected = state.booleanOperandType == type,
                            onClick = { vm.setBooleanOperand(type) }
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = { vm.toggleBooleanGizmo() }) {
                        Text(if (state.showBooleanGizmo) "Hide Cage" else "Preview", style = MaterialTheme.typography.labelMedium)
                    }
                    Button(
                        onClick = { vm.applyBoolean() },
                        colors = ButtonDefaults.buttonColors(containerColor = AmberGlow, contentColor = StudioVoid),
                        contentPadding = PaddingValues(horizontal = 12.dp),
                        modifier = Modifier.height(34.dp).testTag("tool_boolean_apply")
                    ) {
                        Text("Apply CSG", style = MaterialTheme.typography.labelLarge)
                    }
                }
                if (state.showBooleanGizmo) {
                    ParamSlider("Offset X", state.booleanOffset.x, -1.2f..1.2f) {
                        vm.setBooleanOffset(Vec3(it, state.booleanOffset.y, state.booleanOffset.z))
                    }
                }
            }
        }

        // 4. Precision Parameter Sliders
        SectionHeader("Tool Parameters")
        Surface(
            color = StudioSurfaceElevated,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth().border(1.dp, StudioBorder, RoundedCornerShape(14.dp))
        ) {
            Column(modifier = Modifier.padding(10.dp)) {
                ParamSlider("Bevel Width", state.bevelAmount, 0.04f..0.4f) { vm.setBevelAmount(it) }
                ParamSlider("Inset Thickness", state.insetThickness, 0.05f..0.75f) { vm.setInsetThickness(it) }
                ParamSlider("Solidify Depth", state.solidifyThickness, 0.04f..0.45f) { vm.setSolidifyThickness(it) }
                ParamSlider("Crease Sharpness", state.creaseWeight, 0f..1f) { vm.setCreaseWeight(it) }
                ParamSlider("Weld Distance", state.mergeDistance, 0.01f..0.3f) { vm.setMergeDistance(it) }
            }
        }
    }
}

@Composable
fun SectionHeader(title: String) {
    Text(
        text = title.uppercase(),
        style = MaterialTheme.typography.labelMedium,
        color = TextSecondary,
        modifier = Modifier.padding(top = 2.dp)
    )
}

@Composable
fun StudioChip(
    label: String,
    selected: Boolean,
    accent: androidx.compose.ui.graphics.Color = CyanElectric,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) accent.copy(alpha = 0.2f) else StudioSurfaceHighest)
            .border(1.dp, if (selected) accent else StudioBorder, RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = if (selected) TextPrimary else TextSecondary
        )
    }
}

@Composable
fun ToolActionCard(
    title: String,
    subtitle: String,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    accent: androidx.compose.ui.graphics.Color = CyanElectric,
    onClick: () -> Unit
) {
    Surface(
        color = StudioSurfaceElevated,
        shape = RoundedCornerShape(12.dp),
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .border(1.dp, StudioBorder, RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Icon(imageVector = icon, contentDescription = title, tint = accent, modifier = Modifier.size(18.dp))
            Text(text = title, style = MaterialTheme.typography.labelLarge, color = TextPrimary, maxLines = 1)
            Text(text = subtitle, style = MaterialTheme.typography.labelSmall, color = TextMuted, maxLines = 1)
        }
    }
}

@Composable
fun ParamSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = TextSecondary, modifier = Modifier.width(105.dp))
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onValueChange,
            valueRange = range,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = String.format("%.2f", value),
            style = MaterialTheme.typography.labelSmall,
            color = CyanElectric,
            modifier = Modifier.width(38.dp)
        )
    }
}
