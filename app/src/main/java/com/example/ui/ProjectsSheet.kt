package com.example.ui

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.example.data.SceneEntity
import com.example.engine.mesh.MeshPrimitiveType
import com.example.ui.theme.*
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun ProjectsDialog(
    state: StudioUiState,
    savedScenes: List<SceneEntity>,
    vm: StudioViewModel
) {
    if (!state.showProjectsSheet) return
    val formatter = remember { SimpleDateFormat("MMM d, HH:mm", Locale.getDefault()) }

    Dialog(onDismissRequest = { vm.setProjectsSheetOpen(false) }) {
        Surface(
            color = StudioSurface,
            shape = RoundedCornerShape(20.dp),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 520.dp)
                .border(1.dp, StudioBorder, RoundedCornerShape(20.dp))
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Studio Projects", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                    IconButton(onClick = { vm.setProjectsSheetOpen(false) }) {
                        Icon(Icons.Rounded.Close, contentDescription = "Close Projects", tint = TextSecondary)
                    }
                }

                // Rename & Save Current Scene
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = state.projectTitle,
                        onValueChange = { vm.setProjectTitle(it) },
                        label = { Text("Scene Name") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        onClick = { vm.saveCurrentProject() },
                        modifier = Modifier.testTag("project_save_btn")
                    ) {
                        Icon(Icons.Rounded.Save, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Save")
                    }
                }

                // Quick New Starter Templates
                SectionHeader("New Starter Scene")
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    StudioChip("Cube", false) {
                        vm.loadPrimitive(MeshPrimitiveType.CUBE)
                        vm.setProjectsSheetOpen(false)
                    }
                    StudioChip("Sculpt Bust", false, AmberGlow) {
                        vm.loadPrimitive(MeshPrimitiveType.SCULPT_BUST)
                        vm.selectTab(StudioTab.SCULPT)
                        vm.setProjectsSheetOpen(false)
                    }
                    StudioChip("Rigged Hero", false, EmeraldAxis) {
                        vm.loadPrimitive(MeshPrimitiveType.HUMANOID)
                        vm.autoRig()
                        vm.selectTab(StudioTab.RIG_ANIM)
                        vm.setProjectsSheetOpen(false)
                    }
                }

                HorizontalDivider(color = StudioBorder)
                SectionHeader("Saved On Device (${savedScenes.size})")

                if (savedScenes.isEmpty()) {
                    Box(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            "No saved scenes yet. Tap Save to store this 3D project locally.",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextMuted
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.weight(1f, fill = false),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(savedScenes, key = { it.id }) { scene ->
                            val isActive = scene.id == state.projectId
                            Surface(
                                color = if (isActive) StudioSurfaceHighest else StudioSurfaceElevated,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .border(1.dp, if (isActive) CyanElectric else StudioBorder, RoundedCornerShape(12.dp))
                                    .clickable { vm.loadProject(scene) }
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(scene.title, style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                                        Text(
                                            "${scene.triangleCount} tris • ${scene.vertexCount} verts • ${scene.boneCount} bones • ${formatter.format(Date(scene.updatedAt))}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = TextSecondary
                                        )
                                    }
                                    IconButton(onClick = { vm.deleteProject(scene.id) }) {
                                        Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete Scene", tint = CoralSeam)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
