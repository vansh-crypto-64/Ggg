package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.ui.*
import com.example.ui.theme.*
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        setContent {
            MyApplicationTheme {
                Prism3DStudioRoot()
            }
        }
    }
}

@Composable
fun Prism3DStudioRoot(vm: StudioViewModel = viewModel()) {
    val state by vm.uiState.collectAsStateWithLifecycle()
    val savedScenes by vm.savedScenes.collectAsStateWithLifecycle()

    // Auto-clear transient status banner after 2.4s
    LaunchedEffect(state.statusMessage) {
        if (state.statusMessage != null) {
            delay(2400L)
            vm.dismissStatus()
        }
    }

    // Handle back press on non-default tabs or modals cleanly
    BackHandler(enabled = state.activeTab != StudioTab.MODEL || state.showCyclesOverlay || state.showProjectsSheet) {
        when {
            state.showCyclesOverlay -> vm.closeCyclesOverlay()
            state.showProjectsSheet -> vm.setProjectsSheetOpen(false)
            state.activeTab != StudioTab.MODEL -> vm.selectTab(StudioTab.MODEL)
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize().background(StudioVoid)) {
        val isExpanded = maxWidth >= 720.dp

        Scaffold(
            containerColor = StudioVoid,
            contentWindowInsets = WindowInsets.safeDrawing,
            topBar = { StudioTopBar(state, vm) },
            bottomBar = {
                if (!isExpanded) {
                    StudioBottomNavBar(state.activeTab, vm::selectTab)
                }
            }
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (isExpanded) {
                    // Tablet / Foldable Canonical Side-by-Side Layout with NavigationRail
                    Row(modifier = Modifier.fillMaxSize()) {
                        StudioNavigationRail(state.activeTab, vm::selectTab)
                        Viewport3D(
                            state = state,
                            textureBuffer = vm.textureBuffer,
                            onOrbit = vm::orbitCamera,
                            onPan = vm::panCamera,
                            onZoom = vm::zoomCamera,
                            onTap = vm::onViewportTap,
                            onDragStart = vm::onViewportDragStart,
                            onDragStep = vm::onViewportDragStep,
                            onSetShading = vm::setViewportShading,
                            onToggleWire = vm::toggleWireOverlay,
                            onToggleSculptOrbit = vm::toggleSculptOrbitMode,
                            onCameraPreset = { yaw, pitch -> vm.setCameraPreset(yaw, pitch) },
                            modifier = Modifier.weight(1.15f).fillMaxHeight()
                        )
                        VerticalDivider(color = StudioBorder)
                        WorkspacePanelRouter(
                            state = state,
                            vm = vm,
                            modifier = Modifier.weight(0.95f).fillMaxHeight().background(StudioSurface)
                        )
                    }
                } else {
                    // Phone Vertical Split Layout: Interactive 3D Viewport top + Active Studio Tool Deck bottom
                    Column(modifier = Modifier.fillMaxSize()) {
                        Viewport3D(
                            state = state,
                            textureBuffer = vm.textureBuffer,
                            onOrbit = vm::orbitCamera,
                            onPan = vm::panCamera,
                            onZoom = vm::zoomCamera,
                            onTap = vm::onViewportTap,
                            onDragStart = vm::onViewportDragStart,
                            onDragStep = vm::onViewportDragStep,
                            onSetShading = vm::setViewportShading,
                            onToggleWire = vm::toggleWireOverlay,
                            onToggleSculptOrbit = vm::toggleSculptOrbitMode,
                            onCameraPreset = { yaw, pitch -> vm.setCameraPreset(yaw, pitch) },
                            modifier = Modifier.fillMaxWidth().weight(0.47f)
                        )
                        HorizontalDivider(color = StudioBorder)
                        WorkspacePanelRouter(
                            state = state,
                            vm = vm,
                            modifier = Modifier.fillMaxWidth().weight(0.53f).background(StudioSurface)
                        )
                    }
                }

                // Floating Status Feedback Pill
                AnimatedVisibility(
                    visible = state.statusMessage != null,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 8.dp)
                ) {
                    Surface(
                        color = StudioSurfaceHighest.copy(alpha = 0.94f),
                        shape = RoundedCornerShape(20.dp),
                        modifier = Modifier.border(1.dp, CyanElectric.copy(alpha = 0.6f), RoundedCornerShape(20.dp))
                    ) {
                        Text(
                            text = state.statusMessage.orEmpty(),
                            style = MaterialTheme.typography.labelLarge,
                            color = CyanElectric,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                        )
                    }
                }
            }
        }
    }

    CyclesRenderDialog(state = state, vm = vm)
    ProjectsDialog(state = state, savedScenes = savedScenes, vm = vm)
}

