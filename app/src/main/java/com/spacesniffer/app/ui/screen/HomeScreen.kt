package com.spacesniffer.app.ui.screen

import android.os.Build
import android.os.Environment
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.viewmodel.compose.viewModel
import com.spacesniffer.app.data.model.FileNode
import com.spacesniffer.app.data.prefs.SafScope
import com.spacesniffer.app.data.prefs.StorageAccessState
import com.spacesniffer.app.data.repository.ScanCoverageFlags
import com.spacesniffer.app.data.repository.ScanMode
import com.spacesniffer.app.ui.component.Breadcrumb
import com.spacesniffer.app.ui.component.FilterBar
import com.spacesniffer.app.ui.component.GlassCard
import com.spacesniffer.app.ui.component.MainBackground
import com.spacesniffer.app.ui.component.TreemapCanvas
import com.spacesniffer.app.ui.theme.PrimaryDeep
import com.spacesniffer.app.ui.theme.TextSecondary
import com.spacesniffer.app.viewmodel.StorageViewModel
import kotlinx.coroutines.launch

@Composable
fun HomeScreen(
    storageVm: StorageViewModel = viewModel()
) {
    val scanning by storageVm.scanning.collectAsState()
    val progress by storageVm.progress.collectAsState()
    val currentNode by storageVm.currentNode.collectAsState()
    val breadcrumb by storageVm.breadcrumb.collectAsState()
    val rects by storageVm.treemapRects.collectAsState()
    val filter by storageVm.filter.collectAsState()
    val filteredFileCount by storageVm.filteredFileCount.collectAsState()
    val totalFileCount by storageVm.totalFileCount.collectAsState()
    val safAccessState by storageVm.safAccessState.collectAsState()
    val scanMode by storageVm.scanMode.collectAsState()
    val scanCoverageFlags by storageVm.scanCoverageFlags.collectAsState()
    val zoomScale by storageVm.zoomScale.collectAsState()
    val viewportOffsetX by storageVm.viewportOffsetX.collectAsState()
    val viewportOffsetY by storageVm.viewportOffsetY.collectAsState()
    val renderStats by storageVm.renderStats.collectAsState()

    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var pendingDelete by remember { mutableStateOf<FileNode?>(null) }
    var lastSafAccessState by remember { mutableStateOf<StorageAccessState?>(null) }
    var lastAllFilesAccess by remember { mutableStateOf(isAllFilesAccessGranted()) }
    val lifecycleOwner = LocalLifecycleOwner.current

    LaunchedEffect(Unit) {
        if (currentNode == null && !scanning) {
            storageVm.startScan()
        }
        storageVm.message.collect { snackbar.showSnackbar(it) }
    }

    LaunchedEffect(currentNode, scanning) {
        if (currentNode == null && !scanning) {
            storageVm.startScan()
        }
    }

    LaunchedEffect(safAccessState) {
        val previous = lastSafAccessState
        lastSafAccessState = safAccessState
        if (previous != null && previous != safAccessState) {
            storageVm.startScan(force = true)
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val granted = isAllFilesAccessGranted()
                if (granted != lastAllFilesAccess) {
                    lastAllFilesAccess = granted
                    storageVm.startScan(force = true)
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    MainBackground {
        Scaffold(
            snackbarHost = { SnackbarHost(snackbar) },
            containerColor = androidx.compose.ui.graphics.Color.Transparent
        ) { padding ->
            AnimatedContent(
                targetState = Triple(currentNode == null, scanning, currentNode),
                transitionSpec = {
                    fadeIn(tween(500)) togetherWith fadeOut(tween(500))
                },
                label = "home_content"
            ) { (isNull, isScanning, _) ->
                when {
                    isNull && isScanning -> {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(padding),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                CircularProgressIndicator(strokeWidth = 5.dp)
                                Spacer(Modifier.height(16.dp))
                                Text(
                                    "正在扫描文件...",
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                                )
                                Text("已扫描 $progress 个文件", color = TextSecondary)
                            }
                        }
                    }

                    isNull -> {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(padding),
                            contentAlignment = Alignment.Center
                        ) {
                            Text("准备扫描中...", color = TextSecondary)
                        }
                    }

                    else -> {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(padding)
                        ) {
                            Breadcrumb(
                                items = breadcrumb,
                                onNavigate = { storageVm.navigateTo(it) }
                            )

                            FilterBar(
                                filter = filter,
                                onFilterChange = { storageVm.setFilter(it) },
                                onQuickFilter = { storageVm.setQuickFilter(it) },
                                onPresetFilter = { storageVm.setFilter(it) }
                            )

                            GlassCard(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 4.dp)
                            ) {
                                Column(
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    val statusText = "双击聚焦并放大，长按文件块可删除文件"
                                    val coverageStatusText = coverageText(scanMode, scanCoverageFlags, safAccessState)
                                    val filterText = if (filter.isBlank()) {
                                        "当前目录共 $totalFileCount 个文件"
                                    } else {
                                        "筛选结果：$filteredFileCount / $totalFileCount"
                                    }
                                    val perfText = "性能优先（可缩放查看细节）"
                                    val renderText = "当前绘制 ${renderStats.renderedRects} 块，聚合 ${renderStats.aggregateRects} 块"

                                    Text(
                                        text = statusText,
                                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                        color = PrimaryDeep
                                    )
                                    Text(
                                        text = perfText,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = TextSecondary
                                    )
                                    Text(
                                        text = coverageStatusText,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = TextSecondary
                                    )
                                    Text(
                                        text = filterText,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = TextSecondary
                                    )
                                    Text(
                                        text = renderText,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = TextSecondary
                                    )

                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        TextButton(
                                            onClick = { storageVm.startScan(force = true) }
                                        ) {
                                            Text("重新扫描")
                                        }
                                        if (!safAccessState.hasAndroidDataAccess) {
                                            TextButton(
                                                onClick = { storageVm.requestSafAccess(SafScope.ANDROID_DATA) }
                                            ) {
                                                Text("授权Android/data")
                                            }
                                        }
                                        if (!safAccessState.hasAndroidObbAccess) {
                                            TextButton(
                                                onClick = { storageVm.requestSafAccess(SafScope.ANDROID_OBB) }
                                            ) {
                                                Text("授权Android/obb")
                                            }
                                        }
                                    }
                                }
                            }

                            TreemapCanvas(
                                rects = rects,
                                viewportScale = zoomScale,
                                viewportOffsetX = viewportOffsetX,
                                viewportOffsetY = viewportOffsetY,
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                onViewportChange = { scale, x, y ->
                                    storageVm.updateViewport(scale, x, y)
                                },
                                onTap = {
                                    if (it.node.isDirectory) storageVm.navigateTo(it.node)
                                },
                                onDoubleTap = { rect ->
                                    storageVm.focusOnRect(rect)
                                },
                                onLongPress = { rect ->
                                    when {
                                        rect.node.path.startsWith("saf://") -> scope.launch {
                                            snackbar.showSnackbar("SAF 节点暂不支持删除")
                                        }
                                        rect.node.isDirectory -> scope.launch {
                                            snackbar.showSnackbar("暂不支持删除文件夹")
                                        }
                                        else -> pendingDelete = rect.node
                                    }
                                }
                            )
                        }
                    }
                }
            }
        }
    }
    val target = pendingDelete
    if (target != null) {
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("确认删除") },
            text = { Text("确定删除文件「${target.name}」吗？") },
            confirmButton = {
                TextButton(onClick = {
                    storageVm.deleteNode(target)
                    pendingDelete = null
                }) { Text("删除") }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) { Text("取消") }
            }
        )
    }
}

private fun coverageText(
    mode: ScanMode,
    flags: ScanCoverageFlags,
    state: StorageAccessState
): String {
    val modeText = when (mode) {
        ScanMode.ROOT -> "Root/Shizuku 全覆盖模式"
        ScanMode.SHIZUKU -> "Root/Shizuku 全覆盖模式"
        ScanMode.ALL_FILES -> "所有文件访问模式"
        ScanMode.LIMITED -> "受限模式"
    }

    val safText = when {
        state.hasAndroidDataAccess && state.hasAndroidObbAccess -> "SAF 已覆盖 Android/data + Android/obb"
        state.hasAndroidDataAccess -> "SAF 已覆盖 Android/data，可继续授权 Android/obb"
        state.hasAndroidObbAccess -> "SAF 已覆盖 Android/obb，可继续授权 Android/data"
        else -> "SAF 未覆盖 Android/data 或 Android/obb"
    }

    val mergedText = if (flags.safMerged) "（已合并到结果树）" else "（未合并到结果树）"
    val restrictedHint = if (flags.restricted) "；覆盖受限" else ""
    return "$modeText · $safText$mergedText$restrictedHint"
}

private fun isAllFilesAccessGranted(): Boolean {
    return Build.VERSION.SDK_INT < Build.VERSION_CODES.R || Environment.isExternalStorageManager()
}