@Composable
private fun WorkspacePanelRouter(
    state: StudioUiState,
    vm: StudioViewModel,
    modifier: Modifier = Modifier
) {
    Box(modifier = modifier) {
        when (state.activeTab) {
            StudioTab.MODEL -> ModelingPanel(state, vm)
            StudioTab.SCULPT -> SculptPanel(state, vm)
            StudioTab.RIG_ANIM -> RigAnimWorkspace(state, vm)
            StudioTab.UV_PAINT -> UvPaintWorkspace(state, vm)
            StudioTab.SHADER_RENDER -> ShaderAndRenderWorkspace(state, vm)
        }
    }
}

@Composable
private fun StudioTopBar(state: StudioUiState, vm: StudioViewModel) {
    Surface(
        color = StudioSurface,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.ViewInAr,
                    contentDescription = null,
                    tint = CyanElectric,
                    modifier = Modifier.size(22.dp)
                )
                Column(modifier = Modifier.weight(1f).padding(start = 4.dp)) {
                    Text("Prism3D", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                    Text(state.projectTitle, style = MaterialTheme.typography.labelSmall, color = TextSecondary, maxLines = 1)
                }

                IconButton(
                    onClick = { vm.undo() },
                    enabled = state.canUndo,
                    modifier = Modifier.testTag("btn_undo")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.Undo,
                        contentDescription = "Undo",
                        tint = if (state.canUndo) TextPrimary else TextMuted
                    )
                }
                IconButton(
                    onClick = { vm.redo() },
                    enabled = state.canRedo,
                    modifier = Modifier.testTag("btn_redo")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.Redo,
                        contentDescription = "Redo",
                        tint = if (state.canRedo) TextPrimary else TextMuted
                    )
                }
                IconButton(
                    onClick = { vm.saveCurrentProject() },
                    modifier = Modifier.testTag("btn_save")
                ) {
                    Icon(Icons.Rounded.Save, contentDescription = "Save Scene", tint = EmeraldAxis)
                }
                IconButton(
                    onClick = { vm.setProjectsSheetOpen(true) },
                    modifier = Modifier.testTag("btn_projects")
                ) {
                    Icon(Icons.Rounded.FolderOpen, contentDescription = "Projects", tint = AmberGlow)
                }
            }
            HorizontalDivider(color = StudioBorder)
        }
    }
}

@Composable
private fun StudioBottomNavBar(
    activeTab: StudioTab,
    onSelect: (StudioTab) -> Unit
) {
    NavigationBar(
        containerColor = StudioSurface,
        contentColor = TextPrimary,
        tonalElevation = 0.dp
    ) {
        StudioTab.entries.forEach { tab ->
            val icon = tabIcon(tab)
            val selected = activeTab == tab
            NavigationBarItem(
                selected = selected,
                onClick = { onSelect(tab) },
                icon = { Icon(icon, contentDescription = tab.label) },
                label = {
                    Text(
                        text = tab.label,
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1
                    )
                },
                colors = NavigationBarItemDefaults.colors(
                    selectedIconColor = CyanElectric,
                    selectedTextColor = CyanElectric,
                    indicatorColor = CyanMuted,
                    unselectedIconColor = TextSecondary,
                    unselectedTextColor = TextSecondary
                ),
                modifier = Modifier.testTag("nav_${tab.name.lowercase()}")
            )
        }
    }
}

@Composable
private fun StudioNavigationRail(
    activeTab: StudioTab,
    onSelect: (StudioTab) -> Unit
) {
    NavigationRail(
        containerColor = StudioSurface,
        contentColor = TextPrimary
    ) {
        StudioTab.entries.forEach { tab ->
            val selected = activeTab == tab
            NavigationRailItem(
                selected = selected,
                onClick = { onSelect(tab) },
                icon = { Icon(tabIcon(tab), contentDescription = tab.label) },
                label = { Text(tab.label, style = MaterialTheme.typography.labelSmall) },
                colors = NavigationRailItemDefaults.colors(
                    selectedIconColor = CyanElectric,
                    selectedTextColor = CyanElectric,
                    indicatorColor = CyanMuted,
                    unselectedIconColor = TextSecondary,
                    unselectedTextColor = TextSecondary
                )
            )
        }
    }
}

private fun tabIcon(tab: StudioTab) = when (tab) {
    StudioTab.MODEL -> Icons.Rounded.Category
    StudioTab.SCULPT -> Icons.Rounded.Brush
    StudioTab.RIG_ANIM -> Icons.Rounded.AccessibilityNew
    StudioTab.UV_PAINT -> Icons.Rounded.Texture
    StudioTab.SHADER_RENDER -> Icons.Rounded.AutoAwesome
}
